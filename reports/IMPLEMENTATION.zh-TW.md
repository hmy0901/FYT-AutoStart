# FYT-AutoStart v1.3.0-beta.3（第一階段：診斷與基準強化）實作與驗證報告

> **階段狀態聲明**：本報告記錄 `dev/v1.3.0-beta.3` **第一階段（實車診斷準備與既有缺陷修正）** 的真實實作與驗證成果。因目前缺少實體 FYT L6315 / UIS7862 車機之原廠清理診斷資料與合法唯讀 OEM APK 證據，**尚未實作未驗證之原廠清理調用後端，亦尚未建立 `v1.3.0-beta.3` 正式 Tag 或 GitHub Prerelease**。本階段產出之原簽章本機候選 APK（`v1.3.0-beta.2.diag.1`，`versionCode = 9`）專供使用者於實車執行對照診斷，**不得宣稱已修復車機後台清理或 Google 相簿啟動問題**。

---

## 1. 版本基準與候選版號管理

| 項目 | 實際查核結果 |
|---|---|
| 專案與套件 | `com.fyt.autostart`（`/data/Antigravity/FYT-AutoStart`） |
| 正式主線（未動） | `main` @ `cecbca7`（tag `v1.2.3`，`versionCode = 6`，GitHub `/releases/latest`） |
| 上一版 Beta（未動） | tag `v1.3.0-beta.2` @ `bd81f11`（`versionCode = 8`，APK SHA-256 `49f726dac6931dc8222aa1fd61a76fb15ba890f491f188fe021fc82df6b34071`） |
| 開發分支 | `dev/v1.3.0-beta.3`（接續 `v1.3.0-beta.2`） |
| 本階段本機候選版本 | `versionName = "1.3.0-beta.2.diag.1"`、`versionCode = 9`（可原地覆蓋 `beta.2` code 8，且未來最終發布 `v1.3.0-beta.3` 使用 `versionCode >= 10` 時於 Android 版本號與 SemVer 皆可無縫原地升級） |
| 原始簽章憑證 SHA-256 | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（與 `v1.2.3` / `beta.1` / `beta.2` 完全一致） |
| SDK / 工具基準 | JDK 17、`compileSdk = 36`、`minSdk = 26`、`targetSdk = 29`、Gradle 9.9.1 / AGP 9.1.0 |

---

## 2. 本階段核心變更摘要

### 2.1 P0｜FYT 原廠清理研究、環境唯讀檢驗與誠實能力模型
- **研究報告**：建立 [reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md](FYT-OEM-CLEANUP-RESEARCH.zh-TW.md)，盤點本專案、同工作區授權車機專案（`YuaLauncher`）、Android 官方文件與公開社群線索，產出嚴格證據導向之候選介面矩陣，所有無實車證據欄位一律填「未知」，明確禁止盲猜或呼叫未證實之原廠 Broadcast。
- **`FytOemEnvironmentInspector.java`**：純公開 Android SDK（`Build` + `PackageManager`）唯讀檢驗器，零隱藏 API 反射；不因一般套件名含 `fyt`/`syu` 就盲認為官方，僅檢查系統級旗標（`FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP`）；內建 `sanitizeBuildFingerprint()` 去除可能含有的 MAC／長十六進位裝置唯一識別。
- **`CleanupMode.java` & `CleanupCapabilityEvaluator.java` & `CleanupEngine.java`**：
  - 新增 `CleanupMode.FYT_OEM` 模式與完整狀態分類（`NOT_FOUND`、`COMPATIBLE_UNVERIFIED`、`CONNECTED`、`VERIFIED`、`DENIED`、`UNKNOWN_ROM`、`OEM_INTERFACE_NOT_VERIFIED`、`OEM_SCOPE_UNSAFE`、`FORCE_STOP_CONFIRMED`、`PROCESS_RESTARTED_OBSERVED`、`SKIPPED_NOT_RUNNING`）。
  - **嚴格分開計數**：`CleanupResult` 新增 `sessionId`、`requestedEffect`、`confirmedTaskRemovedCount`（RECENTS）、`confirmedProcessGoneCount`（PROCESS）、`restartedProcessCount` 與 `beforeAfterEvidence`，禁止以單一綠燈概括所有清理成效。
  - **安全門檻**：第一階段不註冊任何未驗證之 `FYT_OEM` 執行後端；若請求 `fyt_oem`，能力評估器回傳 `OEM_INTERFACE_NOT_VERIFIED` / `UNKNOWN_ROM` / `UNSUPPORTED`，且 `AUTO` 模式絕不盲目調用未驗證 OEM 元件或暗中升級為強制停止／UI 操作。

