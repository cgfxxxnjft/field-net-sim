package main

import (
	"bufio"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"net"
	"os"
	"os/signal"
	"sync"
	"syscall"
	"time"
)

type ControlCommand struct {
	Cmd    string  `json:"cmd"`
	Config *Config `json:"config,omitempty"`
}

type ControlServer struct {
	sockPath string
	ln       *net.UnixListener
	eng      *NetStackEngine

	clientsMu sync.Mutex
	clients   map[*net.UnixConn]struct{}
	stopCh    chan struct{}
}

func NewControlServer(sockPath string, eng *NetStackEngine) (*ControlServer, error) {
	if len(sockPath) > 0 && sockPath[0] != '@' {
		_ = os.Remove(sockPath)
	}
	ln, err := net.ListenUnix("unix", &net.UnixAddr{Name: sockPath, Net: "unix"})
	if err != nil {
		return nil, err
	}
	cs := &ControlServer{
		sockPath: sockPath,
		ln:       ln,
		eng:      eng,
		clients:  make(map[*net.UnixConn]struct{}),
		stopCh:   make(chan struct{}),
	}
	go cs.acceptLoop()
	go cs.broadcastLoop()
	return cs, nil
}

func (cs *ControlServer) Close() {
	select {
	case <-cs.stopCh:
	default:
		close(cs.stopCh)
	}
	_ = cs.ln.Close()
	if len(cs.sockPath) > 0 && cs.sockPath[0] != '@' {
		_ = os.Remove(cs.sockPath)
	}
	cs.clientsMu.Lock()
	for c := range cs.clients {
		_ = c.Close()
	}
	cs.clientsMu.Unlock()
}

func (cs *ControlServer) BroadcastStatsNow() {
	stats := cs.eng.ctrl.SnapshotStats(true)
	line, err := json.Marshal(stats)
	if err != nil {
		return
	}
	line = append(line, '\n')

	cs.clientsMu.Lock()
	for c := range cs.clients {
		_ = c.SetWriteDeadline(time.Now().Add(500 * time.Millisecond))
		if _, err := c.Write(line); err != nil {
			_ = c.Close()
			delete(cs.clients, c)
		}
	}
	cs.clientsMu.Unlock()
}

func (cs *ControlServer) broadcastLoop() {
	ticker := time.NewTicker(120 * time.Millisecond)
	defer ticker.Stop()
	for {
		select {
		case <-ticker.C:
			cs.BroadcastStatsNow()
		case <-cs.stopCh:
			return
		}
	}
}

func (cs *ControlServer) acceptLoop() {
	for {
		conn, err := cs.ln.AcceptUnix()
		if err != nil {
			return
		}
		cs.clientsMu.Lock()
		cs.clients[conn] = struct{}{}
		cs.clientsMu.Unlock()
		go cs.handleClient(conn)
	}
}

func (cs *ControlServer) handleClient(conn *net.UnixConn) {
	defer func() {
		cs.clientsMu.Lock()
		delete(cs.clients, conn)
		cs.clientsMu.Unlock()
		_ = conn.Close()
	}()

	// Immediately send current snapshot to newly connected client.
	cs.BroadcastStatsNow()

	scanner := bufio.NewScanner(conn)
	scanner.Buffer(make([]byte, 16*1024), 64*1024)
	for scanner.Scan() {
		var cmd ControlCommand
		if err := json.Unmarshal(scanner.Bytes(), &cmd); err != nil {
			continue
		}
		switch cmd.Cmd {
		case "set_config":
			if cmd.Config != nil {
				cs.eng.ctrl.ApplyConfig(*cmd.Config)
			}
		case "get_stats":
			cs.BroadcastStatsNow()
		case "stop":
			go func() {
				_ = syscall.Kill(os.Getpid(), syscall.SIGTERM)
			}()
		}
	}
}

func main() {
	protectSock := flag.String("protect-sock", "", "Unix socket path for Android VpnService.protect(fd)")
	tunSock := flag.String("tun-sock", "", "Unix socket path to receive TUN fd via SCM_RIGHTS")
	controlSock := flag.String("control-sock", "", "Unix socket path for live JSON control and telemetry")
	mtu := flag.Uint("mtu", 1500, "TUN MTU size")
	flag.Parse()

	if *tunSock == "" || *controlSock == "" {
		log.Fatalf("missing required flags: -tun-sock and -control-sock")
	}

	// Listen for TUN fd first, then print READY so Kotlin knows tun.sock is ready.
	tunFdCh := make(chan int, 1)
	tunErrCh := make(chan error, 1)
	go func() {
		fd, err := receiveTunFd(*tunSock)
		if err != nil {
			tunErrCh <- err
			return
		}
		tunFdCh <- fd
	}()

	// Brief pause to ensure listener socket is bound before signaling READY.
	time.Sleep(30 * time.Millisecond)
	fmt.Println("TUN_READY")

	var tunFd int
	select {
	case tunFd = <-tunFdCh:
	case err := <-tunErrCh:
		log.Fatalf("failed to receive tun fd: %v", err)
	}

	var ctrlServer *ControlServer
	eng, err := StartNetStackEngine(tunFd, uint32(*mtu), *protectSock, func() {
		if ctrlServer != nil {
			ctrlServer.BroadcastStatsNow()
		}
	})
	if err != nil {
		log.Fatalf("failed to start netstack engine: %v", err)
	}

	ctrlServer, err = NewControlServer(*controlSock, eng)
	if err != nil {
		eng.Stop()
		log.Fatalf("failed to start control server: %v", err)
	}
	fmt.Println("ENGINE_READY")

	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	<-sigCh

	ctrlServer.Close()
	eng.Stop()
}
