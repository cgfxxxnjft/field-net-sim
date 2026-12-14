package main

import (
	"fmt"
	"net"
	"os"
	"sync"
	"sync/atomic"
	"syscall"
	"testing"
	"time"
)

func TestBlackoutAndMillisecondAutoRecovery(t *testing.T) {
	var emitted atomic.Int64
	stateChanges := make(chan struct{}, 10)

	ctrl := NewImpairmentController(
		func(pkt []byte) { emitted.Add(1) },
		func(pkt []byte) {},
		func() {
			select {
			case stateChanges <- struct{}{}:
			default:
			}
		},
	)
	defer ctrl.Stop()

	// Normal passthrough works immediately.
	ctrl.Upload.Submit([]byte("hello"), ctrl.GetConfig())
	if emitted.Load() != 1 {
		t.Fatalf("expected 1 emitted packet in normal mode, got %d", emitted.Load())
	}

	// Activate 250ms Silent Blackout.
	start := time.Now()
	ctrl.ApplyConfig(Config{
		Enabled:       true,
		Blackout:      true,
		Direction:     "both",
		AutoRecoverMs: 250,
		PresetId:      "blackout",
		PresetName:    "Quick Blackout",
	})

	// Packets submitted during blackout must be dropped silently.
	for i := 0; i < 10; i++ {
		ctrl.Upload.Submit([]byte("blocked"), ctrl.GetConfig())
	}
	if emitted.Load() != 1 {
		t.Fatalf("expected packets dropped during blackout, emitted=%d", emitted.Load())
	}
	stats := ctrl.SnapshotStats(true)
	if !stats.BlackoutActive || stats.RemainingRecoverMs <= 0 {
		t.Fatalf("expected blackout active with positive remaining ms, got %+v", stats)
	}

	// Wait for auto-recovery (~250ms).
	time.Sleep(330 * time.Millisecond)
	elapsed := time.Since(start)

	statsAfter := ctrl.SnapshotStats(true)
	if statsAfter.ImpairmentActive || statsAfter.BlackoutActive {
		t.Fatalf("expected auto-recovery after %v, still active: %+v", elapsed, statsAfter)
	}

	// Packets flow immediately again after recovery.
	ctrl.Upload.Submit([]byte("recovered"), ctrl.GetConfig())
	if emitted.Load() != 2 {
		t.Fatalf("expected packet to pass after auto-recovery, emitted=%d", emitted.Load())
	}
}

func TestLatencyAndJitterTiming(t *testing.T) {
	var mu sync.Mutex
	var arrived []time.Duration
	start := time.Now()

	ctrl := NewImpairmentController(
		func(pkt []byte) {
			mu.Lock()
			arrived = append(arrived, time.Since(start))
			mu.Unlock()
		},
		func(pkt []byte) {},
		nil,
	)
	defer ctrl.Stop()

	// Upload-only so full 120ms latency applies on upload pipe.
	ctrl.ApplyConfig(Config{
		Enabled:       true,
		LatencyMs:     120,
		JitterMs:      20,
		Direction:     "upload",
		PreserveOrder: true,
	})

	start = time.Now()
	for i := 0; i < 5; i++ {
		ctrl.Upload.Submit([]byte("ping"), ctrl.GetConfig())
		time.Sleep(10 * time.Millisecond)
	}

	time.Sleep(240 * time.Millisecond)
	mu.Lock()
	defer mu.Unlock()
	if len(arrived) != 5 {
		t.Fatalf("expected 5 delayed packets, got %d", len(arrived))
	}
	if arrived[0] < 90*time.Millisecond {
		t.Fatalf("expected first packet delayed ~120ms, got %v", arrived[0])
	}
	for i := 1; i < len(arrived); i++ {
		if arrived[i] < arrived[i-1] {
			t.Fatalf("expected FIFO order preserved, got %v", arrived)
		}
	}
}

