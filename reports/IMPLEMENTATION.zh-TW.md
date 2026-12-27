# FYT-AutoStart v1.3.0-beta.2 實作、安全測試與驗證報告

## 1. 基本資訊與版本基準

- **專案**：FYT-AutoStart（`com.fyt.autostart`）
- **主線正式版（維持不動）**：`main` @ `cecbca7`（`v1.2.3`，`versionCode = 6`）
- **上版 Beta 基準**：`v1.3.0-beta.1` @ `24bbec9`（`versionCode = 7`）
- **本次開發分支**：`dev/v1.3.0-beta.2`
- **目標版本**：`v1.3.0-beta.2`（`versionCode = 8`）
- **相容性維持**：`applicationId = "com.fyt.autostart"`、`minSdk = 26`、`targetSdk = 29`、`compileSdk = 36`、原生 Java / XML / Material Components 3
- **建置環境**：Debian 13 Linux、`JAVA_HOME=/data/tools/jdk17`、`ANDROID_HOME=/data/tools/android-sdk`（Build-Tools 37 / Gradle 9.9.1 / AGP 9.1.0）

---

## 2. 本版核心變更摘要

### 2.1 P0｜多模式安全後台清理引擎（回應 S25 Ultra Android 17 清理無效回饋）
針對使用者在 Samsung Galaxy S25 Ultra（Android 17）實測 `v1.3.0-beta.1` 後台清理失敗的真實回饋，先完成平台能力研究（詳見 `reports/CLEANUP-CAPABILITY.zh-TW.md`），確認 Android 14 (API 34)+ 官方限制 `ActivityManager.killBackgroundProcesses()` 僅能處置自身程序（不受 `targetSdk 29` 影響），進而重構清理子系統為可測試、共用不可覆寫安全政策的四模式架構：

- **`CleanupMode.java` & `CleanupCapabilityEvaluator.java`**：定義三種作用語意（`BG_RECLAIM` 背景程序回收 / `RECENTS_REMOVE` 最近任務卡片移除 / `FORCE_STOP_OPT_IN` 選用強制停止）、五種後端狀態（`AVAILABLE` / `PERMISSION_REQUIRED` / `UNSUPPORTED` / `BACKEND_OFFLINE` / `UNVERIFIED_ON_PLATFORM`）與詳細項目結果分類（`TASK_REMOVED_CONFIRMED`、`PROCESS_GONE_CONFIRMED`、`REQUEST_SENT_UNVERIFIED`、`SKIPPED_PROTECTED`、`SKIPPED_UNKNOWN` 等），禁止假成功。
- **模式 A（`auto` 自動選擇，推薦）**：Android 10–13 優先採用免 Root 原生背景回收；Android 14+ **絕不**呼叫無效的原生 API，改按使用者已明確授權之後端選用（`recents_a11y` 或 `shizuku`），若皆未授權則誠實回報「未清理：缺少支援的清理方式或授權」並正常繼續啟動序列。
- **模式 B（`native_bg` 原生背景程序清理，免 Root）**：`NativeBackgroundCleanupBackend.java` 僅在 API ≤ 33 執行，嚴格套用安全政策，誠實回報 `REQUEST_SENT_UNVERIFIED`；API ≥ 34 直接回報系統受限不呼叫無效 API。
- **模式 C（`recents_a11y` 最近使用任務清理，獨立無障礙）**：新增完全隔離的 `RecentsCleanupAccessibilityService.java`（配置 `res/xml/recents_cleanup_a11y_config.xml`），**完全不動既有 `AssistTriggerAccessibilityService.java`（維持 `canRetrieveWindowContent="false"` 零視窗讀取，確保 Gemini 方控語音零回歸）**。僅在使用者明確開啟後、於單次清理 session（上限 10 秒）透過語義節點辨識移除符合安全政策的普通 App 卡片；絕不盲滑、絕不點擊「全部關閉」、無法安全辨識時 Fail-Closed 回報 `UNVERIFIED_ON_PLATFORM`；車機背景自動觸發不搶前景操作 UI。
- **模式 D（`shizuku` 選用進階清理）**：整合開源 `dev.rikka.shizuku:api:13.1.5` 與 `provider:13.1.5` 實作 `ShizukuCleanupBackend.java`（車機不強制安裝；不執行任何未授權連線或任意 shell 指令，嚴格驗證合法 package name）。一般模式執行 `am kill` 並以 `pidof` 查驗程序狀態；「進階強制停止」須獨立總開關 + 逐 App 明確同意（預設皆關閉），且匯入 JSON 備份時強制重設為關閉。
- **共同不可覆寫安全政策（`BackgroundCleanupPolicy.java`）**：所有模式共用，永遠保護自身（含 `.debug`）、`FLAG_PERSISTENT`、Home 桌面、IME、無障礙服務、裝置管理員、目前前景 App、GMS、系統/電信/FYT/SYU/UIS7862/CAN Bus/倒車影像/ADAS/DVR/TPMS/OBD/方控/藍牙/音訊套件，並新增使用者自訂排除清單與免改動預覽（`previewCleanup()`）。