### 2.2 P0｜修正 `v1.3.0-beta.2` 審計檢出之 3 項可確認缺陷
1. **`ShizukuCleanupBackend.java`**：原程式在目標 App 清理前本來就無執行中 PID 時仍計入 `confirmedCount++` 並回報 `PROCESS_GONE_CONFIRMED`，且未區分清理後重啟為新 PID。現改為純 Java `classifyProcessOutcome()` 嚴格比對前後 PID 集合：原本無 PID 標記 `SKIPPED_NOT_RUNNING`（不計確認）、前後 PID 完全替換標記 `PROCESS_RESTARTED_OBSERVED`、僅原存在且後消失才計為 `PROCESS_GONE_CONFIRMED`。
2. **`RecentsCleanupAccessibilityService.java`**：原程式在送出 `ACTION_DISMISS` 後若 `getRootInActiveWindow()` 回傳 `null` 或焦點移出最近任務視窗，會誤將 `!stillPresent` 判為 `TASK_REMOVED_CONFIRMED`。現改為三態 `verifyCardStillVisibleInRecents()` + `resolveDismissVerification()`，僅在確認最近任務視窗仍可讀且卡片確實消失時才計 `TASK_REMOVED_CONFIRMED`，否則誠實標示 `REQUEST_SENT_UNVERIFIED`。既有 `AssistTriggerAccessibilityService`（Gemini 語音、`canRetrieveWindowContent="false"`）完全未動。
3. **`BackgroundCleanupPolicy.java`**：強化 `isLikelyCarHeadUnit()`，要求 `com.syu.ms` 具備系統 App 旗標才採信。

### 2.3 P0｜App 內建「FYT 原廠清理診斷」與可選唯讀 ADB 工具
- **`FytCleanupDiagnosticSession.java` & `FytDiagnosticManager.java`**：
  - 依序記錄：去識別 ROM／裝置／系統 OEM 套件資訊 → 2–3 個使用者選定無害普通測試 App（自動過濾系統與車機關鍵套件）→ `ApplicationInfo.FLAG_STOPPED` 前後比對 → 本 App 自身 `Process.myPid()` 存活偵測（偵測原廠清理是否殺掉 `com.fyt.autostart`）→ 選用限時套件切換事件（僅授權 Usage Access 時，不含螢幕內容／URI／通知）→ 相同測試 App 之 `FYT-AutoStart` 同條件對照。
  - 採用同步 `SharedPreferences.Editor.commit()` 立即寫入磁碟，確保即使原廠一鍵清理直接終止 `com.fyt.autostart`，重開後仍可一鍵「繼續 FYT 診斷」接續完成後測。
  - 支援先檢視全文、經 Android SAF 匯出結構化 JSON（`fyt_oem_diag_v1`）與繁中摘要 `.txt`，並支援一鍵清除本機紀錄，絕不自動上傳。
- **選用唯讀 ADB 工具（`tools/fyt-diagnostics/`）**：提供 Debian/Linux（`collect_fyt_cleanup_diag.sh`）、Windows PowerShell（`collect_fyt_cleanup_diag.ps1`）、使用者輸入 `YES` 同意後之單一原廠 APK 唯讀拉取工具（`pull_fyt_oem_apk.sh`），以及模擬 stub 自測（`test_diag_scripts.sh`，10/10 通過）。輸出均落於已 `.gitignore` 之 `local-fyt-private/` 並於本機套用隱私遮罩。

