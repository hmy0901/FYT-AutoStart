# FYT 原廠一鍵清理機制研究與公開介面矩陣（FYT-OEM-CLEANUP-RESEARCH）

> **研究日期**：2026-12-28｜**開發基準**：`v1.3.0-beta.2`（`bd81f11`，`versionCode = 8`）→ `dev/v1.3.0-beta.3`
> **誠實證據聲明**：本機開發環境目前**沒有連接實體 FYT L6315 / UIS7862 車機**，亦**未取得使用者車機之原廠 ROM 資訊、原廠清理 APK 或前後對照日誌**。本報告嚴格區分「Android 官方規格已確認事實」、「公開社群線索（未驗證，禁止盲目調用）」與「待實車診斷之未知項目」，**所有缺乏實機證據的欄位均誠實標示為「未知」**，絕不臆測或捏造原廠廣播／元件。

---

## 1. 問題回顧與三種清理成效的獨立定義

### 1.1 使用者實車回報摘要
- **目標裝置**：FYT L6315 / UIS7862 Android 10（API 29）實體車機。
- **已觀察現象**：
  1. 車機原廠「一鍵清理後台」按鈕手動操作有效。
  2. `FYT-AutoStart v1.3.0-beta.2` 於同台車機執行清理後台**未成功**：最近使用的 App 卡片沒有消失，背景程序也沒有停止。
  3. 目前**尚未取得**：實測時使用的清理模式與授權狀態、具體原廠 ROM 版本／建置指紋、原廠一鍵清理按鈕所屬套件與元件名稱、普通測試 App 的清理前後 PID 與任務證據。
- **根本研究問題**：原廠一鍵清理實際做了什麼（RECENTS / PROCESS / FORCE_STOP）？其操作是否由特權／系統 UID 執行？是否存在合法允許一般第三方 App 調用的公開介面，或受限於權限／保護策略而無法安全重現？

### 1.2 三種清理成效（必須分開記錄、不得互推）

| 成效類別 | 定義與必要前後證據 | 不可混淆之誤判 |
|---|---|---|
| **RECENTS（最近任務卡片移除）** | 系統最近任務列表中的特定一般 App 卡片於清理前存在、清理後移除（需前後任務清單／畫面證據） | 不等於背景程序已終止；亦不等於使用 `FLAG_ACTIVITY_NEW_TASK \| FLAG_ACTIVITY_CLEAR_TASK` 重建單一任務或返回桌面 |
| **PROCESS（背景程序終止／回收）** | 特定無害普通測試 App 於清理前有明確執行中 PID／程序事件，清理後 PID 消失（若隨後自動重啟為新 PID，須另行標記為 `PROCESS_RESTARTED`，不得計為持久終止） | 不可因卡片消失、API 未拋出例外、或清理前本來就沒有 PID 而宣稱已終止程序 |
| **FORCE_STOP（強制停止狀態）** | 套件進入 Android 系統 `stopped` 狀態（停用服務、排程、廣播接收，直到使用者再次啟動），須由系統狀態證據（如 `dumpsys package` 的 `stopped=true`）證實 | 不可由卡片消失或單次 `pidof` 為空推論已強制停止 |

---

## 2. 可信來源查核紀錄

依研究優先序檢查下列來源（均為唯讀查核）：

