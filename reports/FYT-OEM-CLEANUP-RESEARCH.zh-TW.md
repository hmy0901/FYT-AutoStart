# FYT 原廠一鍵清理機制研究與公開介面矩陣（第二階段：整合實車證據）

> **更新日期**：2026-12-28｜**研究階段**：第二階段（依實車會話 `fytdiag-1798440212263` 證據更新）
> **誠實證據聲明**：本報告整合使用者於實體 **FYT L6315 / UIS7862（Android 10）** 車機執行 `v1.3.0-beta.2.diag.1` 所取得之單一診斷會話（`FYT-OEM-Diag-20261228-1444.json` 與 `FYT-OEM-Diag-20261228-1445.txt`，兩者屬**同一會話，非兩個獨立樣本**）。目前尚未取得該車機之唯讀原廠 APK（`com.android.launcher3`、`com.android.systemui`、`com.syu.ms`）或 ADB 系統任務／PID 快照，所有未經第一手驗證之欄位一律維持填寫「**未知**」，不猜測廣播名稱、不繞過系統權限。

---

## 1. 實體車機已確認環境與 ROM 識別（會話 `fytdiag-1798440212263`）

| 欄位 | 實車一致值（JSON / TXT 交叉核對） | 解讀與安全注意事項 |
|---|---|---|
| 診斷 App 版本 | `1.3.0-beta.2.diag.1`（`versionCode = 9`，`com.fyt.autostart`） | 2026-12-28 14:43:32 開始，14:43:59 完成原廠階段 |
| Android / API / 安全修補 | Android `10` / API `29` / patch `2020-02-05` | 標準 API 29 沙箱邊界 |
| 製造商 / 品牌 / 硬體平台 | `sprd` / `SPRD` / `ums512_1h10_Natv`（`device/board/hw = ums512_1h10`） | Unisoc UMS512（UIS7862）車機平台 |
| ABI | `arm64-v8a`, `armeabi-v7a`, `armeabi` | 64/32 位元混合支援 |
| Fingerprint（去識別） | `SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys` | **不可**僅因 fingerprint 或型號相符就宣告支援未驗證之 OEM 介面 |
| 平台偵測旗標 | `hasAutomotiveFeature = false`、`hasSystemSyuMs = true` | 證實**不可**以 `FEATURE_AUTOMOTIVE` 判斷是否為車機；`com.syu.ms` v`26.0817`（code `2126081711`）為系統 App |
| 偵測 Home 桌面（8 項） | `com.android.launcher101/13/51/52/6/61`、`com.android.settings`、`ginlemon.flowerfree` | 使用者實際互動之桌面為 `ginlemon.flowerfree`（Smart Launcher v6.6）；上述皆受 Home 保護不可清理 |
| 使用者實際啟動清單與相簿 | 清單共 4 項，含 `tw.com.ainvest.outpack`、`com.metrolist.music`、**`app.morphe.android.apps.photos`**（第 4 項非 App 動作，型別未輸出故不推定） | **關鍵基準修正**：車機實際相簿為 `app.morphe.android.apps.photos`，非僅原版 `com.google.android.apps.photos`；保留通用 LaunchItem 支援，不硬編碼 |
| 當時授權與模式 | `cleanupMode=auto`、`scope=all_user_apps`、`wait=2s`、`excluded=0`、`UsageAccess=true`、`RecentsA11y=false/false`、`AssistA11y=false`、`Shizuku=false/false/false` | **重要**：本次測試僅涵蓋 `auto -> native_bg`，**並未測試 `recents_a11y` 或 `shizuku`** |

---

## 2. 實車對照證據分析（原廠 A 組 vs AutoStart B 組）

### 2.1 四類獨立證據對照表（嚴格區分來源，不互相冒充）

