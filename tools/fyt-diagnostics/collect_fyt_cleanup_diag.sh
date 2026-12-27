#!/usr/bin/env bash
set -euo pipefail

# FYT-AutoStart Optional Read-Only ADB Diagnostic Collector (Debian / Linux / macOS)
#
# Strict safety invariants:
# - Uses ONLY pre-installed adb (never modifies host environment or installs tools).
# - NEVER scans LAN/subnets, NEVER enables wireless ADB, NEVER auto-pairs, NEVER runs adb root.
# - STRICTLY READ-ONLY: NEVER runs am kill, am force-stop, am broadcast, am start, or pm clear.
# - Fails cleanly on unauthorized / offline / multiple devices / timeout.
# - Redacts sensitive patterns locally and saves under gitignored local-fyt-private/.

ADB_BIN="${ADB_BIN:-adb}"
CMD_TIMEOUT_SEC="${CMD_TIMEOUT_SEC:-15}"
SERIAL=""
TEST_PKGS=""
OUT_BASE=""
NON_INTERACTIVE=0

usage() {
  cat <<'EOF'
用法：
  ./tools/fyt-diagnostics/collect_fyt_cleanup_diag.sh [選項]

選項：
  --serial <DEVICE_ID>      指定已授權的單一 ADB 裝置序號（多裝置時必填）
  --test-pkgs <p1,p2,p3>    指定 1-3 個無害普通測試 App 套件名稱（逗號分隔）
  --out-dir <DIR>           自訂輸出目錄（預設為 gitignored 之 local-fyt-private/）
  --non-interactive         僅用於自動化腳本自測（跳過手動等待鍵盤 Enter）
  -h, --help                顯示此說明

安全聲明：
  本腳本為純唯讀診斷工具，不會掃描網段、不會開啟無線 ADB、不會提升 root，
  亦不會自動執行任何清理指令。匯出前請先人工檢視所有輸出檔案。
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial) SERIAL="${2:-}"; shift 2 ;;
    --test-pkgs) TEST_PKGS="${2:-}"; shift 2 ;;
    --out-dir) OUT_BASE="${2:-}"; shift 2 ;;
    --non-interactive) NON_INTERACTIVE=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "[ERROR] 未知參數: $1" >&2; usage >&2; exit 2 ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_BASE="${OUT_BASE:-$REPO_ROOT/local-fyt-private}"

if ! command -v "$ADB_BIN" >/dev/null 2>&1; then
  echo "[ERROR] 找不到 adb 指令（ADB_BIN=$ADB_BIN）。本腳本不會自動修改系統環境，請確認 Android Platform-Tools 已在 PATH。" >&2
  exit 10
fi

run_adb() {
  if command -v timeout >/dev/null 2>&1; then
    timeout "${CMD_TIMEOUT_SEC}s" "$ADB_BIN" "$@"
  else
    "$ADB_BIN" "$@"
  fi
}

# 1. Inspect currently connected ADB devices (NO scanning, NO connect, NO tcpip)
DEVICES_RAW="$(run_adb devices | tr -d '\r' | tail -n +2 | sed '/^[[:space:]]*$/d' || true)"

if [[ -z "$DEVICES_RAW" ]]; then
  echo "[BLOCKED] 目前沒有任何已連接的 ADB 裝置。" >&2
  echo "          請先以合法方式連接您的車機並確認 USB/ADB 偵錯已由您本人授權，再重新執行。" >&2
  exit 11
fi

ONLINE_DEVICES=()
UNAUTH_DEVICES=()
OFFLINE_DEVICES=()

while IFS= read -r line; do
  dev_id="$(awk '{print $1}' <<<"$line")"
  dev_state="$(awk '{print $2}' <<<"$line")"
  case "$dev_state" in
    device) ONLINE_DEVICES+=("$dev_id") ;;
    unauthorized) UNAUTH_DEVICES+=("$dev_id") ;;
    offline) OFFLINE_DEVICES+=("$dev_id") ;;
  esac
done <<<"$DEVICES_RAW"

if [[ -n "$SERIAL" ]]; then
  for u in "${UNAUTH_DEVICES[@]:-}"; do
    if [[ "$u" == "$SERIAL" ]]; then
      echo "[BLOCKED] 裝置 $SERIAL 狀態為 unauthorized。請於車機螢幕點擊「允許 USB 偵錯」後重新執行。" >&2
      exit 12
    fi
  done
  for o in "${OFFLINE_DEVICES[@]:-}"; do
    if [[ "$o" == "$SERIAL" ]]; then
      echo "[BLOCKED] 裝置 $SERIAL 目前為 offline。請重新插拔或確認連線後再試。" >&2
      exit 13
    fi
  done
  FOUND=0
  for d in "${ONLINE_DEVICES[@]:-}"; do
    [[ "$d" == "$SERIAL" ]] && FOUND=1
  done
  if [[ "$FOUND" -ne 1 ]]; then
    echo "[BLOCKED] 指定的裝置序號 $SERIAL 不在已授權線上清單中。" >&2
    exit 14
  fi
