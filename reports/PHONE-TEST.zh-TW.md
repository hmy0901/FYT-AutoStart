# FYT-AutoStart v1.3.0-beta.3（第一階段）手機實測驗收清單（Galaxy S25 Ultra Android 17 / Tab S9）

> **誠實狀態聲明**：
> - 先前使用者於 **Samsung Galaxy S25 Ultra（Android 17 / One UI）** 回報 `v1.3.0-beta.1` 清理失敗（根因已由官方文件確認：Android 14+ 限制 `killBackgroundProcesses()` 僅能作用於自身套件）。
> - `v1.3.0-beta.2` 新增之手機模式（獨立無障礙最近任務清理 / 選用 Shizuku）於 S25 Ultra 之實測成效**目前仍未回報**。
> - 本機開發環境無 Android 17 / One UI 實體裝置，下列所有手機實機項目維持 **「待實測（UNVERIFIED）」**。

---

## 1. 測試環境紀錄表（實測時填寫）

| 項目 | 紀錄值 |
|---|---|
| 測試日期 / 時間 | |
| 裝置型號 | `[ ] Galaxy S25 Ultra` / `[ ] Galaxy Tab S9` / `[ ] 其他：______` |
| Android 版本 / API / One UI 版本 | |
| 測試 APK | `FYT-AutoStart-v1.3.0-beta.2.diag.1-local-candidate.apk`（`versionCode=9`）或後續正式 `beta.3` |
| 選用授權狀態 | 獨立清理無障礙：`[ ]` / 使用情況存取：`[ ]` / Shizuku：`[ ]` |

---

## 2. 本階段針對手機端之相關驗證重點

| 編號 | 測試項目 | 預期結果 | 實測結果 | 備註 |
|---|---|---|---|---|
| P-01 | FYT 原廠模式在非 FYT 手機上之誠實狀態 | 於「清理詳細設定」中，「FYT 原廠清理（依裝置支援）」顯示 **`[非 FYT 裝置]` 且停用不可選**，不影響手機既有模式 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-02 | 原生模式在 Android 14–17 誠實標示不支援 | 顯示系統受限不呼叫無效 API；自動模式在未授權其他後端時回報需授權並正常繼續啟動序列 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-03 | 獨立最近任務無障礙（模式 C）在 One UI 之誠實確認修正 | 確認僅於最近任務視窗仍可讀且卡片確認消失時才計入 **`任務移除確認（RECENTS）`**；若視窗不可讀或移開則誠實標記未驗證，絕不誤報成功或盲點「全部關閉」 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | 清理前卡片：<br>清理後卡片：<br>診斷回報： |
| P-04 | 選用 Shizuku（模式 D）之 PID 前後分類修正 | 原本無執行中程序之 App 標記 `SKIPPED_NOT_RUNNING`（不再誤計為成功）；僅原存在 PID 且清理後消失才計 **`程序回收確認（PROCESS）`**；若重啟為新 PID 則標記 `PROCESS_RESTARTED_OBSERVED` | `[ ] PASS` `[ ] FAIL` `[ ] SKIP` `[ ] UNVERIFIED` | |
| P-05 | 既有 UI、雙主題、手機直向與 `beta.2` 覆蓋升級 | 免解除安裝覆蓋保留全部設定；「FYT 原廠清理診斷」抽屜在直向手機排版正常無裁切 | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
| P-06 | 隱私安全診斷匯出與 OTA 不降級 | 匯出報告分列任務移除確認數、程序回收確認數與未驗證數；關閉 Beta 不強制降級至 `v1.2.3` | `[ ] PASS` `[ ] FAIL` `[ ] UNVERIFIED` | |