### 2.2 P0｜啟動序列、ACC 喚醒去重、逾時隔離與相簿可靠性
- **`LaunchSequenceCoordinator.java`**：保留 60 秒自動去重防重入，並強化 ACC 休眠喚醒判定（`QUICKBOOT_AFTER_FINISH_MIN_GAP_MS = 15_000L`），避免真實熄火休眠後短時間內重新通電被前一次已完成序列誤去重。
- **`SequentialLaunchService.java`**：改以 `CleanupEngine` 執行清理，加入 `ACTION_TEST_CLEANUP` / `ACTION_CANCEL_SEQUENCE`、`ServiceStateListener` 即時狀態通知與 `cleanupWorkerInFlight` 重疊防護，確保逾時或取消後遲到工作絕不誤殺新啟動之 App；維持 `sequenceHandler` / `guardHandler` 隔離，Wi-Fi / 藍牙 / OTA 守護不受序列取消影響。
- 保留 Google 相簿單項「重建任務模式（`NEW_TASK | CLEAR_TASK`）」、單項延遲、有限 1 次自動重試與誠實 Usage Access 判定；**實車對照前不宣稱 Google 相簿偶發未啟動問題已修復**。

### 2.3 P1｜Material 3 Expressive × Android Automotive 全新 UI 與設定相容
- **全面原生重設計**：重構為三目的地架構（`啟動管理` / `網路與語音` / `設定`），由 `MainActivity` 依實際 `screenWidthDp` 動態切換底部導覽（`< 600dp`）或左側 `NavigationRail`（`≥ 600dp`，零重複導覽），並於 `≥ 720dp` / `≥ 840dp` 呈現車機橫向雙欄布局。
- **淺色／深色獨立主題**：新增 `FytAutoStartApp.java` 與完整 `res/values/`、`res/values-night/` 色彩與尺寸 token，對比度均 ≥ 4.5:1，僅影響本 App 外觀，不更動 FYT 原廠日夜模式。
- **設定與備份遷移（`PrefsManager.java`）**：升級至 `backupFormatVersion = 3`，完整相容 v1（v1.2.x）與 v2（v1.3.0-beta.1）舊備份，匯入採原子寫入且強制重設高副作用強制停止偏好；新增 `exportPrivacySafeDiagnosticsText()` 隱私安全診斷匯出（不含螢幕內容、密碼、SSID 或搜尋關鍵字）。

---

## 3. 真實測試指令與驗證結果

