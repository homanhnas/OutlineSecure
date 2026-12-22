package outlineengine

import (
	"context"
	"errors"
	"fmt"
	"net"
	"syscall"
	"time"

	"github.com/Jigsaw-Code/outline-sdk/transport"
)

// SocketProtector is implemented on the Android side by OutlineVpnService.protect(fd).
// Every outbound socket created by the VPN engine MUST pass through Protect before
// connecting to prevent routing loops and traffic bypass.
type SocketProtector interface {
	Protect(fd int32) bool
}

var (
	errNilProtector       = errors.New("socket protector is required")
	errProtectFailed      = errors.New("android VpnService.protect() rejected socket fd")
	errInvalidControlConn = errors.New("unable to access raw socket descriptor")
)

func buildProtectedControl(protector SocketProtector) func(network, address string, c syscall.RawConn) error {
	return func(network, address string, c syscall.RawConn) error {
		if protector == nil {
			return errNilProtector
		}
		var protectOK bool
		ctrlErr := c.Control(func(fd uintptr) {
			protectOK = protector.Protect(int32(fd))
		})
		if ctrlErr != nil {
			return fmt.Errorf("%w: %v", errInvalidControlConn, ctrlErr)
		}
		if !protectOK {
			return errProtectFailed
		}
		return nil
	}
}

type protectedTCPEndpoint struct {
	address   string
	protector SocketProtector
	timeout   time.Duration
}

func newProtectedTCPEndpoint(address string, protector SocketProtector, timeout time.Duration) *protectedTCPEndpoint {
	return &protectedTCPEndpoint{
		address:   address,
		protector: protector,
		timeout:   timeout,
	}
}

func (e *protectedTCPEndpoint) ConnectStream(ctx context.Context) (transport.StreamConn, error) {
	if e.protector == nil {
		return nil, errNilProtector
	}
	dialer := &net.Dialer{
		Timeout:   e.timeout,
		KeepAlive: 30 * time.Second,
		Control:   buildProtectedControl(e.protector),
	}
	conn, err := dialer.DialContext(ctx, "tcp", e.address)
	if err != nil {
		return nil, err
	}
	tcpConn, ok := conn.(*net.TCPConn)
	if !ok {
		_ = conn.Close()
		return nil, errors.New("dialed connection is not TCP")
	}
	_ = tcpConn.SetNoDelay(true)
	return tcpConn, nil
}

type protectedUDPEndpoint struct {
	address   string
	protector SocketProtector
	timeout   time.Duration
}

func newProtectedUDPEndpoint(address string, protector SocketProtector, timeout time.Duration) *protectedUDPEndpoint {
	return &protectedUDPEndpoint{
		address:   address,
		protector: protector,
		timeout:   timeout,
	}
}

func (e *protectedUDPEndpoint) ConnectPacket(ctx context.Context) (net.Conn, error) {
	if e.protector == nil {
		return nil, errNilProtector
	}
	dialer := &net.Dialer{
		Timeout: e.timeout,
		Control: buildProtectedControl(e.protector),
	}
	return dialer.DialContext(ctx, "udp", e.address)
}
