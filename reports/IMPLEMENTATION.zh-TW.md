# FYT-AutoStart v1.3.0-beta.1 實作與驗證報告

## 1. 基本資訊

- **專案**：FYT-AutoStart（`com.fyt.autostart`）
- **基準版本**：`main` @ `cecbca7`（`v1.2.3`，`versionCode = 6`）
- **開發分支**：`dev/v1.3.0-beta.1`
- **目標版本**：`v1.3.0-beta.1`（`versionCode = 7`）
- **開發環境**：Debian 13 Linux、`JAVA_HOME=/data/tools/jdk17`（JDK 17.0.21）、`ANDROID_HOME=/data/tools/android-sdk`（`compileSdk 36` / Build-Tools `36.0.0`）、Gradle `9.9.1` / AGP `9.1.0`
- **相容性維持**：`minSdk = 26`、`targetSdk = 29`、`applicationId = "com.fyt.autostart"`，未變更架構或任意拉高 SDK 版本

---

## 2. 基準功能盤點（v1.2.3）

接手時已完整檢視既有 13 支 Java 類別與全部布局/設定，基準功能如下：
1. **分頁 1（開機序列啟動）**：懸浮窗與忽略電池最佳化權限卡、開機自動啟動開關、結束後返回桌面核取方塊、長按拖曳/上下移/原位編輯/延遲微調、混排 App 與三種控制動作（媒體音量、媒體按鍵含自動鎖定前一個啟動 App、歌單關鍵字搜尋）、橫直向自適應排版與旋轉保護。
2. **分頁 2（網路 / 語音與更新）**：Android 10 精確定位權限、Wi-Fi 多組 SSID 優先級守護與斷線 2.5 秒防抖動切換、藍牙自動開啟與斷線重連 A2DP/Headset、Gemini 語音浮層轉發（`AssistTriggerAccessibilityService` 使用 `GLOBAL_ACTION_ASSIST` 且 `canRetrieveWindowContent="false"` + 外部 Assist fallback）、JSON 備份匯出/匯入、GitHub OTA 檢查與 `includeBeta` 既有開關。
3. **既有問題檢出**：
   - `SequentialLaunchService.cancelPendingSequence()` 呼叫 `mainHandler.removeCallbacksAndMessages(null)`，會將同一 `mainHandler` 上排程中的 Wi-Fi 重連、藍牙重連與靜默 OTA 檢查回呼一併取消。
   - `BootReceiver` 與 `MainActivity` 3 秒倒數共用 `ACTION_START_SEQUENCE`，若開機廣播與原廠自啟開啟 `MainActivity` 同時發生，會觸發競態重複啟動。
   - `GitHubUpdateManager` 僅取第一個 `.apk` 資產，未排除 `-unsigned.apk`/`-debug.apk`，下載後亦未驗證套件名稱、版本與簽章憑證相容性。
   - `app/build.gradle.kts` 含明文簽章密碼且將 `debug` 綁定至缺少的 `release` keystore，導致缺金鑰環境下無法直接建置或測試。

---

## 3. 本次實作內容

### 3.1 P0：啟動前清除後台（`BackgroundCleanupPolicy`）
- 新增全域開關「啟動前清除後台」，預設 `false`，升級後維持原行為。
- 僅在實際啟動序列開始前執行**一次**（非每次 `Activity.onCreate` 或每個項目執行前）。
- 支援兩種清理範圍：
  - `all_user_apps`（預設）：全部一般背景 App（自動排除系統與車機關鍵服務）。
  - `queue_only`：僅清理啟動清單中的 App（仍套用保護規則）。
