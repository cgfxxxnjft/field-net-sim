package main

import (
	"context"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"sync"
	"time"

	"gvisor.dev/gvisor/pkg/buffer"
	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/channel"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv6"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/icmp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
	"gvisor.dev/gvisor/pkg/waiter"
)

const nicID tcpip.NICID = 1

type NetStackEngine struct {
	tunFile         *os.File
	tunWriteMu      sync.Mutex
	mtu             uint32
	protectSockPath string
	ctrl            *ImpairmentController
	s               *stack.Stack
	ep              *channel.Endpoint
	cancel          context.CancelFunc
	wg              sync.WaitGroup
}

func StartNetStackEngine(tunFd int, mtu uint32, protectSockPath string, onStateChange func()) (*NetStackEngine, error) {
	tunFile := os.NewFile(uintptr(tunFd), "tun0")
	if tunFile == nil {
		return nil, fmt.Errorf("invalid tun fd %d", tunFd)
	}

	ep := channel.New(2048, mtu, "")
	s := stack.New(stack.Options{
		NetworkProtocols: []stack.NetworkProtocolFactory{
			ipv4.NewProtocol,
			ipv6.NewProtocol,
		},
		TransportProtocols: []stack.TransportProtocolFactory{
			tcp.NewProtocol,
			udp.NewProtocol,
			icmp.NewProtocol4,
			icmp.NewProtocol6,
		},
	})

	// Enable TCP SACK & reasonable buffers for smooth video streaming / downloads.
	sackOpt := tcpip.TCPSACKEnabled(true)
	_ = s.SetTransportProtocolOption(tcp.ProtocolNumber, &sackOpt)
	rcvBuf := tcpip.TCPReceiveBufferSizeRangeOption{Min: 4096, Default: 262144, Max: 4194304}
	_ = s.SetTransportProtocolOption(tcp.ProtocolNumber, &rcvBuf)
	sndBuf := tcpip.TCPSendBufferSizeRangeOption{Min: 4096, Default: 262144, Max: 4194304}
	_ = s.SetTransportProtocolOption(tcp.ProtocolNumber, &sndBuf)

	if err := s.CreateNIC(nicID, ep); err != nil {
		return nil, fmt.Errorf("create NIC: %v", err)
	}
	if err := s.SetPromiscuousMode(nicID, true); err != nil {
		return nil, fmt.Errorf("set promiscuous: %v", err)
	}
	if err := s.SetSpoofing(nicID, true); err != nil {
		return nil, fmt.Errorf("set spoofing: %v", err)
	}

	s.SetRouteTable([]tcpip.Route{
		{Destination: header.IPv4EmptySubnet, NIC: nicID},
		{Destination: header.IPv6EmptySubnet, NIC: nicID},
	})

	ctx, cancel := context.WithCancel(context.Background())

	eng := &NetStackEngine{
		tunFile:         tunFile,
		mtu:             mtu,
		protectSockPath: protectSockPath,
		s:               s,
		ep:              ep,
		cancel:          cancel,
	}

	eng.ctrl = NewImpairmentController(
		eng.injectIntoNetstack,
		eng.writeToTun,
		onStateChange,
	)

	// TCP Forwarder
	tcpFwd := tcp.NewForwarder(s, 0, 2048, func(r *tcp.ForwarderRequest) {
		eng.handleTCP(ctx, r)
	})
	s.SetTransportProtocolHandler(tcp.ProtocolNumber, tcpFwd.HandlePacket)

	// UDP Forwarder
	udpFwd := udp.NewForwarder(s, func(r *udp.ForwarderRequest) bool {
		eng.handleUDP(ctx, r)
		return true
	})
	s.SetTransportProtocolHandler(udp.ProtocolNumber, udpFwd.HandlePacket)

	eng.wg.Add(2)
	go eng.tunReadLoop(ctx)
	go eng.netstackReadLoop(ctx)

	return eng, nil
}

func (e *NetStackEngine) Stop() {
	e.cancel()
	e.ctrl.Stop()
	e.ep.Close()
	_ = e.tunFile.Close()
	e.s.Close()
	e.wg.Wait()
}

func (e *NetStackEngine) injectIntoNetstack(pkt []byte) {
	if len(pkt) < 1 {
		return
	}
	var proto tcpip.NetworkProtocolNumber
	switch pkt[0] >> 4 {
	case 4:
		proto = header.IPv4ProtocolNumber
	case 6:
		proto = header.IPv6ProtocolNumber
	default:
		return
	}
	pkb := stack.NewPacketBuffer(stack.PacketBufferOptions{
		Payload: buffer.MakeWithData(pkt),
	})
	e.ep.InjectInbound(proto, pkb)
	pkb.DecRef()
}

