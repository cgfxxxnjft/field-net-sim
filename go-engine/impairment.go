package main

import (
	"container/heap"
	"math/rand"
	"sync"
	"sync/atomic"
	"time"
)

// Config holds live network impairment parameters updated over control.sock.
type Config struct {
	Enabled           bool    `json:"enabled"`
	Blackout          bool    `json:"blackout"`
	LatencyMs         int     `json:"latencyMs"`         // Base one-way or per-direction delay in ms (0..5000)
	JitterMs          int     `json:"jitterMs"`          // Random +/- variation in ms (0..2000)
	LossPercent       float64 `json:"lossPercent"`       // Packet loss 0..100
	BurstCorrelation  float64 `json:"burstCorrelation"`  // Burstiness 0..80 (Gilbert-Elliott correlation)
	DownBandwidthKbps int     `json:"downBandwidthKbps"` // 0 = unlimited
	UpBandwidthKbps   int     `json:"upBandwidthKbps"`   // 0 = unlimited
	Direction         string  `json:"direction"`         // "both", "upload", "download"
	PreserveOrder     bool    `json:"preserveOrder"`     // Keep packets in order (realistic cellular queue)
	AutoRecoverMs     int64   `json:"autoRecoverMs"`     // 0 = manual, >0 = auto turn off after X milliseconds
	PresetId          string  `json:"presetId"`
	PresetName        string  `json:"presetName"`
}

// Stats is streamed back to Android for live counters and ms countdown.
type Stats struct {
	Running            bool    `json:"running"`
	ImpairmentActive   bool    `json:"impairmentActive"`
	BlackoutActive     bool    `json:"blackoutActive"`
	PresetId           string  `json:"presetId"`
	PresetName         string  `json:"presetName"`
	RemainingRecoverMs int64   `json:"remainingRecoverMs"`
	TotalRecoverMs     int64   `json:"totalRecoverMs"`
	PacketsUp          uint64  `json:"packetsUp"`
	PacketsDown        uint64  `json:"packetsDown"`
	PacketsDroppedUp   uint64  `json:"packetsDroppedUp"`
	PacketsDroppedDown uint64  `json:"packetsDroppedDown"`
	BytesUp            uint64  `json:"bytesUp"`
	BytesDown          uint64  `json:"bytesDown"`
	UpKbps             float64 `json:"upKbps"`
	DownKbps           float64 `json:"downKbps"`
	ActiveTcpConns     int64   `json:"activeTcpConns"`
	ActiveUdpSessions  int64   `json:"activeUdpSessions"`
}

type scheduledPacket struct {
	data      []byte
	releaseAt time.Time
	seq       uint64
}

type packetHeap []scheduledPacket

func (h packetHeap) Len() int { return len(h) }
func (h packetHeap) Less(i, j int) bool {
	if h[i].releaseAt.Equal(h[j].releaseAt) {
		return h[i].seq < h[j].seq
	}
	return h[i].releaseAt.Before(h[j].releaseAt)
}
func (h packetHeap) Swap(i, j int)       { h[i], h[j] = h[j], h[i] }
func (h *packetHeap) Push(x interface{}) { *h = append(*h, x.(scheduledPacket)) }
func (h *packetHeap) Pop() interface{} {
	old := *h
	n := len(old)
	item := old[n-1]
	*h = old[:n-1]
	return item
}

const (
	maxQueuedPackets  = 512
	maxQueueBacklogMs = 900 * time.Millisecond
)

// ShaperPipe handles one direction (upload or download) with fast zero-overhead passthrough
// when impairment is OFF, and realistic blackout/loss/bandwidth/latency/jitter when ON.
type ShaperPipe struct {
	isUpload bool
	emit     func([]byte)

	mu            sync.Mutex
	heap          packetHeap
	seq           uint64
	nextWireFree  time.Time
	lastReleaseAt time.Time
	inBurstLoss   bool
	rng           *rand.Rand
	wakeCh        chan struct{}
	stopCh        chan struct{}
	stopped       bool

	packetsPassed  atomic.Uint64
	packetsDropped atomic.Uint64
	bytesPassed    atomic.Uint64
}

func NewShaperPipe(isUpload bool, emit func([]byte)) *ShaperPipe {
	p := &ShaperPipe{
		isUpload: isUpload,
		emit:     emit,
		rng:      rand.New(rand.NewSource(time.Now().UnixNano() ^ func() int64 {
			if isUpload {
				return 0x51a3f2
			}
			return 0x9b7c11
		}())),
		wakeCh: make(chan struct{}, 1),
		stopCh: make(chan struct{}),
	}
	heap.Init(&p.heap)
	go p.drainLoop()
	return p
}

