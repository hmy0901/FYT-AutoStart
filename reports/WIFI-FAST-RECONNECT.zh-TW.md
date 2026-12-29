# FYT-AutoStart v1.3.0 事件驅動 Wi-Fi 快速斷線重連工程與驗證報告（WIFI-FAST-RECONNECT）

> **誠實狀態聲明**：
> - 本報告完整記錄 `v1.3.0` 正式版之事件驅動 Wi-Fi 快速斷線重連架構、Android 10（API 29）平台 API 邊界分析、FakeClock 確定性單元測試結果（**11/11 PASS**，涵蓋規格 T11–T23、T26、T28）與隱私去敏診斷設計。
> - **單元測試（FakeClock）不等於實體車機無線實測**：本機開發環境無實體 FYT L6315 / SPRD `ums512_1h10` 車機與真實多 AP／熱點無線環境，所有實體車機 A→B 切換時間、DHCP／IP 取得時間與 OEM ROM `enableNetwork()` 實際放行能力均誠實標示為 **`NOT_TESTED`**，切勿將模擬器連線狀態或 FakeClock 的 0 ms 邏輯決策時間當作實車表現。
> - **絕不把 1 秒檢查間隔保證為 1 秒完成連線**：極速模式的「1 秒」代表「無可用網路時每 1 秒檢查重試條件」，並非無線掃描、認證或取得 IP 之硬體保證。

---

## 1. 舊版邏輯根因與瓶頸分析（v1.2.3 / beta.2 基準）

檢視 `v1.3.0` 之前 `SequentialLaunchService.java` 原有 Wi-Fi 重連實作，確認存在下列主要瓶頸與風險：

1. **固定冷卻延遲拖慢斷線反應**：舊版在 `NetworkCallback.onLost` 與 `NETWORK_STATE_CHANGED_ACTION` 之間套用固定 `2.5 秒` 防抖動冷卻，導致明確斷線後仍浪費數秒才能開始評估備援 SSID。
2. **缺乏與啟動序列的執行緒隔離**：Wi-Fi 延遲工作與啟動序列共用主執行緒 `Handler`，啟動序列取消或重入時存在互相干擾與排程延遲風險。
3. **無單飛（Single-Flight）與連線建立保護**：未以 generation 與單飛鎖保護正在 association／DHCP 中的連線，重複事件可能重覆派發重連，打斷系統既有協商。
4. **未嚴格區分「Wi-Fi 連線」與「Internet 驗證」**：若誤以預設網路（可能為行動網路／乙太網路）或 `NET_CAPABILITY_VALIDATED` 判斷，會在車機連上無網際網路之 Wi-Fi（如行車記錄器、Captive Portal 或手機熱點暫時無訊號）時誤判斷線而錯切。
5. **未區分 Android 10+ 平台限制與真正成功**：在標準 Android 10+（API 29+）中，`getConfiguredNetworks()`、`enableNetwork()`、`reconnect()`、`setWifiEnabled()` 可能回傳空清單或 `false`；若未實質檢查回傳值與後續 link 狀態，會誤把 API 呼叫或 `WifiNetworkSuggestion` 視為已經連上。
6. **未對失敗 SSID 實施短期冷卻與掃描節流退避**：若首選 A 已消失或驗證失敗，容易反覆嘗試 A 或過度頻繁呼叫 `startScan()` 觸發系統掃描節流。

---

## 2. Android 10（API 29 / `targetSdk = 29`）平台 API 能力與邊界證據

本版（`minSdk = 26`、`targetSdk = 29`）全程僅使用 Android 公開合法 API，**零 hidden API、零 reflection、零 Root、零 ADB、零 Shizuku、零無障礙模擬點擊、零反覆切換 Wi-Fi 開關（OFF/ON）**：

