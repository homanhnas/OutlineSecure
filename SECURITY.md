# Security Architecture & Limitations

## 1. Security Model & Guarantees

OutlineSecure is engineered around a **fail-closed** principle: when a security property cannot be proven, it is never falsely displayed as active.

### Cryptography
* **Transport Protocol:** Delegates all Shadowsocks AEAD cryptography and wire framing to the official `github.com/Jigsaw-Code/outline-sdk`. No custom cryptography is implemented.
* **Allowed Ciphers:** Only AEAD ciphers are accepted:
  * `chacha20-ietf-poly1305`
  * `aes-256-gcm`
  * `aes-128-gcm`
  * Legacy ciphers (`rc4-md5`, `aes-*-cfb`, `none`) are rejected during both URI parsing and native tunnel startup.
* **Local Credential Vault:** Each server credential record is encrypted with **AES-256-GCM** using a hardware-backed **Android Keystore** master key (StrongBox on supported Android 9+ devices, TEE fallback otherwise) with randomized 96-bit IVs and AAD bound to the record's UUID.
* **Storage Isolation:** Encrypted profiles and settings live inside `Context.noBackupFilesDir`, and `android:allowBackup="false"` plus explicit `backup_rules.xml` / `data_extraction_rules.xml` prevent cloud backup or device transfer extraction.
* **Memory & UI Hygiene:** Sensitive byte arrays are zeroed with `Arrays.fill(..., 0)` immediately after encryption, decryption, and native handoff. `FLAG_SECURE` blocks screenshots and Recents previews on the Servers/Key-import screen. `SafeLogger` redacts `ss://` keys, passwords, and IPs, and logging is completely disabled in release builds.

### Network & Leak Protections
* **Full-Device Capture:** `VpnService.Builder` captures `0.0.0.0/0` and `::/0`, never calls `allowBypass()`, and never excludes OutlineSecure itself from VPN routing.
* **Routing Loop Prevention:** Every TCP and UDP outbound socket created by the native Go engine MUST pass through `VpnService.protect(fd)` via `net.Dialer.Control`. If `protect()` returns `false`, dialing fails closed immediately.
* **IPv6 Fail-Closed Strategy:** Because many Outline servers and mobile carriers have inconsistent IPv6 tunneling, `VpnService` routes `::/0` into TUN and the Go engine's `ipPacketGuard` deterministically drops all IPv6 packets. Apps fall back cleanly to tunneled IPv4 with zero direct ISP IPv6 leaks.
* **DNS Leak Prevention:** Explicit DNS servers (default `1.1.1.1` / `9.9.9.9`) are attached to TUN. If UDP over Shadowsocks is blocked, `dnsProtectedPacketProxy` automatically falls back to **DNS-over-TCP inside the Shadowsocks tunnel** rather than falling back to the ISP.
* **Transition Leak Mitigation:** When underlying connectivity drops or switches (Wi-Fi to Cellular), the TUN descriptor remains open while the engine reconnects, preventing clear-text packets from escaping during the handoff.

---

## 2. Documented Security Limitations (Honest Threat Boundaries)

1. **Application-Level Kill Switch Cannot Survive OS Process Termination:**
   If Android kills the `OutlineVpnService` process (e.g., low memory, force stop, crash, or device boot before service start), no user-space app can block traffic. **True kill-switch protection requires enabling Android's system-level `Always-on VPN` AND `Block connections without VPN` (Lockdown mode).**
2. **Android 8–9 Lockdown Visibility:**
   Android APIs `VpnService.isAlwaysOn()` and `VpnService.isLockdownEnabled()` were introduced in Android 10 (API 29). On Android 8–9 (API 26–28), OutlineSecure reports Lockdown status as **Unverified** rather than assuming it is enabled.
3. **Browser WebRTC Local IP Exposure:**
   While full-device TUN routing prevents direct ISP UDP STUN packets, browsers can still enumerate local interface addresses via mDNS/WebRTC depending on browser configuration. Users requiring strict anonymity should also harden browser WebRTC settings (see `TESTING_GUIDE.md`).
4. **Trust in the Outline Server Operator:**
   Like any VPN, the operator of your Outline server can see the destination IPs/domains of traffic leaving that server (unless end-to-end encrypted via HTTPS/TLS/DoH). Only import keys from servers you control or trust.
5. **Android Private DNS (DoT) Interaction:**
   If Android's system-wide "Private DNS" is configured to a custom hostname, Android resolves that DoT connection through the active VPN tunnel once connected. However, if a user enables Private DNS pointing to an ISP resolver, DNS metadata goes to that configured resolver.
6. **Rooted / Compromised Devices:**
   Android Keystore and `VpnService` routing guarantees assume an uncompromised OS kernel and SELinux enforcement.

---

## 3. Vulnerability Reporting

Do not open public issues for exploitable security flaws. Report security vulnerabilities privately to the repository maintainers with reproduction steps, affected Android version, and packet captures (redacted of real keys).