- 支援清理後等待時間設定：預設 `2` 秒，可選 `1、2、3、5、10` 秒。
- **非阻塞與可取消**：於背景單執行緒 `ExecutorService` 執行，並設 10 秒硬逾時保護；取消序列或停止服務時立即標記 `AtomicBoolean` 並使 generation token 失效，不阻塞 UI 主執行緒，完成或逾時後繼續原啟動序列。
- **Android 10 / FYT ROM 技術能力與誠實揭露**：
  - 於 `AndroidManifest.xml` 新增 `KILL_BACKGROUND_PROCESSES` 一般權限，透過 `ActivityManager.killBackgroundProcesses()` 請求系統回收快取/背景程序。
  - **明確限制**：一般權限 App 無法呼叫 `forceStopPackage()`，無法強制停止前景服務，不會清除 App 資料/快取/帳號/設定/檔案，且 Android 10 不允許第三方 App 驗證他廠程序是否已實際終止。因此結果紀錄一律誠實標註為 `REQUESTED_UNVERIFIABLE` / `ATTEMPTED_UNVERIFIABLE`，絕不偽報「已終止全部背景程序」。
  - **不啟用無障礙最近任務盲點清除**：依需求評估，目前無 FYT 實機可驗證最近任務 UI 結構，且 `AssistTriggerAccessibilityService` 刻意保持 `canRetrieveWindowContent="false"` 零權限設計以維持 Gemini 語音穩定；因此不要求額外無障礙視窗讀取權限，也不啟用未驗證的最近任務清理方案。
- **保守保護規則**：
  - 永遠排除自身（含 `.debug`）、`FLAG_PERSISTENT` 套件、動態查詢之預設/所有 Home 桌面、已啟用輸入法（IME）與無障礙服務套件。
  - 內建系統/GMS/FYT/SoC 關鍵保護名單與段名關鍵字：`android`、`com.android.*`、`com.google.android.gms/gsf/webview/tts/inputmethod/googlequicksearchbox/projection.gearhead`、`com.syu.*`、`com.fyt.*`、`com.sprd.*`、`com.unisoc.*`、`com.zjinnova.*`、`com.carletter.*` 及 `canbus/backcar/rearcam/reverse/avm/steer/swc/mcu/bluetooth/dsp/systemui/telecom` 等；未知系統/原廠套件一律保守跳過。

### 3.2 P0：Google 相簿啟動可靠性（`AppLaunchReliabilityHelper`）
- **根因假設分析（未經實車驗證前不宣稱單一根因已證實）**：
  1. 休眠喚醒後殘留凍結的舊 Task，使標準 `NEW_TASK | RESET_TASK_IF_NEEDED` 僅將卡住的舊 Task 拉回前景。
  2. 冷開機早期 Google Play 服務 / MediaStore 尚未就緒，或背景啟動受 Android 10 BAL 限制。
  3. 序列中後續 App 緊接啟動搶走前景焦點。
- **實作對策**：
  - **單項目可選「重建任務模式」**：於 `LaunchItem` 新增 `recreateTask`（預設 `false`），點擊該 App 項目之 `✎` 按鈕可針對單一 App（如 `com.google.android.apps.photos`）開啟 `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`，不無條件套用至其他 App，且於介面註明不等於強制停止。
  - **可關閉的「啟動失敗自動重試」**：全域開關預設 `false`，最多重試 `1` 次（總計至多 2 次嘗試）；重試等待在推進下一個序列項目前完成，不會晚發搶走後續 App 前景。
  - **四態誠實結果判定**：
    - `CONFIRMED_FOREGROUND`：使用者明確授權選用的「使用情況存取權限（`PACKAGE_USAGE_STATS`）」後，經 `UsageStatsManager.queryEvents()` 確認 `ACTIVITY_RESUMED` / `MOVE_TO_FOREGROUND`。
    - `INTENT_SENT_UNVERIFIED`：`startActivity()` 未拋例外，但未授權使用情況存取權限（或無法查詢）——**不假裝驗證成功，亦不盲目重試**。
    - `LAUNCH_FAILED`：明確失敗訊號（找不到啟動 Intent、`startActivity()` 拋例外，或有 Usage Access 權限下未偵測到目標進入前景）；僅在可重試的明確失敗訊號（`START_ACTIVITY_EXCEPTION` / `NOT_OBSERVED_IN_FOREGROUND`）且開啟自動重試時重試 1 次。
    - `CANCELLED`：於驗證或等待期間被取消。
  - **可診斷紀錄**：於 `PrefsManager` 維護最多 100 筆非敏感診斷環形紀錄（時間戳、觸發來源、事件、套件名稱、嘗試次數、模式與結果），不含歌單關鍵字、帳號或 Wi-Fi 密碼，並於分頁 1 提供「檢視最近啟動診斷紀錄」視窗供車機無 ADB 排查。