func (p *ShaperPipe) Stop() {
	p.mu.Lock()
	if !p.stopped {
		p.stopped = true
		close(p.stopCh)
	}
	p.mu.Unlock()
}

// FlushNow releases all queued packets immediately and resets virtual wire timers
// so recovering back to NORMAL feels instant with zero lingering bufferbloat.
func (p *ShaperPipe) FlushNow() {
	p.mu.Lock()
	p.nextWireFree = time.Time{}
	p.lastReleaseAt = time.Time{}
	p.inBurstLoss = false
	var flushed [][]byte
	for len(p.heap) > 0 {
		item := heap.Pop(&p.heap).(scheduledPacket)
		flushed = append(flushed, item.data)
	}
	p.mu.Unlock()

	for _, pkt := range flushed {
		p.packetsPassed.Add(1)
		p.bytesPassed.Add(uint64(len(pkt)))
		p.emit(pkt)
	}
}

func (p *ShaperPipe) Submit(pkt []byte, cfg Config) {
	if len(pkt) == 0 {
		return
	}

	// Fast path: impairment disabled or does not apply to this direction.
	if !cfg.Enabled || !p.appliesToDirection(cfg.Direction) {
		p.packetsPassed.Add(1)
		p.bytesPassed.Add(uint64(len(pkt)))
		p.emit(pkt)
		return
	}

	// Stage 1: Silent Blackout (drop 100% silently; TUN stays UP so OS stays connected).
	if cfg.Blackout {
		p.packetsDropped.Add(1)
		return
	}

	p.mu.Lock()

	// Stage 2: Packet Loss (independent or Gilbert-Elliott burst model).
	if p.shouldDropLocked(cfg.LossPercent, cfg.BurstCorrelation) {
		p.mu.Unlock()
		p.packetsDropped.Add(1)
		return
	}

	now := time.Now()
	bwKbps := cfg.DownBandwidthKbps
	if p.isUpload {
		bwKbps = cfg.UpBandwidthKbps
	}

	// Stage 3: Bandwidth Cap (virtual wire serialization + bounded tail-drop queue).
	baseDeparture := now
	if bwKbps > 0 {
		txDur := time.Duration(float64(len(pkt)*8) / (float64(bwKbps) * 1000.0) * float64(time.Second))
		if p.nextWireFree.After(now) {
			backlog := p.nextWireFree.Sub(now)
			if backlog > maxQueueBacklogMs || len(p.heap) >= maxQueuedPackets {
				p.mu.Unlock()
				p.packetsDropped.Add(1)
				return
			}
			baseDeparture = p.nextWireFree
		}
		p.nextWireFree = baseDeparture.Add(txDur)
	} else {
		p.nextWireFree = time.Time{}
	}

	// Stage 4: Latency + Jitter.
	// When direction == "both", split latency & jitter cleanly across up & down
	// so the configured LatencyMs reflects realistic round-trip-friendly or one-way feel:
	// We apply half to upload and half to download when "both" is chosen so a user setting
	// "300 ms latency" sees ~300 ms ping (instead of double-counting to 600 ms!).
	latMs := float64(cfg.LatencyMs)
	jitMs := float64(cfg.JitterMs)
	if cfg.Direction == "" || cfg.Direction == "both" {
		latMs *= 0.5
		jitMs *= 0.5
	}

	delayMs := latMs
	if jitMs > 0 {
		// Triangular distribution in [-jitMs, +jitMs] feels natural like real wireless jitter.
		u := (p.rng.Float64() + p.rng.Float64()) - 1.0 // range [-1, +1]
		delayMs += u * jitMs
		if delayMs < 0 {
			delayMs = 0
		}
	}

	releaseAt := baseDeparture.Add(time.Duration(delayMs * float64(time.Millisecond)))
	if cfg.PreserveOrder && releaseAt.Before(p.lastReleaseAt) {
		releaseAt = p.lastReleaseAt
	}
	p.lastReleaseAt = releaseAt

	// If effectively immediate and queue is empty, emit directly without heap overhead.
	if !releaseAt.After(now) && len(p.heap) == 0 {
		p.mu.Unlock()
		p.packetsPassed.Add(1)
		p.bytesPassed.Add(uint64(len(pkt)))
		p.emit(pkt)
		return
	}

	if len(p.heap) >= maxQueuedPackets {
		p.mu.Unlock()
		p.packetsDropped.Add(1)
		return
	}

	// Copy packet slice so caller buffer can be reused safely.
	pktCopy := make([]byte, len(pkt))
	copy(pktCopy, pkt)
	p.seq++
	heap.Push(&p.heap, scheduledPacket{
		data:      pktCopy,
		releaseAt: releaseAt,
		seq:       p.seq,
	})
	p.mu.Unlock()

	select {
	case p.wakeCh <- struct{}{}:
	default:
	}
}