| 序號 | 來源與版本／路徑 | 查核所得事實 | 證據限制 |
|---|---|---|---|
| 1 | 本專案 `v1.3.0-beta.2`（`bd81f11`）程式碼與報告：`reports/CLEANUP-CAPABILITY.zh-TW.md`、`IMPLEMENTATION.zh-TW.md`、`VEHICLE-TEST.zh-TW.md` | 確認 `auto` 模式在 API 29 一律解析為 `native_bg`（`ActivityManager.killBackgroundProcesses()`）；`recents_a11y` 於 API 29 AOSP 模擬器因無法讀取最近任務節點而 Fail-Closed 回報 `UNVERIFIED_ON_PLATFORM`；車機自動序列禁止搶前景 UI。 | 僅有 API 29 AOSP 模擬器資料，無實體 FYT L6315 資料。 |
| 2 | 同工作區使用者授權車機專案（唯讀）：`/data/Antigravity/YuaLauncher/docs/research/FYT_COMPATIBILITY.zh-TW.md` | 記錄 FYT 常見系統套件（`com.syu.ms`、`com.syu.canbus`、`com.android.launcher66`、`com.syu.carlauncher`、`com.fyt.launcher`、`com.syu.radio`、`com.syu.music`、`com.syu.bt`），並確認標準 Android 10 與多數 FYT 未對一般第三方 APK 暴露可靠的 CAN Bus 行駛／排檔／倒車狀態介面。 | 該專案亦明載尚未於使用者實體 FYT 車機驗證（`UNVERIFIED`），未含原廠清理按鈕實作資料或 OEM APK。 |
| 3 | Android 官方文件：`ActivityManager.killBackgroundProcesses()`、`Manifest.permission.FORCE_STOP_PACKAGES`、`Manifest.permission.GET_TASKS`、`AccessibilityService.GLOBAL_ACTION_RECENTS` & `getWindows()`、Android 14 行為變更 | 1. `killBackgroundProcesses()` 僅請求系統依記憶體壓力回收「快取／空背景程序」，**絕不會移除最近任務卡片**，也不會終止具 Foreground Service、綁定服務或系統保護優先級的程序，且系統可自動重啟程序。<br>2. `FORCE_STOP_PACKAGES` 與 `removeTask` 屬 `signature\|privileged` 系統特權，一般第三方 UID 無法取得。<br>3. `GET_TASKS` 自 API 21 起廢棄不再對第三方生效。<br>4. Android 14（API 34+）起 `killBackgroundProcesses()` 不論 `targetSdk` 皆僅能作用於自身套件。 | 說明平台權限上限，無法取代實體 FYT ROM 元件查核。 |
| 4 | 公開車機開發社群線索（XDA Developers / FYT UIS7862 討論，2020–2025） | FYT/UIS7862 常見架構以 `com.syu.ms`（具 `android.uid.system` 或系統簽章）管理 MCU、ACC 休眠清背景與白名單（如 `assets/property/` 內 `unkill_app.txt`／`protected_app.txt` 等），桌面／SystemUI（如 `com.android.launcher66`、`com.android.systemui`）常以系統簽章權限實作一鍵加速／清理。**社群帖文中曾提及的各式廣播字串因廠商／韌體版本差異極大，未經本機 ROM 驗證，一律禁止猜測調用。** | 非使用者這台 L6315 ROM 的第一手證據；**不可直接作為實作依據**。 |

---

## 3. 為何 `v1.3.0-beta.2` 在 FYT Android 10 車機未達預期（已確認技術根因 vs 未知項）

### 3.1 已確認之技術事實（解釋使用者回報現象）
1. **預設模式（`auto` → `native_bg`）先天不可能移除最近任務卡片**：
   - 在 Android 10（API 29）上，`beta.2` 的預設模式會走 `NativeBackgroundCleanupBackend`，僅呼叫 `ActivityManager.killBackgroundProcesses(pkg)`。
   - 此公開 API **完全不呼叫 `removeTask()`**，因此最近使用的 App 卡片**必然 100% 不會消失**。
2. **`killBackgroundProcesses()` 對仍在活動／有服務／非快取狀態的 App 無效**：
   - 若目標 App 剛離開不久仍處於 `PREVIOUS` / `SERVICE` / `PERCEPTIBLE` 優先級、持有前景或綁定服務、或被 FYT ROM 白名單保護，`killBackgroundProcesses()` 不會終止它，甚至在回收空程序後由系統重新喚起。
   - 此外，`beta.2` 在 Android 10 無法觀測他廠 PID，僅回報 `REQUEST_SENT_UNVERIFIED`。