| 證據維度 | 原廠 A 組（最近任務畫面內「全部清除」鈕） | AutoStart B 組（`auto` → `native_bg`） | 嚴謹技術判讀 |
|---|---|---|---|
| **STOPPED 旗標轉變**（`ApplicationInfo.FLAG_STOPPED`，系統實測） | `com.metrolist.music`：`false → true`<br>`tw.com.ainvest.outpack`：`false → true` | `com.metrolist.music`：`false → false`<br>`tw.com.ainvest.outpack`：`false → false` | 原廠「全部清除」使兩支普通測試 App 進入 `FLAG_STOPPED` 狀態，屬**強制停止效果的有力證據**，遠強於快取程序回收；但無法單由旗標判定原廠內部呼叫之具體 API／Binder／元件，亦不能推論全部 App 均被停止。 |
| **RECENTS 最近任務卡片**（本次為 `USER_OBSERVED`） | 使用者目視：**卡片全部消失** | 使用者目視：**卡片未消失**（系統回報任務移除確認 `0`） | 屬使用者目視證據（非 ADB `dumpsys activity recents` 獨立快照）。`native_bg` 本身不操作最近任務。 |
| **PROCESS 程序與重開表現** | 使用者目視：**測試 App 重新冷啟動（疑已終止）**（缺外部 PID 快照） | 22 項 `REQUEST_SENT_UNVERIFIED`、209 項排除、耗時 208ms、失敗 0（缺外部 PID 快照） | `backendStatus=AVAILABLE` 且 `failedCount=0` **絕不等於清理目標達成**；B 組對兩支測試 App 未造成 `FLAG_STOPPED` 轉變。 |
| **FYT-AutoStart 自身存活**（`Process.myPid()` 實測） | PID **`7438 → 8983`**（`diagAppRestartedDuringOemClean=true`，同步持久化前測成功銜接） | 無相同 PID 變化證據 | **核心風險證實**：原廠「全部清除」**確實終止了 `com.fyt.autostart` 自身程序實例**！因缺乏自身 `FLAG_STOPPED` 前後獨立快照，不宣稱已證實自身被 force-stop，亦**絕不可假定它能自動重啟**。 |
| **前景切換事件**（Usage Access，僅 Activity 生命週期） | `+3211ms com.android.launcher3 RESUMED` → `autostart PAUSED/STOPPED` → `+4703ms ginlemon.flowerfree RESUMED` → `launcher3 PAUSED/STOPPED` → `+7813ms autostart RESUMED` | 不適用 | **`com.android.launcher3`（v1.0 code 1, `sys=true`）是最近任務 UI 第一優先候選**，`ginlemon.flowerfree` 僅為清完退回之桌面。`ACTIVITY_STOPPED` 不等於程序死亡或 `FLAG_STOPPED`，亦無法單由事件確認實際執行清理的元件。 |

### 2.2 實車日誌揭露之保護名單審查發現（Section 1.4 & 5）
檢視 B 組 `cleanupResult.items` 發現 `native_bg` 曾對下列 3 個套件送出 `REQUEST_SENT_UNVERIFIED`：
- **`com.google.android.apps.googleassistant`**：Google 語音助理核心元件（應強制保護）。
- **`com.fvsm.camera`**：車載攝影機／行車紀錄相關套件（原規則僅有 `rearcam`/`dvr`/`dashcam`/`frontvideo`，遺漏 `camera` 與 `com.fvsm.` 前綴，應強制保護）。
- **`com.google.android.verifier`**：Google 套件安全驗證器（安全核心，應強制保護）。
- 同時確認車機已安裝 **`com.fyt.darkmode`（v1.2.0, `sys=false`）**（FYT-DarkMode-Switcher）與第三方桌面 **`ginlemon.flowerfree`**，皆須於不可覆寫保護政策與回歸測試中永久保護。

---

## 3. 候選套件、介面與權限研究矩陣（五級驗證分層）

> 五級驗證標記：`L1 靜態上可能`｜`L2 有 OEM 文件／正式公開介面授權`｜`L3 普通 App UID 可合法呼叫`｜`L4 同 ROM 實車實驗有效`｜`L5 可安全用於開機自動序列`（未達皆填「否／未知」）。

