#!/usr/bin/env bash
set -euo pipefail

# Repeatable, fail-fast signed Release build & verification script for FYT-AutoStart.
# Never prints keystore passwords or secrets.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

export JAVA_HOME="${JAVA_HOME:-/data/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-/data/tools/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export PATH="$JAVA_HOME/bin:$PATH"

# Trusted baseline certificate SHA-256 from official GitHub Release FYT-AutoStart-v1.2.3.apk
EXPECTED_CERT_SHA256="${EXPECTED_CERT_SHA256:-8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa}"
EXPECTED_PACKAGE="com.fyt.autostart"
EXPECTED_MIN_SDK="26"
EXPECTED_TARGET_SDK="29"

if [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "[ERROR] JDK 17 not found at JAVA_HOME=$JAVA_HOME" >&2
  exit 1
fi

if [ ! -d "$ANDROID_HOME/build-tools" ]; then
  echo "[ERROR] Android SDK build-tools not found at ANDROID_HOME=$ANDROID_HOME" >&2
  exit 1
fi

BUILD_TOOLS_DIR="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
APKSIGNER="$BUILD_TOOLS_DIR/apksigner"
AAPT2="$BUILD_TOOLS_DIR/aapt2"

if [ ! -x "$APKSIGNER" ] || [ ! -x "$AAPT2" ]; then
  echo "[ERROR] apksigner or aapt2 missing under $BUILD_TOOLS_DIR" >&2
  exit 1
fi

# Verify signing configuration exists without echoing secrets
SIGNING_PROPS="$REPO_ROOT/signing.properties"
KEYSTORE_PATH=""
if [ -f "$SIGNING_PROPS" ]; then
  echo "[INFO] Detected untracked signing.properties (values redacted)."
  KEYSTORE_PATH="$(grep -E '^storeFile=' "$SIGNING_PROPS" | head -n 1 | cut -d'=' -f2- | tr -d '\r' || true)"
else
  if [ -z "${FYT_KEYSTORE_PASSWORD:-}" ] || [ -z "${FYT_KEY_ALIAS:-}" ] || [ -z "${FYT_KEY_PASSWORD:-}" ]; then
    echo "[ERROR] Missing signing credentials." >&2
    echo "        Create untracked signing.properties (see signing.properties.example)" >&2
    echo "        or export FYT_KEYSTORE_PATH, FYT_KEYSTORE_PASSWORD, FYT_KEY_ALIAS, FYT_KEY_PASSWORD." >&2
    exit 1
  fi
  KEYSTORE_PATH="${FYT_KEYSTORE_PATH:-keystore/fyt_autostart.jks}"
fi

KEYSTORE_PATH="${KEYSTORE_PATH:-keystore/fyt_autostart.jks}"
if [[ "$KEYSTORE_PATH" != /* ]]; then
  KEYSTORE_FILE="$REPO_ROOT/$KEYSTORE_PATH"
else
  KEYSTORE_FILE="$KEYSTORE_PATH"
fi

if [ ! -f "$KEYSTORE_FILE" ]; then
  echo "[ERROR] Original release keystore file not found: $KEYSTORE_FILE" >&2
  exit 1
fi

# Optional baseline APK cross-check if caller passes BASELINE_APK=/path/to/v1.2.3.apk
if [ -n "${BASELINE_APK:-}" ]; then
  if [ ! -f "$BASELINE_APK" ]; then
    echo "[ERROR] BASELINE_APK does not exist: $BASELINE_APK" >&2
    exit 1
  fi
  BASELINE_CERT="$("$APKSIGNER" verify --print-certs "$BASELINE_APK" | awk '/certificate SHA-256 digest:/ {print tolower($NF); exit}')"
  if [ -z "$BASELINE_CERT" ]; then
    echo "[ERROR] Failed to read signing certificate SHA-256 from BASELINE_APK" >&2
    exit 1
  fi
  echo "[INFO] Baseline APK cert SHA-256: $BASELINE_CERT"
  EXPECTED_CERT_SHA256="$BASELINE_CERT"
fi

echo "[INFO] Running unit tests, lint, and signed Release build..."
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleSignedRelease --no-daemon

SIGNED_APK="$REPO_ROOT/app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$SIGNED_APK" ]; then
  echo "[ERROR] Expected signed APK not found at $SIGNED_APK" >&2
  exit 1
fi

echo "[INFO] Verifying APK signature with apksigner..."
VERIFY_OUT="$("$APKSIGNER" verify --print-certs --verbose "$SIGNED_APK")"
echo "$VERIFY_OUT"

ACTUAL_CERT_SHA256="$(echo "$VERIFY_OUT" | awk '/certificate SHA-256 digest:/ {print tolower($NF); exit}')"
if [ -z "$ACTUAL_CERT_SHA256" ]; then
  echo "[ERROR] Could not extract certificate SHA-256 digest" >&2
  exit 1
fi

if [ "$ACTUAL_CERT_SHA256" != "$(echo "$EXPECTED_CERT_SHA256" | tr '[:upper:]' '[:lower:]')" ]; then
  echo "[ERROR] Certificate SHA-256 mismatch!" >&2
  echo "        Expected: $EXPECTED_CERT_SHA256" >&2
  echo "        Actual:   $ACTUAL_CERT_SHA256" >&2
  echo "        Refusing to publish an incompatible APK." >&2
  exit 1
fi

echo "[INFO] Verifying APK manifest metadata via aapt2..."
BADGING="$("$AAPT2" dump badging "$SIGNED_APK")"
PKG_NAME="$(echo "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
VER_CODE="$(echo "$BADGING" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p" | head -n 1)"
VER_NAME="$(echo "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -n 1)"
MIN_SDK="$(echo "$BADGING" | sed -n "s/^minSdkVersion:'\([^']*\)'.*/\1/p" | head -n 1)"
TARGET_SDK="$(echo "$BADGING" | sed -n "s/^targetSdkVersion:'\([^']*\)'.*/\1/p" | head -n 1)"

echo "  packageName : $PKG_NAME"
echo "  versionCode : $VER_CODE"
echo "  versionName : $VER_NAME"
echo "  minSdk      : $MIN_SDK"
echo "  targetSdk   : $TARGET_SDK"

if [ "$PKG_NAME" != "$EXPECTED_PACKAGE" ]; then
  echo "[ERROR] Unexpected packageName: $PKG_NAME (expected $EXPECTED_PACKAGE)" >&2
  exit 1
fi
if [ "$MIN_SDK" != "$EXPECTED_MIN_SDK" ] || [ "$TARGET_SDK" != "$EXPECTED_TARGET_SDK" ]; then
  echo "[ERROR] Unexpected SDK versions: min=$MIN_SDK target=$TARGET_SDK (expected $EXPECTED_MIN_SDK/$EXPECTED_TARGET_SDK)" >&2
  exit 1
fi

if [ "${CANDIDATE_BUILD:-0}" = "1" ]; then
  OUT_DIR="$REPO_ROOT/releases/candidates"
  mkdir -p "$OUT_DIR"
  OUT_APK="$OUT_DIR/FYT-AutoStart-v${VER_NAME}-local-candidate.apk"
else
  OUT_DIR="$REPO_ROOT/releases"
  mkdir -p "$OUT_DIR"
  OUT_APK="$OUT_DIR/FYT-AutoStart-v${VER_NAME}.apk"
fi
cp -f "$SIGNED_APK" "$OUT_APK"
(cd "$OUT_DIR" && sha256sum "$(basename "$OUT_APK")" > "$(basename "$OUT_APK").sha256")

echo "[INFO] Signed artifact ready:"
sha256sum "$OUT_APK"
echo "[OK] All signature, metadata, and compatibility checks passed."
