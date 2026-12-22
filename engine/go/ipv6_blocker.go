package outlineengine

import "sync/atomic"

type packetVerdict int

const (
	verdictAllowIPv4 packetVerdict = iota
	verdictAllowIPv6
	verdictDropIPv6FailClosed
	verdictDropInvalid
)

// ipPacketGuard enforces a fail-closed IPv6 policy at the TUN boundary.
// Android VpnService routes ::/0 into TUN; if IPv6 tunneling is not explicitly
// verified and enabled, all IPv6 packets are deterministically dropped here so
// applications fall back cleanly to tunneled IPv4 with zero direct ISP IPv6 leaks.
type ipPacketGuard struct {
	allowIPv6   bool
	droppedIPv6 atomic.Int64
}

func newIPPacketGuard(allowIPv6 bool) *ipPacketGuard {
	return &ipPacketGuard{
		allowIPv6: allowIPv6,
	}
}

func (g *ipPacketGuard) inspect(pkt []byte) packetVerdict {
	if len(pkt) < 1 {
		return verdictDropInvalid
	}
	version := pkt[0] >> 4
	switch version {
	case 4:
		if len(pkt) < 20 {
			return verdictDropInvalid
		}
		return verdictAllowIPv4
	case 6:
		if len(pkt) < 40 {
			return verdictDropInvalid
		}
		if g.allowIPv6 {
			return verdictAllowIPv6
		}
		g.droppedIPv6.Add(1)
		return verdictDropIPv6FailClosed
	default:
		return verdictDropInvalid
	}
}

func (g *ipPacketGuard) droppedIPv6Count() int64 {
	return g.droppedIPv6.Load()
}
