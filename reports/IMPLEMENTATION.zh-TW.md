# FYT-AutoStart v1.3.0-beta.3（Phase 3：Launcher3 逐卡清理引擎、可替換無障礙生命週期介面與 `diag.3` 診斷候選）實作與驗證報告

> **階段狀態聲明**：本報告記錄 `dev/v1.3.0-beta.3` **Phase 3** 依最新實車會話 `fytdiag-1798457317253`（2026-12-28 19:32）所完成之工程實作、自動化驗證、模擬器回歸與 `v1.3.0-beta.2.diag.3`（`versionCode = 11`）原簽章診斷 Prerelease 交付成果。
>
> **誠實發布邊界**：
> - **尚未發布正式 `v1.3.0-beta.3`**：因實體 FYT L6315 車機上逐卡 dismiss 實際成效、無障礙穩定性與 Morphe 相簿四組對照尚屬 `NOT_TESTED`，正式 `v1.3.0-beta.3`（`versionCode >= 12`）須待實車驗收通過後方可發布。
> - **不以模擬器充當實車證明**：AOSP Android 10 模擬器不具備 FYT Launcher3 OEM 行為，僅作同簽章覆蓋升級、通用邏輯與視覺排版驗證。

---

## 1. 版本基準與候選版號管理

| 項目 | 實際查核結果 |
|---|---|
| 專案與套件 | `com.fyt.autostart`（Debug 並存 `com.fyt.autostart.debug`） |
| 正式主線（未動） | `main` @ `cecbca7`（tag `v1.2.3`，`versionCode = 6`，GitHub `/releases/latest`） |
| 既有 Beta / 診斷 Tag（未動） | `v1.3.0-beta.1` (`24bbec9`, code 7)、`v1.3.0-beta.2` (`bd81f11`, code 8)、`v1.3.0-beta.2.diag.1` (`4f30a08`, code 9)、`v1.3.0-beta.2.diag.2` (`89aa363`, code 10) |
| 開發分支與本階段候選版本 | `dev/v1.3.0-beta.3`｜`versionName = "1.3.0-beta.2.diag.3"`、`versionCode = 11`（可原地覆蓋 `beta.2` / `diag.1` / `diag.2`；未來正式 `v1.3.0-beta.3` 使用 `versionCode >= 12`） |
| 原始簽章憑證 SHA-256 | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2，與 `v1.2.3` / `diag.2` 完全一致） |
| `diag.3` APK 大小與 SHA-256 | `5,079,246` bytes｜`2ba312eff18400196c9900997ddd32cf8cd224663d1483fdd8fa3d903383be1a` |
| SDK / 工具基準 | JDK 17、`compileSdk = 36`、`minSdk = 26`、`targetSdk = 29`、Build-Tools 37、Gradle 9.9.1 / AGP 9.1.0 |

---

## 2. Phase 3 核心工程變更摘要

### 2.1 P0｜可替換無障礙生命週期管理與狀態分離（詳見 [ACCESSIBILITY-LIFECYCLE.zh-TW.md](ACCESSIBILITY-LIFECYCLE.zh-TW.md)）
- 新增 **`RecentsAccessibilityGateway.java`**、**`AccessibilityRecoveryPolicy.java`** 與 **`AndroidRecentsAccessibilityGateway.java`**：
  - 徹底拆分正交三態：`AuthorizationState`（獨立讀取 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 精確元件名，不再以 `instance != null` 冒充已授權）、`ConnectionState`（依實際 `onServiceConnected`/`onUnbind`/`onDestroy` 與 `WeakReference` 存活判定，不無限期強引用 Service）與 `SessionState`。
  - 矛盾態（例如 `DISABLED + CONNECTED`）或 `UNKNOWN` 一律 fail-closed。
  - 建立有界 80 筆去識別生命週期事件環形緩衝區（同步持久化並偵測跨程序 PID 改變），即使服務未授權或斷線仍可匯出完整歷史。
  - 保留 `setGatewayForTestingOrAdapter()` 與 `setRecoveryPolicy()` 注入點；Phase 3 `DefaultRecoveryPolicy` 僅做合法觀測、手動導引設定、1500ms 有界自然重連等待、安全略過或中斷暫停檢查點（絕不自動重開系統設定、絕不提權）。
  - 既有 Gemini `AssistTriggerAccessibilityService`（`canRetrieveWindowContent="false"`）完全未動。

