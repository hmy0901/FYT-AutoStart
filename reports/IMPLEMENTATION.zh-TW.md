# FYT-AutoStart v1.3.0-beta.3（第二階段：實車證據強化、安全檢查點與 `diag.2` 診斷候選）實作與驗證報告

> **階段狀態聲明**：本報告記錄 `dev/v1.3.0-beta.3` **第二階段（依第一手實車診斷會話 `fytdiag-1798440212263` 進行之研究、安全保護加固、4 類證據模型、持久化安全檢查點、Android 10 Quickstep 逐卡無障礙與免電腦唯讀 UI 結構診斷）** 之真實實作與驗證成果。
>
> **發布政策聲明**：
> - 因實體車機 **尚無** 經實證可「保護自身且合法自動達成等效原廠清理」之公開 OEM 介面（且實車已證實原廠「全部清除」會直接終止 `com.fyt.autostart` 自身 PID `7438 → 8983`），**本階段仍不發布正式 `v1.3.0-beta.3`**。
> - 依使用者明確授權，本階段交付明確標示為實車診斷專用之原簽章 GitHub Prerelease **`v1.3.0-beta.2.diag.2`（`versionCode = 10`）**，供車機直接覆蓋下載安裝並進行免電腦 `com.android.launcher3` 結構掃描與 `recents_a11y` 停車驗證；未來待第 8.3 節實車門檻全部達標後，正式 `v1.3.0-beta.3` 將採用 `versionCode >= 11` 原地升級。

---

## 1. 版本基準與候選版號管理

| 項目 | 實際查核結果 |
|---|---|
| 專案與套件 | `com.fyt.autostart`（`/data/Antigravity/FYT-AutoStart`） |
| 正式主線（未動） | `main` @ `cecbca7`（tag `v1.2.3`，`versionCode = 6`，GitHub `/releases/latest`） |
| 既有 Beta / 診斷 Tag（未動） | `v1.3.0-beta.1` @ `24bbec9` (code 7)、`v1.3.0-beta.2` @ `bd81f11` (code 8)、`v1.3.0-beta.2.diag.1` @ `4f30a08` (code 9) |
| 開發分支 | `dev/v1.3.0-beta.3`（接續 `71c82ed`） |
| 本階段診斷候選版本 | `versionName = "1.3.0-beta.2.diag.2"`、`versionCode = 10`（可原地覆蓋 `beta.2` code 8 與 `diag.1` code 9；未來正式 `v1.3.0-beta.3` 以 `versionCode >= 11` 無縫原地升級） |
| 原始簽章憑證 SHA-256 | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2，與 `v1.2.3` / `beta.2` / `diag.1` 完全一致） |
| `diag.2` 候選 APK 大小與 SHA-256 | `5,041,382` bytes｜`f71310db6af67fd502384a6d3aab9dfea6b8fe6ac729b9722a944aa43dcae295` |
| SDK / 工具基準 | JDK 17、`compileSdk = 36`、`minSdk = 26`、`targetSdk = 29`、Build-Tools 37、Gradle 9.9.1 / AGP 9.1.0 |

---

## 2. 本階段依實車證據完成之核心變更

### 2.1 P0｜第一手實車診斷（`fytdiag-1798440212263`）完整分析與研究矩陣
- 更新 [reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md](FYT-OEM-CLEANUP-RESEARCH.zh-TW.md)：
  - 交叉比對使用者回傳之單一會話 `FYT-OEM-Diag-20261228-1444.json` 與 `FYT-OEM-Diag-20261228-1445.txt`。
  - 確認實車 ROM 為 `SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys`（API 29、`hasAutomotiveFeature=false`、`hasSystemSyuMs=true`、`com.syu.ms` v26.0817、59 個系統 OEM 套件）。
  - 確認組別 A（手動按最近任務「全部清除」）使兩支測試 App `FLAG_STOPPED: false → true` 且卡片全部消失，但**同時終止了 `com.fyt.autostart` 自身（PID `7438 → 8983`）**；組別 B（`native_bg`）送出 22 筆 `REQUEST_SENT_UNVERIFIED` 且 `FLAG_STOPPED` 均維持 `false → false`、卡片未移除。
  - 建立 P0/P1/P2 候選與權限矩陣，明確禁止自動化「全部清除」、禁止猜測原廠 Broadcast、禁止隱藏 API 反射與規避 `force-stop`。

### 2.2 P0｜實車暴露之保護名單缺口修補與 4 類分開證據模型
- **`BackgroundCleanupPolicy.java`**：
  - 針對實車組別 B 日誌實際暴露卻曾被送出清理請求之套件，新增不可覆寫保護：`com.google.android.apps.googleassistant`（語音助理）、`com.fvsm.camera`（與 `com.fvsm.` 前綴，車機相機／倒車影像相關）、`com.google.android.verifier`（系統安全套件驗證器）、`com.fyt.darkmode`（FYT-DarkMode-Switcher 日夜切換），並補強 `camera`、`verifier`、`packageverifier`、`firewall`、`antivirus`、`googleassistant`、`voiceassistant`、`carassistant`、`darkmode`、`dialer`、`incallui`、`messaging`、`mms` 保護語意段。
