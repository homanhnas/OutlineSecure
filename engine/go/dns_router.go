package outlineengine

import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"net/netip"
	"sync"
	"sync/atomic"
	"time"

	"github.com/Jigsaw-Code/outline-sdk/network"
	"github.com/Jigsaw-Code/outline-sdk/transport"
)

const (
	dnsPort          = 53
	dnsTCPTimeout    = 6 * time.Second
	maxDNSTCPMessage = 65535
)

// dnsProtectedPacketProxy routes all UDP packets through the Shadowsocks UDP proxy
// and provides automatic TCP-over-Shadowsocks DNS fallback (RFC 1035) if UDP is
// blocked or forced off. DNS queries NEVER fall back to the host OS or ISP.
type dnsProtectedPacketProxy struct {
	udpProxy    network.PacketProxy
	streamDial  transport.StreamDialer
	dnsServer   atomic.Value // stores string IP e.g. "1.1.1.1"
	forceTCPDNS atomic.Bool
	dnsCounter  atomic.Int64
}

func newDNSProtectedPacketProxy(
	udpProxy network.PacketProxy,
	streamDial transport.StreamDialer,
	dnsServer string,
	forceTCPDNS bool,
) *dnsProtectedPacketProxy {
	p := &dnsProtectedPacketProxy{
		udpProxy:   udpProxy,
		streamDial: streamDial,
	}
	p.dnsServer.Store(dnsServer)
	p.forceTCPDNS.Store(forceTCPDNS)
	return p
}

func (p *dnsProtectedPacketProxy) updateDNSServer(dnsServer string) {
	if dnsServer != "" {
		p.dnsServer.Store(dnsServer)
	}
}

func (p *dnsProtectedPacketProxy) dnsQueriesRouted() int64 {
	return p.dnsCounter.Load()
}

func (p *dnsProtectedPacketProxy) NewSession(resp network.PacketResponseReceiver) (network.PacketRequestSender, error) {
	var upstream network.PacketRequestSender
	var err error
	if p.udpProxy != nil {
		upstream, err = p.udpProxy.NewSession(resp)
		if err != nil {
			upstream = nil
		}
	}
	return &dnsAwareSession{
		parent:   p,
		upstream: upstream,
		resp:     resp,
	}, nil
}

type dnsAwareSession struct {
	parent   *dnsProtectedPacketProxy
	upstream network.PacketRequestSender
	resp     network.PacketResponseReceiver
	mu       sync.Mutex
	closed   bool
}

func (s *dnsAwareSession) WriteTo(payload []byte, destination netip.AddrPort) (int, error) {
	s.mu.Lock()
	if s.closed {
		s.mu.Unlock()
		return 0, net.ErrClosed
	}
	s.mu.Unlock()

	if destination.Port() == dnsPort {
		s.parent.dnsCounter.Add(1)
		if s.parent.forceTCPDNS.Load() || s.upstream == nil {
			return s.forwardDNSOverShadowsocksTCP(payload, destination)
		}
		n, err := s.upstream.WriteTo(payload, destination)
		if err != nil {
			// UDP over Shadowsocks failed — fall back to TCP inside the Shadowsocks tunnel,
			// never outside the VPN.
			return s.forwardDNSOverShadowsocksTCP(payload, destination)
		}
		return n, nil
	}

	if s.upstream == nil {
		return 0, errors.New("udp proxy unavailable")
	}
	return s.upstream.WriteTo(payload, destination)
}

func (s *dnsAwareSession) forwardDNSOverShadowsocksTCP(query []byte, destination netip.AddrPort) (int, error) {
	if len(query) == 0 || len(query) > maxDNSTCPMessage {
		return 0, errors.New("invalid dns query size")
	}
	targetIP, _ := s.parent.dnsServer.Load().(string)
	targetAddr := destination.String()
	if targetIP != "" {
		targetAddr = net.JoinHostPort(targetIP, "53")
	}

	// Copy payload because caller may reuse buffer after WriteTo returns.
	queryCopy := make([]byte, len(query))
	copy(queryCopy, query)
	respSource := net.UDPAddrFromAddrPort(destination)

	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), dnsTCPTimeout)
		defer cancel()

		conn, err := s.parent.streamDial.DialStream(ctx, targetAddr)
		if err != nil {
			return
		}
		defer conn.Close()

		_ = conn.SetDeadline(time.Now().Add(dnsTCPTimeout))

		frame := make([]byte, 2+len(queryCopy))
		binary.BigEndian.PutUint16(frame[:2], uint16(len(queryCopy)))
		copy(frame[2:], queryCopy)

		if _, err := conn.Write(frame); err != nil {
			return
		}

		var lenBuf [2]byte
		if _, err := io.ReadFull(conn, lenBuf[:]); err != nil {
			return
		}
		respLen := int(binary.BigEndian.Uint16(lenBuf[:]))
		if respLen == 0 || respLen > maxDNSTCPMessage {
			return
		}

		reply := make([]byte, respLen)
		if _, err := io.ReadFull(conn, reply); err != nil {
			return
		}

		s.mu.Lock()
		isClosed := s.closed
		s.mu.Unlock()
		if isClosed {
			return
		}

		_, _ = s.resp.WriteFrom(reply, respSource)
	}()

	return len(query), nil
}

func (s *dnsAwareSession) Close() error {
	s.mu.Lock()
	if s.closed {
		s.mu.Unlock()
		return nil
	}
	s.closed = true
	s.mu.Unlock()

	if s.upstream != nil {
		return s.upstream.Close()
	}
	return nil
}