### 2.2 P0｜Launcher3 逐卡安全清理模組與嚴格前後驗證
- **`FytLauncher3RecentsProfile.java`**：
  - 封裝實車 1932 觀測之 `com.android.launcher3:id/overview_panel` 結構，硬封鎖 `clear_all_item_view`、`clear_all_button`、`task_split_screen`、`recents_memoryinfo` 及語義全部清除（即使遭錯標亦絕不動作）；未見 `overview_panel` 即 fail-closed。
  - 實作多視窗安全閘門 `evaluateWindowSafety()`：若偵測到倒車影像／相機（如 `com.syu.fourcamera2`、`com.syu.backcar`、`com.fvsm.camera`）處於作用中、大面積覆蓋（≥ 25%）或 `bounds` 無法驗證，或出現分割畫面／非預期前景視窗，立即中止操作。
- **`RecentsCardIdentityResolver.java`**：
  - 統一診斷掃描與實際執行的共用卡片辨識邏輯（診斷可呈現候選與自身，執行嚴格篩選）；永遠保護自身、宿主、進 overview 前之原前景 App、重複顯示名稱、同包多卡、`sharedUserId` 系統套件、工作設定檔與 `BackgroundCleanupPolicy` 全部不可覆寫車機服務（含 `com.syu.fourcamera2`、`com.syu.canbusdvr`、`com.syu.av`、`com.syu.carlink`、`com.syu.frontvideo`、`com.syu.rightcamera`、`com.syu.carradio`、`com.fyt.hidebutton`、`com.fyt.screenbutton`）。
- **`RecentsDismissActionResolver.java`**：
  - 修正 `diag.2` 掃描器（`contains`）與執行器（`equals`）之條件落差；動態檢視 live `getActionList()`，接受標準 `ACTION_DISMISS` 或經嚴格單卡語義核可且唯一的自訂 dismiss 動作（絕不硬編碼 custom ID、絕不接受 `ACTION_CLICK`／無標籤／多動作歧義／全部清除／分割畫面），並於唯讀掃描匯出實際數值 `actionId` 與安全分類。
- **`RecentsEvidenceVerifier.java` & `RecentsCleanupAccessibilityService.java`**：
  - 派送前再次查核無障礙連線、視窗安全與最新 live 節點（絕不復用過期節點），每次僅對單一目標送出 1 次動作（零盲試重送）。
  - 動作後於同一可信宿主重拍快照驗證，嚴格區分 `TASK_REMOVED_CONFIRMED`（卡片級）、`STOPPED_FLAG_TRANSITION_CONFIRMED`（僅 `false→true`，`true→true` 絕不計入）、`PROCESS_GONE_CONFIRMED`（一般權限不假造）與 `USER_OBSERVED`；若僅移除卡片而 `FLAG_STOPPED` 未變，誠實標註 `RECENTS_ONLY` 不冒充原廠全清。

### 2.3 P0｜清理斷線安全降級、停妥單卡試驗 UI 與診斷 v1 擴充
- **`SequentialLaunchService.java` & `CleanupEngine.java`**：
  - 新增 `ACTION_TEST_SINGLE_CARD_CLEANUP`（附明確 `targetPackages`、`parkedSafetyConfirmed`、`maxCardsPerSession`）；車機自動開機／ACC 永不開啟最近任務，未授權或斷線時安全略過清理並正常繼續啟動序列；若動作已進入 `ACTION_IN_FLIGHT` 時斷線或逾時，作廢 generation、隔離並暫停至首頁檢查點卡片由使用者手動決定。