3. **獨立無障礙最近任務模式（`recents_a11y`）的既有已知限制**：
   - `beta.2` 預設關閉且於車機自動開機序列禁用（避免搶前景干擾倒車影像）。
   - 即使使用者手動切換並授權，`beta.2` 僅檢查 `getRootInActiveWindow()` 且僅尋找暴露 `ACTION_DISMISS` 與精確 App 名稱的節點；在 API 29 AOSP 模擬器已實證會 Fail-Closed 回報 `UNVERIFIED_ON_PLATFORM`，而 FYT L6315 原廠最近任務介面節點結構目前未知。
4. **審計 `beta.2` 程式碼另外檢出 3 項可確認的品質／誠實性缺陷（已納入本階段修正）**：
   - `ShizukuCleanupBackend`：若目標 App 清理前原本就沒有執行中程序（`pidsBefore` 為空），舊程式仍計入 `confirmedCount++` 並回報 `PROCESS_GONE_CONFIRMED`，且未區分「程序重啟（PID 改變）」與「原 PID 仍存活」。
   - `RecentsCleanupAccessibilityService`：送出 `ACTION_DISMISS` 後若 `getRootInActiveWindow()` 回傳 `null` 或視窗切換為非最近任務宿主，舊版 `isLabelStillVisibleInRecents()` 回傳 `false`，誤判為 `TASK_REMOVED_CONFIRMED`。
   - `CleanupMode.CleanupResult`：舊版僅有單一 `confirmedCount`，未將 **RECENTS（已確認移除卡片數）** 與 **PROCESS（已確認回收程序數）** 及 **sessionId / 前後證據** 分開統計與呈現。

### 3.2 尚待實車診斷釐清之關鍵未知項（不得自行補造）
- 使用者車機的實際 `ro.build.fingerprint`（去識別後）、Android 安全修補等級、FYT ROM 代號／`ro.fyt.*`／`sys.fyt.*` 屬性。
- 原廠「一鍵清理後台」按鈕位於哪個畫面與哪個套件（例如：系統列／導覽列 `com.android.systemui`、原廠桌面 `com.android.launcher66` / `com.syu.carlauncher` / `com.fyt.launcher`、懸浮球、或獨立工具套件？）。
- 點擊原廠一鍵清理後，對 2–3 個無害普通測試 App 實際造成的分開結果：RECENTS 卡片是否清除？PROCESS PID 是否消失或重啟？是否進入 `FORCE_STOP`（`stopped=true`）？原廠如何保護自身／導航／音樂／藍牙／倒車／CAN Bus？
- 該原廠元件是否宣告任何 `exported="true"` 且允許一般第三方 App UID 呼叫的 Intent／Activity／Service／Broadcast，或其僅允許 `android.uid.system` / `signature|privileged` 呼叫？
- 若必須評估受控的停車手動無障礙輔助：該 FYT ROM 的最近任務畫面與一鍵清理視窗是否對標準 `AccessibilityService` 暴露可辨識之語義節點與 `viewIdResourceName`？

---

## 4. 候選清理介面研究矩陣（嚴格證據導向）

> 依規範要求，所有尚未於使用者實車取得第一手證據的欄位均填「未知」，不預填、不猜測、不提前採用未驗證原廠介面。

