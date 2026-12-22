# Release & Signed APK Instructions

Never commit `.jks`, `.keystore`, or signing passwords to Git. All release signing is performed locally via environment variables or inside GitHub Actions using encrypted **GitHub Repository Secrets**.

---

## 1. Generate a Release Keystore (One-Time Offline Setup)

Run this locally on a trusted machine:

```bash
keytool -genkeypair -v \
  -keystore outlinesecure-release.jks \
  -storetype PKCS12 \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias outlinesecure-release
```

Store `outlinesecure-release.jks` and its passwords in an offline encrypted backup (password manager / hardware vault).

---

## 2. Configure GitHub Secrets

Encode the keystore to Base64 (single line):

```bash
base64 -w 0 outlinesecure-release.jks > keystore.b64   # Linux
# macOS: base64 -i outlinesecure-release.jks | tr -d '\n' > keystore.b64
```

In your GitHub repository, navigate to **Settings -> Secrets and variables -> Actions -> New repository secret** and create:

| Secret Name | Value |
| :--- | :--- |
| `OUTLINESECURE_KEYSTORE_BASE64` | Contents of `keystore.b64` |
| `OUTLINESECURE_KEYSTORE_PASSWORD` | Keystore password |
| `OUTLINESECURE_KEY_ALIAS` | `outlinesecure-release` |
| `OUTLINESECURE_KEY_PASSWORD` | Key password |

Delete `keystore.b64` from your local disk immediately after uploading the secret.

---

## 3. Trigger a Signed Release Build

1. Update `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Commit and push an annotated version tag:
   ```bash
   git tag -a v1.0.0 -m "OutlineSecure v1.0.0"
   git push origin v1.0.0
   ```
3. GitHub Actions (`release.yml`) will:
   * Run Go race/protocol tests and compile `engine/libs/outline_engine.aar`.
   * Run all Gradle unit tests.
   * Decode the keystore into ephemeral `$RUNNER_TEMP`, build and sign `app-release.apk`, verify the signature with `apksigner`, generate `.sha256`, and shred the temporary keystore.
   * Publish `OutlineSecure-release-apk` as a workflow artifact.

---

## 4. Mandatory Pre-Distribution Gate

Before distributing any signed APK to users:
1. Verify the APK signature and SHA-256 hash.
2. Install the **Release APK** on a physical Android device and pass every test in [`TESTING_GUIDE.md`](TESTING_GUIDE.md).