| 優先級｜候選套件／版本／來源 | 實際元件與線索 | 作用與推估機制 | 所需權限與身分 | 第三方可用性（L1–L5） | 範圍控制與保護策略 | 是否會停止自身 | 可觀測結果（目前證據） | 採用／排除理由 |
|---|---|---|---|---|---|---|---|---|
| **P0｜`com.android.launcher3`**<br>v`1.0` (code `1`, `sys=true`)<br>來源：實車會話 `fytdiag-1798440212263` + AOSP Android 10 Quickstep 文件 | 最近任務 Overview（`RecentsView` / `TaskView` / `ClearAllButton`）；具體 Unisoc/FYT 修改與 exported 元件：**未知**（尚未取得唯讀 APK） | Android 10 Quickstep 負責最近任務畫面；實車證據顯示點「全部清除」後卡片消失且測試 App 轉為 `FLAG_STOPPED=true`（推估 Unisoc/FYT 系統簽章 Quickstep 呼叫 `removeTask` / `forceStopPackage`） | 系統特權（`REMOVE_TASKS` / `FORCE_STOP_PACKAGES` 屬 `signature\|privileged`，一般 APK 無法取得）；公開第三方介面：**未知** | **L1–L5：全部未知／未授權**（禁止猜測廣播或繞權呼叫） | 實車 A 組「全部清除」呈現無差別全清，**無法證明尊重排除清單** | **是（高度證據）**：A 組操作導致 `com.fyt.autostart` PID `7438 → 8983` | A 組：2 測試 App `FLAG_STOPPED false→true` + 卡片全消 + 自身 PID 變更 | **路線 A（直接呼叫）：暫不採用**（未驗證合法第三方介面）；**路線 B（全部清除自動化）：明確禁止**；優先待檢視唯讀 APK 與測試「逐卡安全無障礙」 |
| **P0｜`com.android.systemui`**<br>v`10` (code `29`, `sys=true, persistent=true`)<br>來源：實車會話 + AOSP 文件 | 狀態列／導覽列／系統手勢切換至 Quickstep；具體清理元件：**未知** | 可能轉發 Overview 動作或顯示系統列按鈕；是否另含獨立清理服務未知 | `signature\|privileged` / `android.uid.system` | **未知**（未取得唯讀 APK） | 未知 | 未知 | 本次 UsageEvents 未見 SystemUI Activity RESUMED | **暫不採用**；列為第二階段唯讀 APK 次優先檢視對象 |
| **P0｜`com.syu.ms`**<br>v`26.0817` (code `2126081711`, `sys=true`)<br>來源：實車會話 + XDA/FYT 公開架構研究 | FYT 核心 MainService；公開第三方清理 API：**無任何公開文件證明存在** | 負責 MCU、ACC 休眠清背景、白名單（公開社群研究指出 2023+ 新版 FYT 多將白名單封入系統／`pwctl_config.xml`，一般免 Root 使用者未必有公開設定介面；本 ROM 是否有原廠白名單 UI：**未知**） | 系統簽章／特權服務；**絕不可終止、修改或猜測發送廣播** | **無公開第三方授權**（L2–L5 皆否／未知） | 未知（實車已證實本 ROM 未預設保護 `com.fyt.autostart` 免於最近任務全清） | 未知（休眠時可能清背景） | 確認已安裝且為系統套件；無合法公開 API 證據 | **永久保護不清理**；絕不盲發 `com.syu.*` 廣播；僅於取得使用者授權唯讀 APK 時查核是否有正式白名單／介面 |
| **P1｜`com.unisoc.storageclearmanager`**<br>v`10` (code `29`, `sys=true`)<br>來源：實車會話 + Unisoc 公開資料 | Unisoc 儲存／快取清理管理套件（僅名稱線索，未見前景事件） | 公開資料指其為 Unisoc 系統快取／儲存清理服務；是否參與最近任務強制停止：**未知** | 系統套件權限（exported／權限等級：**未知**） | **未知**（禁止當公開 API 探索呼叫） | 未知 | 未知 | 無實車互動證據 | **暫不採用**；列為 P1 旁證候選，並納入保護名單 |
| **P1｜`com.unisoc.launcher.customization`**<br>v`10` (code `29`, `sys=true`)<br>來源：實車會話 | Unisoc 桌面與最近任務客製化 Overlay／Provider | 可能調整 `com.android.launcher3` 樣式與手勢行為；具體內容：**未知** | 系統套件 | **未知** | 未知 | 未知 | 無實車互動證據 | **暫不採用**；納入保護名單 |
| **P1｜`ginlemon.flowerfree`**<br>v`6.6 build 020` (code `660200`, `sys=false`)<br>來源：實車會話 | 使用者安裝之第三方桌面（Smart Launcher） | A 組 UsageEvents `+4703ms` 進入前景，研判係 `com.android.launcher3` 清除完畢返回 Home 所致，非原廠清理執行者 | 一般第三方 Home App | 不適用（非 OEM 清理介面） | 受 `SKIPPED_HOME_LAUNCHER` 保護 | 否 | UsageEvents 證實參與切回桌面 | **排除作為清理來源，永久保護不清理** |
| **P2｜`com.syu.carui` / `com.syu.fytgesture`**<br>code `2126080310` / `25112517` (`sys=true`) | 車機 UI／手勢輔助套件 | 旁證線索，本次未出現前景事件 | 系統套件 | **未知** | 未知 | 未知 | 無實車互動證據 | **暫不採用，永久保護** |
| **路線 B｜`RecentsCleanupAccessibilityService`（逐張卡片移除，禁止點「全部清除」）**<br>來源：本專案獨立無障礙服務（與 Gemini 語音服務完全隔離） | 透過標準 `GLOBAL_ACTION_RECENTS` 進入 `com.android.launcher3`，辨識個別 `TaskView` 並僅對通過 `BackgroundCleanupPolicy` 之普通 App 執行單卡移除 | 1. 逐卡移除可排除 `com.fyt.autostart`、受保護服務與使用者排除項。<br>2. **待實車驗證關鍵假說**：在此 Unisoc/FYT ROM 上，逐張移除單一 `TaskView` 卡片究竟「僅移除 RECENTS 卡片」，抑或同時觸發 `FLAG_STOPPED: false→true`？ | 使用者於系統無障礙設定明確手動授權（免 Root、免電腦）；**車機開機無人值守自動序列仍禁止搶前景 UI**（無合法停車/倒車偵測） | **L1 是｜L2 是（Android 標準公開 API）｜L3 是（須手動授權）｜L4 待實車驗證｜L5 否（僅限停車手動，不可無人值守開機自動搶前景）** | **完整遵守 `BackgroundCleanupPolicy`、範圍與使用者排除；明確禁止點擊「全部清除」** | **不會針對自身卡片操作**（自身受不可覆寫保護，且每次執行前後實測 `Process.myPid()` 驗證） | 實車 `fytdiag-1798440212263` 中未授權（`false/false`），尚未實測；本階段已升級支援 `getWindows()`、Quickstep 子節點標籤與逐卡前後 `FLAG_STOPPED` 量測，並新增免電腦唯讀「最近任務結構診斷」 | **第二階段核心優先驗證路線（安全停車手動）**，搭配 `diag.2` 實車一次取得 `com.android.launcher3` 節點結構與逐卡清理真實成效（RECENTS + STOPPED + 自身存活） |
| **路線 C｜Android 原生 `native_bg` & 選用 `shizuku`** | 既有 `NativeBackgroundCleanupBackend` / `ShizukuCleanupBackend` | `native_bg` 僅回收快取程序；`shizuku` 具 `am kill` + opt-in `am force-stop`（但 Android 10 車機重開機失效，不作必要依賴） | `native_bg` 免額外授權；`shizuku` 需使用者自行啟動授權 | `native_bg` 實車 B 組已證實未消卡片、未變 `FLAG_STOPPED`；`shizuku` 車機未安裝 | 完整共用 `BackgroundCleanupPolicy` | 否 | B 組 22 項 `REQUEST_SENT_UNVERIFIED`、卡片未消、`FLAG_STOPPED` 未變 | **保留為既有 fallback，明確揭露不等效原廠清理** |

