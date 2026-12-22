package outlineengine

import "testing"

func TestIPPacketGuard_AllowsValidIPv4(t *testing.T) {
	guard := newIPPacketGuard(false)
	ipv4Packet := make([]byte, 20)
	ipv4Packet[0] = 0x45 // Version 4, IHL 5

	if got := guard.inspect(ipv4Packet); got != verdictAllowIPv4 {
		t.Fatalf("expected verdictAllowIPv4, got %v", got)
	}
	if guard.droppedIPv6Count() != 0 {
		t.Fatalf("expected 0 dropped IPv6 packets, got %d", guard.droppedIPv6Count())
	}
}

func TestIPPacketGuard_DropsIPv6FailClosed(t *testing.T) {
	guard := newIPPacketGuard(false)
	ipv6Packet := make([]byte, 40)
	ipv6Packet[0] = 0x60 // Version 6

	if got := guard.inspect(ipv6Packet); got != verdictDropIPv6FailClosed {
		t.Fatalf("expected verdictDropIPv6FailClosed, got %v", got)
	}
	if guard.droppedIPv6Count() != 1 {
		t.Fatalf("expected dropped IPv6 counter = 1, got %d", guard.droppedIPv6Count())
	}
}

func TestIPPacketGuard_AllowsIPv6OnlyWhenExplicitlyEnabled(t *testing.T) {
	guard := newIPPacketGuard(true)
	ipv6Packet := make([]byte, 40)
	ipv6Packet[0] = 0x60

	if got := guard.inspect(ipv6Packet); got != verdictAllowIPv6 {
		t.Fatalf("expected verdictAllowIPv6, got %v", got)
	}
	if guard.droppedIPv6Count() != 0 {
		t.Fatalf("expected 0 dropped IPv6 packets, got %d", guard.droppedIPv6Count())
	}
}

func TestIPPacketGuard_DropsMalformedAndTruncatedPackets(t *testing.T) {
	guard := newIPPacketGuard(false)

	cases := [][]byte{
		{},
		{0x45, 0x00},             // Truncated IPv4 (< 20 bytes)
		{0x60, 0x00, 0x00, 0x00}, // Truncated IPv6 (< 40 bytes)
		make([]byte, 40),         // Version 0 (invalid)
	}

	for idx, pkt := range cases {
		if got := guard.inspect(pkt); got != verdictDropInvalid {
			t.Fatalf("case %d: expected verdictDropInvalid, got %v", idx, got)
		}
	}
}
