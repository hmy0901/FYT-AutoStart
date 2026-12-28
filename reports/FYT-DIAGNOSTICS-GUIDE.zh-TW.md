# FYT 原廠清理實車補測指引 — 第二階段最短流程（FYT-DIAGNOSTICS-GUIDE）

> **背景接續**：您已於第一階段（會話 `fytdiag-1798440212263`）完成 **FYT L6315 / SPRD `ums512_1h10` Android 10** 之原廠「最近任務全部清除（組別 A）」與 `native_bg`（組別 B）完整實車基準對照。**本階段不再要求重複相同 A/B 基準測試**，僅針對目前尚缺的兩個關鍵實證缺口設計最短補測步驟。
>
> **目前尚缺的最小實車證據（只差這兩項即可決定正式 `v1.3.0-beta.3` 策略）**：
> 1. **免電腦即可取得（最優先）**：原廠 Android 10 Quickstep 最近任務（`com.android.launcher3`）的**唯讀去識別 UI 節點結構**，以及「獨立無障礙逐卡移除（`recents_a11y`，絕不點全部清除）」在停妥實車上的真實 **RECENTS / `FLAG_STOPPED` / 自身存活（ownPid）** 實測成效。
> 2. **選用（僅當您方便接 PC / ADB 且願意唯讀分析原廠系統 APK 時）**：唯讀取得 `com.android.launcher3`（及選用 `com.android.systemui` / `com.syu.ms`）APK，核實原廠是否具備可排除 `com.fyt.autostart` 自身或白名單保護之合法第三方公開介面。
>
> **安全前提**：請務必於 **車輛完全停妥、拉起手煞車、無倒車影像或重要行車畫面** 時操作；如遇任何原廠桌面、倒車影像、方控、日夜切換、導航、音訊或 Gemini 異常，請**立即停止並關閉「啟動前清除後台」**。

---

## 最短流程（免接電腦，約 90 秒）：使用 `v1.3.0-beta.2.diag.2` 實車補測

1. **直接覆蓋安裝 `v1.3.0-beta.2.diag.2`（`versionCode = 10`）**：
   - 使用原始正式簽章、同套件名 `com.fyt.autostart`，可直接覆蓋既有 `beta.2`（code 8）或 `diag.1`（code 9），**無須解除安裝、完整保留原有啟動清單與設定**（建議安裝前仍先用「設定 → 匯出設定備份」留存一份）。
2. **開啟獨立「FYT 最近任務清理輔助」（僅短暫清理／掃描時啟用）**：
   - 於 `FYT AutoStart` →「啟動管理」清理卡片點 **「FYT 原廠診斷」**，捲動至 **「免電腦唯讀檢視｜掃描原廠最近任務結構（第二階段）」**，點 **「啟用獨立無障礙以掃描最近任務結構」** 並依系統提示開啟 **`FYT 最近任務清理輔助`**。
   - *此服務與既有 Gemini 語音無障礙完全隔離，不影響方控語音，且隨時可於系統無障礙關閉。*
3. **開啟 2 個無害測試 App（勿選導航／電話／銀行／原廠系統服務）**：
   - 先手動開啟 2 個一般 App（例如計算機、時鐘，或 `tw.com.ainvest.outpack`、`com.metrolist.music`；亦可選擇加入 `app.morphe.android.apps.photos`），再切回 `FYT AutoStart`（使它們停留在系統最近任務清單中）。
4. **一鍵唯讀掃描原廠最近任務結構（零點擊、零清除、零私密文字）**：
   - 在 **「FYT 原廠診斷」** 抽屜點 **「掃描原廠最近任務結構（唯讀）」**。
   - 本功能會開啟一次最近任務視窗，只讀取去識別後的宿主套件名、節點類型、viewId 與支援動作（所有私人畫面文字一律轉為 `<TEXT_REDACTED:len=N>`，全部清除鈕僅標註 `<CLEAR_ALL_CONTROL_BLOCKED>` 且絕不點擊），隨後自動按返回鍵並保存結果。