---

## 4. 第二階段工程決策與阻礙坦誠說明

1. **為何尚不可發布正式 `v1.3.0-beta.3`**：
   - 依現有證據，尚無任何**已證實可由一般 APK 於車機開機背景安全執行、同時保護 `com.fyt.autostart` 自身與車機服務、且具實車 RECENTS/PROCESS/STOPPED 前後對照**的自動原廠清理後端。
   - 尤其 A 組已證實原廠「全部清除」會終止 `com.fyt.autostart` 自身（PID `7438 → 8983`），在未確認逐卡移除是否安全有效、且未取得原廠 APK 檢視是否存在合法第三方白名單／API 之前，絕不可包裝假修復。
2. **本階段可立即獨立交付的高價值實作（發布 `v1.3.0-beta.2.diag.2`，`versionCode = 10`）**：
   - **保護政策強化**：補齊實車日誌揭露之 `com.google.android.apps.googleassistant`、`com.fvsm.camera`（及 `com.fvsm.` / `camera`）、`com.google.android.verifier`、`com.fyt.darkmode` 等不可覆寫保護與回歸測試。
   - **四類證據嚴格分列**：獨立統計 `TASK_REMOVED_CONFIRMED`、`PROCESS_GONE_CONFIRMED`、`STOPPED_FLAG_TRANSITION_CONFIRMED`（`false → true`）與 `USER_OBSERVED`，新增 `SELF_PRESERVATION_UNVERIFIED` 狀態。
   - **持久化序列 Checkpoint（`LaunchSequenceCheckpoint`）**：於清理與每個非冪等步驟前後同步寫入磁碟（含 `Settings.Global.BOOT_COUNT`、隊列指紋、deadline、狀態機），嚴格尊重 Android `force-stop` 語意（不設看門狗或規避復活），僅於合法重開或使用者確認後安全接續剩餘項目且絕不重複清理或重送媒體按鍵。
   - **Quickstep `com.android.launcher3` 無障礙升級 + 免電腦唯讀結構診斷**：升級 `RecentsCleanupAccessibilityService` 支援 `getWindows()` 多視窗掃描、Quickstep `TaskView` 階層語義比對、逐卡前後 `FLAG_STOPPED` 量測，並於「FYT 原廠清理診斷」內新增一鍵唯讀「掃描最近任務結構（不含私人內容）」，讓使用者免接電腦即可在車機上一次驗證「逐卡清理是否能移除卡片／觸發 `FLAG_STOPPED` 且保留 AutoStart 自身」並回傳 `com.android.launcher3` 的精確資源 ID 與動作清單！


