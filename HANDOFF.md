# FYT-AutoStart v1.3.0-beta.3 交接文件（HANDOFF）

> **目前階段狀態：`第二階段已完成實車證據分析、保護名單加固、4 類證據模型、持久化安全檢查點與免電腦最近任務結構掃描，並依使用者授權發布實車診斷候選 Prerelease (v1.3.0-beta.2.diag.2，versionCode = 10)`。**
> - **尚未發布正式 `v1.3.0-beta.3`**：因實體車機尚未證實「保護自身且安全有效」之清理後端及第 8.3 節完整實車 gate，正式 `v1.3.0-beta.3`（未來將採 `versionCode >= 11`）維持暫緩。
> - **`main`（`cecbca7` / `v1.2.3`，`versionCode=6`，GitHub `/releases/latest`）與既有 `v1.3.0-beta.1`（`24bbec9`）、`v1.3.0-beta.2`（`bd81f11`）、`v1.3.0-beta.2.diag.1`（`4f30a08`）均維持原狀完全未動。**

---

## 1. 分支、基準與最新診斷候選 Prerelease（`v1.3.0-beta.2.diag.2`）

| 項目 | 資訊 |
|---|---|
| Repository | `https://github.com/hmy0901/FYT-AutoStart` |
| 開發分支 | `dev/v1.3.0-beta.3` |
| 最新診斷候選 Tag | `v1.3.0-beta.2.diag.2`（`prerelease=true`, `draft=false`） |
| GitHub Prerelease 頁面 | `https://github.com/hmy0901/FYT-AutoStart/releases/tag/v1.3.0-beta.2.diag.2` |
| **APK 直接下載連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.2/FYT-AutoStart-v1.3.0-beta.2.diag.2.apk` |
| **SHA-256 校驗檔連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.2/FYT-AutoStart-v1.3.0-beta.2.diag.2.apk.sha256` |
| 版本號（可原地覆蓋 `beta.2` 與 `diag.1`） | `versionName = "1.3.0-beta.2.diag.2"`、`versionCode = 10`（後續正式 `v1.3.0-beta.3` 將用 `versionCode >= 11`） |
| **本機原簽章候選 APK 路徑** | `/data/Antigravity/FYT-AutoStart/releases/candidates/FYT-AutoStart-v1.3.0-beta.2.diag.2-local-candidate.apk`（與 GitHub 上傳檔位元組完全一致） |
| **APK 大小與檔案 SHA-256** | `5,041,382` bytes｜`f71310db6af67fd502384a6d3aab9dfea6b8fe6ac729b9722a944aa43dcae295` |
| **簽章憑證 SHA-256（與官方正式版完全一致）** | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2） |
| **OTA 診斷分流與舊版誠實揭露** | 1. 正式版使用者（Beta 開關預設 OFF）：完全不受影響。<br>2. `diag.2` 及未來新版（含 `71c82ed` `isDiagnosticOnlyVersion()` 過濾）：一般 Beta 頻道永不自動推播 `.diag.`/`-diag` 版本，且 `diag.2` 可正常升級至未來正式 `v1.3.0-beta.3`。<br>3. **舊版限制揭露**：已出版之舊 APK（`beta.1` / `beta.2` / `diag.1`）不含新版過濾邏輯，無法回溯修改；開啟 Beta 通知之舊版裝置可能看到此 Prerelease，已於 Release Notes 頂端清楚警告並建議非診斷測試者勿裝或暫關閉自動下載安裝。 |
| 原始簽章金鑰位置 | `/home/mikeyuan/.fyt-autostart-signing/fyt_autostart.jks`（`700`/`600`，沿用未追蹤 `signing.properties`） |

---

## 2. 第一手實車證據摘要（多輪接續基準，勿重複要求）

- **會話來源**：`fytdiag-1798440212263`（2026-12-28，JSON + TXT 為同一會話）。
- **實車 ROM**：`SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys`（API 29、`hasAutomotiveFeature=false`、`hasSystemSyuMs=true`、`com.syu.ms` v26.0817、59 OEM 系統套件）。
- **組別 A（原廠最近任務「全部清除」）**：前景 `com.android.launcher3` → 測試 App `com.metrolist.music` 與 `tw.com.ainvest.outpack` 均 **`FLAG_STOPPED: false → true`**、卡片全消且重開冷啟動；但 **`com.fyt.autostart` 自身 PID `7438 → 8983` 遭終止重啟** → **自動化「全部清除」永久禁止**。
- **組別 B（`native_bg`）**：22 筆 `REQUEST_SENT_UNVERIFIED`、209 排除、208ms；兩測試 App 皆 `FLAG_STOPPED: false → false`、卡片未消 → **已確認不等效原廠清理**；同時發現並已於 `diag.2` 修補 3 個待保護套件（`com.google.android.apps.googleassistant`、`com.fvsm.camera`、`com.google.android.verifier`）及 `com.fyt.darkmode`。
- **實車實際相簿**：`app.morphe.android.apps.photos`（Morphe 相簿）。
- **尚未實測之關鍵合法路徑**：`RecentsA11y`（`com.android.launcher3` 逐卡移除）與選用 `Shizuku` 於 `fytdiag-1798440212263` 均為 `false`，尚未實測。