5. **執行一次安全停車之逐卡清理測試（`recents_a11y` 模式）**：
   - 關閉診斷抽屜 → 點清理卡片 **「詳細設定」** → 切換模式為 **「最近使用任務清理（免 Root、獨立無障礙）」**。
   - 先點 **「預覽目標」**：確認 `com.fyt.autostart`、`com.fyt.darkmode`、`com.fvsm.camera`、`com.google.android.apps.googleassistant`、`com.google.android.verifier` 與 `ginlemon.flowerfree` 均在保護跳過清單，不在候選清單中。
   - 點 **「測試清理」** 執行一次安全停車逐卡移除，觀察：
     1. 選定測試 App 的最近任務卡片是否被逐張移除？
     2. `FYT AutoStart` 自身卡片與程序是否保持存活（未遭原廠終止）？
     3. 回到清理卡片查看「最近一次清理」分項統計（`任務移除確認`、`stopped轉變`、`未驗證`）。
6. **檢視並匯出紀錄提供給 AGY**：
   - 回到 **「FYT 原廠診斷」** → 點 **「檢視內容」** 確認無個資 → 匯出 **`FYT-OEM-Diag-YYYYMMDD-HHmm.json`** 與 **`.txt`**。
   - 另於清理卡片點 **「查看啟動診斷」** → **「匯出文字檔」**（取得該次 `recents_a11y` 測試的 `ownPid`、`FLAG_STOPPED` 轉變與逐項明細）。
   - 如暫時無需使用獨立無障礙，可先切回 `自動選擇` 或關閉清理開關，並於無障礙設定停用 `FYT 最近任務清理輔助`。

---

## 選用（僅有 PC / ADB 且願意協助查核原廠元件時）：唯讀拉取單一原廠 APK

> **嚴格限制**：僅在您依法持有該車機並同意唯讀結構分析時執行；**絕不上傳任何原廠 APK 至公開 GitHub**，亦不拉取 `/data/data`、私鑰或個人設定。

```bash
cd /data/Antigravity/FYT-AutoStart
# 優先順序 1：原廠最近任務宿主（已由第一階段 UsageEvents 觀測為全部清除所在畫面）
./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package com.android.launcher3

# 優先順序 2（選用）：SystemUI / FYT 系統核心（查核是否有可保護自身之原廠清理介面）
./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package com.android.systemui
./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package com.syu.ms
```

- 腳本執行前會顯示 `pm path` 並要求手動輸入 `YES` 確認，輸出存放於已 `.gitignore` 的 `local-fyt-private/oem-apks/` 並附 SHA-256 校驗值。
- 如同時希望取得 `pidof` 與限時過濾 `logcat` 證據，亦可選用既有唯讀腳本：
  - Linux：`./tools/fyt-diagnostics/collect_fyt_cleanup_diag.sh --test-pkgs <pkg1>,<pkg2>`
  - Windows：`.\tools\fyt-diagnostics\collect_fyt_cleanup_diag.ps1 -TestPkgs "<pkg1>,<pkg2>"`

---

## 簡短可複製回報範本（第二階段補測後直接貼給 AGY）

```text
【FYT L6315 第二階段（diag.2）實車補測回報】
1. 安裝版本：v1.3.0-beta.2.diag.2（versionCode=10），覆蓋安裝保留原設定：[是 / 否]
2. 唯讀掃描原廠最近任務結構：
   - 掃描狀態與節點數（見診斷頁或匯出 JSON）：
3. 獨立無障礙逐卡清理（recents_a11y）停車實測（1 次）：
   - 測試 App（2 個無害 App）：
   - 預覽目標確認自身／相機／助理／日夜切換均受保護：[是 / 否]
   - 最近任務卡片（RECENTS）：[逐卡移除成功 / 部分移除 / 未移除 / 無法操作]
   - 診斷顯示 stopped 轉變數（FLAG_STOPPED）：
   - FYT AutoStart 本身是否保持存活（未重啟）：[是 / 否]
   - 車機關鍵功能（桌面、倒車、方控、日夜切換、藍牙、Wi-Fi、Gemini）是否正常：[是 / 否]
4. 附件：
   - FYT-OEM-Diag-________.json / .txt
   - FYT-AutoStart-Diagnostics-________.txt
   - （選用）是否願意於本機私有目錄唯讀提供 com.android.launcher3 APK：[是 / 否]
```