---

## 7. Phase 3 更新：最新實車會話 `fytdiag-1798457317253`（2026-12-28 19:32）完整證據分析

### 7.1 檔案來源與可重現性
- 使用者於同一對話提供單一會話之機器資料與可讀摘要（註：目前 Debian 工作樹未存放該兩份原始檔，僅依本回合對話整理之完整數據分析，絕不宣稱已於 Debian 磁碟直接開啟原始檔，亦絕不將原始檔提交公開 Repo）：
  - `FYT-OEM-Diag-20261228-1932.json`（29,001 bytes；SHA-256 `26e3c3cbf5f88fc1d2229849a1c3182f1970fea0211adcab2674203f3587334b`）
  - `FYT-OEM-Diag-20261228-1932.txt`（8,224 bytes；SHA-256 `f633633d4f063927dbb26f28e2a80295ccd62a72381c10143c2f8821b96b76eb`）
  - 會話編號：`fytdiag-1798457317253`（`fyt_oem_diag_v1`，`COMPLETED`，`1.3.0-beta.2.diag.2` / `versionCode = 10`）。

### 7.2 與第一輪（14:44 `fytdiag-1798440212263`）之關鍵差異與嚴格推論邊界
1. **組別 A（原廠「全部清除」）**：
   - AutoStart 自身 PID：`17736 → 18406`（程序實例改變、診斷前測同步續接成功；嚴格證據為「PID 變化／重啟觀察」，不足以單獨斷言自身遭 `force-stop`）。
   - `tw.com.ainvest.outpack`：`FLAG_STOPPED` `false → true`（1 筆確定 `STOPPED_FLAG_TRANSITION`）；**`com.metrolist.music` 維持 `false → false`**（與 14:44 兩筆皆翻轉不同，證明原廠全部清除亦**不保證**所有目標皆進入 `FLAG_STOPPED`）。
   - 使用者目視卡片全部消失、重開呈冷啟動，列為 `USER_OBSERVED`，絕不併入自動確認數。
   - **結論維持不變**：永久禁止自動化點擊「全部清除」，`FYT_OEM` 持續鎖定為 `SELF_PRESERVATION_UNVERIFIED`。
