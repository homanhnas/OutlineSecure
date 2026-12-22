#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENGINE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
GO_DIR="${ENGINE_DIR}/go"
LIBS_DIR="${ENGINE_DIR}/libs"
OUTPUT_AAR="${LIBS_DIR}/outline_engine.aar"

echo "[OutlineSecure Engine] Checking toolchain..."
if ! command -v go >/dev/null 2>&1; then
    echo "ERROR: Go toolchain (1.23+) is required to build the native Outline engine." >&2
    exit 1
fi

if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
    echo "ERROR: ANDROID_HOME or ANDROID_SDK_ROOT must be set." >&2
    exit 1
fi

export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT}}"

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    if [[ -d "${ANDROID_HOME}/ndk" ]]; then
        LATEST_NDK="$(ls -1 "${ANDROID_HOME}/ndk" | sort -V | tail -n 1)"
        if [[ -n "${LATEST_NDK}" ]]; then
            export ANDROID_NDK_HOME="${ANDROID_HOME}/ndk/${LATEST_NDK}"
        fi
    fi
fi

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "${ANDROID_NDK_HOME}" ]]; then
    echo "ERROR: Android NDK not found. Install NDK via sdkmanager or set ANDROID_NDK_HOME." >&2
    exit 1
fi

export PATH="$(go env GOPATH)/bin:${PATH}"

if ! command -v gomobile >/dev/null 2>&1; then
    echo "[OutlineSecure Engine] Installing gomobile..."
    go install golang.org/x/mobile/cmd/gomobile@latest
    go install golang.org/x/mobile/cmd/gobind@latest
fi

echo "[OutlineSecure Engine] Initializing gomobile with NDK: ${ANDROID_NDK_HOME}"
gomobile init

mkdir -p "${LIBS_DIR}"
cd "${GO_DIR}"

echo "[OutlineSecure Engine] Resolving Go module dependencies..."
go mod tidy
go get golang.org/x/mobile/bind@latest

echo "[OutlineSecure Engine] Compiling Android AAR (arm64, arm, amd64)..."
gomobile bind \
    -v \
    -target="android/arm64,android/arm,android/amd64" \
    -androidapi=26 \
    -javapkg="com.outlinesecure.nativeengine" \
    -ldflags="-s -w" \
    -o "${OUTPUT_AAR}" \
    .

if [[ ! -f "${OUTPUT_AAR}" ]]; then
    echo "ERROR: Expected AAR artifact was not produced at ${OUTPUT_AAR}" >&2
    exit 1
fi

echo "[OutlineSecure Engine] Build succeeded: ${OUTPUT_AAR}"
if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "${OUTPUT_AAR}"
elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "${OUTPUT_AAR}"
fi