| 候選介面 | 實際元件與來源 | 允許之呼叫者 | 適用 ROM | 作用／範圍 | 保護策略 | 前後效果證據 | 尚未確認項目 | 是否採用 |
|---|---|---|---|---|---|---|---|---|
| **FYT 原廠一鍵清理（公開 Intent / Broadcast / Service / Activity）** | **未知**（尚未取得實體車機 `dumpsys` / `logcat` / 合法唯讀原廠 APK 分析；可能位於 `com.android.systemui`、`com.syu.ms`、`com.android.launcher66` 或其他原廠套件，但未經查證不得指定） | **未知**（須於實機檢查 `exported`、permission `protectionLevel`、是否檢查呼叫者 UID/簽章；ADB shell 可呼叫不等於一般 App UID 可呼叫） | **未知**（須記錄使用者 L6315 實際 ROM 指紋與 `ro.fyt.*` 版本） | **未知**（尚未實測 RECENTS / PROCESS / FORCE_STOP 分項效果及是否支援範圍限制） | **未知**（是否保護 `com.fyt.autostart`、使用者排除項、車機服務、導航、通話與音樂均未證實） | **無實車證據**（僅使用者口頭回報手動點擊原廠按鈕有效，尚無前後任務／PID／`stopped` 數據） | 1. 實際套件與元件<br>2. 是否 exported 與權限等級<br>3. 呼叫者限制<br>4. 實際清理範圍與保護名單<br>5. RECENTS / PROCESS / FORCE_STOP 實測對照 | **暫不採用（`OEM_INTERFACE_NOT_VERIFIED`）**；UI 標示「待實車診斷／不可選」，完成第二階段實車診斷與合法唯讀分析後再依證據決策 |
| **FYT 專用最近任務／原廠清理介面無障礙輔助** | 獨立選用服務 `RecentsCleanupAccessibilityService`（不觸碰 Gemini 語音無障礙服務）；目標原廠視窗與節點特徵：**未知** | 使用者明確手動開啟無障礙權限之一般 App（僅限安全停車手動操作；**若無可靠合法停車狀態偵測，不得納入無人值守開機自動序列**） | **未知**（須先於實體 L6315 檢視無障礙節點樹、視窗套件與 `viewId`） | 理論上優先逐張辨識移除符合政策之普通 App 卡片（主要為 RECENTS；是否連動停止程序視 ROM 實作而定）；原廠一鍵按鈕僅在已證實保護策略與使用者排除均滿足時才可評估 | 強制共用 `BackgroundCleanupPolicy`；不盲滑、不固定座標、不無差別點「全部關閉」；遇未知視窗／鎖屏／超時立即中止 | API 29 AOSP 模擬器實測 Fail-Closed（`UNVERIFIED_ON_PLATFORM`）；**FYT L6315 實車：未知** | 1. FYT 最近任務宿主套件與視窗型別<br>2. 節點是否暴露 `ACTION_DISMISS`／關閉鈕／卡片名稱<br>3. 原廠一鍵鈕保護行為<br>4. 車機停車狀態是否可合法取得（目前已知多數 FYT 無公開 CAN 排檔介面） | **暫不新增 FYT 專用規則（待實車診斷）**；保留既有通用安全 Fail-Closed 實作並修復誤判 Bug |
| **Android 原生 `ActivityManager.killBackgroundProcesses()`**（既有 `native_bg`） | Android Framework 公開 API（`android.app.ActivityManager`，需 `KILL_BACKGROUND_PROCESSES` 一般權限） | 任何一般第三方 App（**僅 API 26–33 有效**；API 34+ 系統強制僅能作用於自身） | Android 8.0–13 通用（含 API 29） | 僅請求回收快取／空背景程序（PROCESS 弱效果）；**不移除 RECENTS 卡片**、**不強制停止**、不終止前景／綁定服務 | 完整共用 `BackgroundCleanupPolicy`（不可覆寫系統／車機保護名單 + 使用者排除 + 範圍選擇） | API 29 AOSP 模擬器曾外部驗證可回收閒置測試 App（App 內回報 `REQUEST_SENT_UNVERIFIED`）；**FYT L6315 實車：使用者回報未見卡片移除且背景程序未停（缺分模式 PID 證據）** | 1. FYT L6315 實體機上 `native_bg` 對閒置普通測試 App 的真實 PID 變化<br>2. Google 相簿在車機上是否持有非快取優先級或被系統重啟 | **保留（既有模式）**，維持誠實標示為「請求回收快取背景程序（不移除卡片、結果未驗證）」 |
| **Shizuku 選用 Shell 後端（`am kill` / 逐項 opt-in `am force-stop`）**（既有 `shizuku`） | 開源 `dev.rikka.shizuku:api:13.1.5` 呼叫白名單 `am kill --user current <pkg>` / `am force-stop <pkg>` + `pidof <pkg>` | 僅限使用者自行安裝、啟動並明確授權之裝置（手機 Android 11+ 可無線偵錯啟動；**Android 10 車機需電腦 ADB 且重開機即失效**） | Android 8.0–17（視裝置是否具備 Shizuku） | 預設 `am kill` 回收背景程序；選用且逐 App 同意之 `am force-stop` 為真正 FORCE_STOP；**不主動清除 Recents 卡片** | 強制共用 `BackgroundCleanupPolicy` + 嚴格套件名正則檢查 + `force-stop` 預設關閉且匯入備份重設 | 單元測試與狀態機驗證通過；本階段已修正「原本無 PID 誤計為已確認」與「偵測 PID 重啟」邏輯；**S25 Ultra 與 FYT 實機：未知** | 1. S25 Ultra Android 17 實機 `am kill` 與 `pidof` 實測<br>2. 非車機必要方案（車機重開機失效） | **保留（完全選用、車機免裝）**，修復確認計數缺陷並維持安全邊界 |
| **未經證實之社群猜測 Broadcast（例如 `com.syu.intent.action.*`、`com.android.launcher66.action.*`）** | 僅見於網路討論示例，**無實機 Manifest／APK 驗證** | 未知 | 未知 | 未知（若誤觸發可能造成無差別全清、終止車機服務或觸發未預期系統動作） | 無法保證任何保護策略 | 無 | 全部未確認 | **明確禁止採用**（禁止掃描、盲發或寫入程式） |

