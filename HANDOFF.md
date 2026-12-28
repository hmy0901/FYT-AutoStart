# FYT-AutoStart v1.3.0-beta.3 交接文件（HANDOFF）

> **目前階段狀態：`第一階段已完成，已依使用者明確授權發布「實車診斷專用 Prerelease (v1.3.0-beta.2.diag.1)」供車機直接下載，並停止於「等待使用者 FYT L6315 實車診斷」`。**
> - **尚未發布正式 `v1.3.0-beta.3`**：正式 `v1.3.0-beta.3` 仍須等待實車診斷完成與原廠清理功能開發驗收。
> - `main`（`cecbca7` / `v1.2.3`，`versionCode=6`，GitHub `/releases/latest`）、`v1.3.0-beta.1`（`24bbec9`，`versionCode=7`）與 `v1.3.0-beta.2`（`bd81f11`，`versionCode=8`）均**完全維持原狀未異動**。

---

## 1. 分支、基準與已發布之診斷專用 Prerelease

| 項目 | 資訊 |
|---|---|
| Repository | `https://github.com/hmy0901/FYT-AutoStart` |
| 開發分支 | `dev/v1.3.0-beta.3`（自 `v1.3.0-beta.2` @ `bd81f11` 接續） |
| 診斷專用 Prerelease Tag / Commit | `v1.3.0-beta.2.diag.1` @ `4f30a08`（`prerelease=true`, `draft=false`） |
| GitHub Prerelease 頁面 | `https://github.com/hmy0901/FYT-AutoStart/releases/tag/v1.3.0-beta.2.diag.1` |
| **APK 直接下載連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.1/FYT-AutoStart-v1.3.0-beta.2.diag.1.apk` |
| **SHA-256 校驗檔連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.1/FYT-AutoStart-v1.3.0-beta.2.diag.1.apk.sha256` |
| 版本號（可覆蓋 `beta.2`） | `versionName = "1.3.0-beta.2.diag.1"`、`versionCode = 9`（未來正式 `v1.3.0-beta.3` 將以 `versionCode >= 10` 原地升級） |
| **本機原簽章候選 APK 路徑** | `/data/Antigravity/FYT-AutoStart/releases/candidates/FYT-AutoStart-v1.3.0-beta.2.diag.1-local-candidate.apk`（與 GitHub 上傳檔位元組完全一致） |
| **APK 大小與檔案 SHA-256** | `5,027,638` bytes｜`f08833d8144b52ac2e2344a6cd24287482b2a8374755f73252a16df580c4f1c9` |
| **簽章憑證 SHA-256（與官方正式版完全一致）** | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2） |
| **OTA 推送防護查核** | 1. 正式版使用者（Beta 開關預設 OFF）：完全不受影響。<br>2. 既有已裝 `v1.3.0-beta.1`/`beta.2` 且開啟 Beta 者：因舊版 `GitHubUpdateManager` 尚未內建 `.diag.` 過濾規則，檢查更新時會見到此版本（Release Notes 頂端已加註實車診斷專用警告，建議無需診斷者暫緩升級）。<br>3. `dev/v1.3.0-beta.3` 後續提交已於 `GitHubUpdateManager` 新增 `isDiagnosticOnlyVersion()` 與 `.diag.` 資產過濾，未來 `v1.3.0-beta.3` 起一般 Beta 使用者將永不自動收到診斷專用版。 |
| 原始簽章金鑰位置 | `/home/mikeyuan/.fyt-autostart-signing/fyt_autostart.jks`（`700`/`600`，沿用本機未追蹤 `signing.properties`） |

---

## 2. 第一階段已完成項目（含真實驗證證據）

1. **FYT 原廠清理研究與證據矩陣**：[reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md](reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md)（查核本專案、`YuaLauncher` 唯讀文件、Android 官方權限與公開社群線索；所有缺實車證據項目均填「未知」，不盲猜原廠廣播）。
2. **既有可確認缺陷修正與誠實成效分列**：
   - `CleanupMode` / `CleanupCapabilityEvaluator` / `CleanupEngine`：分開統計 **RECENTS 任務移除確認數** 與 **PROCESS 程序回收確認數**，新增 `FYT_OEM` 狀態評估（未驗證時停用不可選、絕不盲發未證實 Intent）。
   - `ShizukuCleanupBackend`：修正清理前原無 PID 誤計為 `PROCESS_GONE_CONFIRMED` 之缺陷，改區分 `SKIPPED_NOT_RUNNING` 與 `PROCESS_RESTARTED_OBSERVED`。
   - `RecentsCleanupAccessibilityService`：修正 `getRootInActiveWindow() == null` 時誤報卡片移除成功之缺陷，改三態確認；既有 `AssistTriggerAccessibilityService`（Gemini 語音、`canRetrieveWindowContent="false"`）零改動。
   - `FytOemEnvironmentInspector`：純公開 Android API 唯讀檢驗器（不採信一般安裝之假 `com.syu.*` 套件，並去除指紋中之 MAC／長十六進位識別碼）。
3. **App 內建「FYT 原廠清理診斷」工作流**：
   - `FytCleanupDiagnosticSession` + `FytDiagnosticManager` + `dialog_fyt_diagnostics.xml`：同步 `commit()` 保存前測（即使原廠清理殺掉本 App，重開後可自動接續並記錄 PID 變化），記錄 `FLAG_STOPPED` 前後變化、選用限時套件事件、同條件 App 對照，並支援預覽、匯出 JSON（`fyt_oem_diag_v1`）與繁中摘要 `.txt` 及清除。
