# 獨立最近任務無障礙生命週期管理與可替換架構設計（ACCESSIBILITY-LIFECYCLE）

> **適用版本**：`v1.3.0-beta.2.diag.3`（`versionCode = 11`）起  
> **階段立場聲明**：使用者實車回報「無障礙設定開啟一段時間後疑似消失」。依 Phase 3 指令，**本階段先暫時假設系統無障礙授權正常可用，不深入追查該異常根因、不修改 ROM、不自動切換系統設定或嘗試繞過權限**；但本階段完整建立了「狀態分離、可替換管理介面、合法唯讀事件記錄與斷線安全降級」，以便下一階段若確認為 FYT ROM 行為異常，只需抽換 Adapter / Policy 而無需重寫逐卡引擎、UI 或啟動序列。

---

## 1. 架構與可替換介面

| 元件 | 檔案 | 職責 |
|---|---|---|
| **Gateway 介面與狀態模型** | [RecentsAccessibilityGateway.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/RecentsAccessibilityGateway.java) | 定義 `AuthorizationState`、`ConnectionState`、`SessionState`、`CancelReason`、不可變 `AccessibilityHealth`、`LifecycleEvent`、`observe()`（可退訂防洩漏）、有界 `awaitReady()` 與 `cancelSession()`。 |
| **可替換恢復政策介面** | [AccessibilityRecoveryPolicy.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/AccessibilityRecoveryPolicy.java) | 定義 `evaluate(health, triggerContext)` 與 Phase 3 預設實作 `DefaultRecoveryPolicy`（僅合法觀測、手動設定引導、有界自然重連等待 1500ms、安全略過或中斷檢查點暫停）。 |
| **預設 Android 實作與注入點** | [AndroidRecentsAccessibilityGateway.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/AndroidRecentsAccessibilityGateway.java) | 以 `WeakReference<RecentsCleanupAccessibilityService>` 持有服務（不無限期強引用）、獨立讀取 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 精確比對 `RecentsCleanupAccessibilityService`（絕不與 Gemini 混淆）、持久化最近 80 筆去識別生命週期事件（含跨程序 PID 變化偵測）；提供 `setGatewayForTestingOrAdapter()` 與 `setRecoveryPolicy()` 供單元測試與未來 FYT Adapter 替換。 |

---

## 2. 嚴格正交之三維狀態表（絕不混用「開關已開」＝「服務已連」＝「掃描成功」）