### 3.3 P0：序列防重入、Handler 隔離與生命週期（`LaunchSequenceCoordinator`）
- **Handler 隔離**：將 `SequentialLaunchService` 的單一 `mainHandler` 拆分為 `sequenceHandler`（僅負責序列、清理、驗證、重試、返回桌面）與 `guardHandler`（負責 Wi-Fi、藍牙、靜默 OTA）。取消序列僅清除 `sequenceHandler` 與 `activeCleanupCancelFlag`，絕不誤殺 Wi-Fi/藍牙/OTA 工作。
- **觸發來源區分與去重**：
  - `BootReceiver` 區分冷開機（`boot`）與休眠喚醒（`quickboot`），並於 `LOCKED_BOOT_COMPLETED` 檢查 `UserManager.isUserUnlocked()` 避免 Direct Boot 崩潰。
  - 自動觸發（`boot`、`quickboot`、`activity_auto`）在序列執行中或 60 秒有效啟動週期內自動去重；`MainActivity` 亦會透過 `shouldSuppressActivityAutoCountdown()` 避免重複顯示 3 秒倒數。
  - `START_STICKY` 重建（`intent == null`）明確歸類為 `service_restart`，絕不無條件執行清理或重跑序列。
  - 手動測試（`manual_test`）保留顯式重跑能力，並遞增 generation token 使舊回呼立即失效。
- **WakeLock 預算與釋放**：`computeWakeLockTimeoutMs()` 納入所有項目延遲、清理逾時與等待、可選重試預算及返回桌面延遲（上下界 15 秒～15 分鐘）；於完成、取消、停止服務、`onDestroy` 及例外路徑確保釋放。

### 3.4 P1：Beta 更新分流與 APK 驗證（`GitHubUpdateManager`）
- 沿用既有 `ota_include_beta` 鍵值（既有使用者保留原設定，新安裝預設關閉），分頁 2 介面更新為「接收 Beta 測試版更新 (Prerelease)」並即時顯示目前頻道狀態（註明關閉 Beta 不會強制降級）。
- 強化版本排序與篩選：正確比較 `1.3.0 > 1.3.0-beta.10 > 1.3.0-beta.2 > 1.3.0-beta.1 > 1.2.3`；排除 draft、非語意版本 tag、`-unsigned.apk`、`-debug.apk` 與非 HTTPS 連結；同時檢查 GitHub `prerelease` 旗標與版本號 `-` 預發行後綴；關閉 Beta 絕不推薦舊版或強制降級。
- 下載完成喚起系統安裝前，新增 `verifyDownloadedApkFile()` 驗證：
  1. APK 解析完整性；
  2. `packageName` 必須與目前安裝套件一致；
  3. `versionCode` 與語意化 `versionName` 必須嚴格高於目前版本；
  4. 簽章憑證 SHA-256 必須與目前安裝版本相容；不符即刪除暫存 APK 並拒絕安裝。

### 3.5 設定遷移、備份與安全簽章建置
- `PrefsManager` 升級備份格式至 `backupFormatVersion = 2`，新增純 Java `BackupSnapshot` 解析/驗證邏輯：完整支援舊版 v1（v1.2.x）備份遷移（缺少欄位套用安全預設值），並於寫入 `SharedPreferences` 前完成全部型別驗證，確保格式錯誤不破壞現有設定。
- `app/build.gradle.kts` 移除明文密碼，改讀未追蹤 `signing.properties` 或 `FYT_KEYSTORE_*` 環境變數；新增 `signing.properties.example` 與 `.gitignore` 規則；缺金鑰時 `:app:assembleRelease` 產出未簽章 Release APK，而 `:app:verifyReleaseSigningConfig` / `:app:assembleSignedRelease` 明確失敗阻擋；`debug` 變體採 `.debug` 後綴與預設 debug 簽章以支援無痛並存測試。

---

## 4. 修改與新增檔案清單