- **`AppLaunchReliabilityHelper.java`**：
  - 納入實體車機實際安裝之 Morphe 相簿參考常數 `MORPHE_PHOTOS_PACKAGE = "app.morphe.android.apps.photos"`，同時維持泛用 `LaunchItem` 行為、不硬編碼或改寫使用者既有啟動清單。
- **`CleanupMode.java`、`FytOemEnvironmentInspector.java`、`CleanupCapabilityEvaluator.java`、`CleanupEngine.java`**：
  - 升級 **4 類分開證據模型**：明確區隔 `TASK_REMOVED_CONFIRMED`（RECENTS）、`PROCESS_GONE_CONFIRMED`（PROCESS）、`STOPPED_FLAG_TRANSITION_CONFIRMED`（`ApplicationInfo.FLAG_STOPPED: false → true`）與 `USER_OBSERVED`（人工目視）；`CleanupResult` 新增 `confirmedStoppedFlagCount`，並於 `confirmedCount` 以套件去重避免雙重計數。
  - 新增 `FytRomStatus.SELF_PRESERVATION_UNVERIFIED` 與 `BackendStatus.SELF_PRESERVATION_UNVERIFIED`：於已觀測到原廠全清會終止自身之 `SPRD/ums512_1h10` + `com.syu.ms` ROM 上明確鎖定停用 `FYT_OEM` 自動全清，並誠實標示 `NATIVE_BG` 不等效車機原廠清理。

### 2.3 P0｜持久化啟動序列安全檢查點（`LaunchSequenceCheckpoint`）
- 新增 **`LaunchSequenceCheckpoint.java`** 並接線至 `LaunchSequenceCoordinator.java`、`SequentialLaunchService.java`、`MainActivity.java`、`LaunchManagerFragment.java` 與 `PrefsManager.java`：
  - 狀態機：`IDLE` → `PREPARED` → `CLEANUP_IN_PROGRESS` → `CLEANUP_VERIFIED` / `CLEANUP_UNVERIFIED` / `CLEANUP_ABORTED` → `WAITING` → `LAUNCH_ITEM` → `COMPLETED` / `CANCELLED` / `INTERRUPTED_UNKNOWN`。
  - 每個狀態轉換均使用 `SharedPreferences.Editor.commit()` 同步寫入磁碟，保存 `sessionId`、`bootCount`（`Settings.Global.BOOT_COUNT`）、去識別 `queueFingerprint`（不嵌入搜尋字串）、`currentIndex`、`ownerProcessPid`、`deadlineWallTimeMs` 與 `interruptedNonIdempotent`。
  - **嚴格尊重 Android `force-stop` 語意**：零 watchdog、零惡意復活技巧；於 `START_STICKY` 重建或使用者重開 App 時，**絕不自動重跑清理、絕不重放不可冪等動作（媒體鍵／歌單搜尋）**；若偵測到上一程序於執行中途意外終止，僅於首頁狀態卡呈現簡潔警告卡片，讓使用者自主選擇「略過清理，繼續剩餘」或「忽略」。

### 2.4 P0｜Android 10 Quickstep 逐卡無障礙強化與免電腦唯讀 UI 結構診斷
- **`RecentsCleanupAccessibilityService.java`**：
  - 新增 `findRecentsRootWindow()`（結合 `getRootInActiveWindow()` 與 `getWindows()` 多視窗回退，因應 Android 10 Quickstep `com.android.launcher3`）、`isGlobalClearAllControl()`（同時依文字與 `viewIdResourceName` 嚴格禁止點擊「全部清除」）、淺層子孫節點卡片比對與自訂 dismiss 動作偵測、逐卡清理前後 `FLAG_STOPPED` 轉變量測與 `ownPid` 記錄。
  - 新增單次、唯讀、嚴格去識別之 **`captureRecentsStructureDiagnostic(Context)`**：僅讀取 `com.android.launcher3`／受支援最近任務宿主之節點結構（所有未知文字一律轉為 `<TEXT_REDACTED:len=N>`、全部清除鈕標為 `<CLEAR_ALL_CONTROL_BLOCKED>` 絕不點擊），結果寫入 `FytCleanupDiagnosticSession.recentsUiStructureJson` 並顯示於繁中摘要第 5 節。
  - 既有 `AssistTriggerAccessibilityService`（Gemini 語音、`canRetrieveWindowContent="false"`）完全未動。

