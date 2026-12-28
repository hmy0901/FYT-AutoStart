# FYT-AutoStart v1.3.0-beta.3 交接文件（HANDOFF）

> **目前階段狀態：`Phase 3 已完成 Launcher3 逐卡安全清理後端、可替換無障礙生命週期介面、72 項自動化測試、API 29 模擬器升級與視覺驗證，並發布明確標記的實車診斷候選 Prerelease (v1.3.0-beta.2.diag.3，versionCode = 11)`。**
> - **尚未發布正式 `v1.3.0-beta.3`**：正式 `v1.3.0-beta.3`（未來將採 `versionCode >= 12`）須待實體 FYT L6315 逐卡實測、無障礙觀察與必要安全回歸通過後方可發布。
> - **`main`（`cecbca7` / `v1.2.3`，`versionCode=6`，GitHub `/releases/latest`）與既有 `v1.3.0-beta.1`（`24bbec9`）、`v1.3.0-beta.2`（`bd81f11`）、`v1.3.0-beta.2.diag.1`（`4f30a08`）、`v1.3.0-beta.2.diag.2`（`89aa363`）均完全未動。**

---

## 1. 分支、基準與最新診斷候選 Prerelease（`v1.3.0-beta.2.diag.3`）

| 項目 | 資訊 |
|---|---|
| Repository | `https://github.com/hmy0901/FYT-AutoStart` |
| 開發分支 | `dev/v1.3.0-beta.3` |
| 最新診斷候選 Tag | `v1.3.0-beta.2.diag.3`（`prerelease=true`, `draft=false`） |
| GitHub Prerelease 頁面 | `https://github.com/hmy0901/FYT-AutoStart/releases/tag/v1.3.0-beta.2.diag.3` |
| **APK 直接下載連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.3/FYT-AutoStart-v1.3.0-beta.2.diag.3.apk` |
| **SHA-256 校驗檔連結** | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.3/FYT-AutoStart-v1.3.0-beta.2.diag.3.apk.sha256` |
| 版本號（可原地覆蓋 `beta.2` / `diag.1` / `diag.2`） | `versionName = "1.3.0-beta.2.diag.3"`、`versionCode = 11`（未來正式 `v1.3.0-beta.3` 將用 `versionCode >= 12`） |
| **本機原簽章候選 APK 路徑** | `/data/Antigravity/FYT-AutoStart/releases/candidates/FYT-AutoStart-v1.3.0-beta.2.diag.3-local-candidate.apk` |
| **APK 大小與檔案 SHA-256** | `5,079,246` bytes｜`2ba312eff18400196c9900997ddd32cf8cd224663d1483fdd8fa3d903383be1a` |
| **簽章憑證 SHA-256（與官方正式版完全一致）** | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2） |
| **OTA 診斷分流與舊版誠實揭露** | 1. Stable（Beta OFF）與 `diag.2`/`diag.3` 新版更新器：永不自動推播 `.diag.`/`-diag` 診斷版，且 `diag.3` 未來可原地升級正式 `v1.3.0-beta.3`（關閉 Beta 不降級）。<br>2. **舊版限制**：先前已安裝之 `beta.1` / `beta.2` / `diag.1` 無法回溯套用新過濾，已於 Release Notes 頂端明確警示非診斷者勿升級。 |
| 原始簽章金鑰位置 | `/home/mikeyuan/.fyt-autostart-signing/fyt_autostart.jks`（`700`/`600`，沿用未追蹤 `signing.properties`） |

---

## 2. 最新實車證據累積（1932 會話 `fytdiag-1798457317253`，勿重複測 A/B）

- **會話來源**：`FYT-OEM-Diag-20261228-1932.json`（SHA-256 `26e3c3cb...`）＋ `.txt`（SHA-256 `f633633d...`），單一會話，裝置 `SPRD/ums512_1h10` API 29。
- **組別 A（原廠全部清除）**：自身 PID `17736 → 18406`；`tw.com.ainvest.outpack` `FLAG_STOPPED` `false→true`、**`com.metrolist.music` `false→false`**（僅 1/2 翻轉）；永久禁止自動化全清。
- **組別 B（`native_bg`）**：**18 候選 / 212 排除 / 18 未驗證 / 139ms**，卡片未消、`FLAG_STOPPED` 均不變。
- **唯讀 Recents 掃描成功（`status=OK`, `nodeCount=9`）**：
  - 明確觀測 `com.android.launcher3:id/overview_panel` 內 2 張卡片（含 `com.fyt.autostart` 自身）暴露 `CUSTOM_DISMISS_ACTION` 與 `task_split_screen`，外側為 `recents_memoryinfo`、`clear_all_item_view`、`clear_all_button`；並觀測到 `type=3 com.syu.fourcamera2` 視窗。