| API / 機制 | 公開平台規格（Android 10 / API 29） | 本版實作與邊界處理 |
|---|---|---|
| `ConnectivityManager.registerNetworkCallback` | 僅指定 `addTransportType(TRANSPORT_WIFI)`（**不加** `NET_CAPABILITY_INTERNET` 或 `NET_CAPABILITY_VALIDATED`） | 準確觀測任何 Wi-Fi 實體連線（含無 Internet、Captive Portal、非預設網路），與行動網路／乙太網路完全解耦 |
| `WifiManager.WIFI_STATE_CHANGED_ACTION` / `SCAN_RESULTS_AVAILABLE_ACTION` / `SUPPLICANT_STATE_CHANGED_ACTION` | 公開系統廣播 | 偵測使用者手動關閉 Wi-Fi（立即進入 `WIFI_DISABLED`、不偷開）、接收新鮮掃描事件、辨識 `ASSOCIATING` / `FOUR_WAY_HANDSHAKE` 等正在協商狀態並加以保護 |
| `WifiManager.getConfiguredNetworks()` / `enableNetwork()` / `reconnect()` | **標準 AOSP Android 10+** 對一般第三方 App 回傳空清單或 `false`；部分 **FYT OEM Android 10 ROM** 可能保留 legacy 行為 | 於 `AndroidWifiGuardController` 合法呼叫並嚴格檢查回傳結果；若平台拒絕或回傳空清單，**絕不偽裝成功**，誠實進入 `PLATFORM_RESTRICTED_WAIT` 並於 UI 提供系統 Wi-Fi 設定入口（`Settings.Panel.ACTION_WIFI` / `Settings.ACTION_WIFI_SETTINGS`） |
| `WifiManager.setWifiEnabled()` | API 29+ 一般第三方 App 被系統拒絕（回傳 `false`） | 僅於 `API <= 28` 且使用者開啟「開機自動連網」時合法嘗試；API 29+ 永不反覆呼叫，且任何版本於使用者手動關閉 Wi-Fi 後皆絕不偷開 |
| `WifiNetworkSpecifier` | Android 10+ 僅建立 **local-only（無網際網路）** 臨時連線且強制彈出系統選擇器 | **明確不採用**，避免行駛中彈窗與破壞車機一般上網連線 |
| `WifiNetworkSuggestion` | 僅提交系統建議，由系統自行決策且不保證即時切換 | 不將 suggestion 提交視為「已連線」；一切連線認定僅以真實 `TRANSPORT_WIFI` 連線事件為準 |
| `WifiManager.startScan()` | Android 9/10+ 前台每 2 分鐘限 4 次、背景每 30 分鐘限 1 次 | 優先重用 `getScanResults()` 新鮮結果（30 秒內）；僅於斷線且無新鮮結果時按退避節奏（初始 `30s`、遭節流指數退避至 `120s`）請求掃描，絕不每秒 `startScan()` |

---

## 3. 核心架構與狀態機設計

### 3.1 模組分工與執行緒隔離
- **`WifiReconnectConfig.java`**：定義極速模式（`turbo`，固定 1 秒條件檢查）與自訂模式（`custom`，可選 `{1, 2, 3, 5, 10}` 秒）、保留原始語義的 SSID 正規化（去外層引號、保留大小寫與 Unicode、去重保序），以及會話內隱私別名對照（`SSID#A`、`SSID#B`…）。
- **`WifiFastReconnectEngine.java`**：純 Java 事件驅動狀態機，透過可注入 `Clock`（單調時鐘 `elapsedRealtimeMs`）與 `PlatformBackend` 達成 100% 確定性測試。
- **`AndroidWifiGuardController.java`**：Android 系統介面封裝，所有 `NetworkCallback`、BroadcastReceiver 與排程計時器均運行於 `SequentialLaunchService` 獨立建立的 `HandlerThread("FytWifiGuardActor")` 上，與開機啟動序列（如 20 秒項目等待）、藍牙重連、OTA 檢查完全隔離，互不阻塞、互不誤取消。

### 3.2 狀態機轉換與核心不變量

