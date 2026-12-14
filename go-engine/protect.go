package main

import (
	"errors"
	"fmt"
	"net"
	"os"
	"syscall"
	"time"
)

// protectSocket sends an outbound socket file descriptor to Android's VpnService
// over a Unix domain socket (supporting abstract "@name" or filesystem paths)
// so Android calls VpnService.protect(fd) and bypasses the TUN loop.
func protectSocket(protectSockPath string, fd int) error {
	if protectSockPath == "" {
		return nil
	}
	conn, err := net.DialTimeout("unix", protectSockPath, 1500*time.Millisecond)
	if err != nil {
		return fmt.Errorf("dial protect socket %s: %w", protectSockPath, err)
	}
	defer conn.Close()

	unixConn, ok := conn.(*net.UnixConn)
	if !ok {
		return errors.New("protect connection is not a UnixConn")
	}
	_ = unixConn.SetDeadline(time.Now().Add(1500 * time.Millisecond))

	rights := syscall.UnixRights(fd)
	if _, _, err := unixConn.WriteMsgUnix([]byte{1}, rights, nil); err != nil {
		return fmt.Errorf("send fd over protect socket: %w", err)
	}

	ack := make([]byte, 1)
	n, err := unixConn.Read(ack)
	if err != nil || n != 1 || ack[0] != 1 {
		return fmt.Errorf("protect ack failed: n=%d err=%v", n, err)
	}
	return nil
}

// makeProtectControl returns a net.Dialer / net.ListenConfig Control function
// that protects every created socket fd before connect/bind.
func makeProtectControl(protectSockPath string) func(network, address string, c syscall.RawConn) error {
	return func(network, address string, c syscall.RawConn) error {
		if protectSockPath == "" {
			return nil
		}
		var protectErr error
		err := c.Control(func(fd uintptr) {
			protectErr = protectSocket(protectSockPath, int(fd))
		})
		if err != nil {
			return err
		}
		return protectErr
	}
}

// receiveTunFd listens on a Unix domain socket, accepts one connection from Android,
// receives the TUN ParcelFileDescriptor via SCM_RIGHTS, replies with ACK=1, and returns the fd.
func receiveTunFd(tunSockPath string) (int, error) {
	if len(tunSockPath) > 0 && tunSockPath[0] != '@' {
		_ = os.Remove(tunSockPath)
	}
	addr := &net.UnixAddr{Name: tunSockPath, Net: "unix"}
	ln, err := net.ListenUnix("unix", addr)
	if err != nil {
		return -1, fmt.Errorf("listen tun socket %s: %w", tunSockPath, err)
	}
	defer func() {
		ln.Close()
		if len(tunSockPath) > 0 && tunSockPath[0] != '@' {
			_ = os.Remove(tunSockPath)
		}
	}()

	_ = ln.SetDeadline(time.Now().Add(15 * time.Second))
	conn, err := ln.AcceptUnix()
	if err != nil {
		return -1, fmt.Errorf("accept tun handoff: %w", err)
	}
	defer conn.Close()

	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
	buf := make([]byte, 16)
	oob := make([]byte, syscall.CmsgSpace(4))
	_, oobn, _, _, err := conn.ReadMsgUnix(buf, oob)
	if err != nil {
		return -1, fmt.Errorf("read tun fd msg: %w", err)
	}

	scms, err := syscall.ParseSocketControlMessage(oob[:oobn])
	if err != nil {
		return -1, fmt.Errorf("parse control message: %w", err)
	}
	for _, scm := range scms {
		fds, err := syscall.ParseUnixRights(&scm)
		if err == nil && len(fds) > 0 {
			_, _ = conn.Write([]byte{1})
			return fds[0], nil
		}
	}
	return -1, errors.New("no tun file descriptor received")
}
