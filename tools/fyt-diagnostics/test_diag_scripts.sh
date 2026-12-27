#!/usr/bin/env bash
set -euo pipefail

# Self-test suite for FYT read-only ADB diagnostic scripts.
# IMPORTANT: Uses local MOCK adb stubs ONLY to verify script error handling, read-only behavior,
# and privacy redaction. Mock outputs are NEVER real FYT vehicle data.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COLLECT_SCRIPT="$SCRIPT_DIR/collect_fyt_cleanup_diag.sh"
PULL_SCRIPT="$SCRIPT_DIR/pull_fyt_oem_apk.sh"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

PASS=0
FAIL=0

assert_exit() {
  local name="$1"
  local expected="$2"
  local actual="$3"
  if [[ "$actual" -eq "$expected" ]]; then
    echo "[PASS] $name (exit=$actual)"
    PASS=$((PASS + 1))
  else
    echo "[FAIL] $name (expected exit=$expected, actual=$actual)" >&2
    FAIL=$((FAIL + 1))
  fi
}

make_mock_adb() {
  local path="$1"
  local body="$2"
  cat > "$path" <<EOF
#!/usr/bin/env bash
$body
EOF
  chmod +x "$path"
}

# 1. No device connected -> clean exit 11
make_mock_adb "$TMP_DIR/adb_none" 'echo "List of devices attached"'
set +e
ADB_BIN="$TMP_DIR/adb_none" "$COLLECT_SCRIPT" --non-interactive --out-dir "$TMP_DIR/out1" >/dev/null 2>&1
rc=$?
set -e
assert_exit "no_device_exits_cleanly" 11 "$rc"

# 2. Unauthorized device -> clean exit 12
make_mock_adb "$TMP_DIR/adb_unauth" 'printf "List of devices attached\nMOCKDEV1\tunauthorized\n"'
set +e
ADB_BIN="$TMP_DIR/adb_unauth" "$COLLECT_SCRIPT" --non-interactive --out-dir "$TMP_DIR/out2" >/dev/null 2>&1
rc=$?
set -e
assert_exit "unauthorized_device_exits_cleanly" 12 "$rc"

# 3. Multiple devices without --serial -> refuses to guess, exits 15
make_mock_adb "$TMP_DIR/adb_multi" 'printf "List of devices attached\nMOCKDEV1\tdevice\nMOCKDEV2\tdevice\n"'
set +e
ADB_BIN="$TMP_DIR/adb_multi" "$COLLECT_SCRIPT" --non-interactive --out-dir "$TMP_DIR/out3" >/dev/null 2>&1
rc=$?
set -e
assert_exit "multiple_devices_requires_serial" 15 "$rc"

# 4. Invalid shell-injection package name -> rejected, exits 16
make_mock_adb "$TMP_DIR/adb_one" 'printf "List of devices attached\nMOCKDEV1\tdevice\n"'
set +e
ADB_BIN="$TMP_DIR/adb_one" "$COLLECT_SCRIPT" --non-interactive --test-pkgs "com.ok.app,com.bad;rm -rf /" --out-dir "$TMP_DIR/out4" >/dev/null 2>&1
rc=$?
set -e
assert_exit "invalid_package_name_rejected" 16 "$rc"

# 5. Read-only command audit & local PII redaction verification (MOCK FIXTURE ONLY)
CMD_LOG="$TMP_DIR/adb_invocations.log"
make_mock_adb "$TMP_DIR/adb_mock_ok" '
echo "$*" >> "'"$CMD_LOG"'"
if [[ "$1" == "devices" ]]; then
  printf "List of devices attached\nMOCKDEV1\tdevice\n"
  exit 0
