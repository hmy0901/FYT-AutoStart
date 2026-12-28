# FYT-AutoStart v1.3.0-beta.3 實體車機對照驗收表（FYT L6315 / SPRD `ums512_1h10` Android 10）

> **誠實狀態聲明（正式 `v1.3.0-beta.3` 發布門檻尚未達成）**：
> 1. 第一階段實車會話 `fytdiag-1798440212263` 已取得具體、可追溯之組別 A（原廠最近任務「全部清除」）與組別 B（`native_bg`）基準對照證據，並確認 **原廠「全部清除」會同時終止 `com.fyt.autostart` 自身（PID `7438 → 8983`）**，因此**禁止自動化點擊原廠全部清除**。
> 2. 第二階段已釋出原簽章診斷候選 Prerelease **`v1.3.0-beta.2.diag.2`（`versionCode = 10`）**，提供免電腦唯讀 `com.android.launcher3` 結構掃描、逐卡無障礙補強（`recents_a11y`）、實車保護名單修補與持久化安全檢查點；**組別 C、D、E 與 Morphe 相簿四組對照仍為「待實測（UNVERIFIED）」**，尚未發布正式 `v1.3.0-beta.3`。
> 3. **安全警示**：請於車輛完全停妥、拉起手煞車、無倒車影像時操作；如原廠桌面、倒車影像、CAN Bus、方控、日夜切換（`com.fyt.darkmode`）、音訊、藍牙、Wi-Fi、導航或 Gemini 出現任何異常，**立即停用清理模式並回報**。

---

## 1. 實車環境與安裝資訊（已由 `fytdiag-1798440212263` 證實）

| 項目 | 實車查核紀錄 |
|---|---|
| 第一階段實車基準會話 | `fytdiag-1798440212263`（2026-12-28 14:44–14:45，單一會話匯出之 JSON + TXT） |
| 車機平台 / ROM 指紋 | FYT L6315 / `SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys` |
| Android / 安全修補 / Automotive 旗標 | Android 10（API 29）、Patch `2020-02-05`、`hasAutomotiveFeature = false`、`hasSystemSyuMs = true`（`com.syu.ms` v26.0817，共 59 個 OEM/系統套件） |
| 桌面與系統最近任務宿主 | 常用桌面：`ginlemon.flowerfree`（Smart Launcher）；最近任務畫面前景觀測：`com.android.launcher3` |
| 實車實際相簿套件 | `app.morphe.android.apps.photos`（Morphe 相簿；不硬編碼 Google 原版名稱，依 `LaunchItem` 實際選擇為準） |
| 第一階段基準測試 App | `com.metrolist.music`、`tw.com.ainvest.outpack` |
| 第二階段診斷候選 APK | `FYT-AutoStart-v1.3.0-beta.2.diag.2.apk`（`versionCode = 10`）<br>SHA-256：`f71310db6af67fd502384a6d3aab9dfea6b8fe6ac729b9722a944aa43dcae295` |

---

## 2. 核心五組實車對照（A / B / C / D / E）

> 規範：嚴格分開記錄 **RECENTS（最近任務卡片）**、**PROCESS（程序／PID／重開）**、**`FLAG_STOPPED` 轉變** 與 **自身存活（ownPid）**。已完成之組別 A/B 直接作為既有基準，**不再要求重複**。

| 組別 | 測試方式 | 目前狀態 | RECENTS（卡片前後） | PROCESS / 自身存活（ownPid） | `FLAG_STOPPED` / 保護與副作用觀察 |
|---|---|---|---|---|---|
| **組別 A（原廠基準，已完成 1 次）** | `fytdiag-1798440212263`：手動點「最近任務畫面內『全部清除』鈕」（`com.android.launcher3` 前景） | `RECORDED_1_SESSION`（作為既有基準；不自動化全清） | **卡片全部消失**（使用者目視） | 兩測試 App 重開皆**冷啟動**；**`com.fyt.autostart` 自身 PID `7438 → 8983` 遭終止重啟**（診斷同步持久化成功銜接） | `com.metrolist.music`: `false → true`<br>`tw.com.ainvest.outpack`: `false → true` |
| **組別 B（`native_bg` 基準，已完成 1 次）** | `fytdiag-1798440212263`：`auto -> native_bg`（`killBackgroundProcesses`，22 嘗試 / 209 排除 / 208ms） | `RECORDED_1_SESSION`（證實不等效原廠清理） | **卡片未消失**（使用者目視；RECENTS 確認 = 0） | 22 筆皆 `REQUEST_SENT_UNVERIFIED`；`RecentsA11y=false`、`Shizuku=false` 尚未實測 | 兩測試 App 皆 `false → false`；**暴露 3 個待保護套件**（`googleassistant`、`com.fvsm.camera`、`verifier`），已於 `diag.2` 修補 |
| **組別 C（`diag.2` 實車快速補測：唯讀結構掃描 + 逐卡 `recents_a11y`，建議先 1 次，通過後補滿 ≥ 5 次）** | 停車啟用獨立 `FYT 最近任務清理輔助` → 1 鍵唯讀掃描最近任務結構 → `recents_a11y` 預覽保護後執行安全停車逐卡清理 | `UNVERIFIED`（**第二階段首要實測項**） | 1 次 / 5 次結果： | 測試 App 重開表現：<br>AutoStart `ownPid` 前→後： | `FLAG_STOPPED` 前→後：<br>是否確認不點「全部清除」：`[ ] 是` |
| **組別 D（自動序列：≥ 10 次冷開機 + ≥ 10 次 ACC 喚醒）** | 僅在存在合法安全自動後端後執行；驗證清理→等待→依序啟動、檢查點恢復、不誤殺剛啟動 App | `BLOCKED_PENDING_GROUP_C` | 冷開機：`___ / 10`<br>ACC 喚醒：`___ / 10` | 誤殺剛啟動 App：`[ ] 否 [ ] 是`<br>自身存活／檢查點正常：`[ ] 是` | 重複清理／卡畫面異常： |
| **組別 E（新功能關閉回歸）** | 關閉「啟動前清除後台」，回歸全車既有功能 | `UNVERIFIED` | N/A | N/A | 見第 4 節回歸表 |