---

## 5. 第一階段研究結論與第二階段安全查證路徑

1. **禁止提前實作未證實的 `FytOemCleanupBackend`**：依規範第 4.1 節，在未取得實體 FYT L6315 的 ROM 指紋、實際原廠清理元件、權限檢查（`exported` / `protectionLevel` / UID 限制）、保護策略與前後實測證據前，**不得**編寫會發送未驗證 OEM Intent/Broadcast 或點擊未知按鈕的後端。
2. **第一階段可立即交付的實質進展**：
   - 在 App 內建「**FYT 原廠清理診斷**」引導工具（零 Root、零清理副作用、支援清理終止 App 後自動恢復前測紀錄、匯出繁中摘要與結構化 JSON）。
   - 提供可選的唯讀 ADB 診斷腳本（`tools/fyt-diagnostics/`，支援 Debian/Linux 與 Windows，並提供使用者明確同意後的單一原廠 APK 唯讀拉取與去識別流程）。
   - 在既有清理設定頁新增「FYT 原廠清理（依裝置支援）」狀態顯示（明確呈現「待實車診斷／尚未驗證」並停用不可選，避免假可用控制），同時修正既有後端的確認計數誤判與分開統計 RECENTS／PROCESS 成效。
3. **取得實車診斷後的第二階段分析步驟（唯讀安全原則）**：
   - 解析使用者提供的 App 診斷 JSON／摘要（及可選之去識別 ADB 報告），首先判定原廠一鍵清理對測試 App 的真實成效矩陣（RECENTS / PROCESS / FORCE_STOP）。
   - 確認原廠清理按鈕所在套件與活動紀錄；若使用者依法持有並授權唯讀分析原廠 APK，於本地使用 `aapt2` / `apkanalyzer` / `jadx` 僅檢查 Manifest、公開元件、權限保護等級、按鈕 handler 呼叫鏈與白名單保護策略（絕不修改、重簽、替換或上傳原廠 APK）。
   - 僅在確認「合法第三方可呼叫 + 保護策略可證實安全」時實作 `FytOemCleanupBackend`；若原廠清理僅限 `android.uid.system`／`FORCE_STOP_PACKAGES` 且無安全公開介面，則如實評估停車手動無障礙可行性或回報平台權限限制，不繞過權限亦不包裝假修復。