| 驗證項目 | 實際執行指令 | 真實結果 |
|---|---|---|
| **單元測試（35 項）** | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon` | **PASS（35/35 通過，0 失敗，0 略過）**：`AppLaunchReliabilityHelperTest`(4)、`BackgroundCleanupPolicyTest`(6)、`CleanupCapabilityEvaluatorTest`(6)、`GitHubUpdateManagerTest`(5)、`LaunchSequenceCoordinatorTest`(6)、`PrefsManagerBackupTest`(6)、`RecentsNodeMatcherTest`(2) |
| **Android Lint（Debug & Release）** | `./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon` | **PASS（0 錯誤）**（僅保留既定車機 `ExpiredTargetSdkVersion` 設定，未擴大 suppression） |
| **正式簽章建置與憑證比對** | `BASELINE_APK=.../downloaded-v1.3.0-beta.1.apk ./scripts/build-signed-release.sh` | **PASS**：`apksigner` 驗證 V2 簽章憑證 SHA-256 = `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（與 `v1.2.3`、`v1.3.0-beta.1` 完全一致）；`aapt2` 驗證 `com.fyt.autostart`、`versionCode=8`、`versionName=1.3.0-beta.2`、`minSdk=26`、`targetSdk=29`；`unzip -tq` 與 `sha256sum -c` 通過 |
| **Android 10 (API 29) UI 視覺驗收** | 透過 `yuanav_api29_aosp`（`ANDROID_I_WANT_MY_TCG=yes` + SwiftShader）實機截圖 20 張並經 3 輪逐張審查修正 | **PASS**：覆蓋淺/深色、`800×480`、`1024×600`、`1280×720`、手機 `360dp`、彈窗/抽屜/診斷/空清單、`fontScale 1.3/2.0`，修正 8 項實見問題，Logcat 零崩潰、零 `WindowLeaked`（詳見 `reports/UI-VISUAL-QA.zh-TW.md`） |
| **Android 10 原生背景清理實測** | 啟動無害背景 App `com.yuanav.mobile`（實測 `pid=5551`）→ 真實點擊 UI `btnTestCleanupNow`（`mode=auto -> native_bg`） | **PASS**：保護略過 147 項系統/關鍵套件，對 2 個普通背景 App 送出回收請求；App 內部誠實記錄 `REQUEST_SENT_UNVERIFIED`（`attempted=2, confirmed=0, unverified=2`）；外部 ADB 獨立檢查 `pidof com.yuanav.mobile` 確認已被系統回收 |
| **Android 10 獨立無障礙清理實測** | 僅啟用 `RecentsCleanupAccessibilityService`（`AssistTriggerAccessibilityService` 維持關閉）→ 真實點擊 UI `btnTestCleanupNow`（`mode=recents_a11y`） | **PASS（安全 Fail-Closed）**：API 29 AOSP Quickstep 未開放可辨識最近任務節點，服務安全退出並誠實回報 `UNVERIFIED_ON_PLATFORM`（`attempted=0, confirmed=0`），零盲滑、零誤觸、零崩潰 |
| **正式簽章覆蓋升級實測** | 於 API 29 模擬器已安裝之正式簽章 `v1.3.0-beta.1`（`versionCode=7`）直接執行 `pm install -r FYT-AutoStart-v1.3.0-beta.2.apk` 並啟動 | **PASS**：免解除安裝直接升級為 `versionCode=8` / `1.3.0-beta.2`，啟動正式版 `MainActivity` 零崩潰 |

---

## 4. Gate D 功能回歸矩陣

| 功能區塊 | 驗證方式與狀態 |
|---|---|
| 開機廣播、倒數、手動測試、防重入、ACC 休眠喚醒 | 單元測試（`LaunchSequenceCoordinatorTest` 6 項）+ API 29 實機測試通過；FYT 實車廣播待實車驗證 |
| App 清單（增刪、搜尋、拖曳、上下移、原位編輯、復原） | UI 實機截圖 + 互動測試通過 |
| 音訊控制（音量、媒體鍵含自動鎖定前一個 App）與歌單搜尋 | 既有核心啟動邏輯保留，UI 編輯器與序列化相容測試通過 |
| 多模式清理、重建任務、有限重試與誠實診斷 | 單元測試（18 項）+ API 29 原生/無障礙實測通過；S25 Ultra Android 17 與 FYT 實車待實測 |
| 返回桌面、前台保活、WakeLock、`START_STICKY` 重建 | 單元測試與程式碼審查回歸通過；FYT 長時間休眠待實車驗證 |
| Wi-Fi 守護與藍牙自動重連 | `guardHandler` 隔離保留，新版「網路與語音」介面完整對應既有設定與按鈕；實車熱點/藍牙待實車驗證 |
| Gemini 語音浮層與方控捷徑 | `AssistTriggerAccessibilityService`（`canRetrieveWindowContent="false"`）與 `GeminiVoiceBridgeActivity` / 捷徑零修改，與獨立清理無障礙完全隔離 |
| 權限中心、JSON 備份還原（v1/v2/v3/損毀檔） | `PrefsManagerBackupTest`（6 項）含強制停止不隨匯入自動開啟測試通過；權限中心實機顯示通過 |
| GitHub OTA 分流（Stable/Beta、SemVer、驗簽、不降級） | `GitHubUpdateManagerTest`（5 項）+ 發布後真實 GitHub API 查驗通過 |
| 正式同簽章覆蓋安裝 | API 29 實機 `v1.3.0-beta.1` → `v1.3.0-beta.2` 覆蓋安裝通過 |

---

## 5. 尚未實機驗證之限制與風險揭露

1. **Samsung Galaxy S25 Ultra（Android 17 / One UI）未實機驗證**：受限於環境無實體 Android 17 / One UI 裝置，原生受限提示與 One UI 最近任務無障礙節點可讀性須由使用者依 `reports/PHONE-TEST.zh-TW.md` 實測回報。
2. **FYT L6315 / UIS7862 實體車機未實機驗證**：原廠 `com.syu.*` 服務保護、倒車影像/CAN Bus/方控相容性及 Google 相簿 4 組各 10 次冷開機／休眠喚醒對照，須依 `reports/VEHICLE-TEST.zh-TW.md` 於安全停車狀態實測，**本版尚未宣稱 Google 相簿問題已根治**。
