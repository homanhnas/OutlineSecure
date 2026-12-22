package outlineengine

import (
	"context"
	"net"
	"sync/atomic"
	"testing"
	"time"
)

type stubSocketProtector struct {
	allow bool
	calls atomic.Int32
}

func (s *stubSocketProtector) Protect(fd int32) bool {
	s.calls.Add(1)
	return s.allow && fd >= 0
}

func TestProtectedTCPEndpoint_ProtectsSocketBeforeConnect(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("failed to listen: %v", err)
	}
	defer ln.Close()

	go func() {
		conn, acceptErr := ln.Accept()
		if acceptErr == nil {
			_ = conn.Close()
		}
	}()

	protector := &stubSocketProtector{allow: true}
	endpoint := newProtectedTCPEndpoint(ln.Addr().String(), protector, 2*time.Second)

	conn, err := endpoint.ConnectStream(context.Background())
	if err != nil {
		t.Fatalf("expected protected TCP connect to succeed, got %v", err)
	}
	_ = conn.Close()

	if protector.calls.Load() != 1 {
		t.Fatalf("expected Protect() called exactly once to prevent routing loops, got %d", protector.calls.Load())
	}
}

func TestProtectedTCPEndpoint_FailsClosedWhenProtectReturnsFalse(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("failed to listen: %v", err)
	}
	defer ln.Close()

	protector := &stubSocketProtector{allow: false}
	endpoint := newProtectedTCPEndpoint(ln.Addr().String(), protector, 2*time.Second)

	conn, err := endpoint.ConnectStream(context.Background())
	if err == nil {
		_ = conn.Close()
		t.Fatalf("expected connection to fail closed when VpnService.protect() rejects socket")
	}
	if protector.calls.Load() != 1 {
		t.Fatalf("expected Protect() to be called once, got %d", protector.calls.Load())
	}
}

func TestProtectedUDPEndpoint_ProtectsSocketBeforeConnect(t *testing.T) {
	pc, err := net.ListenPacket("udp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("failed to open udp socket: %v", err)
	}
	defer pc.Close()

	protector := &stubSocketProtector{allow: true}
	endpoint := newProtectedUDPEndpoint(pc.LocalAddr().String(), protector, 2*time.Second)

	conn, err := endpoint.ConnectPacket(context.Background())
	if err != nil {
		t.Fatalf("expected protected UDP connect to succeed, got %v", err)
	}
	_ = conn.Close()

	if protector.calls.Load() != 1 {
		t.Fatalf("expected Protect() called once for UDP socket, got %d", protector.calls.Load())
	}
}

func TestValidateConfig_EnforcesAEADCiphersAndBounds(t *testing.T) {
	valid := &TunnelConfig{
		Host:     "203.0.113.10",
		Port:     443,
		Cipher:   "chacha20-ietf-poly1305",
		Password: "strong-secret-password",
	}
	if err := validateConfig(valid); err != nil {
		t.Fatalf("expected valid AEAD config to pass, got %v", err)
	}

	insecureCiphers := []string{"rc4-md5", "aes-256-cfb", "none", "chacha20", ""}
	for _, cipher := range insecureCiphers {
		cfg := *valid
		cfg.Cipher = cipher
		if err := validateConfig(&cfg); err == nil {
			t.Fatalf("expected insecure cipher %q to be rejected", cipher)
		}
	}

	badPort := *valid
	badPort.Port = 70000
	if err := validateConfig(&badPort); err == nil {
		t.Fatalf("expected out-of-range port to be rejected")
	}
}