func (p *ShaperPipe) appliesToDirection(dir string) bool {
	switch dir {
	case "upload":
		return p.isUpload
	case "download":
		return !p.isUpload
	default:
		return true
	}
}

func (p *ShaperPipe) shouldDropLocked(lossPercent, burstCorr float64) bool {
	if lossPercent <= 0 {
		p.inBurstLoss = false
		return false
	}
	if lossPercent >= 100 {
		p.inBurstLoss = true
		return true
	}
	prob := lossPercent / 100.0
	if burstCorr <= 0 {
		return p.rng.Float64() < prob
	}
	// Gilbert-Elliott 2-state Markov chain preserving steady-state loss probability `prob`.
	// Correlation r in [0, 0.85]: P(stay in bad) = prob + r*(1-prob), P(good->bad) = prob*(1-r).
	r := burstCorr / 100.0
	if r > 0.85 {
		r = 0.85
	}
	if p.inBurstLoss {
		stayBad := prob + r*(1.0-prob)
		p.inBurstLoss = p.rng.Float64() < stayBad
	} else {
		enterBad := prob * (1.0 - r)
		p.inBurstLoss = p.rng.Float64() < enterBad
	}
	return p.inBurstLoss
}

func (p *ShaperPipe) drainLoop() {
	timer := time.NewTimer(time.Hour)
	if !timer.Stop() {
		select {
		case <-timer.C:
		default:
		}
	}
	defer timer.Stop()

	for {
		var due [][]byte
		var waitDur time.Duration
		hasNext := false

		p.mu.Lock()
		now := time.Now()
		for len(p.heap) > 0 && !p.heap[0].releaseAt.After(now) {
			item := heap.Pop(&p.heap).(scheduledPacket)
			due = append(due, item.data)
		}
		if len(p.heap) > 0 {
			hasNext = true
			waitDur = time.Until(p.heap[0].releaseAt)
			if waitDur < 0 {
				waitDur = 0
			}
		}
		p.mu.Unlock()

		for _, pkt := range due {
			p.packetsPassed.Add(1)
			p.bytesPassed.Add(uint64(len(pkt)))
			p.emit(pkt)
		}

		if hasNext {
			timer.Reset(waitDur)
			select {
			case <-timer.C:
			case <-p.wakeCh:
				if !timer.Stop() {
					select {
					case <-timer.C:
					default:
					}
				}
			case <-p.stopCh:
				return
			}
		} else {
			select {
			case <-p.wakeCh:
			case <-p.stopCh:
				return
			}
		}
	}
}

// ImpairmentController coordinates upload/download shapers, exact millisecond auto-recovery,
// and live throughput calculation.
type ImpairmentController struct {
	mu              sync.RWMutex
	cfg             Config
	recoverTimer    *time.Timer
	recoverDeadline time.Time
	totalRecoverMs  int64
	timerGen        uint64
	onStateChange   func()

	Upload   *ShaperPipe
	Download *ShaperPipe

	activeTcp atomic.Int64
	activeUdp atomic.Int64

	rateMu        sync.Mutex
	lastSampleAt  time.Time
	lastBytesUp   uint64
	lastBytesDown uint64
	upKbps        float64
	downKbps      float64
}

func NewImpairmentController(emitUp, emitDown func([]byte), onStateChange func()) *ImpairmentController {
	c := &ImpairmentController{
		cfg: Config{
			Enabled:       false,
			Direction:     "both",
			PreserveOrder: true,
			PresetId:      "normal",
			PresetName:    "Normal",
		},
		onStateChange: onStateChange,
		lastSampleAt:  time.Now(),
	}
	c.Upload = NewShaperPipe(true, emitUp)
	c.Download = NewShaperPipe(false, emitDown)
	return c
}

func (c *ImpairmentController) Stop() {
	c.mu.Lock()
	if c.recoverTimer != nil {
		c.recoverTimer.Stop()
		c.recoverTimer = nil
	}
	c.mu.Unlock()
	c.Upload.Stop()
	c.Download.Stop()
}

