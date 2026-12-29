# FYT-AutoStart v1.3.0 正式版實作、測試分類與安全稽核報告（IMPLEMENTATION）

> **正式版基準聲明**：本報告記錄 **FYT-AutoStart `v1.3.0` 正式版**（`versionCode = 12`、`versionName = "1.3.0"`、`applicationId = com.fyt.autostart`、`minSdk = 26`、`targetSdk = 29`）以 `4ffc04f`（`v1.3.0-beta.2.diag.3`）為基礎所執行之全面產品收斂、清理完全移除、新功能實作、負向安全驗證、自動化測試與 API 29 模擬器實測成果。
>
> **歷史研究線完整保留**：原 Phase 1–3 後台清理與 FYT OEM 實驗診斷代碼、42 項清理專用單元測試、工具腳本（`tools/fyt-diagnostics/`）與歷史 tag（`v1.3.0-beta.1`、`beta.2`、`diag.1`、`diag.2`、`diag.3`）皆完整保留於 **`dev/v1.3.0-beta.3`** 及 **`dev/v1.4.0-beta.1`** 分支，絕不刪除或改寫歷史，供日後 `v1.4.0` Root／免 Root 雙線研究接續。

---

## 1. 產品策略與逐項需求完成度

| 領域 | 需求摘要 | 實際代碼與變更位置 | 自動化 / 模擬器狀態 | 實體 FYT / 手機 |
|---|---|---|---|---|
| **1. 移除後台清理與實驗清理診斷** | 從 `v1.3.0` 正式版程式碼、Manifest、Gradle 依賴與 UI 完全移除（非僅隱藏開關）；舊設定／備份／檢查點安全忽略遷移 | 刪除 17 支清理／OEM 診斷類別、4 個資源檔、7 支清理測試與 `tools/fyt-diagnostics/`；從 `app/build.gradle.kts` 移除 Shizuku 依賴；從 `AndroidManifest.xml` 移除 `KILL_BACKGROUND_PROCESSES`、`RecentsCleanupAccessibilityService`、`ShizukuProvider`、`moe.shizuku.privileged.api`；`PrefsManager` / `LaunchSequenceCheckpoint` / `SequentialLaunchService` 安全忽略舊設定與 `ACTION_TEST_CLEANUP` | **PASS**（T01/T02 單元測試 + DEX/Manifest/依賴圖負向稽核 + 模擬器 `diag.3 → v1.3.0` 驗證） | `NOT_TESTED` |
| **2. 獨立保留相簿「重建任務」與既有功能** | 單一項目 opt-in `FLAG_ACTIVITY_NEW_TASK \| FLAG_ACTIVITY_CLEAR_TASK`，不依賴清理或 Root/ADB/Shizuku；保留 Gemini 極簡無障礙與原有三頁導覽／主題／媒體／藍牙／備份 | `AppLaunchReliabilityHelper`、`AndroidManifest.xml`（`<queries>` 加入 `app.morphe.android.apps.photos`、保留 `AssistTriggerAccessibilityService`）、`AssistTriggerAccessibilityService`（誠實拆分授權／連線狀態） | **PASS**（T03/T24/T29 單元測試 + 模擬器驗證；長期相簿成功率需實車多樣本對照） | `NOT_TESTED` |
| **3. 每列「編輯」後獨立啟用開關** | 每個啟動項目（App／音量／媒體鍵／歌單搜尋）依獨立 `id` 持久化 `enabled`（舊升級／備份預設 `true`）；停用時完全略過項目與等待秒數；執行中切換安全生效不重播已派發項 | `LaunchItem`（`id`, `enabled`, `copy()`）、`LaunchQueueAdapter`、`item_launch_app.xml`（`<600dp` 雙排）、`layout-w600dp/item_launch_app.xml`（`>=600dp` 單排）、`LaunchSequenceCoordinator`（快照 + `onItemEnabledToggled`）、`LaunchSequenceCheckpoint`、`PrefsManager`（v4 備份） | **PASS**（T04/T05/T06/T07 單元測試 + 模擬器視覺與覆蓋驗證） | `NOT_TESTED` |
| **4. 統一等待文案為「啟動前等 X 秒」** | 所有列表、編輯抽屜、通知與資源檔統一為 `啟動前等 X 秒`（語義與數值不變） | `LaunchItem.formatWaitBeforeLaunch()`、`strings.xml`、`item_launch_app.xml`、`layout-w600dp/item_launch_app.xml`、`dialog_edit_item.xml`、`README.md` | **PASS**（T08 單元測試 + 資源掃描 + 截圖確認） | `NOT_TESTED` |
| **5. 排查並重構 Beta OTA 更新鏈路** | 定位 6 項舊版根因；支援 GitHub API 分頁、SemVer 2.0.0、排除 `.diag.`/`-diag`、可控應用內 HTTPS 下載、背景驗簽＋SHA-256＋`versionName` 吻合＋`canRequestPackageInstalls()` | `GitHubUpdateManager`、`SettingsFragment`、`SequentialLaunchService`、`file_paths.xml`（詳見 [OTA-QA.zh-TW.md](OTA-QA.zh-TW.md)） | **PASS**（T09/T10 單元測試 + 線上 GitHub API 真實驗證 + 發布後重下載驗證） | `NOT_TESTED` |
| **6. 事件驅動 Wi-Fi 快速斷線重連** | 任何已連線 Wi-Fi 零干預（主動 scan/connect=0）；A 斷線立即評估 B；連上 B 不搶回 A；極速（1s）與自訂（1/2/3/5/10s）；獨立 Actor 執行緒隔離；誠實面對 API 29 系統限制；隱私遮蔽別名 | `WifiReconnectConfig`、`WifiFastReconnectEngine`、`AndroidWifiGuardController`、`NetworkVoiceFragment`、`SequentialLaunchService`（詳見 [WIFI-FAST-RECONNECT.zh-TW.md](WIFI-FAST-RECONNECT.zh-TW.md)） | **PASS（邏輯層）**（T11–T23/T26/T27/T28 FakeClock 單元測試；**非實車 RF 測量**） | `NOT_TESTED` |
| **7. 原簽章相容與正式版發布** | `versionCode = 12`、`versionName = "1.3.0"`、原憑證 SHA-256 `8c288a87...50b48aa`；原地覆蓋升級不遺失設定 | `app/build.gradle.kts`、`scripts/build-signed-release.sh`、GitHub Release `v1.3.0` | **PASS**（`apksigner` / `aapt2` + 模擬器 `v1.2.3 → v1.3.0` 與 `beta.2 → diag.3 → v1.3.0` 原地升級實測） | `NOT_TESTED` |