fi
if [[ "$1" == "-s" && "$3" == "shell" ]]; then
  shift 3
  case "$1" in
    getprop)
      if [[ $# -eq 1 ]]; then
        echo "[ro.fyt.version]: [MOCK_ONLY_DO_NOT_USE]"
        echo "[ro.fyt.serial]: [SECRET_SERIAL_123456]"
        echo "[ro.syu.platform]: [MOCK_UIS]"
      else
        echo "MOCK_VAL_aa:bb:cc:dd:ee:ff_192.168.1.55"
      fi
      ;;
    pm)
      if [[ "$2" == "list" ]]; then
        echo "package:/system/priv-app/MockSys/MockSys.apk=com.android.systemui"
      elif [[ "$2" == "path" ]]; then
        echo "package:/system/priv-app/MockSys/MockSys.apk"
      fi
      ;;
    pidof) echo "1234" ;;
    ps) echo "u0_a99 1234 1 0 0 S com.example.harmless" ;;
    dumpsys)
      echo "versionName=1.0 stopped=false dat=content://private/user@example.com ssid=MyPrivateHomeWifi"
      echo "Recent #0: TaskRecord{123} affinity=com.example.harmless"
      ;;
    date) echo "12-28 01:00:00.000" ;;
    logcat)
      echo "12-28 01:00:01.000 I/ActivityManager: Force stopping com.example.harmless dat=https://secret.local/token=abc1234567890abcdef"
      ;;
  esac
  exit 0
fi
if [[ "$1" == "-s" && "$3" == "pull" ]]; then
  echo "MOCK_APK_BYTES" > "$5"
  exit 0
fi
'

OUT5="$TMP_DIR/out5"
ADB_BIN="$TMP_DIR/adb_mock_ok" "$COLLECT_SCRIPT" --non-interactive --test-pkgs "com.example.harmless" --out-dir "$OUT5" >/dev/null
rc=$?
assert_exit "mock_readonly_collection_succeeds" 0 "$rc"

# Verify ZERO mutating commands were issued to mock adb
if grep -iE 'am (kill|force-stop|broadcast|start)|pm (clear|disable|uninstall)|tcpip|connect|root' "$CMD_LOG" >/dev/null 2>&1; then
  echo "[FAIL] mutating_or_unsafe_adb_command_detected" >&2
  FAIL=$((FAIL + 1))
else
  echo "[PASS] zero_mutating_adb_commands_issued"
  PASS=$((PASS + 1))
fi

# Verify PII redaction worked on MAC, IP, email, SSID, and secret serial prop
DIAG_DIR="$(find "$OUT5" -maxdepth 1 -type d -name 'fyt-adb-diag-*' | head -n 1)"
if grep -rnE 'aa:bb:cc:dd:ee:ff|192\.168\.1\.55|user@example\.com|MyPrivateHomeWifi|SECRET_SERIAL_123456' "$DIAG_DIR" >/dev/null 2>&1; then
  echo "[FAIL] pii_redaction_leaked_sensitive_fixture" >&2
  FAIL=$((FAIL + 1))
else
  echo "[PASS] pii_redaction_stripped_mac_ip_email_ssid_serial"
  PASS=$((PASS + 1))
fi

# 6. Verify OEM APK pull helper refuses /data/data paths
make_mock_adb "$TMP_DIR/adb_badpath" '
if [[ "$1" == "devices" ]]; then printf "List of devices attached\nMOCKDEV1\tdevice\n"; exit 0; fi
if [[ "$3" == "shell" && "$4" == "pm" && "$5" == "path" ]]; then echo "package:/data/data/com.evil/secret.db"; exit 0; fi
'
set +e
ADB_BIN="$TMP_DIR/adb_badpath" "$PULL_SCRIPT" --package com.evil.pkg --yes-for-test --out-dir "$TMP_DIR/out6" >/dev/null 2>&1
rc=$?
set -e
assert_exit "pull_apk_blocks_non_apk_or_data_path" 18 "$rc"

# 7. Verify OEM APK pull helper succeeds on valid read-only APK path and writes sha256 metadata
ADB_BIN="$TMP_DIR/adb_mock_ok" "$PULL_SCRIPT" --package com.android.systemui --yes-for-test --out-dir "$TMP_DIR/out7" >/dev/null
rc=$?
assert_exit "pull_apk_valid_path_writes_metadata" 0 "$rc"
if grep -q 'sha256=' "$TMP_DIR/out7"/com.android.systemui_*/metadata.txt; then
  echo "[PASS] pull_apk_recorded_sha256"
  PASS=$((PASS + 1))
else
  echo "[FAIL] pull_apk_missing_sha256" >&2
  FAIL=$((FAIL + 1))
fi

echo ""
echo "=== Script Self-Test Summary (MOCK FIXTURES ONLY): PASS=$PASS FAIL=$FAIL ==="
[[ "$FAIL" -eq 0 ]]
