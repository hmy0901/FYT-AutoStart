#!/usr/bin/env bash
set -euo pipefail

# FYT-AutoStart Optional User-Consented Read-Only OEM APK Pull Helper (Debian / Linux)
#
# Strict safety & legal invariants:
# - ONLY pulls APK file(s) of a single user-specified package after explicit interactive consent.
# - NEVER pulls /data/data, private keys, tokens, preferences, or full system partitions.
# - NEVER modifies, resigns, or replaces any OEM APK on the device.
# - Saves strictly under gitignored local-fyt-private/oem-apks/ with SHA-256 and version metadata.

ADB_BIN="${ADB_BIN:-adb}"
CMD_TIMEOUT_SEC="${CMD_TIMEOUT_SEC:-30}"
SERIAL=""
TARGET_PKG=""
OUT_BASE=""
ASSUME_CONSENT=0

usage() {
  cat <<'EOF'
用法：
  ./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package <PACKAGE_NAME> [--serial <DEVICE_ID>]

說明：
  經使用者明確同意後，唯讀拉取指定原廠套件之 APK（僅供本機唯讀分析 Manifest 與公開元件）。
  絕不讀取 app data、私鑰、設定檔，且絕不提交原廠二進位檔案至公開 GitHub。
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial) SERIAL="${2:-}"; shift 2 ;;
    --package) TARGET_PKG="${2:-}"; shift 2 ;;
    --out-dir) OUT_BASE="${2:-}"; shift 2 ;;
    --yes-for-test) ASSUME_CONSENT=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "[ERROR] 未知參數: $1" >&2; usage >&2; exit 2 ;;
  esac
done

if [[ -z "$TARGET_PKG" ]]; then
  echo "[ERROR] 必須以 --package <PACKAGE_NAME> 指定單一目標原廠套件。" >&2
  exit 2
fi

if [[ ! "$TARGET_PKG" =~ ^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$ ]]; then
  echo "[ERROR] 不合法的套件名稱：$TARGET_PKG" >&2
  exit 16
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_BASE="${OUT_BASE:-$REPO_ROOT/local-fyt-private/oem-apks}"

if ! command -v "$ADB_BIN" >/dev/null 2>&1; then
  echo "[ERROR] 找不到 adb 指令（ADB_BIN=$ADB_BIN）。" >&2
  exit 10
fi

run_adb() {
  if command -v timeout >/dev/null 2>&1; then
    timeout "${CMD_TIMEOUT_SEC}s" "$ADB_BIN" "$@"
  else
    "$ADB_BIN" "$@"
  fi
}

DEVICES_RAW="$(run_adb devices | tr -d '\r' | tail -n +2 | sed '/^[[:space:]]*$/d' || true)"
ONLINE_DEVICES=()
while IFS= read -r line; do
  dev_id="$(awk '{print $1}' <<<"$line")"
  dev_state="$(awk '{print $2}' <<<"$line")"
  if [[ "$dev_state" == "device" ]]; then
    ONLINE_DEVICES+=("$dev_id")
  elif [[ -n "$SERIAL" && "$dev_id" == "$SERIAL" ]]; then
    echo "[BLOCKED] 裝置 $SERIAL 狀態為 $dev_state，無法執行。" >&2
    exit 12
  fi
done <<<"$DEVICES_RAW"

if [[ -z "$SERIAL" ]]; then
  if [[ ${#ONLINE_DEVICES[@]} -ne 1 ]]; then
    echo "[BLOCKED] 請確保僅連接 1 台已授權裝置或使用 --serial 指定目標。" >&2
    exit 15
  fi
  SERIAL="${ONLINE_DEVICES[0]}"
fi

PATHS_RAW="$(run_adb -s "$SERIAL" shell pm path "$TARGET_PKG" | tr -d '\r' | sed -n 's/^package://p')"
if [[ -z "$PATHS_RAW" ]]; then
  echo "[ERROR] 裝置上找不到套件 $TARGET_PKG 或無讀取權限。" >&2
  exit 17
fi

APK_PATHS=()
while IFS= read -r p; do
  [[ -z "$p" ]] && continue
  # Security check: ONLY allow .apk files, NEVER /data/data or arbitrary paths
  if [[ "$p" != *.apk || "$p" == *"/data/data/"* || "$p" == *".."* ]]; then
    echo "[BLOCKED] 偵測到非預期路徑（已拒絕）：$p" >&2
    exit 18
  fi
  APK_PATHS+=("$p")
done <<<"$PATHS_RAW"

echo "[INFO] 即將唯讀拉取套件 $TARGET_PKG 的以下 APK 檔案："
printf '  - %s\n' "${APK_PATHS[@]}"
echo "[INFO] 僅存於本機私有目錄（已 .gitignore），不會上傳或提交 GitHub。"

if [[ "$ASSUME_CONSENT" -ne 1 ]]; then
  read -r -p "確認您依法持有此車機並授權本機唯讀分析，請輸入 YES 繼續：" confirm
  if [[ "$confirm" != "YES" ]]; then
    echo "[CANCELLED] 使用者未確認，已安全取消。"
    exit 0
  fi
fi

TS="$(date +%Y%m%d-%H%M%S)"
DEST="$OUT_BASE/${TARGET_PKG}_${TS}"
mkdir -p "$DEST"
chmod 700 "$DEST" || true

VER_INFO="$(run_adb -s "$SERIAL" shell dumpsys package "$TARGET_PKG" | tr -d '\r' | grep -E 'versionName=|versionCode=' | head -n 4 || true)"

{
  echo "package=${TARGET_PKG}"
  echo "pulled_at_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "version_info:"
  echo "$VER_INFO"
  echo "files:"
} > "$DEST/metadata.txt"

for apk_remote in "${APK_PATHS[@]}"; do
  base_name="$(basename "$apk_remote")"
  run_adb -s "$SERIAL" pull "$apk_remote" "$DEST/$base_name"
  file_hash="$(sha256sum "$DEST/$base_name" | awk '{print $1}')"
  echo "  - remote=${apk_remote} local=${base_name} sha256=${file_hash}" >> "$DEST/metadata.txt"
done

echo "[DONE] 唯讀 APK 已安全保存於：$DEST"
echo "       切勿將此目錄提交或上傳至公開 GitHub。"
