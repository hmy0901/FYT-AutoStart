# FYT-AutoStart v1.3.0-beta.3 實體車機對照驗收表（FYT L6315 / SPRD `ums512_1h10` Android 10）

> **誠實狀態聲明（正式 `v1.3.0-beta.3` 發布門檻尚未達成）**：
> 1. 已累積兩輪第一手實車基準診斷（`fytdiag-1798440212263` 14:44 與 `fytdiag-1798457317253` 19:32），確認原廠全部清除會導致 `com.fyt.autostart` 自身 PID 改變、且 `native_bg`（18 筆未驗證）無法移除卡片或翻轉 `FLAG_STOPPED`；並於 19:32 首次成功唯讀觀測 `com.android.launcher3:id/overview_panel` 9 節點結構。
> 2. 本階段（Phase 3）交付原簽章診斷候選 Prerelease **`v1.3.0-beta.2.diag.3`（`versionCode = 11`）**，將 Launcher3 逐卡 dismiss 推進為受安全閘門管控之停妥手動試驗後端並建立可替換無障礙生命週期介面；**實體車機逐卡實測（單卡／雙卡）、無障礙穩定性紀錄與 Morphe 相簿四組對照目前全數為 `NOT_TESTED`（不代填、不以模擬器充當實車）**。
> 3. **安全警示**：請於車輛完全停妥、拉起手煞車、無倒車影像時進行所有試驗；切勿再為驗證而按原廠「全部清除」；任一關鍵服務異常立即停用並回報。

---

## 1. 已證實之實體車機基準（前兩輪實車紀錄，勿混用兩回合數字）

| 項目 | 第一輪 `fytdiag-1798440212263`（14:44） | 第二輪 `fytdiag-1798457317253`（19:32） |
|---|---|---|
| 測試 App 版本 | `1.3.0-beta.2.diag.1` (code 9) | `1.3.0-beta.2.diag.2` (code 10) |
| ROM / API / Patch | `SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys` (API 29, `2020-02-05`) | 同左 |
| 組別 A：原廠全部清除自身 PID | `7438 → 8983`（重啟觀察） | `17736 → 18406`（重啟觀察；PID 不足以單獨斷言自身 force-stop） |
| 組別 A：`FLAG_STOPPED` 轉變 | `com.metrolist.music` `false→true`；`tw.com.ainvest.outpack` `false→true`（2/2） | `com.metrolist.music` `false→false`；`tw.com.ainvest.outpack` `false→true`（1/2；證明原廠全清不保證所有程序皆翻轉 stopped 旗標） |
| 組別 A：目視最近任務與重開 | 卡片全部消失；重開冷啟動 | 卡片全部消失；重開冷啟動（`USER_OBSERVED`，不併入自動確認數） |
| 組別 B：`native_bg` 實測 | 22 候選 / 209 排除 / 22 未驗證 / 208ms；卡片未消；`FLAG_STOPPED` 均 `false→false` | **18 候選 / 212 排除 / 18 未驗證 / 139ms**；卡片未消；`FLAG_STOPPED` 均 `false→false`（`items` 截斷顯示前 60 項） |
| 唯讀 Recents 結構掃描 | 未執行 | **成功（`status=OK`, `nodeCount=9`, `com.android.launcher3:id/overview_panel`）**：觀測兩張卡片具 `CUSTOM_DISMISS_ACTION`（其中 1 張為自身）、`task_split_screen`、`clear_all_item_view`/`clear_all_button` 與背景 `type=3 com.syu.fourcamera2` 視窗 |

---

## 2. Phase 3（`v1.3.0-beta.2.diag.3`，`versionCode = 11`）實體車機驗收表（初始皆 `NOT_TESTED`）

