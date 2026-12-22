package outlineengine

import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"net/netip"
	"sync"
	"testing"
	"time"

	"github.com/Jigsaw-Code/outline-sdk/network"
	"github.com/Jigsaw-Code/outline-sdk/transport"
)

type fakeStreamConn struct {
	net.Conn
}

func (f *fakeStreamConn) CloseWrite() error { return nil }
func (f *fakeStreamConn) CloseRead() error  { return nil }

type fakeStreamDialer struct {
	lastAddr string
	reply    []byte
	mu       sync.Mutex
}

func (d *fakeStreamDialer) DialStream(ctx context.Context, addr string) (transport.StreamConn, error) {
	d.mu.Lock()
	d.lastAddr = addr
	replyCopy := append([]byte(nil), d.reply...)
	d.mu.Unlock()

	client, server := net.Pipe()
	go func() {
		defer server.Close()
		var lenBuf [2]byte
		if _, err := io.ReadFull(server, lenBuf[:]); err != nil {
			return
		}
		qLen := int(binary.BigEndian.Uint16(lenBuf[:]))
		queryBuf := make([]byte, qLen)
		if _, err := io.ReadFull(server, queryBuf); err != nil {
			return
		}
		respFrame := make([]byte, 2+len(replyCopy))
		binary.BigEndian.PutUint16(respFrame[:2], uint16(len(replyCopy)))
		copy(respFrame[2:], replyCopy)
		_, _ = server.Write(respFrame)
	}()

	return &fakeStreamConn{Conn: client}, nil
}

type fakeUDPSender struct {
	failWrite bool
	written   int
	lastDest  netip.AddrPort
}

func (s *fakeUDPSender) WriteTo(p []byte, destination netip.AddrPort) (int, error) {
	if s.failWrite {
		return 0, errors.New("udp blocked")
	}
	s.written += len(p)
	s.lastDest = destination
	return len(p), nil
}

func (s *fakeUDPSender) Close() error { return nil }

type fakeUDPProxy struct {
	sender *fakeUDPSender
}

func (p *fakeUDPProxy) NewSession(resp network.PacketResponseReceiver) (network.PacketRequestSender, error) {
	return p.sender, nil
}

type captureResponseReceiver struct {
	ch chan []byte
}

func (r *captureResponseReceiver) WriteFrom(p []byte, source net.Addr) (int, error) {
	cp := append([]byte(nil), p...)
	r.ch <- cp
	return len(p), nil
}

func (r *captureResponseReceiver) Close() error { return nil }

func TestDNSProtectedPacketProxy_FallsBackToTunnelTCPWhenUDPBlocked(t *testing.T) {
	udpSender := &fakeUDPSender{failWrite: true}
	udpProxy := &fakeUDPProxy{sender: udpSender}
	expectedReply := []byte{0x12, 0x34, 0x81, 0x80, 0x00, 0x01}
	dialer := &fakeStreamDialer{reply: expectedReply}

	proxy := newDNSProtectedPacketProxy(udpProxy, dialer, "1.1.1.1", false)
	receiver := &captureResponseReceiver{ch: make(chan []byte, 1)}

	session, err := proxy.NewSession(receiver)
	if err != nil {
		t.Fatalf("NewSession failed: %v", err)
	}
	defer session.Close()

	dnsDest := netip.MustParseAddrPort("1.1.1.1:53")
	dnsQuery := []byte{0x12, 0x34, 0x01, 0x00, 0x00, 0x01}
	if _, err := session.WriteTo(dnsQuery, dnsDest); err != nil {
		t.Fatalf("WriteTo DNS failed: %v", err)
	}

	select {
	case got := <-receiver.ch:
		if string(got) != string(expectedReply) {
			t.Fatalf("unexpected DNS reply: got %x want %x", got, expectedReply)
		}
	case <-time.After(2 * time.Second):
		t.Fatalf("timed out waiting for TCP-over-Shadowsocks DNS response")
	}

	dialer.mu.Lock()
	dialed := dialer.lastAddr
	dialer.mu.Unlock()
	if dialed != "1.1.1.1:53" {
		t.Fatalf("expected DNS TCP dial to 1.1.1.1:53, got %q", dialed)
	}
	if proxy.dnsQueriesRouted() != 1 {
		t.Fatalf("expected dnsQueriesRouted = 1, got %d", proxy.dnsQueriesRouted())
	}
}

func TestDNSProtectedPacketProxy_ForwardsNonDNSTrafficOverUDP(t *testing.T) {
	udpSender := &fakeUDPSender{failWrite: false}
	udpProxy := &fakeUDPProxy{sender: udpSender}
	dialer := &fakeStreamDialer{}

	proxy := newDNSProtectedPacketProxy(udpProxy, dialer, "1.1.1.1", true)
	receiver := &captureResponseReceiver{ch: make(chan []byte, 1)}

	session, err := proxy.NewSession(receiver)
	if err != nil {
		t.Fatalf("NewSession failed: %v", err)
	}
	defer session.Close()

	quicDest := netip.MustParseAddrPort("198.51.100.20:443")
	payload := []byte("quic-datagram-test")
	n, err := session.WriteTo(payload, quicDest)
	if err != nil {
		t.Fatalf("expected UDP forwarding to succeed, got %v", err)
	}
	if n != len(payload) || udpSender.lastDest != quicDest {
		t.Fatalf("UDP packet was not forwarded to expected destination")
	}
	if proxy.dnsQueriesRouted() != 0 {
		t.Fatalf("non-DNS UDP traffic should not increment DNS counter")
	}
}