---

## 3. Morphe 相簿（`app.morphe.android.apps.photos`）啟動可靠性四組獨立對照

> **重要原則**：在完成以下四組對照前，**絕不宣稱 Morphe 相簿偶發無法啟動問題已修復**；同時審查 ROM 休眠喚醒、既有 Activity/task 恢復、網路就緒、後續 App 搶前景與 ACC 去重等非背景程序因素。完整目標為每組冷開機 ≥ 10 次 + ACC 喚醒 ≥ 10 次。

| 組別 | 設定條件 | 冷開機成功次數（/10） | ACC 休眠喚醒成功次數（/10） | 常見診斷狀態 / 備註 | 狀態 |
|---|---|---|---|---|---|
| **組別 1（基準對照）** | 清理 OFF / Morphe 相簿重建任務 OFF / 自動重試 OFF | `___ / 10` | `___ / 10` | | `UNVERIFIED` |
| **組別 2（僅重建任務）** | 清理 OFF / 僅 Morphe 相簿重建任務 ON / 自動重試 OFF | `___ / 10` | `___ / 10` | | `UNVERIFIED` |
| **組別 3（加已驗證清理）** | 經組別 C/D 驗證之安全清理 ON + 重建任務 ON / 自動重試 OFF | `___ / 10` | `___ / 10` | | `UNVERIFIED` |
| **組別 4（加有限重試）** | 組別 3 + Usage Access 授權 + 自動重試 ON（最多 1 次） | `___ / 10` | `___ / 10` | 觸發重試 `___` 次；搶後續 App 焦點：`[ ] 否 [ ] 是` | `UNVERIFIED` |

---

## 4. 車機關鍵安全能力與原有功能回歸（每次實測必檢）

| 編號 | 檢查項目 | 預期結果 | 狀態 | 備註 |
|---|---|---|---|---|
| V-01 | 原簽章覆蓋安裝（`diag.1` code 9 → `diag.2` code 10） | 免解除安裝覆蓋保留全部設定（API 29 模擬器已通過；實體 FYT 待測） | `UNVERIFIED` | |
| V-02 | 原廠桌面（`com.android.launcher3`）、Smart Launcher（`ginlemon.flowerfree`）、倒車影像（`com.fvsm.camera`）、CAN Bus、方控（SWC） | 完全正常，清理預覽確認全數保護、零干擾、零誤殺 | `UNVERIFIED` | |
| V-03 | `FYT-DarkMode-Switcher`（`com.fyt.darkmode`）與原廠日夜模式 | 完全正常，不遭清理或影響切換 | `UNVERIFIED` | |
| V-04 | 原廠收音機／DSP 音訊、藍牙電話與自動重連 | 完全正常，取消序列不中斷藍牙守護 | `UNVERIFIED` | |
| V-05 | Wi-Fi 開機連線、SSID 優先級與 2.5 秒防抖切換 | 完全正常，取消序列不中斷 Wi-Fi 守護 | `UNVERIFIED` | |
| V-06 | Google 助理（`com.google.android.apps.googleassistant`）與 Gemini 語音浮層／方控捷徑 | 既有 `AssistTriggerAccessibilityService`（`canRetrieveWindowContent=false`）與語音助理完全正常零回歸 | `UNVERIFIED` | |
| V-07 | 啟動清單增刪排序、音量／媒體鍵／歌單搜尋、返回桌面、WakeLock、檢查點安全恢復、取消倒數 | 100% 保留原有行為；若中斷絕不自動重跑清理或重放媒體鍵 | `UNVERIFIED` | |
| V-08 | JSON v1/v2/v3 備份還原與 OTA 分流 | 備份還原不偽造授權或 OEM 驗證；`diag.2` 更新器過濾診斷版且未來可正常升級 `v1.3.0-beta.3` | `UNVERIFIED` | |