| 編號 / 項目 | 必須記錄項目 | 實車結果（由使用者實測後填寫） | 狀態 |
|---|---|---|---|
| **V3-01 單卡試驗（第 1 輪，1 張無害 App 如計算機）** | 目標包名、actionId 與類別、前後卡片數、`FLAG_STOPPED` 前→後、`ownPid` 前→後、是否僅清除該指定卡片 | 目標：<br>RECENTS 確認 / 目視：<br>FLAG_STOPPED：<br>ownPid： | `NOT_TESTED` |
| **V3-02 雙卡試驗（第 2 輪，確認第 1 輪安全後）** | 2 個無害 App 逐卡結果、是否誤觸其他卡片／全部清除／分割畫面 | 目標 1 / 2：<br>結果摘要： | `NOT_TESTED` |
| **V3-03 自身與車機關鍵服務安全** | AutoStart 存活、Home（`ginlemon.flowerfree` / `launcher3`）、CAN Bus、倒車影像（`com.syu.fourcamera2` / `com.fvsm.camera`）、ADAS、方控、電話、音訊、藍牙、Wi-Fi、導航、Gemini、日夜切換（`com.fyt.darkmode`） | 異常項目（無／詳述）： | `NOT_TESTED` |
| **V3-04 無障礙授權與連線獨立觀測（第 2 輪）** | 起始／數分鐘後／切 App／休眠喚醒／重開 App 之 `authorization` 與 `connection` 分開紀錄；斷線時是否確實略過清理且啟動序列不卡死 | 各時點紀錄：<br>斷線行為： | `NOT_TESTED` |
| **V3-05 行車安全閘門** | 未確認停妥不自動開 overview；冷開機／ACC 自動流程不搶前景；使用者取消／切走立即中止 | 結果： | `NOT_TESTED` |
| **V3-06 程序重啟與檢查點恢復** | **不主動按全清測試**；若自然發生重啟，檢查首頁恢復卡片、手動點「略過清理，繼續剩餘」且不重放清理與媒體鍵 | 結果： | `NOT_TESTED` |
| **V3-07 同簽章覆蓋與既有功能相容** | `diag.2` (code 10) → `diag.3` (code 11) 免解除安裝原地覆蓋保留設定、JSON v1/v2/v3 備份還原、深淺主題、Wi-Fi/藍牙/Gemini/OTA | 結果： | `NOT_TESTED` |

---

## 3. Morphe 相簿（`app.morphe.android.apps.photos`）四組獨立對照（目標各組冷開機 ≥ 10 + ACC 喚醒 ≥ 10）

> **原則**：以實車實際安裝套件 `app.morphe.android.apps.photos`（依 `LaunchItem` 實際設定，不硬編碼 Google 原版）進行對照；尚未完成前，**絕不宣稱相簿啟動問題已修復**。

| 組別 | 設定條件 | 實際清理方式 | 冷開機（成功/失敗/未驗證） | ACC 喚醒（成功/失敗/未驗證） | 狀態 |
|---|---|---|---|---|---|
| **組別 1（基準對照）** | 清理 OFF / 重建任務 OFF / 自動重試 OFF | 無 | `___ / ___ / ___` | `___ / ___ / ___` | `NOT_TESTED` |
| **組別 2（僅重建任務）** | 清理 OFF / Morphe 相簿重建任務 ON / 自動重試 OFF | 無 | `___ / ___ / ___` | `___ / ___ / ___` | `NOT_TESTED` |
| **組別 3（加已批准清理）** | 經 V3-01/02/03 確認安全之清理 ON + 重建任務 ON / 自動重試 OFF | | `___ / ___ / ___` | `___ / ___ / ___` | `NOT_TESTED` |
| **組別 4（加有限重試）** | 組別 3 + Usage Access 授權 + 自動重試 ON（最多 1 次） | | `___ / ___ / ___` | `___ / ___ / ___` | `NOT_TESTED` |

---

## 4. 正式 `v1.3.0-beta.3` 發布 Gate（全部達成前僅維持診斷候選）

- [ ] V3-01～V3-07 實體車機安全驗證通過（逐卡真實效果明確記錄、零誤殺、自身與車機服務安全、無障礙斷線不卡啟動序列、原簽章升級回歸通過）
- [ ] 若實車證實逐卡僅達成任務移除（`RECENTS_ONLY`、`FLAG_STOPPED` 不變）或僅能安全用於停妥手動模式，須由使用者明確同意此降級範圍，絕不冒稱等效原廠全清
- [ ] Morphe 相簿四組實車統計完成（或若使用者同意先行發布核心清理修正，於正式 `beta.3` Release Notes 明確標示相簿問題尚未證實修復）