| 維度 | 列舉值 | 判定來源 |
|---|---|---|
| **Authorization（無障礙授權）** | `GRANTED` / `DISABLED` / `UNKNOWN` | 透過公開 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` 嚴格比對 `com.fyt.autostart/.RecentsCleanupAccessibilityService`（或全名）；**絕不再以 `instance != null` 冒充已授權**。 |
| **Connection（服務連線）** | `CONNECTED` / `DISCONNECTED` / `CONNECTING` / `UNKNOWN` | 依實際 `onServiceConnected()`、`onUnbind()`、`onDestroy()` 與 `WeakReference` 存活判定；App 程序重啟時一律重置重探，**永不信任舊進程留存的 `connected=true`**。 |
| **Session（清理會話）** | `IDLE` / `SCANNING` / `ACTION_IN_FLIGHT` / `CANCELLING` / `ENDED` | 與授權／連線正交；`onInterrupt()` 僅記錄中斷並取消當前清理，不誤判為授權遭撤銷。 |

### 狀態對應行為矩陣（`DefaultRecoveryPolicy`）

| 狀態組合 | 觸發情境 | 當次決策（`RecoveryAction`） | UI 顯示與對啟動序列之影響 |
|---|---|---|---|
| `GRANTED` + `CONNECTED` | 停妥手動逐卡測試 | `PROCEED_MANUAL_CLEANUP` | 顯示「無障礙授權：已授權｜服務連線：已連線」，允許安全停車單卡試驗 |
| `GRANTED` + `CONNECTED` | 車機冷開機／ACC 自動觸發 | `SKIP_CLEANUP_CONTINUE_SEQUENCE` (`CAR_AUTO_TRIGGER_BLOCKED_FOR_DRIVING_SAFETY`) | 未有可靠停車訊號前絕不開啟最近任務，安全略過清理並正常繼續啟動序列 |
| `GRANTED` + `DISCONNECTED` / `CONNECTING` | 停妥手動測試 | `AWAIT_NATURAL_RECONNECT`（上限 1500ms，含於總時限內） | 短暫等待 OS 自然連線，逾時即略過不報假成功 |
| `GRANTED` + `DISCONNECTED` / `CONNECTING` | 自動開機／喚醒 | `SKIP_CLEANUP_CONTINUE_SEQUENCE` | 顯示「已授權但未連線」，略過清理並正常執行原啟動序列 |
| `DISABLED` | 停妥手動測試 | `GUIDE_USER_TO_SETTINGS` | 顯示「無障礙未授權」，由使用者手動決定是否前往系統無障礙設定 |
| `DISABLED` | 自動開機／喚醒 | `SKIP_CLEANUP_CONTINUE_SEQUENCE` | 絕不在開機彈出設定頁，直接安全略過並正常繼續啟動序列 |
| `UNKNOWN` 或 `DISABLED + CONNECTED` 矛盾 | 任何情境 | `SKIP_CLEANUP_CONTINUE_SEQUENCE` (`A11Y_STATE_CONTRADICTION_OR_UNKNOWN`) | Fail-closed：拒絕派送動作，顯示「狀態未確認」 |
| 任一動作已進入 `ACTION_IN_FLIGHT` 時服務斷線／撤銷 | 執行中途斷線 | `PAUSE_FOR_USER_CHECKPOINT` (`ACTION_IN_FLIGHT_SERVICE_LOST`) | 作廢 generation、立即中止後續卡片動作、標記 `inFlightUncertain=true` 並由首頁檢查點卡片讓使用者手動決定「略過清理，繼續剩餘／忽略」 |

---

## 3. 生命週期事件資料欄位（Bounded Ring Buffer，上限 80 筆）

每筆事件僅記錄去識別結構欄位，**絕不儲存其他 App 畫面文字、通知、帳密或連續 AccessibilityEvent 串流**：

- `wallTimeMs`、`elapsedMs`、`eventType`（`ON_CONNECTED` / `ON_UNBIND` / `ON_INTERRUPT` / `ON_DESTROY` / `AUTH_CHECK` / `SESSION_*` / `PROCESS_PID_CHANGE`）
- `authTransition`（`old->new`）、`connTransition`（`old->new`）
- `serviceGeneration`、`pidBefore`、`pidAfter`、`triggerSource`、`sessionId`、`reason`
- 即使無障礙未授權或已斷線，透過「權限中心 → 重新檢查狀態」、「查看啟動診斷」或「FYT 原廠診斷匯出」仍可完整輸出此事件紀錄。

---

## 4. 嚴格禁止事項與與 Gemini 服務隔離

1. **禁止事項**：絕不自動重開無障礙開關、絕不使用 `WRITE_SECURE_SETTINGS` / Root / 隱藏 API / 攔截系統設定頁、絕不以無障礙替自己點擊同意、絕不新增常駐前景服務或 watchdog 企圖逃避系統限制、絕不自動切換成 Shizuku 或 `native_bg` 冒充成功。
2. **Gemini 隔離**：既有 [AssistTriggerAccessibilityService.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/AssistTriggerAccessibilityService.java) 與 [accessibility_service_config.xml](file:///data/Antigravity/FYT-AutoStart/app/src/main/res/xml/accessibility_service_config.xml)（`canRetrieveWindowContent="false"`）**零改動**；兩個無障礙服務授權與 UI 完全分開。

---

## 5. 尚未釐清之根因與下一階段追查入口

- **目前未知**：實車僅有 1932 會話當下 `enabled=true, connected=true`；尚無證據分辨使用者感受的「過一陣子消失」屬於：(a) Android `enabled_accessibility_services` 遭 ROM 清除、(b) 授權仍為 `GRANTED` 但服務進程被 ROM 回收／`onUnbind`、(c) 裝置休眠喚醒後系統未重綁、或 (d) 設定 UI 顯示異常。
- **下一階段追查入口**：使用者安裝 `diag.3` 後，於開啟無障礙之當下、數分鐘後、切換 App 後、休眠喚醒後及重開 App 後，分別點擊「權限中心 → 重新檢查狀態」並匯出診斷報告，即可從 `recentsAccessibilityLifecycle.lifecycleEvents` 精確區分 `authTransition` 與 `connTransition`，作為 Phase 4 是否替換 `AccessibilityRecoveryPolicy` 或調整架構之唯一依據。