---

## 3. 第二階段已完成項目與驗證證據

1. **深度研究與矩陣更新**：[reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md](reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md)
2. **核心程式安全補強與新能力**：
   - `BackgroundCleanupPolicy.java`：新增實車關鍵保護（`googleassistant`、`com.fvsm.*`/`camera`、`verifier`、`com.fyt.darkmode`）。
   - `CleanupMode.java` & `FytOemEnvironmentInspector.java` & `CleanupCapabilityEvaluator.java`：4 類分開證據模型（RECENTS / PROCESS / `FLAG_STOPPED` / `USER_OBSERVED`）與 `SELF_PRESERVATION_UNVERIFIED` 保護鎖。
   - `LaunchSequenceCheckpoint.java` + `SequentialLaunchService.java` + `MainActivity.java` + `LaunchManagerFragment.java`：同步 `commit()` 持久化安全檢查點與首頁恢復卡片（絕不繞過 `force-stop`、絕不自動重跑清理、跳過不確定非冪等媒體鍵）。
   - `RecentsCleanupAccessibilityService.java` + `FytCleanupDiagnosticSession.java` + `FytDiagnosticManager.java`：Android 10 Quickstep 多視窗（`getWindows()`）逐卡移除強化、硬阻擋「全部清除」（文字＋viewId）、逐卡 `FLAG_STOPPED` 與 `ownPid` 紀錄，以及**免電腦單次唯讀去識別最近任務結構掃描**。
3. **驗證全數 PASS**：
   - 單元測試：**60/60 PASS**（保留既有 47 項 + 新增 13 項）。
   - Lint：`:app:lintDebug` 與 `:app:lintVitalRelease` 均 **0 錯誤**。
   - ADB 唯讀腳本自測：**10/10 PASS**（模擬 stub）。
   - API 29 模擬器實測：`diag.1` (9) → `diag.2` (10) 免解除安裝覆蓋安裝成功、實拍 6 張第二階段截圖（[reports/UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)）、修正文案重複問題並複驗通過、Logcat `ZERO_CRASHES_AND_ZERO_LEAKS`。

---

## 4. 使用者下一步最小實車補測（免電腦約 90 秒）

詳見 [reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md](reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)：
1. 直接於車機下載覆蓋安裝 `v1.3.0-beta.2.diag.2`（code 10，保留原設定）。
2. 停妥車輛，開啟獨立 **`FYT 最近任務清理輔助`**（獨立於 Gemini 語音），開啟 2 個無害測試 App 後回 AutoStart。
3. 至「FYT 原廠診斷」點 **「掃描原廠最近任務結構（唯讀）」**（免電腦、零點擊、零個資）。
4. 切換至「最近使用任務清理（免 Root、獨立無障礙）」，先點「預覽目標」確認保護無誤，再按一次 **「測試清理」** 觀察卡片是否逐張移除、自身是否存活、`FLAG_STOPPED` 是否轉變。
5. 匯出 `FYT-OEM-Diag-*.json`/`.txt` 與「查看啟動診斷」文字檔回傳給 AGY（若有 PC / ADB 且願意進一步查核原廠是否有白名單保護 API，可選用 `./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package com.android.launcher3` 留存於本機私有目錄）。

---

## 5. 下階段接續決策與正式 `v1.3.0-beta.3` 發布 Gate

- **決策分支**：
  - 若 `diag.2` 回報確認 `com.android.launcher3` 逐卡移除可安全移除目標卡片且不終止 `com.fyt.autostart`（或進一步證實合法原廠白名單介面）→ 進入實車多輪對照與 Morphe 相簿四組對照。
  - 若所有合法免 Root 方案皆無法同時達成「安全保留自身與車機關鍵服務 + 等效原廠自動清理」→ 誠實說明平台邊界、保留停車手動逐卡清理／選用 Shizuku／安全重建任務改善，由使用者決定正式 `v1.3.0-beta.3` 驗收範圍。
- **正式 `v1.3.0-beta.3` 發布 Gate（全部滿足才發）**：
  - [ ] 實車確認合法安全後端之 RECENTS / PROCESS / `FLAG_STOPPED` / 自身保護成效（≥ 5 次可比較清理對照）
  - [ ] 正常自動序列冷開機 ≥ 10 次 + ACC 喚醒 ≥ 10 次實測紀錄
  - [ ] 全車關鍵能力（原廠桌面、Smart Launcher、倒車影像、CAN Bus、方控、`com.fyt.darkmode`、音訊、藍牙、Wi-Fi、導航、Gemini）零回歸
  - [ ] Morphe 相簿（`app.morphe.android.apps.photos`）四組對照統計（若未完成須於 Release Notes 明確標示相簿問題尚未證實修復）
  - [ ] 正式版 `versionCode >= 11`、原簽章驗簽、OTA 分流與 GitHub 重新下載校驗全數通過
