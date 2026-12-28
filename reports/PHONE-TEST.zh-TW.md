# FYT-AutoStart v1.3.0-beta.3（Phase 3）手機實測驗收清單（Galaxy S25 Ultra Android 17 / Tab S9）

> **誠實狀態聲明**：
> - 本機開發環境無實體 **Samsung Galaxy S25 Ultra（Android 17 / One UI）** 或 **Tab S9** 裝置，下列所有手機實機項目維持 **`NOT_TESTED`**，絕不模擬 One UI OEM 行為或宣稱手機端已恢復原生清理。
> - Phase 3 新增之 `FytLauncher3RecentsProfile` 僅在偵測到 `com.android.launcher3` 且存在 `com.android.launcher3:id/overview_panel` 時啟用，**絕不硬套 One UI 或其他手機 ROM**；Android 14+ 仍嚴格拒絕誤報 `native_bg` 清理成功。

---

## 1. 測試環境紀錄表（實測時填寫）

| 項目 | 紀錄值 |
|---|---|
| 測試日期 / 時間 | |
| 裝置型號 / Android / One UI | `[ ] Galaxy S25 Ultra (Android 17)` / `[ ] Galaxy Tab S9` / `[ ] 其他：______` |
| 測試 APK | `FYT-AutoStart-v1.3.0-beta.2.diag.3.apk`（`versionCode = 11`）或後續正式 `v1.3.0-beta.3` |
| 選用授權狀態 | 獨立清理無障礙（授權／連線）：`___ / ___`｜使用情況存取：`[ ]`｜Shizuku：`[ ]` |

---

## 2. 手機端驗證與回歸清單

| 編號 | 測試項目 | 預期結果 | 狀態 | 備註 |
|---|---|---|---|---|
| P3-01 | 非 FYT 手機不誤套 FYT Launcher3 Profile | 「FYT 原廠清理」維持 `[非 FYT 裝置]` 停用；`FytLauncher3RecentsProfile` 不套用至 One UI，僅依通用 AOSP／公開標準 `ACTION_DISMISS` 條件評估，不符合即 fail-closed | `NOT_TESTED` | |
| P3-02 | Android 14–17 誠實標示 `native_bg` 系統受限 | 不呼叫無效 API、不誤報成功；未授權其他後端時自動跳過清理並正常執行原啟動序列 | `NOT_TESTED` | |
| P3-03 | 權限中心「無障礙授權／服務連線」獨立顯示與「重新檢查狀態」 | 授權與連線兩狀態分開呈現、不干擾 Gemini 語音無障礙（`canRetrieveWindowContent=false`） | `NOT_TESTED` | |
| P3-04 | 獨立逐卡無障礙（`recents_a11y`）與選用 Shizuku 回歸 | 絕不點「全部關閉／全部清除」；嚴格分開記錄 RECENTS / PROCESS / `FLAG_STOPPED` / 未驗證數；Shizuku 不自動作為無障礙失效替代方案 | `NOT_TESTED` | |
| P3-05 | 同簽章覆蓋升級、直向 `360dp` 大字體 UI 與 OTA 分流 | 覆蓋升級保留原設定；清理詳細設定與權限中心在大字體下無裁切；關閉 Beta 不降級至 `v1.2.3` | `NOT_TESTED` | |