4. **選用唯讀 ADB 診斷工具與指引**：
   - `tools/fyt-diagnostics/`：`collect_fyt_cleanup_diag.sh`（Linux/macOS）、`collect_fyt_cleanup_diag.ps1`（Windows）、`pull_fyt_oem_apk.sh`（須輸入 `YES` 同意且僅允許 `.apk` 路徑）、`test_diag_scripts.sh`（模擬 stub 自測 **10/10 PASS**）。
   - 使用者收集步驟與可複製回報範本：[reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md](reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)。
5. **測試、Lint 與 API 29 視覺複驗**：
   - 單元測試 **46/46 PASS**（保留全部 35 項基準測試 + 11 項新增測試）；`:app:lintDebug` 與 `:app:lintVitalRelease` 均為 **0 錯誤**。
   - Android 10（API 29）軟體模擬器實拍 11 張真機截圖（`reports/screenshots/beta.3/`，詳見 [reports/UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)），並實測 `v1.3.0-beta.2` (code 8) → `v1.3.0-beta.2.diag.1` (code 9) 免解除安裝原地覆蓋升級與啟動零崩潰、零 `WindowLeaked`。

---

## 3. 等待使用者實車診斷（最少步驟與提供方式）

請使用者於**車輛完全停妥、安全無倒車介面**狀態下操作（詳見 [reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md](reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)）：
1. 自本機取得候選 APK：`releases/candidates/FYT-AutoStart-v1.3.0-beta.2.diag.1-local-candidate.apk`（傳至車機直接覆蓋安裝，不需解除安裝 `beta.2`）。
2. 先手動開啟 2–3 個無害普通 App（如計算機、時鐘、瀏覽器；勿選導航／電話／音樂／原廠服務），回桌面後開啟 `FYT AutoStart` → 點 **「FYT 原廠診斷」** → 選取那 2–3 個 App → 點 **「開始紀錄」**。
3. 前往車機原廠清理畫面，**手動點一次原廠一鍵清理按鈕**，再回 `FYT AutoStart`（若被原廠殺掉，重開後點「繼續 FYT 診斷」即可自動銜接前測）→ 點 **「完成原廠清理」**。
4. （建議）重開相同 2–3 個 App，點 **「執行同條件 App 對照」** → **「完成對照紀錄」**。
5. 點 **「檢視內容」** 確認無個資後，匯出 **`FYT-OEM-Diag-YYYYMMDD-HHmm.json`** 與 **`.txt`**（及選用：不含個資的按鈕位置／最近任務前後截圖，或以 `tools/fyt-diagnostics/` 唯讀 ADB 產出之 `local-fyt-private/fyt-adb-diag-*/` 目錄），提供給 AGY 即可進入第二階段。

---

## 4. 下次接續步驟（第二階段 → 第三階段發布 Gate）

### 收到實車診斷檔案後的接續流程（第二階段）
1. 將使用者提供之 `FYT-OEM-Diag-*.json` / `.txt`（及可選之去識別 ADB 報告與使用者同意唯讀提供之單一原廠 APK）存放於已 `.gitignore` 的 `local-fyt-private/`（**絕不提交公開 GitHub**）。
2. 解析報告並更新 `reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md`：
   - 確認原廠一鍵清理對測試 App 的真實 RECENTS / PROCESS / FORCE_STOP 分開效果，以及是否終止 `com.fyt.autostart`。
   - 識別原廠清理按鈕所屬套件與元件；若有合法唯讀原廠 APK，以 `aapt2` / `jadx` 僅檢查 Manifest、`exported`、`protectionLevel`、按鈕 handler 與保護名單。
3. **依證據實作（絕不猜測、不繞權限）**：
   - 若存在合法第三方可調用且保護策略可證實安全之 OEM 公開介面 → 實作 `FytOemCleanupBackend` 並打包新本地候選 APK（如 `versionCode = 10`, `1.3.0-beta.2.rc.1`）供實車 A/C/D 組驗收。
   - 若原廠僅限 `android.uid.system` / `FORCE_STOP_PACKAGES` 且無法安全自動執行 → 評估安全停車手動無障礙之可行性或誠實回報平台限制，等待使用者決策。

### 正式 `v1.3.0-beta.3` GitHub Prerelease 發布 Gate（全部滿足才可發布）
- [ ] 已以第一手證據確認 FYT L6315 原廠清理合法介面／安全操作與保護範圍
- [ ] 實體 FYT L6315 提供可追溯之 A/B/C/D/E 前後對照證據，且達到所宣稱之 RECENTS / PROCESS 成效（若僅部分有效須先停下回報差距）
- [ ] 全車關鍵能力（原廠桌面、CAN Bus、倒車影像、方控、音訊、藍牙、Wi-Fi、導航、Gemini）零破壞、原有功能回歸通過
- [ ] 單元測試、Lint、UI 視覺複驗與正式簽章驗證全數通過，且最終 `v1.3.0-beta.3` 的 `versionCode` 高於所有已發出本機候選版（`>= 10`）
- [ ] 發布時僅建 `v1.3.0-beta.3` Tag 與 `prerelease=true` GitHub Release（`main` 與 `/releases/latest` 維持 `v1.2.3` 不變）
