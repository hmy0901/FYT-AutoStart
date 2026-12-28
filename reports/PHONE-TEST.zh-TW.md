# FYT-AutoStart v1.3.0-beta.3（第二階段）手機實測驗收清單（Galaxy S25 Ultra Android 17 / Tab S9）

> **誠實狀態聲明**：
> - 先前使用者於 **Samsung Galaxy S25 Ultra（Android 17 / One UI）** 回報 `v1.3.0-beta.1` 清理失敗（根因：Android 14+ 限制 `killBackgroundProcesses()` 僅能作用於自身套件）。
> - 本機開發環境無實體 Android 17 / One UI 裝置，所有手機端實測項目仍維持 **「待實測（UNVERIFIED）」**，本階段絕不宣稱手機端已恢復背景清理。
> - 第二階段針對手機端之增量保護與回歸重點包括：4 類分開證據呈現、強化系統／助理／相機／驗證器保護名單、持久化檢查點安全恢復、以及 `diag.2` 新增之 OTA 診斷版本過濾。

---

## 1. 測試環境紀錄表（實測時填寫）

| 項目 | 紀錄值 |
|---|---|
| 測試日期 / 時間 | |
| 裝置型號 | `[ ] Galaxy S25 Ultra` / `[ ] Galaxy Tab S9` / `[ ] 其他：______` |
| Android 版本 / API / One UI 版本 | |
| 測試 APK | `FYT-AutoStart-v1.3.0-beta.2.diag.2.apk`（`versionCode=10`）或後續正式 `v1.3.0-beta.3` |
| 選用授權狀態 | 獨立清理無障礙：`[ ]` / 使用情況存取：`[ ]` / Shizuku：`[ ]` |

---

## 2. 手機端驗證與回歸重點

| 編號 | 測試項目 | 預期結果 | 實測結果 | 備註 |
|---|---|---|---|---|
| P-01 | FYT 原廠模式在非 FYT 手機上之誠實狀態 | 於「清理詳細設定」中，「FYT 原廠清理（依裝置支援）」顯示 **`[非 FYT 裝置]` 且停用不可選**，不影響手機既有模式 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-02 | 原生模式在 Android 14–17 誠實標示不支援 | 顯示系統受限不呼叫無效 API；自動模式在未授權其他後端時回報需授權並正常繼續啟動序列 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-03 | 獨立最近任務無障礙（`recents_a11y`）在 One UI 之強化驗證 | 僅於最近任務視窗（含 `getWindows()` 多視窗回退）仍可讀且卡片確認消失時才計入 **`任務移除確認（RECENTS）`**，另獨立記錄 `FLAG_STOPPED` 轉變；絕不點擊「全部關閉／全部清除」 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | 清理前卡片：<br>清理後卡片：<br>診斷回報： |
| P-04 | 選用 Shizuku（`shizuku`）之 PID 前後分類 | 原本無執行中程序之 App 標記 `SKIPPED_NOT_RUNNING`；僅原存在 PID 且清理後消失才計 **`程序回收確認（PROCESS）`**；重啟為新 PID 則標記 `PROCESS_RESTARTED_OBSERVED` | `[ ] PASS` `[ ] FAIL` `[ ] SKIP` `[ ] UNVERIFIED` | |
| P-05 | 檢查點恢復卡片與免電腦最近任務掃描 UI（直向手機／大字體） | `cardCheckpointRecovery` 無中斷時隱藏，中斷時清楚提示且不自動重跑清理；「FYT 原廠清理診斷」抽屜在直向手機捲動與按鈕完整無裁切（API 29 模擬器 `360dp` + `fontScale 1.15` 已驗；實機待驗） | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-06 | 原簽章覆蓋升級、隱私安全診斷匯出與 OTA 分流 | 覆蓋升級保留設定；匯出報告分列任務移除／程序回收／stopped 轉變／未驗證數；`diag.2` 內建 `isDiagnosticOnlyVersion()` 過濾且關閉 Beta 不強制降級 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