### 2.5 P1｜最小必要增量 UI 與 OTA 診斷過濾
- 保留 `beta.2` Material 3 Expressive × Android Automotive 視覺設計系統、雙主題、三目的地與車機雙欄配置。
- 僅新增兩處最小必要介面：
  1. `fragment_launch_manager.xml`：狀態卡內預設隱藏之 `cardCheckpointRecovery`（僅在偵測到未完成中斷序列時顯示）。
  2. `dialog_fyt_diagnostics.xml`：新增「免電腦唯讀檢視｜掃描原廠最近任務結構（第二階段）」區塊與按鈕。
- 保留 `71c82ed` 之 `GitHubUpdateManager.isDiagnosticOnlyVersion()` 與 `.diag.`/`-diag` 過濾規則（使 `diag.2` 及後續新版永不向一般 Stable / Beta 使用者自動推播診斷專用版，且 `diag.2` 未來可正常升級至正式 `v1.3.0-beta.3`）。
  - **誠實揭露既有舊版限制**：先前已發布之 `v1.3.0-beta.1`、`v1.3.0-beta.2` 與 `v1.3.0-beta.2.diag.1` 舊 APK 內尚未包含 `71c82ed` 過濾邏輯，無法回溯修改已安裝舊 APK，開啟 Beta 通知之舊版裝置檢查更新時仍可能看到此診斷 Prerelease，已於 Release Notes 頂端明確警示並建議非診斷測試者勿裝或暫關閉自動下載安裝。

---

## 3. 真實測試指令與驗證結果

| 驗證項目 | 實際執行指令 | 真實結果 |
|---|---|---|
| **全量單元測試（60 項）** | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon` | **PASS（60/60 通過，0 失敗，0 略過）**：保留全部既有 47 項測試 + 新增 13 項第二階段測試（`LaunchSequenceCheckpointTest`(6)、`BackgroundCleanupPolicyTest`(+1)、`FytOemCleanupAndDiagnosticsTest`(+2)、`CleanupOutcomeVerificationTest`(+1)、`RecentsNodeMatcherTest`(+2)、`GitHubUpdateManagerTest`(+1)） |
| **Android Lint（Debug & Release Vital）** | `./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon` | **PASS（0 錯誤）** |
| **ADB 唯讀診斷腳本自測（模擬 stub）** | `./tools/fyt-diagnostics/test_diag_scripts.sh` | **PASS（10/10 通過）**（註：屬腳本模擬自測，非實車數據） |
| **原簽章 `diag.2` 候選 APK 建置與驗簽** | `BASELINE=releases/FYT-AutoStart-v1.3.0-beta.2.apk CANDIDATE_BUILD=1 ./scripts/build-signed-release.sh` | **PASS**：Build-Tools 37 `apksigner` v2 驗證通過、憑證 SHA-256 = `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`；`aapt2` 確認 `com.fyt.autostart`、`versionCode=10`、`versionName=1.3.0-beta.2.diag.2`、`minSdk=26`、`targetSdk=29`；SHA-256 = `f71310db6af67fd502384a6d3aab9dfea6b8fe6ac729b9722a944aa43dcae295` |
| **API 29 模擬器升級與新增 UI 視覺複驗** | 於 `yuanav_api29_aosp`（`-s emulator-5554`，軟體 TCG）實測 `diag.1` (code 9) → `diag.2` (code 10) 免解除安裝覆蓋安裝、實拍 6 張第二階段截圖並逐張人工目視檢視 | **PASS**：覆蓋安裝與啟動成功；實拍抓出並修正 1 處檢查點文案重複字樣（「清理進行中遭中斷」→「清理進行中」階段中斷）後重編複驗全數通過；Logcat 查核 `LOGCAT_CHECK=ZERO_CRASHES_AND_ZERO_LEAKS`（註：AOSP 模擬器僅驗通用回歸、UI 與覆蓋升級，**不代表 FYT 實車清理已驗證**） |

---

## 4. 尚未驗證項目與正式 `v1.3.0-beta.3` 發布阻斷

1. **實體 FYT L6315 / UIS7862（`ums512_1h10`）第二階段補測（核心門檻）**：**UNVERIFIED** — 待使用者以 `v1.3.0-beta.2.diag.2` 完成免電腦 `com.android.launcher3` 唯讀結構掃描與 1 次安全停車 `recents_a11y` 逐卡實測（及後續第 8.3 節 5 次清理對照 + 10 次冷開機 + 10 次 ACC 喚醒）。
2. **Morphe 相簿（`app.morphe.android.apps.photos`）四組獨立對照**：**UNVERIFIED** — 尚未進行基準／僅重建任務／加驗證清理／加有限重試統計。
3. **Galaxy S25 Ultra（Android 17 / One UI）與 Tab S9**：**UNVERIFIED** — 維持誠實未驗證標示。
4. **正式 `v1.3.0-beta.3` 狀態**：**未建立 `v1.3.0-beta.3` Tag 與 Release**；`main`（`v1.2.3`）與既有 `beta.1` / `beta.2` / `diag.1` 均維持原狀不動。
