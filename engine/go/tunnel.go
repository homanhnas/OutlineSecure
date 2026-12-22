package outlineengine

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/Jigsaw-Code/outline-sdk/network"
	"github.com/Jigsaw-Code/outline-sdk/network/lwip2transport"
	"github.com/Jigsaw-Code/outline-sdk/transport/shadowsocks"
	"golang.org/x/sys/unix"
)

// TunnelConfig holds validated Shadowsocks / Outline connection parameters.
// Sensitive fields must never be logged.
type TunnelConfig struct {
	Host        string
	Port        int32
	Cipher      string
	Password    string
	PrefixBytes []byte
	DnsServer   string
	Mtu         int32
	AllowIPv6   bool
	ForceTcpDns bool
}

// TunnelStats exposes live counters to the Android UI layer.
type TunnelStats struct {
	BytesUploaded       int64
	BytesDownloaded     int64
	DroppedIPv6Packets  int64
	DnsQueriesRouted    int64
	Active              bool
}

// TunnelEventListener receives lifecycle notifications from the native engine.
type TunnelEventListener interface {
	OnConnected()
	OnDisconnected(reason string)
	OnError(code string, message string)
}

// Tunnel manages an active Outline-compatible TUN-to-Shadowsocks session.
type Tunnel struct {
	tunFile     *os.File
	ipDevice    network.IPDevice
	guard       *ipPacketGuard
	dnsProxy    *dnsProtectedPacketProxy
	listener    TunnelEventListener
	mtu         int

	uploaded    atomic.Int64
	downloaded  atomic.Int64
	active      atomic.Bool
	closeOnce   sync.Once
	wg          sync.WaitGroup
}

var allowedAEADCiphers = map[string]struct{}{
	"chacha20-ietf-poly1305": {},
	"aes-256-gcm":            {},
	"aes-128-gcm":            {},
}

func validateConfig(cfg *TunnelConfig) error {
	if cfg == nil {
		return errors.New("tunnel config is null")
	}
	host := strings.TrimSpace(cfg.Host)
	if host == "" {
		return errors.New("server host is empty")
	}
	if cfg.Port <= 0 || cfg.Port > 65535 {
		return errors.New("server port out of range")
	}
	cipher := strings.ToLower(strings.TrimSpace(cfg.Cipher))
	if _, ok := allowedAEADCiphers[cipher]; !ok {
		return errors.New("unsupported or insecure cipher: only AEAD ciphers are permitted")
	}
	if cfg.Password == "" {
		return errors.New("server credential is empty")
	}
	return nil
}

// StartTunnel duplicates the Android TUN file descriptor, initializes the Outline
// Shadowsocks AEAD dialers with protected sockets, binds lwIP netstack, and begins
// full-device packet forwarding.
func StartTunnel(
	tunFd int32,
	cfg *TunnelConfig,
	protector SocketProtector,
	listener TunnelEventListener,
) (*Tunnel, error) {
	if tunFd < 0 {
		return nil, errors.New("invalid TUN file descriptor")
	}
	if protector == nil {
		return nil, errNilProtector
	}
	if err := validateConfig(cfg); err != nil {
		return nil, err
	}

	cipherName := strings.ToLower(strings.TrimSpace(cfg.Cipher))
	cryptoKey, err := shadowsocks.NewEncryptionKey(cipherName, cfg.Password)
	if err != nil {
		return nil, fmt.Errorf("failed to initialize AEAD key: %w", err)
	}

	serverAddr := net.JoinHostPort(strings.TrimSpace(cfg.Host), strconv.Itoa(int(cfg.Port)))
	tcpEndpoint := newProtectedTCPEndpoint(serverAddr, protector, 12*time.Second)
	udpEndpoint := newProtectedUDPEndpoint(serverAddr, protector, 8*time.Second)

	streamDialer, err := shadowsocks.NewStreamDialer(tcpEndpoint, cryptoKey)
	if err != nil {
		return nil, fmt.Errorf("failed to initialize Outline stream dialer: %w", err)
	}
	if len(cfg.PrefixBytes) > 0 {
		prefixCopy := make([]byte, len(cfg.PrefixBytes))
		copy(prefixCopy, cfg.PrefixBytes)
		streamDialer.SaltGenerator = shadowsocks.NewPrefixSaltGenerator(prefixCopy)
	}

	packetListener, err := shadowsocks.NewPacketListener(udpEndpoint, cryptoKey)
	if err != nil {
		return nil, fmt.Errorf("failed to initialize Outline packet listener: %w", err)
	}

	udpPacketProxy, err := network.NewPacketProxyFromPacketListener(packetListener)
	if err != nil {
		return nil, fmt.Errorf("failed to create UDP packet proxy: %w", err)
	}

	dnsServer := strings.TrimSpace(cfg.DnsServer)
	if dnsServer == "" {
		dnsServer = "1.1.1.1"
	}

	dnsProxy := newDNSProtectedPacketProxy(udpPacketProxy, streamDialer, dnsServer, cfg.ForceTcpDns)
	ipDevice, err := lwip2transport.ConfigureDevice(streamDialer, dnsProxy)
	if err != nil {
		return nil, fmt.Errorf("failed to configure lwIP device: %w", err)
	}

	// Duplicate TUN fd so Go owns an independent descriptor lifecycle.
	dupFd, err := unix.Dup(int(tunFd))
	if err != nil {
		_ = ipDevice.Close()
		return nil, fmt.Errorf("failed to duplicate TUN fd: %w", err)
	}
	tunFile := os.NewFile(uintptr(dupFd), "outlinesecure-tun")
	if tunFile == nil {
		_ = unix.Close(dupFd)
		_ = ipDevice.Close()
		return nil, errors.New("failed to wrap TUN descriptor")
	}

	mtu := int(cfg.Mtu)
	if mtu < 1280 || mtu > 65535 {
		mtu = 1500
	}

	t := &Tunnel{
		tunFile:  tunFile,
		ipDevice: ipDevice,
		guard:    newIPPacketGuard(cfg.AllowIPv6),
		dnsProxy: dnsProxy,
		listener: listener,
		mtu:      mtu,
	}
	t.active.Store(true)

	t.wg.Add(2)
	go t.pumpTunToStack()
	go t.pumpStackToTun()

	if listener != nil {
		listener.OnConnected()
	}

	return t, nil
}