func TestPacketLossRate(t *testing.T) {
	var passed atomic.Int64
	ctrl := NewImpairmentController(
		func(pkt []byte) { passed.Add(1) },
		func(pkt []byte) {},
		nil,
	)
	defer ctrl.Stop()

	ctrl.ApplyConfig(Config{
		Enabled:          true,
		LossPercent:      30,
		BurstCorrelation: 40,
		Direction:        "upload",
	})

	const total = 2000
	cfg := ctrl.GetConfig()
	for i := 0; i < total; i++ {
		ctrl.Upload.Submit([]byte("pkt"), cfg)
	}
	dropped := ctrl.Upload.packetsDropped.Load()
	dropPct := float64(dropped) / float64(total) * 100.0
	if dropPct < 20.0 || dropPct > 40.0 {
		t.Fatalf("expected ~30%% packet loss, got %.1f%% (dropped=%d passed=%d)", dropPct, dropped, passed.Load())
	}
}

func TestBandwidthCapPacing(t *testing.T) {
	var mu sync.Mutex
	var lastArrival time.Time
	var count int

	ctrl := NewImpairmentController(
		func(pkt []byte) {
			mu.Lock()
			count++
			lastArrival = time.Now()
			mu.Unlock()
		},
		func(pkt []byte) {},
		nil,
	)
	defer ctrl.Stop()

	// Cap upload to 200 Kbps = 25,000 bytes/sec -> 5 packets of 1000 bytes = 5000 bytes => ~200ms serialization.
	ctrl.ApplyConfig(Config{
		Enabled:         true,
		UpBandwidthKbps: 200,
		Direction:       "upload",
		PreserveOrder:   true,
	})

	payload := make([]byte, 1000)
	start := time.Now()
	cfg := ctrl.GetConfig()
	for i := 0; i < 5; i++ {
		ctrl.Upload.Submit(payload, cfg)
	}

	time.Sleep(350 * time.Millisecond)
	mu.Lock()
	defer mu.Unlock()
	if count != 5 {
		t.Fatalf("expected 5 packets paced, got %d", count)
	}
	elapsed := lastArrival.Sub(start)
	if elapsed < 140*time.Millisecond {
		t.Fatalf("expected bandwidth cap pacing >= 140ms, got %v", elapsed)
	}
}

func TestAbstractUnixSocketProtectAndTunHandoff(t *testing.T) {
	sockName := fmt.Sprintf("@fieldnetsim_test_protect_%d", os.Getpid())
	ln, err := net.ListenUnix("unix", &net.UnixAddr{Name: sockName, Net: "unix"})
	if err != nil {
		t.Fatalf("listen abstract unix socket failed: %v", err)
	}
	defer ln.Close()

	// Mock Android LocalServerSocket receiving SCM_RIGHTS fd and replying ACK=1.
	serverErr := make(chan error, 1)
	go func() {
		conn, err := ln.AcceptUnix()
		if err != nil {
			serverErr <- err
			return
		}
		defer conn.Close()
		buf := make([]byte, 16)
		oob := make([]byte, syscall.CmsgSpace(4))
		_, oobn, _, _, err := conn.ReadMsgUnix(buf, oob)
		if err != nil {
			serverErr <- err
			return
		}
		scms, err := syscall.ParseSocketControlMessage(oob[:oobn])
		if err != nil || len(scms) == 0 {
			serverErr <- fmt.Errorf("missing scm: %v", err)
			return
		}
		fds, err := syscall.ParseUnixRights(&scms[0])
		if err != nil || len(fds) != 1 {
			serverErr <- fmt.Errorf("missing fd: %v", err)
			return
		}
		_ = syscall.Close(fds[0])
		_, _ = conn.Write([]byte{1})
		serverErr <- nil
	}()

	// Create a dummy socket fd and send it via protectSocket.
	fd, err := syscall.Socket(syscall.AF_INET, syscall.SOCK_DGRAM, 0)
	if err != nil {
		t.Fatalf("create dummy socket: %v", err)
	}
	defer syscall.Close(fd)

	if err := protectSocket(sockName, fd); err != nil {
		t.Fatalf("protectSocket over abstract socket failed: %v", err)
	}
	if err := <-serverErr; err != nil {
		t.Fatalf("mock protect server error: %v", err)
	}
}
