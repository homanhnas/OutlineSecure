# OutlineSecure Privacy Policy

**Effective Date:** 2026-12-22

OutlineSecure is designed according to **Privacy by Design** principles.

## 1. What We Do NOT Collect

OutlineSecure does **not**:
* Require user accounts, email addresses, phone numbers, or subscriptions.
* Operate any proprietary backend or central server.
* Include advertising SDKs, third-party analytics, crash-reporting trackers, or Google Play Services telemetry.
* Collect, inspect, log, or transmit your browsing history, DNS queries, destination websites, or traffic contents.
* Transmit your Outline (`ss://`) access keys to any remote server.
* Support remote `ssconf://` dynamic key URLs (blocked by design to prevent silent third-party HTTP requests).

## 2. Data Stored Locally on Your Device

* **Outline Access Keys:** Stored solely on your device in `noBackupFilesDir`, encrypted using Android Keystore (AES-256-GCM), and excluded from Android Auto Backup and device-to-device transfers. Deleting a server profile or uninstalling the app permanently removes it.
* **Preferences:** Non-sensitive preferences (theme, auto-reconnect toggle, chosen tunnel DNS IP) are stored locally in Jetpack DataStore.

## 3. Permissions Used & Why

* `INTERNET` / `ACCESS_NETWORK_STATE`: Required to establish the encrypted tunnel to your Outline server and detect Wi-Fi / mobile transitions.
* `BIND_VPN_SERVICE` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`: Required by Android to run a persistent full-device VPN tunnel.
* `POST_NOTIFICATIONS` (Android 13+): Optional; displays active tunnel status.
* `CAMERA` (optional, runtime-requested): Used strictly offline via CameraX + ZXing to scan `ss://` QR codes. Images are processed in memory and never saved or uploaded.
* `RECEIVE_BOOT_COMPLETED`: Used only when you enable Auto-Reconnect to resume your VPN after reboot.

## 4. Network Connections Made by the App

1. **Your Configured Outline Server:** All device traffic is encrypted and sent solely to the Outline server you manually imported.
2. **Tunnel Exit IP Verification:** When connecting or when you manually tap **Run Security Diagnostics**, the app performs a lightweight HTTPS request through the active VPN tunnel (`https://api.ipify.org` / `https://ipv4.icanhazip.com` and IPv6 equivalents) solely to verify that traffic is exiting through your VPN server and to display your VPN exit IP. No device identifiers or access keys are sent.