func (t *Tunnel) pumpTunToStack() {
	defer t.wg.Done()
	buf := make([]byte, t.mtu+64)
	for t.active.Load() {
		n, err := t.tunFile.Read(buf)
		if err != nil {
			if t.active.Load() && !errors.Is(err, io.EOF) && !errors.Is(err, os.ErrClosed) {
				t.notifyError("TUN_READ_ERROR", "TUN interface read interrupted")
			}
			break
		}
		if n <= 0 {
			continue
		}
		pkt := buf[:n]
		switch t.guard.inspect(pkt) {
		case verdictAllowIPv4, verdictAllowIPv6:
			written, writeErr := t.ipDevice.Write(pkt)
			if writeErr != nil {
				if t.active.Load() {
					t.notifyError("STACK_WRITE_ERROR", "Failed writing packet to VPN stack")
				}
				return
			}
			t.uploaded.Add(int64(written))
		case verdictDropIPv6FailClosed, verdictDropInvalid:
			continue
		}
	}
}

func (t *Tunnel) pumpStackToTun() {
	defer t.wg.Done()
	buf := make([]byte, t.mtu+64)
	for t.active.Load() {
		n, err := t.ipDevice.Read(buf)
		if err != nil {
			if t.active.Load() && !errors.Is(err, io.EOF) && !errors.Is(err, os.ErrClosed) {
				t.notifyError("STACK_READ_ERROR", "VPN stack read interrupted")
			}
			break
		}
		if n <= 0 {
			continue
		}
		written, writeErr := t.tunFile.Write(buf[:n])
		if writeErr != nil {
			if t.active.Load() {
				t.notifyError("TUN_WRITE_ERROR", "Failed writing packet to TUN interface")
			}
			break
		}
		t.downloaded.Add(int64(written))
	}
}

func (t *Tunnel) notifyError(code string, msg string) {
	if t.listener != nil {
		t.listener.OnError(code, msg)
	}
}

// UpdateDns updates the DNS target used by TCP-DNS fallback without tearing down the tunnel.
func (t *Tunnel) UpdateDns(dnsServer string) {
	if t.dnsProxy != nil {
		t.dnsProxy.updateDNSServer(strings.TrimSpace(dnsServer))
	}
}

// GetStats returns a thread-safe snapshot of traffic and security counters.
func (t *Tunnel) GetStats() *TunnelStats {
	return &TunnelStats{
		BytesUploaded:      t.uploaded.Load(),
		BytesDownloaded:    t.downloaded.Load(),
		DroppedIPv6Packets: t.guard.droppedIPv6Count(),
		DnsQueriesRouted:   t.dnsProxy.dnsQueriesRouted(),
		Active:             t.active.Load(),
	}
}

// Stop terminates packet forwarding and releases native resources cleanly.
func (t *Tunnel) Stop() {
	t.closeOnce.Do(func() {
		t.active.Store(false)
		_ = t.tunFile.Close()
		_ = t.ipDevice.Close()
		t.wg.Wait()
		if t.listener != nil {
			t.listener.OnDisconnected("stopped")
		}
	})
}

// CheckServerReachability performs a protected TCP handshake to the Outline server
// and returns round-trip latency in milliseconds.
func CheckServerReachability(
	host string,
	port int32,
	protector SocketProtector,
	timeoutMs int32,
) (int64, error) {
	if protector == nil {
		return -1, errNilProtector
	}
	if strings.TrimSpace(host) == "" || port <= 0 || port > 65535 {
		return -1, errors.New("invalid server endpoint")
	}
	timeout := time.Duration(timeoutMs) * time.Millisecond
	if timeout <= 0 {
		timeout = 5 * time.Second
	}

	addr := net.JoinHostPort(strings.TrimSpace(host), strconv.Itoa(int(port)))
	endpoint := newProtectedTCPEndpoint(addr, protector, timeout)

	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()

	start := time.Now()
	conn, err := endpoint.ConnectStream(ctx)
	if err != nil {
		return -1, err
	}
	elapsed := time.Since(start).Milliseconds()
	_ = conn.Close()
	if elapsed < 1 {
		elapsed = 1
	}
	return elapsed, nil
}
