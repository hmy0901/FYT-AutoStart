# FYT-AutoStart v1.3.0-beta.2 背景清理能力研究與矩陣（CLEANUP-CAPABILITY）

## 1. 背景與三種清理結果定義

在 `v1.3.0-beta.1` 實測中，使用者於 **Samsung Galaxy S25 Ultra（Android 17）** 回報「沒有成功清除後台」。本文件在實作 `v1.3.0-beta.2` 前，依據 Android 官方文件與各平台實作邊界，明確區分三種不同語意與副作用的清理結果，避免混淆或誤報：

| 結果類型 | 實際定義 | 副作用與邊界 | 能否證明其他項 |
|---|---|---|---|
| **1. 清除最近使用任務**（`TASK_REMOVED_CONFIRMED`） | 等同使用者開啟系統「最近使用的應用程式（Recents）」並將符合安全政策的單張任務卡片移除 | 僅移除 Recents 卡片；**不必然**終止其背景服務、同步排程或快取程序 | 不可據此宣稱程序已停止 |
| **2. 回收背景程序**（`REQUEST_SENT_UNVERIFIED` / `PROCESS_GONE_CONFIRMED`） | 請求系統回收符合條件的快取／背景程序（如 API 26–33 原生 `ActivityManager.killBackgroundProcesses()`，或經 Shizuku 授權之 `am kill`） | 不清除 App 資料/快取/帳號/設定；不會終止前景服務；原生 API 無法在 Android 10 上驗證他廠程序是否真的終止 | 不等同清除最近任務，亦不等同強制停止 |
| **3. 強制停止指定應用程式**（Shizuku 選用進階，需獨立授權與逐 App 同意） | 透過使用者自行授權之合法 Shell 能力（Shizuku `am force-stop <pkg>`）終止該套件程序並取消其排程／廣播喚醒，直至再次啟動 | **高副作用**：會中止通知推播、背景同步、Widget 與排程，但仍不刪除資料或帳號 | 預設關閉、必須逐 App 明確同意、不可自動啟用 |

---

## 2. 官方文件與平台能力查核

### 2.1 Android 14（API 34+）`ActivityManager.killBackgroundProcesses()` 行為變更（解釋 S25 Ultra / Android 17 失敗根因）

- **官方文件**：
  - Android 14 Behavior changes: all apps — *Apps can kill only their own background processes*
    https://developer.android.com/about/versions/14/behavior-changes-all#kill-background-processes
  - `ActivityManager.killBackgroundProcesses(String)` API 參考
    https://developer.android.com/reference/android/app/ActivityManager#killBackgroundProcesses(java.lang.String)
- **關鍵技術事實**：
  1. 自 **Android 14（API 34 / UPSIDE_DOWN_CAKE）** 起，此變更套用於**所有在該裝置上執行的 App（無論 `targetSdk` 為何，即便本專案維持 `targetSdk = 29` 仍受限）**。
  2. 第三方 App 呼叫 `killBackgroundProcesses(otherPkg)` 時，系統直接忽略不對他廠程序產生效果，並於 Logcat 輸出 `Invalid packageName: <pkg>`。
  3. 這直接解釋為何 `v1.3.0-beta.1` 在 Galaxy S25 Ultra（Android 17）上呼叫原生 API 完全無效，且先前僅因 `void` 無例外而記錄 `REQUESTED_UNVERIFIABLE`。
- **Android 10（API 29 / FYT UIS7862）真實邊界**：
  1. API 29 仍允許具 `KILL_BACKGROUND_PROCESSES` 權限之一般 App 對其他套件發送快取背景程序回收請求。
  2. 但系統不會終止正在前景執行或具活躍 Foreground Service 的程序，且 Android 5.1+ 起 `getRunningAppProcesses()` 僅回傳自身程序，因此原生 API 的 `void` 回傳**絕不能**視為「所有程序已終止」，必須誠實標示為 `REQUEST_SENT_UNVERIFIED`。

### 2.2 無障礙最近使用任務清理（`AccessibilityService`）