func (e *NetStackEngine) writeToTun(pkt []byte) {
	if len(pkt) == 0 {
		return
	}
	e.tunWriteMu.Lock()
	_, _ = e.tunFile.Write(pkt)
	e.tunWriteMu.Unlock()
}

func (e *NetStackEngine) tunReadLoop(ctx context.Context) {
	defer e.wg.Done()
	buf := make([]byte, e.mtu+128)
	for {
		select {
		case <-ctx.Done():
			return
		default:
		}
		n, err := e.tunFile.Read(buf)
		if err != nil {
			if ctx.Err() != nil {
				return
			}
			log.Printf("tun read error: %v", err)
			return
		}
		if n <= 0 {
			continue
		}
		cfg := e.ctrl.GetConfig()
		// Fast path can pass slice directly; delayed path copies inside Submit.
		e.ctrl.Upload.Submit(buf[:n], cfg)
	}
}

func (e *NetStackEngine) netstackReadLoop(ctx context.Context) {
	defer e.wg.Done()
	for {
		pkt := e.ep.ReadContext(ctx)
		if pkt == nil {
			return
		}
		view := pkt.ToView()
		data := view.AsSlice()
		cfg := e.ctrl.GetConfig()
		e.ctrl.Download.Submit(data, cfg)
		view.Release()
		pkt.DecRef()
	}
}

func (e *NetStackEngine) handleTCP(ctx context.Context, r *tcp.ForwarderRequest) {
	id := r.ID()
	dstAddr := id.Local.String()

	var wq waiter.Queue
	ep, err := r.CreateEndpoint(&wq)
	if err != nil {
		r.Complete(true)
		return
	}
	r.Complete(false)

	e.ctrl.activeTcp.Add(1)
	go func() {
		defer e.ctrl.activeTcp.Add(-1)
		localConn := gonet.NewTCPConn(&wq, ep)
		defer localConn.Close()

		dialer := net.Dialer{
			Timeout:   10 * time.Second,
			KeepAlive: 30 * time.Second,
			Control:   makeProtectControl(e.protectSockPath),
		}
		remoteConn, dialErr := dialer.DialContext(ctx, "tcp", dstAddr)
		if dialErr != nil {
			return
		}
		defer remoteConn.Close()

		done := make(chan struct{}, 2)
		go func() {
			buf := make([]byte, 32*1024)
			_, _ = io.CopyBuffer(remoteConn, localConn, buf)
			if tc, ok := remoteConn.(*net.TCPConn); ok {
				_ = tc.CloseWrite()
			}
			done <- struct{}{}
		}()
		go func() {
			buf := make([]byte, 32*1024)
			_, _ = io.CopyBuffer(localConn, remoteConn, buf)
			_ = localConn.CloseWrite()
			done <- struct{}{}
		}()

		select {
		case <-done:
			// Give reverse direction a brief window to finish draining.
			select {
			case <-done:
			case <-time.After(3 * time.Second):
			case <-ctx.Done():
			}
		case <-ctx.Done():
		}
	}()
}

func (e *NetStackEngine) handleUDP(ctx context.Context, r *udp.ForwarderRequest) {
	id := r.ID()
	dstAddr := id.Local.String()

	var wq waiter.Queue
	ep, err := r.CreateEndpoint(&wq)
	if err != nil {
		return
	}

	e.ctrl.activeUdp.Add(1)
	go func() {
		defer e.ctrl.activeUdp.Add(-1)
		localConn := gonet.NewUDPConn(&wq, ep)
		defer localConn.Close()

		dialer := net.Dialer{
			Timeout: 5 * time.Second,
			Control: makeProtectControl(e.protectSockPath),
		}
		remoteConn, dialErr := dialer.DialContext(ctx, "udp", dstAddr)
		if dialErr != nil {
			return
		}
		defer remoteConn.Close()

		idleTimeout := 60 * time.Second
		if id.Local.Port() == 53 {
			idleTimeout = 15 * time.Second
		}

		done := make(chan struct{}, 2)
		go func() {
			buf := make([]byte, 64*1024)
			for {
				_ = localConn.SetReadDeadline(time.Now().Add(idleTimeout))
				n, rErr := localConn.Read(buf)
				if rErr != nil {
					break
				}
				if _, wErr := remoteConn.Write(buf[:n]); wErr != nil {
					break
				}
			}
			done <- struct{}{}
		}()
		go func() {
			buf := make([]byte, 64*1024)
			for {
				_ = remoteConn.SetReadDeadline(time.Now().Add(idleTimeout))
				n, rErr := remoteConn.Read(buf)
				if rErr != nil {
					break
				}
				if _, wErr := localConn.Write(buf[:n]); wErr != nil {
					break
				}
			}
			done <- struct{}{}
		}()

		select {
		case <-done:
		case <-ctx.Done():
		}
	}()
}
