# FYT 原廠清理唯讀 ADB 診斷工具（選用）

> **免裝 ADB 優先**：若車機沒有開啟 ADB 或不方便接電腦，請直接使用 **FYT-AutoStart 候選版 App 內建的「FYT 原廠清理診斷」** 即可完成多數資料收集，無需使用本目錄腳本。

## 安全保證
- 所有腳本均為 **純唯讀**，不會呼叫 `am kill`、`am force-stop`、`am broadcast`、`pm clear` 或任何系統修改指令。
- 不掃描區網、不開啟無線 ADB（`adb tcpip`）、不自動配對、不提升 `adb root`。
- 遇到未授權（`unauthorized`）、離線（`offline`）或多台裝置會主動中止並提示。
- 所有輸出預設寫入已 `.gitignore` 的 `local-fyt-private/` 目錄，並於本機先套用隱私遮罩（MAC、IP、Email、SSID、URI 參數與長十六進位識別碼）。

## 檔案列表
- `collect_fyt_cleanup_diag.sh`：Debian / Linux / macOS 互動式唯讀診斷收集腳本
- `collect_fyt_cleanup_diag.ps1`：Windows PowerShell 互動式唯讀診斷收集腳本
- `pull_fyt_oem_apk.sh`：經使用者明確輸入 `YES` 同意後，唯讀拉取**單一指定原廠套件 APK** 的輔助腳本（絕不拉取 `/data/data` 或私鑰）
- `test_diag_scripts.sh`：使用本機模擬 stub 驗證腳本錯誤處理、唯讀性與去識別邏輯之自測（**非實車資料**）

詳細操作步驟請見 [reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md](../../reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)。