- **官方文件**：
  - `AccessibilityService.GLOBAL_ACTION_RECENTS`：https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#GLOBAL_ACTION_RECENTS
  - `AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS`：https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo.AccessibilityAction#ACTION_DISMISS
  - `AccessibilityService` 設計與最小權限規範：https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- **平台差異與安全設計**：
  - **AOSP / Launcher3 / Quickstep（如 Android 10 AOSP 模擬器與部分原生車機/Pixel）**：Recents 視窗由 `com.android.systemui` / `com.android.launcher3` / `com.google.android.apps.nexuslauncher` 提供，任務卡片節點具語意標題/描述並支援 `ACTION_DISMISS` 或語意關閉按鈕。
  - **Samsung One UI（Galaxy S25 Ultra / Android 17）**：Recents 實作於 `com.sec.android.app.launcher` 與 Samsung `SystemUI`，節點階層與資源 ID 不同於 AOSP；在**缺乏實機取得真實 UI 節點樹前，不捏造未驗證資源 ID 或固定座標盲滑**，僅透過語意節點比對、`ACTION_DISMISS` 與可驗證的移除前後檢查運作，若 One UI 未暴露標準可關閉節點或無法安全辨識，會誠實回報 `SKIPPED_UNKNOWN` / `UNVERIFIED_ON_PLATFORM` 並退出，不盲目點擊「全部關閉」。
  - **FYT 原廠 ROM（UIS7862 / Android 10）**：車機於開機或行駛途中可能隨時切入倒車影像、原廠提示或 CAN 狀態畫面，**禁止在車機自動開機序列中搶前景開啟最近任務畫面**；車機自動序列僅走免 UI 後端，最近任務模式於車機端限定安全停車下之手動操作且必須驗證當前視窗屬於已知 Recents 介面。
  - **服務嚴格隔離**：建立獨立的選用無障礙服務 `RecentsCleanupAccessibilityService`（預設未啟用、僅於顯式清理 session 期間處理事件、最多 10 秒硬上限），**完全不動**既有 `AssistTriggerAccessibilityService`（維持 `canRetrieveWindowContent="false"` 零視窗讀取，確保 Gemini 方控語音零影響）。

### 2.3 Shizuku 選用進階清理後端（`dev.rikka.shizuku:api` 13.1.5）

- **官方文件與來源**：
  - Shizuku 官方 API 儲存庫與文件：https://github.com/RikkaApps/Shizuku-API
  - Maven Central 套件：`dev.rikka.shizuku:api:13.1.5`、`dev.rikka.shizuku:provider:13.1.5`
- **技術能力與授權限制**：
  - 透過使用者自行安裝並啟動的 Shizuku（手機 Android 11+ 可用無線偵錯啟動；車機 Android 10 須透過電腦 ADB 啟動且**重開機後會失效**，因此車機絕不強制要求 Shizuku）。
  - 本 App 採 `IShizukuService.newProcess(...)` 執行嚴格白名單指令：
    - 預設安全模式：`am kill --user current <validated_pkg>`（等同 Shell 級別背景回收，於 Android 14–17 有效，不停止推播/排程）。
    - 選用強制停止（預設關閉、需獨立開關 + 逐 App 明確同意）：`am force-stop <validated_pkg>`。
    - 獨立驗證：清理前後執行 `pidof <validated_pkg>`，僅在原本存在程序且清理後確實消失時才回報 `PROCESS_GONE_CONFIRMED`；若程序仍存活則誠實回報 `REQUEST_SENT_UNVERIFIED`（標註仍存活，例如具前景服務）。
  - 嚴格以正則 `^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$` 驗證套件名稱，**絕不**接受或組裝任意 shell 字串。

---

## 3. 清理能力矩陣（區分理論支援、授權、連線、可執行與已驗證）

| 模式 / 後端 | 實際作用 | API 26–33（含 Android 10 FYT） | API 34+（含 Android 14–17 / S25 Ultra） | 所需授權 | 自動模式行為 | 本版實測驗證狀態 |
|---|---|---|---|---|---|---|
| **模式 B：原生背景程序清理**（`native_bg`） | 請求系統回收快取背景程序（不移除 Recents 卡片、不強制停止） | 理論支援；免額外授權（安裝時 `KILL_BACKGROUND_PROCESSES`）；結果無法驗證（`REQUEST_SENT_UNVERIFIED`） | **不支援**（Android 14+ 系統阻擋回收他廠程序，直接回報 `UNSUPPORTED` 不做無效呼叫） | 無（安裝權限） | API < 34 預設採用；API ≥ 34 **絕不採用** | API 29 模擬器實測；FYT 實車待測；Android 17 依官方文件停用無效呼叫 |
| **模式 C：最近使用任務清理**（`recents_a11y`） | 逐項移除可辨識且通過安全政策的 Recents 卡片（不代表程序終止） | 理論支援（AOSP / 已知 Launcher）；**車機自動啟動禁用搶前景**，僅限安全手動或一般手機 | 理論支援（須實機確認 One UI 節點是否暴露 `ACTION_DISMISS` 或語意關閉動作） | 使用者手動開啟獨立「最近任務清理無障礙服務」 | API ≥ 34 且已授權連線時可選用；未授權不靜默切換 | API 29 AOSP 模擬器實測；**S25 Ultra One UI / FYT 實車標註待實測** |
| **模式 D：Shizuku 進階清理**（`shizuku`） | 預設 `am kill` 背景回收 + `pidof` 驗證；選用獨立開關+逐 App 同意之 `am force-stop` | 理論支援，但車機 Android 10 重開機後 Shizuku 會失效，不推薦車機自動開機依賴 | 理論支援（手機無線偵錯啟動 Shizuku 後可用，支援 `pidof` 實證驗證） | 使用者自行安裝並啟動 Shizuku + 授予本 App Shizuku 權限 | 僅在安裝、Binder 存活、已授權且原生受限（或使用者指定）時採用；預設僅 `am kill`，不暗中強制停止 | 單元測試與狀態機驗證完成；**S25 Ultra 實機 Shizuku 待實測** |