### 新增檔案
- `app/src/main/java/com/fyt/autostart/BackgroundCleanupPolicy.java`
- `app/src/main/java/com/fyt/autostart/LaunchSequenceCoordinator.java`
- `app/src/main/java/com/fyt/autostart/AppLaunchReliabilityHelper.java`
- `app/src/debug/res/values/strings.xml`
- `app/src/test/java/com/fyt/autostart/PrefsManagerBackupTest.java`
- `app/src/test/java/com/fyt/autostart/BackgroundCleanupPolicyTest.java`
- `app/src/test/java/com/fyt/autostart/LaunchSequenceCoordinatorTest.java`
- `app/src/test/java/com/fyt/autostart/AppLaunchReliabilityHelperTest.java`
- `app/src/test/java/com/fyt/autostart/GitHubUpdateManagerTest.java`
- `signing.properties.example`
- `scripts/build-signed-release.sh`
- `HANDOFF.md`
- `reports/IMPLEMENTATION.zh-TW.md`
- `reports/VEHICLE-TEST.zh-TW.md`

### 修改檔案
- `app/build.gradle.kts`
- `.gitignore`
- `gradlew`（補上 Linux 可執行權限）
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/layout/fragment_launcher.xml`
- `app/src/main/res/layout/fragment_network_tools.xml`
- `app/src/main/java/com/fyt/autostart/LaunchItem.java`
- `app/src/main/java/com/fyt/autostart/PrefsManager.java`
- `app/src/main/java/com/fyt/autostart/SequentialLaunchService.java`
- `app/src/main/java/com/fyt/autostart/BootReceiver.java`
- `app/src/main/java/com/fyt/autostart/MainActivity.java`
- `app/src/main/java/com/fyt/autostart/LauncherTabFragment.java`
- `app/src/main/java/com/fyt/autostart/NetworkToolsTabFragment.java`
- `app/src/main/java/com/fyt/autostart/GitHubUpdateManager.java`

---

## 5. 真實測試指令與結果

| 驗證項目 | 指令 | 真實結果 |
|---|---|---|
| 單元測試（25 項） | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:testDebugUnitTest --no-daemon` | **PASS**（`PrefsManagerBackupTest` 5、`BackgroundCleanupPolicyTest` 5、`LaunchSequenceCoordinatorTest` 6、`AppLaunchReliabilityHelperTest` 4、`GitHubUpdateManagerTest` 5，共 25/25 通過，0 失敗） |
| Android Lint | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:lintDebug --no-daemon` | **PASS**（0 errors；僅針對 targetSdk 29 車機需求停用 `ExpiredTargetSdkVersion`） |
| 未簽章 Release 建置 | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:assembleRelease --no-daemon` | **PASS**（產出 `app-release-unsigned.apk`，`com.fyt.autostart` v7 / `1.3.0-beta.1`） |
| Debug 測試版建置 | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:assembleDebug --no-daemon` | **PASS**（產出 `app-debug.apk`，`com.fyt.autostart.debug` v7 / `1.3.0-beta.1-debug`） |
| 缺金鑰簽章阻擋驗證 | `JAVA_HOME=/data/tools/jdk17 ANDROID_HOME=/data/tools/android-sdk ./gradlew :app:verifyReleaseSigningConfig --no-daemon` | **EXPECTED FAIL**（明確列出缺少之 keystore 路徑與憑證項目並中止） |
| Android 10 模擬器測試 | `emulator -avd yuanav_api29_gms -no-window ...` | **BLOCKED**（目前帳號不在 `kvm` 群組：`kvm:x:993:`，無法啟動 x86_64 模擬器；未擅自更動系統全域群組權限） |

---

## 6. 未驗證事項與風險揭露

1. **尚未進行 FYT UIS7862 Android 10 實車測試**：所有涉及真實車機 ROM 行為之項目（含 Google 相簿偶發未啟動改善成效、`killBackgroundProcesses()` 在 FYT ROM 的實際體感、休眠喚醒廣播 `QUICKBOOT_POWERON`、原廠 `com.syu.*` 服務無干擾性、Wi-Fi/藍牙/Gemini 方控實機回歸）皆列於 `reports/VEHICLE-TEST.zh-TW.md`，待車機實測確認。
2. **尚未產出正式簽章 APK**：須待第二階段取得原始 `fyt_autostart.jks` 與密碼並通過 v1.2.3 憑證 SHA-256 比對後建置。
3. **Android 10 背景清理邊界**：`killBackgroundProcesses()` 無法終止具前景服務之他廠 App，也無法驗證是否終止成功，屬 Android 10 一般權限平台固有上限，已在 UI 與報告如實揭露。