func (c *ImpairmentController) GetConfig() Config {
	c.mu.RLock()
	defer c.mu.RUnlock()
	return c.cfg
}

// ApplyConfig updates active impairment parameters immediately and arms/cancels
// the exact millisecond auto-recovery timer.
func (c *ImpairmentController) ApplyConfig(cfg Config) {
	if cfg.Direction == "" {
		cfg.Direction = "both"
	}
	if cfg.LatencyMs < 0 {
		cfg.LatencyMs = 0
	}
	if cfg.JitterMs < 0 {
		cfg.JitterMs = 0
	}
	if cfg.LossPercent < 0 {
		cfg.LossPercent = 0
	}
	if cfg.LossPercent > 100 {
		cfg.LossPercent = 100
	}
	if cfg.AutoRecoverMs < 0 {
		cfg.AutoRecoverMs = 0
	}

	c.mu.Lock()
	wasEnabled := c.cfg.Enabled
	c.cfg = cfg
	c.timerGen++
	gen := c.timerGen

	if c.recoverTimer != nil {
		c.recoverTimer.Stop()
		c.recoverTimer = nil
	}
	c.recoverDeadline = time.Time{}
	c.totalRecoverMs = 0

	if cfg.Enabled && cfg.AutoRecoverMs > 0 {
		dur := time.Duration(cfg.AutoRecoverMs) * time.Millisecond
		c.recoverDeadline = time.Now().Add(dur)
		c.totalRecoverMs = cfg.AutoRecoverMs
		c.recoverTimer = time.AfterFunc(dur, func() {
			c.autoRecover(gen)
		})
	}
	cb := c.onStateChange
	c.mu.Unlock()

	// If turning OFF, flush queued packets immediately for crisp recovery.
	if wasEnabled && !cfg.Enabled {
		c.Upload.FlushNow()
		c.Download.FlushNow()
	}

	if cb != nil {
		cb()
	}
}

func (c *ImpairmentController) autoRecover(gen uint64) {
	c.mu.Lock()
	if c.timerGen != gen {
		c.mu.Unlock()
		return
	}
	c.cfg.Enabled = false
	c.cfg.Blackout = false
	c.recoverTimer = nil
	c.recoverDeadline = time.Time{}
	c.totalRecoverMs = 0
	cb := c.onStateChange
	c.mu.Unlock()

	c.Upload.FlushNow()
	c.Download.FlushNow()

	if cb != nil {
		cb()
	}
}

func (c *ImpairmentController) SnapshotStats(running bool) Stats {
	c.mu.RLock()
	cfg := c.cfg
	deadline := c.recoverDeadline
	totalMs := c.totalRecoverMs
	c.mu.RUnlock()

	var remMs int64
	if cfg.Enabled && !deadline.IsZero() {
		rem := time.Until(deadline).Milliseconds()
		if rem > 0 {
			remMs = rem
		}
	}

	bytesUp := c.Upload.bytesPassed.Load()
	bytesDown := c.Download.bytesPassed.Load()

	c.rateMu.Lock()
	now := time.Now()
	dt := now.Sub(c.lastSampleAt).Seconds()
	if dt >= 0.12 {
		c.upKbps = float64(bytesUp-c.lastBytesUp) * 8.0 / 1000.0 / dt
		c.downKbps = float64(bytesDown-c.lastBytesDown) * 8.0 / 1000.0 / dt
		c.lastBytesUp = bytesUp
		c.lastBytesDown = bytesDown
		c.lastSampleAt = now
	}
	upKbps := c.upKbps
	downKbps := c.downKbps
	c.rateMu.Unlock()

	return Stats{
		Running:            running,
		ImpairmentActive:   cfg.Enabled,
		BlackoutActive:     cfg.Enabled && cfg.Blackout,
		PresetId:           cfg.PresetId,
		PresetName:         cfg.PresetName,
		RemainingRecoverMs: remMs,
		TotalRecoverMs:     totalMs,
		PacketsUp:          c.Upload.packetsPassed.Load(),
		PacketsDown:        c.Download.packetsPassed.Load(),
		PacketsDroppedUp:   c.Upload.packetsDropped.Load(),
		PacketsDroppedDown: c.Download.packetsDropped.Load(),
		BytesUp:            bytesUp,
		BytesDown:          bytesDown,
		UpKbps:             upKbps,
		DownKbps:           downKbps,
		ActiveTcpConns:     c.activeTcp.Load(),
		ActiveUdpSessions:  c.activeUdp.Load(),
	}
}