---

## 4. 共同安全政策（所有後端強制共用）

1. **不可覆寫的系統與車機保護名單**：
   - 自身（`com.fyt.autostart`、`.debug`）、`FLAG_PERSISTENT` 套件、所有 Home 桌面、已啟用 IME 輸入法、已啟用無障礙服務、裝置管理員。
   - 系統與 GMS 核心：`android`、`com.android.*`、`com.google.android.gms`、`gsf`、`webview`、`tts`、`inputmethod`、`googlequicksearchbox`、`projection.gearhead`、`vending`。
   - 車機與硬體關鍵套件：`com.syu.*`、`com.fyt.*`、`com.sprd.*`、`com.unisoc.*`、`com.zjinnova.*`、`com.carletter.*` 及含 `canbus` / `backcar` / `rearcam` / `reverse` / `avm` / `dvr` / `adas` / `tpms` / `obd` / `steer` / `swc` / `mcu` / `dsp` / `bluetooth` / `btphone` / `radio` / `systemui` / `telecom` 等段名之套件；未知系統/原廠套件保守排除。
2. **使用者自訂排除清單**：使用者可額外排除任意一般 App（如導航、通訊、音樂），不可覆寫上述系統保護名單。
3. **前景與活躍工作保護**：排除目前前景 App、近期活躍導航/通話/播放中媒體（可觀測時），且有疑慮即跳過（`SKIPPED_ACTIVE_OR_FOREGROUND` / `SKIPPED_UNKNOWN`）。
4. **絕不破壞資料**：不清除任何 App 資料、快取、帳號、登入狀態或照片，不停用/解除安裝 App，不修改系統或 MCU 設定。
5. **逾時與取消隔離**：每次清理具備獨立 session token、取消旗標與 10 秒硬上限；逾時或取消後立即阻止任何遲到動作誤殺後續啟動之 App。

---

## 6. 本版實際測試觀測與未驗證清單（誠實揭露）

### 6.1 已實測環境：Android 10 (API 29) AOSP 模擬器（`yuanav_api29_aosp`）
1. **原生背景程序清理（`mode=auto` → `native_bg`，真實點擊 UI「測試清理」）**：
   - 測試前啟動無害背景測試 App `com.yuanav.mobile` 並返回桌面，ADB 觀測 `pidof com.yuanav.mobile = 5551`。
   - 執行 `all_user_apps` 範圍清理：安全政策自動保護並略過 **147 個系統／持久／桌面／關鍵套件**，僅對 **2 個無害一般背景 App** 送出 `killBackgroundProcesses()` 請求。
   - **結果誠實性**：App 內部如實回報 `attemptedCount=2, confirmedCount=0, unverifiedCount=2`（`REQUEST_SENT_UNVERIFIED`），不假造「全部終止」。外部 ADB 獨立檢查 `pidof com.yuanav.mobile` 顯示該背景程序已被系統實際回收（`gone`）。
2. **獨立最近任務無障礙服務（`mode=recents_a11y`，僅啟用 `RecentsCleanupAccessibilityService`）**：
   - 確認既有 `AssistTriggerAccessibilityService`（Gemini 語音服務）完全未啟用且未受干擾。
   - 於 Android 10 AOSP Quickstep 介面執行測試時，因系統未對無障礙視窗開放可安全辨識的最近任務卡片節點，服務 **Fail-Closed 安全退出**，如實回報 `backendStatus=UNVERIFIED_ON_PLATFORM`、`attemptedCount=0`、`confirmedCount=0`（原因：`無法讀取最近使用任務視窗節點（此 ROM 可能限制無障礙檢視最近任務）`），未進行任何盲滑或點擊「全部關閉」，亦無崩潰。

### 6.2 尚未實機驗證之目標平台（不得宣稱已通過）
- **Samsung Galaxy S25 Ultra（Android 17 / One UI）**：尚未實測原生模式 UI 狀態、One UI 最近任務無障礙節點可讀性與移除效果、選用 Shizuku 無線偵錯背景回收與強制停止 opt-in 流程（待依 `reports/PHONE-TEST.zh-TW.md` 實測）。
- **FYT L6315 / UIS7862（Android 10 原廠 ROM）**：尚未實測原廠 `com.syu.*` 服務保護、冷開機 / ACC 休眠喚醒 4 組各 10 次 Google 相簿對照成功率（待依 `reports/VEHICLE-TEST.zh-TW.md` 實測）。