---

## 2. 負向安全驗證證據（確認 `v1.3.0` APK 零清理殘留）

針對最終原簽章正式產物 `releases/FYT-AutoStart-v1.3.0.apk`（`4,981,521` bytes、SHA-256 `17340fb6d71bf2920afcfc94044e4265b42c9ca2872c53da79f550f9e189e782`）實際執行以下 4 層負向稽核，全部 **PASS**：

1. **Gradle 依賴樹稽核（`releaseRuntimeClasspath`）**：
   - 搜尋 `shizuku` / `rikka` 結果為 **0 筆**（`DEPS_AUDIT=PASS`）。
2. **APK Manifest 稽核（`aapt2 dump xmltree AndroidManifest.xml`）**：
   - `KILL_BACKGROUND_PROCESSES`：**不存在**
   - `RecentsCleanupAccessibilityService`：**不存在**
   - `ShizukuProvider` / `moe.shizuku.privileged.api`：**不存在**
   - `AssistTriggerAccessibilityService`（Gemini 極簡無障礙，`canRetrieveWindowContent="false"`）：**完整保留**
   - `<queries><package android:name="app.morphe.android.apps.photos" /></queries>`：**已宣告**
3. **APK DEX 類別表稽核（`dexdump -f`）**：
   - 比對 `Class descriptor` 搜尋 `Cleanup|Recents|Shizuku|FytDiagnostic|FytOem|AccessibilityRecovery`：**0 筆**（`DEX_CLASSES_CLEAN=PASS`）。
4. **舊設定／備份／檢查點／舊 Intent 安全遷移驗證**：
   - 單元測試（`PrefsManagerBackupTest`、`LaunchSequenceCheckpointTest`）與 API 29 模擬器實測（自 `diag.3` 含 `pre_launch_cleanup_enabled=true`、`shizuku_force_stop_enabled=true` 與 `state=CLEANUP_IN_PROGRESS` 檢查點原地升級至 `v1.3.0`）：
     - 舊版清理偏好鍵不觸發任何清理；匯入舊版 JSON 備份時主動忽略清理欄位並清理殘留鍵；
     - 舊 `CLEANUP_IN_PROGRESS` 檢查點自動遷移標記 `migratedFromRemovedCleanup=true`，絕不重放清理；
     - 舊入口 `ACTION_TEST_CLEANUP` 記錄 `evt=LEGACY_ACTION_IGNORED res=IGNORED` 並安全結束，不崩潰、不執行清理。

---

## 3. 單元測試清單與歷史 72 → 44 項調整分類說明

執行指令：`./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon`  
實際結果：**44/44 PASS（0 失敗，0 錯誤，0 略過）**，涵蓋規格 T01–T29 全自動化案例。  
Lint 指令：`./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon` → **PASS（0 錯誤）**。

### 3.1 `v1.3.0` 正式版保留與新增之 7 支測試套件（44 項全數 PASS）