else
  if [[ ${#ONLINE_DEVICES[@]} -eq 0 ]]; then
    if [[ ${#UNAUTH_DEVICES[@]} -gt 0 ]]; then
      echo "[BLOCKED] 偵測到未授權（unauthorized）裝置：${UNAUTH_DEVICES[*]}。請先在裝置螢幕核准授權後重試。" >&2
      exit 12
    fi
    if [[ ${#OFFLINE_DEVICES[@]} -gt 0 ]]; then
      echo "[BLOCKED] 偵測到離線（offline）裝置：${OFFLINE_DEVICES[*]}。請排除連線問題後重試。" >&2
      exit 13
    fi
    echo "[BLOCKED] 找不到可用的已授權 ADB 裝置。" >&2
    exit 11
  fi
  if [[ ${#ONLINE_DEVICES[@]} -gt 1 ]]; then
    echo "[BLOCKED] 偵測到多台線上 ADB 裝置，為確保安全本腳本不會自行猜測目標：" >&2
    printf '  - %s\n' "${ONLINE_DEVICES[@]}" >&2
    echo "請以 --serial <DEVICE_ID> 明確指定目標裝置後重試。" >&2
    exit 15
  fi
  SERIAL="${ONLINE_DEVICES[0]}"
fi

# Strict validation for test package names (reject shell metacharacters)
VALID_PKGS=()
if [[ -n "$TEST_PKGS" ]]; then
  IFS=',' read -r -a RAW_PKGS <<<"$TEST_PKGS"
  for p in "${RAW_PKGS[@]}"; do
    p_trim="$(echo "$p" | tr -d '[:space:]')"
    [[ -z "$p_trim" ]] && continue
    if [[ ! "$p_trim" =~ ^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$ ]]; then
      echo "[ERROR] 不合法的套件名稱格式（已拒絕）：$p_trim" >&2
      exit 16
    fi
    VALID_PKGS+=("$p_trim")
  done
fi

sanitize_stream() {
  # Local privacy redaction: redact MAC, IPv4, email, long serial/hex IDs, and intent URI data strings
  sed -E \
    -e 's/([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}/<REDACTED_MAC>/g' \
    -e 's/(^|[^0-9])([0-9]{1,3}\.){3}[0-9]{1,3}([^0-9]|$)/\1<REDACTED_IP>\3/g' \
    -e 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/<REDACTED_EMAIL>/g' \
    -e 's/(dat|uri|extra|extras|ssid|SSID|password|token|secret)=[^] ,}]+/\1=<REDACTED>/g' \
    -e 's/[0-9A-Fa-f]{16,}/<REDACTED_HEX>/g'
}

adb_shell_ro() {
  run_adb -s "$SERIAL" shell "$@" 2>&1 | tr -d '\r' | sanitize_stream || true
}

TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="$OUT_BASE/fyt-adb-diag-$TIMESTAMP"
mkdir -p "$OUT_DIR"
chmod 700 "$OUT_DIR" || true

echo "[INFO] 目標裝置：$SERIAL（唯讀模式）"
echo "[INFO] 輸出目錄：$OUT_DIR（位於 gitignored 私有目錄）"

# 2. Collect whitelisted ROM & device properties (no serialno, no IMEI, no Wi-Fi MAC)
PROP_KEYS=(
  ro.build.version.release
  ro.build.version.sdk
  ro.build.version.security_patch
  ro.product.manufacturer
  ro.product.brand
  ro.product.model
  ro.product.device
  ro.product.board
  ro.product.name
  ro.hardware
  ro.build.display.id
  ro.build.fingerprint
  ro.build.type
  ro.build.tags
  ro.product.cpu.abilist
)

{
  echo "# Whitelisted ROM / Device Properties (Sanitized)"
  echo "collected_at_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  for k in "${PROP_KEYS[@]}"; do
    v="$(adb_shell_ro getprop "$k" | head -n 1)"
    echo "${k}=${v}"
  done
  echo ""
  echo "# Filtered FYT / SYU non-secret properties (getprop | grep -iE 'fyt|syu' excluding serial/mac/key/token)"
  adb_shell_ro getprop | grep -iE '^\[(ro|sys|persist)\.(fyt|syu)\.' | grep -viE 'serial|mac|imei|token|key|pass|wifi|bt\.addr' | head -n 80 || true
} > "$OUT_DIR/01_rom_props.txt"

# 3. Collect OEM / SystemUI / Launcher / FYT package list (names & paths only, read-only)
{
  echo "# Relevant OEM / SystemUI / Launcher / FYT-AutoStart packages"
  adb_shell_ro pm list packages -f | grep -iE 'com\.syu\.|com\.fyt\.|systemui|launcher|com\.sprd\.|com\.unisoc\.|com\.android\.quickstep' | head -n 120 || true
} > "$OUT_DIR/02_oem_packages.txt"

# 4. Snapshot helper for before/after comparison (strictly limited to selected test apps + recents task headers)
capture_snapshot() {
  local phase_name="$1"
  local out_file="$2"
  {
    echo "=== SNAPSHOT: ${phase_name} ($(date -u +%Y-%m-%dT%H:%M:%SZ)) ==="
    echo ""
    echo "--- FYT-AutoStart PID ---"
    echo "com.fyt.autostart pidof: $(adb_shell_ro pidof com.fyt.autostart | head -n 1)"
    echo "com.fyt.autostart.debug pidof: $(adb_shell_ro pidof com.fyt.autostart.debug | head -n 1)"
    echo ""
    echo "--- Selected Test Apps: PID & Package stopped flag ---"
    if [[ ${#VALID_PKGS[@]} -eq 0 ]]; then
      echo "(未指定 --test-pkgs；僅收集通用摘要)"
    else
      for pkg in "${VALID_PKGS[@]}"; do
        echo "[PKG] $pkg"
        echo "  pidof: $(adb_shell_ro pidof "$pkg" | head -n 1)"
        echo "  ps: $(adb_shell_ro ps -A | grep -F "$pkg" | head -n 5 || true)"
        echo "  stopped_state:"
        adb_shell_ro dumpsys package "$pkg" | grep -iE 'versionName=|versionCode=|pkgFlags=|stopped=|launched=' | head -n 10 || true
      done
    fi
    echo ""
    echo "--- Recent Tasks Summary (Filtered headers only; no intent data/URIs) ---"
    adb_shell_ro dumpsys activity recents | grep -E 'Recent #|TaskRecord|affinity=|baseActivity=|realActivity=|origActivity=|numActivities=|lastActiveTime=' | head -n 120 || true
    echo ""
    echo "--- Focused Activity / Window (Header only) ---"
    adb_shell_ro dumpsys activity activities | grep -E 'mResumedActivity|mFocusedApp|ResumedActivity' | head -n 20 || true
  } > "$out_file"
}

if [[ "$NON_INTERACTIVE" -eq 0 ]]; then
  echo ""
  echo "步驟 A：請確認車輛已完全停妥，並已開啟您要測試的 2–3 個無害普通 App。"
  read -r -p "準備好收集【原廠清理前】快照後，請按 Enter..."
fi

LOG_START_TIME="$(adb_shell_ro date '+%m-%d %H:%M:%S.000' | head -n 1)"
capture_snapshot "BEFORE_OEM_CLEANUP" "$OUT_DIR/03_before_oem_cleanup.txt"
echo "[OK] 已保存前測快照：03_before_oem_cleanup.txt"

if [[ "$NON_INTERACTIVE" -eq 0 ]]; then
  echo ""
  echo "步驟 B：請現在親自到車機畫面，手動點擊一次「原廠一鍵清理」按鈕。"
  echo "        （本腳本絕不會替您發送任何清理指令）"
  read -r -p "手動按完原廠清理按鈕並等待約 2 秒後，請按 Enter 收集【原廠清理後】快照..."
fi

capture_snapshot "AFTER_OEM_CLEANUP" "$OUT_DIR/04_after_oem_cleanup.txt"
echo "[OK] 已保存後測快照：04_after_oem_cleanup.txt"

# 5. Collect time-bounded, tag-filtered, locally redacted logcat covering the manual OEM cleanup window
{
  echo "# Bounded & Filtered Logcat (since: ${LOG_START_TIME:-unknown})"
  if [[ -n "$LOG_START_TIME" ]]; then
    adb_shell_ro logcat -d -v time -T "$LOG_START_TIME" \
      | grep -iE 'ActivityManager|ActivityTaskManager|WindowManager|SystemUI|Recents|syu|fyt|AutoStart|Force stopping|Killing |removeTask|clearAll' \
      | head -n 300 || true
  else
    adb_shell_ro logcat -d -v time -t 200 \
      | grep -iE 'ActivityManager|ActivityTaskManager|WindowManager|SystemUI|Recents|syu|fyt|AutoStart|Force stopping|Killing |removeTask|clearAll' \
      | head -n 300 || true
  fi
} > "$OUT_DIR/05_filtered_logcat.txt"

# 6. Build JSON metadata index
cat > "$OUT_DIR/manifest.json" <<EOF
{
  "schemaVersion": "fyt_adb_diag_v1",
  "collectedAtUtc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "mode": "read_only_adb",
  "testPackages": [$(printf '"%s",' "${VALID_PKGS[@]:-}" | sed 's/,$//; s/^""$//')],
  "files": [
    "01_rom_props.txt",
    "02_oem_packages.txt",
    "03_before_oem_cleanup.txt",
    "04_after_oem_cleanup.txt",
    "05_filtered_logcat.txt"
  ],
  "privacyNotice": "Locally filtered and redacted. User must inspect all files before sharing; never commit raw captures or OEM APKs to GitHub."
}
EOF

echo ""
echo "[DONE] 唯讀診斷資料收集完成！"
echo "       目錄：$OUT_DIR"
echo "       重要提醒：提供給 AGY 前，請先開啟上述 5 個文字檔確認無個人隱私資訊。"