```text
GUARD_DISABLED           : 使用者關閉 Wi-Fi 守護（停止所有待執行任務與排程）
WIFI_DISABLED            : 使用者或系統關閉 Wi-Fi 硬體（尊重使用者意願，絕不偷開）
NO_TARGETS               : 未設定任何指定 SSID
PERMISSION_MISSING       : 缺少精確定位權限（無法安全檢視掃描／SSID）
SUSPENDED                : 服務停止或系統休眠暫停

OBSERVING                : 啟動／喚醒初期立即抓取現況（不等待第一個週期）
CONNECTED_IDLE           : ★ 任何 Wi-Fi 連線中（不論是否在清單、是否高優先、有無 Internet、是否 Captive Portal）
                           → 主動 scan 次數 = 0、主動 connect/switch 次數 = 0
DISCONNECTED_SELECTING   : 確認無 Wi-Fi 連線且未在 association/DHCP 中 → 立即依優先序與新鮮掃描選取候選
CONNECTING_SINGLE_FLIGHT : 單飛鎖定單一目標連線請求（含 generation 與 10 秒有界逾時，期間絕不重發）
NO_CANDIDATE_WAIT        : 目前無可用候選或均在冷卻中 → 依模式（1s 或自訂 1/2/3/5/10s）檢查重試條件並遵守掃描退避
PLATFORM_RESTRICTED_WAIT : Android 10+ 平台限制導致 App 無法直接控制已儲存網路 → 誠實呈現系統受限狀態並配合系統選網
```

### 3.3 候選選取、單飛保護與防競態規則
1. **已連線零干預鐵律**：在 `CONNECTED_IDLE` 期間，即使 RSSI 下降、Internet validation 失敗、Captive Portal 出現、清單重新排序、或掃描到更高優先的 A，皆嚴格執行 `0` 次主動掃描與 `0` 次切網／重連請求。
2. **A 斷線立即評估 B（無多餘等待）**：確認 A `onLost` 且目前無其他有效 Wi-Fi 連線時，立刻重讀現況與新鮮掃描快取（`<= 30s`）；若 B 已有新鮮可用資訊且屬於已儲存／指定目標，不等待固定多秒延遲也不反覆重試失聯的 A，當下進入 B 的單飛連線請求。
3. **連上 B 後絕不搶回 A**：一旦連上 B（或使用者手動連上任意第三 Wi-Fi），立即回到 `CONNECTED_IDLE` 並作廢舊 generation；後續高優先 A 恢復訊號時保持現有連線，絕不搶回。
4. **Single-Flight 與 Association/DHCP 保護**：若系統本身正處於 `ASSOCIATING` / `AUTHENTICATING` / `FOUR_WAY_HANDSHAKE` / `GROUP_HANDSHAKE`，等待 `ASSOC_WAIT_RECHECK_MS`（2 秒）後再重檢，不打斷系統協商；發起單飛請求後鎖定 `CONNECT_FLIGHT_TIMEOUT_MS`（10 秒），明確失敗則立刻推進下一個候選。
5. **Per-SSID 短期冷卻（不永久封鎖）**：失敗 SSID 套用起始 `5s`、指數退避上限 `30s` 的冷卻；一旦有新掃描證實訊號出現或所有候選均冷卻且僅餘唯一候選，不會永久排除該 SSID。
6. **遲到 `onLost` 防護**：記錄目前作用中 `activeNetworkHandleId`；舊 handle 的 `onLost` 晚到且系統已連上新網路時，直接忽略不干擾新連線。
7. **隱私去敏診斷**：所有事件使用單調時鐘（`elapsedRealtimeMs`）記錄 `link_loss_observed`、`candidate_selected`、`connect_requested`、`association_observed`、`ip_ready`、`wifi_connected`、`internet_validated`、`next_candidate`、`no_candidate_wait`、`ignored_connected`、`throttled` 等事件；輸出至診斷摘要時以會話別名（`SSID#A`、`SSID#B`）遮蔽真實 SSID，**不記錄 Wi-Fi 密碼、BSSID/MAC、位置或 token**。

---

## 4. 自動化測試驗證矩陣（FakeClock 確定性邏輯測試）