| 測試類別 | 筆數 | 來源 | 涵蓋規格項目 |
|---|---:|---|---|
| `AppLaunchReliabilityHelperTest` | 4 | 保留並精煉 | T03（Morphe 相簿重建任務與普通啟動 flags、無 Usage Access 誠實回報、限次重試）、T29（單行診斷格式） |
| `GitHubUpdateManagerTest` | 7 | 保留並擴充 | T09（SemVer 2.0.0、全頻道分流矩陣、同主版 Stable 優先、精準 `.diag.` 排除）、T10（分頁、403/429/500/空回應/逾時、APK 簽章/版號/SHA-256 驗簽、HTTPS 限制與 token 作廢） |
| `LaunchSequenceCheckpointTest` | 6 | 保留並擴充 | T01/T06（`itemId` 持久化、舊 `diag.3` `CLEANUP_IN_PROGRESS` 檢查點安全遷移、`enabled` 指紋、非冪等媒體項不重播、過期檢查點丟棄、拒絕 `START_STICKY`） |
| `LaunchSequenceCoordinatorTest` | 8 | 保留並擴充 | T04/T05/T06（防重入、喚醒視窗、手動覆蓋、取消、跨型別與同套件獨立 `enabled` 開關、執行中動態停用不重播、WakeLock 預算不含已停用項與清理） |
| `PrefsManagerBackupTest` | 5 | 保留並擴充 | T01/T07/T27（安全預設值、JSON v4 往復保留 `id`/`enabled`/`recreateTask`/Wi-Fi 模式與間隔、v1/v2/v3 舊備份自動補 `enabled=true`、匯入 `diag.3` 備份忽略清理欄位、損毀 JSON 拒絕） |
| `StableNoCleanupAndWordingTest` | 3 | **新增** | T01/T02（驗證 17 支移除之清理類別不在 Classpath、Manifest 不含清理服務／權限／Shizuku 且保留 Gemini）、T08（驗證 `啟動前等 X 秒` 全資源統一） |
| `WifiFastReconnectEngineTest` | 11 | **新增** | T11–T23、T26、T28（FakeClock 已連線零干預、無 Internet 不切、A→B 立即選網、冷卻不永久排除、連 B 不搶 A、掃描節流退避、單飛與 association 保護、遲到 `onLost`、使用者關閉不偷開、API 29 系統受限與隱私遮蔽） |
| **合計** | **44** | — | **全數 PASS（0 fail / 0 error / 0 skip）** |

### 3.2 自 `diag.3` 歷史 72 項移至研究分支保留之 7 支清理專用測試（42 項）
下列 7 支測試全部專屬於已移除之後台清理與 FYT OEM 實驗診斷功能，**完整保留於 `dev/v1.3.0-beta.3` 與 `dev/v1.4.0-beta.1`**，不屬於 `v1.3.0` Stable 範圍（同時亦移除專屬清理之 `tools/fyt-diagnostics/` 腳本與其 10 項模擬測試，原版同樣留存於實驗分支）：
- `BackgroundCleanupPolicyTest`（8 項）
- `CleanupCapabilityEvaluatorTest`（6 項）
- `CleanupOutcomeVerificationTest`（6 項）
- `FytLauncher3PerCardEngineTest`（6 項）
- `FytOemCleanupAndDiagnosticsTest`（8 項）
- `RecentsAccessibilityGatewayAndPolicyTest`（4 項）
- `RecentsNodeMatcherTest`（4 項）

---

## 4. API 29 AOSP 模擬器升級與回歸實測（`emulator-5562`）

| 實測項目 | 實際驗證結果 |
|---|---|
| **`v1.2.3` (code 6) → `v1.3.0` (code 12) 原地覆蓋升級** | **PASS**：同簽章免解除安裝直接升級，原 `LegacyWifiA`/`LegacyWifiB` 與未含 `enabled` 欄位之啟動清單保留並預設啟用 |
| **`v1.3.0-beta.2` (code 8) → `diag.3` (code 11) → `v1.3.0` (code 12) 原地覆蓋升級** | **PASS**：含 `pre_launch_cleanup_enabled=true`、`shizuku_force_stop_enabled=true`、`CLEANUP_IN_PROGRESS` 檢查點、4 個啟動項（含相簿 `recreateTask=true`）、Wi-Fi/藍牙/OTA 偏好之資料完整保留；`dumpsys package` 確認 `AssistTriggerAccessibilityService` 保留且無任何清理元件／權限；舊 `ACTION_TEST_CLEANUP` 記錄 `LEGACY_ACTION_IGNORED`；啟動序列實際執行 4 項無清理；連線 GitHub API 回傳 `HTTP 200 UP_TO_DATE` |
| **視覺 QA 與 Logcat 稽核** | 詳見 [UI-VISUAL-QA.zh-TW.md](UI-VISUAL-QA.zh-TW.md)，涵蓋 `800×480`、`1024×600`、`1280×720`、手機 `360dp`、深淺雙主題與 `fontScale 1.3 / 2.0`，Logcat 零崩潰零洩漏 |
| **實體 FYT L6315 車機 / Galaxy S25 Ultra (Android 17) / Tab S9** | **`NOT_TESTED`**（詳見 [VEHICLE-TEST.zh-TW.md](VEHICLE-TEST.zh-TW.md) 與 [PHONE-TEST.zh-TW.md](PHONE-TEST.zh-TW.md)） |