- **增量 UI（完整保留 `beta.2` 設計系統）**：
  - 權限中心新增「重新檢查狀態」鈕與獨立兩行顯示「無障礙授權／服務連線」。
  - 清理詳細設定與 FYT 原廠診斷抽屜新增「安全停車逐卡測試（先試 1 張無害 App）」引導流程（預設全不勾選、最多選 2 個已過濾無害一般 App、強制停車與無倒車確認對話框）。
- **診斷 v1 向後相容擴充**：
  - `CleanupResult.toJson()` 補上 `itemsTotalCount` 與 `itemsTruncated`（逾 60 筆明確標註截斷）。
  - `FytCleanupDiagnosticSession` 新增向後相容欄位 `recentsAccessibilityLifecycle`、`perCardDismissTrial` 與 `launchQueueNonAppCount`。

---

## 3. 真實執行之測試指令與結果

| 驗證項目 | 實際執行指令 | 真實結果 |
|---|---|---|
| **全量單元測試（72 項，涵蓋 T01–T16）** | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon` | **PASS（72/72 通過，0 失敗，0 錯誤，0 略過）**：完整保留既有 60 項 + 新增 `FytLauncher3PerCardEngineTest`(6)、`RecentsAccessibilityGatewayAndPolicyTest`(4)、`BackgroundCleanupPolicyTest`(+1)、`GitHubUpdateManagerTest`(+1)（註：使用合成 9 節點與假 Gateway fixture 驗證邏輯，非實車測試） |
| **Android Lint（Debug & Release Vital）** | `./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon` | **PASS（0 錯誤）** |
| **ADB 唯讀診斷腳本自測（模擬 stub）** | `./tools/fyt-diagnostics/test_diag_scripts.sh` | **PASS（10/10 通過）**（模擬 fixture，非實車） |
| **原簽章 `diag.3` 候選 APK 建置與驗簽** | `CANDIDATE_BUILD=1 BASELINE_APK=releases/candidates/FYT-AutoStart-v1.3.0-beta.2.diag.2-local-candidate.apk ./scripts/build-signed-release.sh` | **PASS**：Build-Tools 37 `apksigner` v2 驗證通過、憑證 SHA-256 = `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`；`aapt2` 確認 `com.fyt.autostart`、`versionCode=11`、`versionName=1.3.0-beta.2.diag.3`、`minSdk=26`、`targetSdk=29`；SHA-256 = `2ba312eff18400196c9900997ddd32cf8cd224663d1483fdd8fa3d903383be1a` |
| **API 29 AOSP 模擬器升級與 UI 複驗** | 於 `yuanav_api29_aosp`（`-s emulator-5554`，軟體 TCG）實測 `diag.2` (10) → `diag.3` (11) 同簽章原地覆蓋安裝 + 實拍 6 張 Phase 3 截圖並逐張目視檢視 | **PASS**：覆蓋升級與啟動成功、車機 `1024×600` / `800×480` 與手機 `360dp`（含 `fontScale=1.3`）深淺雙主題零裁切零重疊、Logcat `ZERO_CRASHES_AND_ZERO_LEAKS`（註：AOSP 模擬器不代表 FYT 實車逐卡成功） |

---

## 4. 未驗證項目與已知限制

1. **實體 FYT L6315 / `ums512_1h10` 逐卡實測（`V3-01`～`V3-07`）**：**`NOT_TESTED`**（待使用者安裝 `diag.3` 進行停妥 1 張無害卡試驗）。
2. **Morphe 相簿（`app.morphe.android.apps.photos`）四組對照**：**`NOT_TESTED`**。
3. **無障礙設定過一陣子消失之根因**：**尚未釐清**（本階段暫假設可用並以獨立狀態 + 80 筆事件紀錄收集下一階段依據）。
4. **Galaxy S25 Ultra（Android 17 / One UI）與 Tab S9**：**`NOT_TESTED`**。
5. **舊版 Beta OTA 誠實限制**：`diag.2` / `diag.3` 已內建 `.diag.` / `-diag` 過濾不向一般 Stable/Beta 自動推播；但既有已安裝之 `beta.1`/`beta.2`/`diag.1` 舊 APK 無法回溯套用新過濾，已於 Release Notes 頂端明確警示。
