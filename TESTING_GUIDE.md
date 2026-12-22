# Real-Device Security & Leak Testing Guide

> **CRITICAL:** Passing GitHub Actions CI (`go test`, `testDebugUnitTest`, `detekt`, `assembleDebug`) verifies code compilation and unit invariants, **NOT** real-device VPN security. You must execute every test below on a physical Android device before considering any build ready for real-world use.

---

## Prerequisites

1. A physical Android device (Android 10+ recommended to test verified OS Lockdown; optionally also test Android 8–9).
2. A personal Outline server (`ss://` AEAD key) whose public IPv4 address (`SERVER_IP`) you know.
3. Both Wi-Fi (ideally dual-stack IPv4 + IPv6) and Cellular data available.
4. Record your real baseline before connecting:
   * Real ISP IPv4: `REAL_IPV4`
   * Real ISP IPv6 (if any): `REAL_IPV6`
   * Real ISP DNS resolvers (visit `https://dnsleaktest.com` -> Extended Test while disconnected).

---

## Test 1: IPv4 Exit Verification (IP Leak Test)

1. Import your `ss://` key in **Servers** and connect on **Home**.
2. Confirm **Home** displays `Full-device tunnel verified` and shows `SERVER_IP` as the VPN Exit IP.
3. Open Chrome/Firefox and visit `https://ipleak.net` and `https://ifconfig.me/ip`.
4. **Pass criteria:** Every external site reports `SERVER_IP` and never `REAL_IPV4`.

## Test 2: IPv6 Fail-Closed Leak Test

1. Connect your phone to a dual-stack Wi-Fi or Cellular network that assigns a real public IPv6 address.
2. Connect OutlineSecure.
3. Visit `https://test-ipv6.com` and `https://ipleak.net`.
4. Open the **Security** tab and run **Security Diagnostics**.
5. **Pass criteria:**
   * `test-ipv6.com` reports no IPv6 address detected (never `REAL_IPV6`).
   * **Security** screen shows `IPv6 Policy: Fail-Closed` and the `droppedIPv6Packets` counter increases when IPv6 requests are attempted.

## Test 3: DNS Leak Test (Normal, UDP-Blocked, and Transitions)

1. While connected, run Extended Test on `https://dnsleaktest.com` and check DNS section on `https://ipleak.net`.
2. Repeat with **Settings -> Force DNS over Shadowsocks TCP** enabled.
3. **Pass criteria:**
   * Zero ISP DNS resolvers appear.
   * Only your configured tunnel DNS (`1.1.1.1` / `9.9.9.9`) or your Outline server's upstream resolver appears.
   * In **Security -> Run Security Diagnostics**, DNS Routing Protection reports `VERIFIED_PROTECTED`.

## Test 4: WebRTC Exposure Test

1. While connected, open `https://browserleaks.com/webrtc` in your Android browser.
2. **Pass criteria:**
   * Public IP listed under WebRTC is `SERVER_IP` (never `REAL_IPV4` or `REAL_IPV6`).
   * Note any local mDNS / LAN addresses shown by the browser (document browser-specific behavior).

## Test 5: Network Switching (Wi-Fi <-> Cellular Transition Leak Test)

1. Start a continuous network ping or stream on a test server where you can inspect incoming source IPs (or run `tcpdump` on your router/hotspot).
2. Switch Wi-Fi OFF so the device moves to Cellular, wait 15 seconds, then turn Wi-Fi back ON.
3. **Pass criteria:**
   * Status transitions briefly to `RECONNECTING` while keeping the VPN key icon active in the Android status bar, then returns to `CONNECTED` with `SERVER_IP`.
   * Zero packets leave the device directly to `REAL_IPV4` or ISP DNS during the transition.

## Test 6: Server Failure Handling

1. While connected, stop the Outline server service on your VPS (or block its port via VPS firewall).
2. Attempt to browse a website and observe OutlineSecure.
3. **Pass criteria:**
   * Traffic does **not** silently fall back to your ISP.
   * If Android Lockdown is enabled, all internet traffic remains blocked until the server recovers.

## Test 7: VPN Process Termination & OS Lockdown Verification

1. Open **Security -> Open Android VPN Settings** -> tap gear icon next to **OutlineSecure** -> enable **Always-on VPN** AND **Block connections without VPN**.
2. Return to OutlineSecure and verify **Home** and **Security** show **OS Lockdown Verified**.
3. Force-stop OutlineSecure via Android App Info (or run `adb shell am force-stop com.outlinesecure.app`).
4. Immediately attempt to load a webpage in the browser.
5. **Pass criteria:**
   * Android blocks all connections while the service is stopped (zero packets leak to ISP), and automatically restarts OutlineSecure via Always-on VPN.

## Test 8: Device Restart

1. With **Always-on VPN** + **Block connections without VPN** enabled, reboot the Android device.
2. Immediately unlock and attempt to load `https://ipleak.net`.
3. **Pass criteria:**
   * No traffic leaks before the tunnel comes up; once connected, traffic exits solely through `SERVER_IP`.

## Test 9: Logcat & Screenshot Hygiene Audit

1. Connect the phone over USB and run `adb logcat | grep -iE "ss://|password|outlinesecure"` while importing a key and connecting on a **Release** build.
2. Attempt to take a screenshot on the **Servers** screen.
3. **Pass criteria:**
   * Release build emits zero OutlineSecure logs and zero key/password/IP fragments.
   * Android blocks screenshots on the **Servers** screen (`FLAG_SECURE`).