### 2.4 P1｜保留 `beta.2` UI，僅做最小必要擴充與實測修正
- 保留 `beta.2` 三目的地架構、色票、字體、間距、雙主題與車機雙欄排版。
- 僅於既有清理詳細設定抽屜新增「FYT 原廠清理（依裝置支援）」（未驗證時明確顯示 `[待實車診斷]` / `[非 FYT 裝置]` 並停用不可選）與診斷入口；清理卡片底列以同高度雙鈕呈現「查看啟動診斷」與「FYT 原廠診斷」，並將原生模式圖示改為非誤導性資訊圖示且明確分列任務移除／程序回收／未驗證數。
- 修正 `MainActivity.onRestoreInstanceState()` 在主題切換重建後之 `NavigationRail` / `BottomNavigationView` 選取狀態重同步問題。

---

## 3. 真實測試指令與驗證結果

| 驗證項目 | 實際執行指令 | 真實結果 |
|---|---|---|
| **單元測試（46 項）** | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon` | **PASS（46/46 通過，0 失敗，0 略過）**：保留既有 35 項測試 + 新增 `FytOemCleanupAndDiagnosticsTest`(6)、`CleanupOutcomeVerificationTest`(5) |
| **Android Lint（Debug & Release Vital）** | `./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon` | **PASS（0 錯誤）** |
| **ADB 唯讀診斷腳本自測（模擬 stub）** | `./tools/fyt-diagnostics/test_diag_scripts.sh` | **PASS（10/10 通過）**：驗證無裝置/未授權/多裝置/非法套件名安全退出、零修改指令查核、MAC/IP/Email/SSID/序號去識別遮罩、阻擋 `/data/data` 拉取（**註：此為腳本模擬測試，絕非實車數據**） |
| **原簽章本機候選 APK 建置與驗簽** | `CANDIDATE_BUILD=1 BASELINE_APK=releases/FYT-AutoStart-v1.3.0-beta.2.apk ./scripts/build-signed-release.sh` | **PASS**：憑證 SHA-256 = `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`；`com.fyt.autostart`、`versionCode=9`、`versionName=1.3.0-beta.2.diag.1`、`minSdk=26`、`targetSdk=29`；檔案 SHA-256 = `f08833d8144b52ac2e2344a6cd24287482b2a8374755f73252a16df580c4f1c9` |
| **API 29 模擬器實機 UI 與升級驗證** | 於 `yuanav_api29_aosp`（`-s emulator-5554`，軟體加速）實拍 11 張真機截圖並執行 `v1.3.0-beta.2` (8) → 候選版 (9) `pm install -r` 覆蓋安裝 | **PASS**：11 張截圖均人工檢視通過、手動清理實測正確分列任務／程序／未驗證數、覆蓋安裝零崩潰且 Logcat `ZERO_CRASHES_AND_ZERO_LEAKS` |

---

## 4. 尚未驗證項目與發布門檻阻斷聲明

1. **FYT L6315 / UIS7862 Android 10 實體車機（核心發布門檻）**：**UNVERIFIED（等待使用者實車診斷）** — 尚未取得原廠一鍵清理元件、ROM 版本、A/B/C/D 組前後對照與 Google 相簿 4 組各 10 次冷開機／ACC 喚醒數據。
2. **Galaxy S25 Ultra（Android 17 / One UI）與 Tab S9**：**UNVERIFIED** — 本機無實體 Android 17 裝置，維持誠實未驗證標示。
3. **GitHub Prerelease 狀態**：**未建立 `v1.3.0-beta.3` Tag、未發布 GitHub Release**；`main`（`v1.2.3`）與既有 `v1.3.0-beta.1` / `v1.3.0-beta.2` 均維持原狀不動。