- **使用者回報無障礙疑似過一段時間消失**：Phase 3 暫不追查根因，但已建立獨立授權／連線狀態模型、80 筆事件環形緩衝區與可替換 `RecentsAccessibilityGateway` / `AccessibilityRecoveryPolicy`。

---

## 3. Phase 3 已完成項目與驗證證據

1. **可替換無障礙生命週期介面**：[RecentsAccessibilityGateway.java](app/src/main/java/com/fyt/autostart/RecentsAccessibilityGateway.java)、[AccessibilityRecoveryPolicy.java](app/src/main/java/com/fyt/autostart/AccessibilityRecoveryPolicy.java)、[AndroidRecentsAccessibilityGateway.java](app/src/main/java/com/fyt/autostart/AndroidRecentsAccessibilityGateway.java)，詳見 [reports/ACCESSIBILITY-LIFECYCLE.zh-TW.md](reports/ACCESSIBILITY-LIFECYCLE.zh-TW.md)。
2. **Launcher3 逐卡安全清理模組**：[FytLauncher3RecentsProfile.java](app/src/main/java/com/fyt/autostart/FytLauncher3RecentsProfile.java)、[RecentsCardIdentityResolver.java](app/src/main/java/com/fyt/autostart/RecentsCardIdentityResolver.java)、[RecentsDismissActionResolver.java](app/src/main/java/com/fyt/autostart/RecentsDismissActionResolver.java)、[RecentsEvidenceVerifier.java](app/src/main/java/com/fyt/autostart/RecentsEvidenceVerifier.java)、[RecentsCleanupAccessibilityService.java](app/src/main/java/com/fyt/autostart/RecentsCleanupAccessibilityService.java)。
3. **保護名單加固與安全停車單卡流程**：保護 `com.syu.fourcamera2` 等車機套件、`sharedUserId` 系統套件、工作設定檔與進 overview 前原前景 App；清理設定與 FYT 診斷頁提供「重新檢查狀態」與「安全停車逐卡測試（先試 1 張無害 App）」。
4. **驗證全數 PASS**：
   - 全量單元測試：**72/72 PASS**（0 失敗，涵蓋 T01–T16）。
   - Lint：`:app:lintDebug` 與 `:app:lintVitalRelease` 均 **0 錯誤**。
   - ADB 唯讀診斷腳本自測：**10/10 PASS**（模擬 stub）。
   - API 29 AOSP 模擬器：`diag.2` (10) → `diag.3` (11) 原地覆蓋升級成功、6 張 Phase 3 截圖目視檢視通過（[reports/UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)）、Logcat `ZERO_CRASHES_AND_ZERO_LEAKS`（註：不代表 FYT 實車逐卡成功）。

---

## 4. 使用者下一步最小實車操作（免電腦約 60–90 秒）

詳見 [reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md](reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)：
1. 先備份設定，再於車機直接覆蓋安裝 **`v1.3.0-beta.2.diag.3`**（`versionCode = 11`）。
2. 開啟 **1 個無害普通 App（例如計算機）** 後回桌面，進 `FYT AutoStart`。
3. 至「設定 → 權限中心」確認獨立清理無障礙顯示 **`無障礙授權：已授權｜服務連線：已連線`**（異常時點「重新檢查狀態」或手動前往系統設定，勿反覆盲試）。
4. 預覽目標（確認自身與車機關鍵服務皆受保護）→ 車輛完全停妥且無倒車影像時，點 **「安全停車逐卡測試（先試 1 張無害 App）」** 僅選該無害 App 並確認停妥執行一次。
5. 檢視並匯出 **`FYT-OEM-Diag-*.json` / `.txt`** 與主畫面 **「查看啟動診斷」文字檔** 回傳給 AGY。

---

## 5. 阻礙與下階段（Phase 4 / 正式 `v1.3.0-beta.3`）接續決策

- **目前阻礙**：
  1. 實體 FYT L6315 尚未執行 `diag.3` 單卡／雙卡試驗，未知 `CUSTOM_DISMISS_ACTION` 實際 `performAction` 是否確實移除卡片及是否改變 `FLAG_STOPPED`。
  2. 無障礙設定疑似消失之真實機理待由第 2 輪生命週期事件紀錄釐清（授權撤銷 vs 服務斷線）。
  3. Morphe 相簿（`app.morphe.android.apps.photos`）四組對照尚未啟動。
- **正式 `v1.3.0-beta.3`（`versionCode >= 12`）門檻**：待上述實車逐卡效果、車機安全回歸、無障礙降級行為及使用者對能力範圍（例如若僅達 `RECENTS_ONLY` 任務移除）之確認完成後方可建立正式 `v1.3.0-beta.3` Tag 與 Release。