2. **組別 B（`native_bg`）**：
   - `cln-100001-1798457369052`：**候選 18、排除 212、嘗試 18、所有確認計數均為 0、未驗證 18、失敗 0、耗時 139ms**（與 14:44 之 22 筆不同，不可混用）；兩測試 App `FLAG_STOPPED` 皆 `false → false`、卡片未消失。
   - 另查明 `CleanupResult.toJson()` 原僅截斷匯出前 60 筆 `items` 且未標註截斷旗標；Phase 3 已補上 `itemsTotalCount` 與 `itemsTruncated`，杜絕誤讀為完整逐包清單。
3. **本階段最關鍵新證據：唯讀 Recents 結構掃描成功（`status=OK`, `nodeCount=9`）**：
   - `capturedAtWallMs = 1798457553710`（晚於 A/B，非清理前後同瞬間快照）。
   - `globalActionRecentsResult = true`，`activeWindowPackage = com.android.launcher3`，`recentsHostPackage = com.android.launcher3`。
   - 觀測到 4 個視窗：`com.android.systemui` (`type=3`)、`tw.com.ainvest.outpack` (`type=3`)、**`com.syu.fourcamera2` (`type=3`)** 與 `com.android.launcher3` (`type=1`)。`windowId` 屬當次會話識別，絕不硬編碼；針對 `com.syu.fourcamera2`，Phase 3 已於 `FytLauncher3RecentsProfile.evaluateWindowSafety()` 實作依 `bounds`、`layer`、`active`、`focused` 判定之 fail-closed 安全閘門（若為作用中、大面積覆蓋或 `bounds` 未知一律立即中止清理）。
   - 9 節點結構完整定位：
     - 容器：`ListView com.android.launcher3:id/overview_panel`（`scroll=true; ACTION_SCROLL_BACKWARD`）
     - 單卡：`FrameLayout <APP_CARD:tw.com.ainvest.outpack>` 與 `<APP_CARD:com.fyt.autostart>`，皆具 `ACTION_CLICK, CUSTOM_DISMISS_ACTION`；子節點為 `ImageView com.android.launcher3:id/task_split_screen`（硬封鎖，絕不誤觸）。
     - 非卡片控制項：`TextView com.android.launcher3:id/recents_memoryinfo`、`FrameLayout com.android.launcher3:id/clear_all_item_view` 與 `Button com.android.launcher3:id/clear_all_button`（父子皆硬封鎖，即使遭錯標亦絕不執行）。

