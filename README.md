# OutlineSecure Android

**OutlineSecure** is a security-focused, Privacy-by-Design native Android VPN client built with Kotlin, Jetpack Compose, Android `VpnService`, and the official open-source Outline SDK (`github.com/Jigsaw-Code/outline-sdk`).

It routes **full-device Android traffic** through your own Outline Shadowsocks server using manually imported `ss://` access keys—with zero accounts, zero proprietary backends, zero ads, and zero telemetry.

> **Important Status Notice:** Before deploying any compiled APK to production users, you MUST build the native Go engine AAR, run all automated CI tests, and complete the real-device leak testing checklist in [`TESTING_GUIDE.md`](TESTING_GUIDE.md). A successful CI compile does **not** by itself prove real-world leak immunity.

---

## Key Features

* **Full-Device VPN Tunnel:** Uses Android `VpnService` + native `lwip2transport` + Outline Shadowsocks AEAD (`chacha20-ietf-poly1305`, `aes-256-gcm`, `aes-128-gcm`) with DPI prefix (`prefix=`) support.
* **IP & DNS Leak Protection:**
  * Captures `0.0.0.0/0` (IPv4) and `::/0` (IPv6) with deterministic fail-closed IPv6 dropping inside the native engine.
  * Routes DNS inside the Shadowsocks tunnel with automatic TCP-over-Shadowsocks DNS fallback if UDP is blocked (never silently falls back to the ISP).
  * Protects outbound engine sockets with `VpnService.protect(fd)` without excluding the app itself, enabling real in-tunnel exit IP verification.
  * Keeps the TUN interface open during Wi-Fi / Cellular handoffs to prevent transition leaks.
* **Android OS Kill Switch Support:** Supports `Always-on VPN` and `Block connections without VPN` (Lockdown) and only reports Lockdown as enabled when verified by Android (`API 29+`).
* **Encrypted Local Key Vault:** Imports `ss://` keys via clipboard paste, manual entry, or **100% offline QR scanning** (CameraX + ZXing Core). Keys are encrypted at rest with **Android Keystore (AES-256-GCM)** inside `noBackupFilesDir`, and `FLAG_SECURE` blocks screenshots on key screens.

---

## Requirements & Supported Android Versions

* **Minimum Android Version:** Android 8.0 (API 26)
* **Target / Compile SDK:** Android 15 (API 35)
* **Build Toolchain:**
  * JDK 17
  * Go 1.23+ (`gomobile` + `gobind`)
  * Android SDK 35 + Android NDK 27+
  * Gradle 8.9+

---

## Project Architecture

```text
OutlineSecure/
├── app/                     # Entry point, manual DI container, Navigation, Settings, Theme
├── core/
│   ├── common/              # AppResult, privacy-redacting SafeLogger
│   ├── crypto/              # AES-256-GCM KeystoreCipher & payload encoding
│   ├── network/             # NetworkMonitor, ExitIpVerifier, DnsLeakProbe
│   └── security/            # FLAG_SECURE helper, OS LockdownInspector
├── data/                    # AndroidKeystoreManager, EncryptedProfileStorage, SettingsDataStore
├── domain/                  # Models, repositories, strict ss:// parser & use cases
├── engine/                  # Native Go Outline SDK engine (go/), build_aar.sh, Kotlin bridge
├── vpn/                     # OutlineVpnService, VpnTunConfigurator, VpnLifecycleManager
├── feature/
│   ├── home/                # Main dashboard, connect button, live telemetry
│   ├── servers/             # Key import, offline QR scanner, server management
│   ├── security/            # Verified protection matrix & Lockdown guidance
│   └── diagnostics/         # On-demand tunnel/DNS/IPv6/Lockdown diagnostics
└── .github/workflows/       # Automated CI and signed Release workflows
```

---

## Local Build Instructions

1. **Generate the Gradle wrapper (first time only):**
   ```bash
   gradle wrapper --gradle-version 8.9
   ```
2. **Build the native Outline Go engine AAR:**
   ```bash
   export ANDROID_HOME=/path/to/Android/Sdk
   export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
   chmod +x engine/scripts/build_aar.sh
   ./engine/scripts/build_aar.sh
   ```
   This compiles `engine/libs/outline_engine.aar` for `arm64`, `arm`, and `amd64`.
3. **Run Go & Android automated tests:**
   ```bash
   (cd engine/go && go test -v -race ./...)
   ./gradlew test testDebugUnitTest detekt :app:lintDebug
   ```
4. **Build Debug APK:**
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`

---

## Dependency Summary

All dependencies are pinned in `gradle/libs.versions.toml` and `engine/go/go.mod`:
* **Outline Engine:** `github.com/Jigsaw-Code/outline-sdk` (Apache 2.0)
* **Android UI:** Jetpack Compose Material 3, Navigation Compose, Lifecycle, DataStore Preferences (Apache 2.0)
* **Offline QR Scanner:** AndroidX CameraX + `com.google.zxing:core` (Apache 2.0 — zero Google Play Services)
* **Static Analysis & Testing:** Detekt, JUnit 4, MockK, Coroutines Test, Turbine, Robolectric

---

## Documentation

* [`SECURITY.md`](SECURITY.md) — Threat model, cryptography, leak mitigations, and known limitations.
* [`PRIVACY.md`](PRIVACY.md) — Privacy policy and zero-telemetry commitments.
* [`TESTING_GUIDE.md`](TESTING_GUIDE.md) — Mandatory real-device IP/DNS/IPv6/WebRTC/Kill-Switch testing guide.
* [`RELEASE.md`](RELEASE.md) — Keystore generation, GitHub Secrets setup, and release signing process.
* [`LICENSE`](LICENSE) & [`NOTICE`](NOTICE) — Apache License 2.0 and upstream Outline attribution.