執行指令：`./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon`  
測試類別：`WifiFastReconnectEngineTest`（**11/11 PASS，0 失敗，0 略過**）＋ `PrefsManagerBackupTest`（T27 備份還原驗證）

| 規格編號 | 測試方法 / 涵蓋項目 | 驗證方式 | 結果 | 備註 |
|---|---|---|---|---|
| **T11** | `t11_connectedToListedOrUnlistedWifiHasStrictlyZeroIntervention` | FakeClock / FakeBackend | **PASS** | 連上清單外第三 Wi-Fi（`CafeGuestWiFi`）60 秒內，主動 scan=0、connect=0 |
| **T12** | `t12_connectedWithoutInternetOrCaptivePortalNeverSwitches` | FakeClock / FakeBackend | **PASS** | Wi-Fi 有連線但 `internetValidated=false`、`captivePortal=true`，30 秒內不切換 |
| **T13** | `t13_disconnectFromAImmediatelySelectsAvailableBWithinSingleEvent` | FakeClock / FakeBackend | **PASS** | A 斷線且 B 有新鮮掃描結果 → 單一事件內 `lastLinkLossToRequestMs = 0ms` 立即選 B（邏輯層零延遲，**非實體 RF 時間**） |
| **T14** | `t14_priorityOrderAndTemporaryCooldownWithoutPermanentExclusion` | FakeClock / FakeBackend | **PASS** | A/B 同在選高優先 A；A 明確失敗立即轉 B；5s 冷卻期滿 A 可再次候選 |
| **T15** | `t15_onceConnectedToBHigherPriorityAReappearingNeverPreempts` | FakeClock / FakeBackend | **PASS** | 連上 B 後 A 以 `-30 dBm` 強訊號出現，60 秒內維持 B、主動請求=0 |
| **T16** | `t16_noCandidateRespectsConfiguredIntervalAndScanThrottlingWithoutSpam` | FakeClock / FakeBackend | **PASS** | 自訂 3 秒間隔 + 掃描遭節流，45 秒內掃描請求 ≤ 2 次；缺定位權限進 `PERMISSION_MISSING` |
| **T17** | `t17_associationProtectionSingleFlightAndTimeoutAdvancement` | FakeClock / FakeBackend | **PASS** | association 期間不打斷；單飛不重發；10 秒逾時自動切往 B |
| **T18** | `t18_staleOnLostAfterNewNetworkAvailableDoesNotDisturbActiveConnection` | FakeClock / FakeBackend | **PASS** | 舊 `net-1` 晚到 `onLost` 時 `net-2` 已連線 → 忽略不切網 |
| **T19 / T28** | `t19_t28_userDisablesWifiOrGuardOrShutdownCancelsTimersAndNeverReenables` | FakeClock / FakeBackend | **PASS** | 手動關 Wi-Fi / 關守護 / 休眠銷毀後取消全部計時器、無後續請求、不偷開 Wi-Fi |
| **T20 / T26** | `t20_t26_bootOrWakeEvaluatesImmediatelyAndSingleCandidateRecoversAfterCooldown` | FakeClock / FakeBackend | **PASS** | 喚醒立即讀現況、單一候選冷卻期滿不卡死、與啟動序列隔離 |
| **T21 / T22 / T23** | `t21_t22_t23_platformRestrictionUnicodeSsidSecurityGuardAndPrivacySafeTelemetry` | FakeClock / FakeBackend | **PASS** | 僅觀測 `TRANSPORT_WIFI`；API 29 受限轉 `PLATFORM_RESTRICTED_WAIT`；Unicode SSID 保留且診斷遮蔽成 `SSID#A`；事件緩衝有界（≤80 筆） |
| **T27** | `PrefsManagerBackupTest`（備份 v4 相容測試） | JUnit 4 | **PASS** | Wi-Fi 開關、清單、極速／自訂模式與間隔（1/2/3/5/10s）備份還原不遺失 |

---

## 5. 性能目標對照：單元測試（FakeClock） vs 實體車機實測