### 7.3 `diag.2` 程式碼審計發現與 Android API 29 官方公開 API 核實
1. **審計抓出 `diag.2` 掃描與執行不一致之缺陷**：
   - `diag.2` 的 `collectRedactedStructureNodes()` 以 `contains("dismiss" | "close" | "remove" | "關閉" | "移除" | "清除")` 標記出 `CUSTOM_DISMISS_ACTION`，但 `findCardDismissActionId()` 卻僅做嚴格 `equals()`，一旦 Launcher3 自訂動作文字為「關閉應用程式」或「移除項目」即會無法派送！
   - Phase 3 已將掃描與執行統一收斂至共用純 Java 模組 [RecentsCardIdentityResolver.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/RecentsCardIdentityResolver.java) 與 [RecentsDismissActionResolver.java](file:///data/Antigravity/FYT-AutoStart/app/src/main/java/com/fyt/autostart/RecentsDismissActionResolver.java)：動態讀取 live `getActionList()`，接受標準 `ACTION_DISMISS` 或經嚴格單卡語義核可（且排除全部清除／分割／資訊／鎖定）之唯一自訂 dismiss 動作，絕不硬編碼 custom action ID，且於診斷輸出真實數值 `actionId` 與安全分類。
2. **Android 官方 API 29 公開文件引用核實**：
   - `AccessibilityNodeInfo.ACTION_DISMISS`（API 19+，`0x00100000` / `1048576`）、`AccessibilityNodeInfo.getActionList()`（API 21+）與 `performAction(int)` 均為 Android 公開 SDK 標準介面（`developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo`）。
   - `AccessibilityService.getWindows()` 與 `AccessibilityWindowInfo`（`TYPE_APPLICATION=1`、`TYPE_INPUT_METHOD=2`、`TYPE_SYSTEM=3`、`TYPE_ACCESSIBILITY_OVERLAY=4`、`TYPE_SPLIT_SCREEN_DIVIDER=5`、`getBoundsInScreen()`、`getLayer()`、`isActive()`、`isFocused()`）在宣告 `canRetrieveWindowContent="true"` 與 `flagRetrieveInteractiveWindows` 下為 API 21–29 公開支援（`recents_cleanup_a11y_config.xml` 已正確宣告，且與 `AssistTriggerAccessibilityService` 完全隔離）。
   - `ApplicationInfo.FLAG_STOPPED` 為公開套件狀態旗標：代表套件處於停止狀態（初始安裝或遭明確強制停止後），僅作獨立觀測指標，不等同驗證全部行程 PID 或證明特定 OEM API。

### 7.4 Phase 3 已確認 vs 尚待實車確認矩陣

| 項目 | 目前狀態 | 證據與處置 |
|---|---|---|
| Launcher3 `overview_panel` 公開無障礙可讀 | **已確認（實車 1932）** | `status=OK`, `nodeCount=9`；已封裝為 `FytLauncher3RecentsProfile` |
| 全域「全部清除」父子 ID 與 `task_split_screen` 硬封鎖 | **已確認（實車 1932 + T02 單元測試）** | 永久禁止點擊 `clear_all_item_view` / `clear_all_button` / `task_split_screen` / `ACTION_CLICK` |
| `CUSTOM_DISMISS_ACTION` 真實數值 ID、實際移除效果與 `FLAG_STOPPED` 反應 | **待實車確認（`diag.3` 首要補測）** | `diag.3` 唯讀掃描將輸出真實 `dismissActionId` 與 `dismissCategory`，停妥單卡試驗將獨立驗證前後卡片、`FLAG_STOPPED` 與 `ownPid` |
| 無障礙設定過一段時間疑似消失之根因 | **暫未追根因（已預留可替換介面與 80 筆事件紀錄）** | 詳見 [ACCESSIBILITY-LIFECYCLE.zh-TW.md](ACCESSIBILITY-LIFECYCLE.zh-TW.md) |
| 開機／ACC 自動觸發之可靠停車安全判斷 | **尚未具備（持續封鎖車機自動開啟最近任務）** | 僅限使用者主動停妥手動試驗；自動觸發安全略過並正常繼續啟動序列 |