| 指標 | 開發目標（非硬體保證） | FakeClock 單元測試實測 | API 29 AOSP 模擬器 | 實體 FYT L6315 車機 |
|---|---|---|---|---|
| 任何已連線時主動 scan / connect 次數 | 嚴格 **0 次** | **0 次（PASS，T11/T12/T15）** | UI 與設定驗證（無多 AP RF） | `NOT_TESTED` |
| `link_loss_observed → connect_requested`（邏輯決策） | 條件具備時目標 `< 1.0 秒`（0.1–0.5s 決策） | **0 ms（FakeClock 同步事件，T13）** | `NOT_TESTED`（無真實雙 AP 切換） | `NOT_TESTED` |
| 實際 AP 關閉 → 系統送出 `onLost` callback | 視車機 Wi-Fi 驅動與晶片決定（無法由 App 縮短） | N/A | `NOT_TESTED` | `NOT_TESTED` |
| `connect_requested → wifi_connected / ip_ready` | 理想訊號且 ROM 放行時目標約 2–5 秒（系統選網／DHCP／IPv6 可能更慢） | N/A（Mock 模擬 1800ms） | `NOT_TESTED` | `NOT_TESTED` |
| `enableNetwork()` / `getConfiguredNetworks()` 是否遭 ROM 限制 | 若受限誠實進入 `PLATFORM_RESTRICTED_WAIT` | 已驗證降級路徑（T22） | AOSP 29 預期受限 | `NOT_TESTED`（待實車確認 FYT OEM 是否放行） |

---

## 6. 實體 FYT 車機實測驗收表（由使用者停妥車輛後填寫）

> **測試說明**：請於**車輛完全停妥**狀態下使用自有測試熱點／家用網路驗證，不需改動車機系統設定。若車機 ROM 限制第三方 App 直接切換已儲存網路，介面將誠實顯示「系統限制」並可點擊「開啟系統 Wi-Fi 設定」，此時交由系統選網合作，絕不強行干預。

| 編號 | 實車驗證場景 | 建議樣本數 | 觀察重點 / 紀錄指標 | 實車結果 | 狀態 |
|---|---|---|---|---|---|
| **W-01** | 已連線零干預（連上 A 且 B 可見；以及連上清單外第三 Wi-Fi） | 連續觀察 ≥ 5 分鐘 | 主動 scan = 0、主動 connect = 0、不中斷連線 | | `NOT_TESTED` |
| **W-02** | Wi-Fi 有連線但無 Internet（熱點關閉行動數據或連行車記錄器） | ≥ 3 次 | 狀態維持已連線，絕不觸發切網 | | `NOT_TESTED` |
| **W-03** | A→B 快速 Failover（A 優先、B 可用，關閉 A 熱點） | 建議 ≥ 10 次 | 記錄：(1) 關 A→`onLost` 時間、(2) `onLost`→`connect_requested`（ms）、(3) 取得 IP 總時間（中位數 / p95 / max）、失敗或系統受限次數 | 成功：`__/10`<br>median / p95：`___ / ___`<br>是否受 ROM 限制：`___` | `NOT_TESTED` |
| **W-04** | 連上 B 後恢復 A（不搶回測試） | ≥ 5 次 | 恢復 A 熱點並觀察 ≥ 3 分鐘，確認維持 B、不搶回 A | | `NOT_TESTED` |
| **W-05** | A/B 皆不可用 → 之後開啟 B | ≥ 3 次 | 確認極速（1s）或自訂間隔（如 3s）檢查條件、無高頻掃描耗電；開啟 B 後正常發現並嘗試 | | `NOT_TESTED` |
| **W-06** | 使用者手動切至第三 Wi-Fi／關閉守護／關閉 Wi-Fi | 各 1 次 | 立即停止本 App 動作、絕不偷開 Wi-Fi 或搶回原網路 | | `NOT_TESTED` |
| **W-07** | 冷開機與 ACC 休眠喚醒 | 各 ≥ 3 次 | 喚醒後立即讀取現況、不卡啟動序列／藍牙／OTA（註：不保證跨所有 OEM 深度休眠持續背景執行） | | `NOT_TESTED` |
