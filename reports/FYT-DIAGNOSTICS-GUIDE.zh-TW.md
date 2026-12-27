# FYT 原廠清理實車診斷收集指引（FYT-DIAGNOSTICS-GUIDE）

> **目的**：以最少步驟、零 Root、零系統修改的方式，在您的 **FYT L6315 / UIS7862（Android 10）** 實體車機上取得「原廠一鍵清理」與「FYT-AutoStart 清理」的前後實測證據，作為下一階段實作與驗證的唯一依據。
> **安全前提**：請務必於 **車輛完全停妥、拉起手煞車、無倒車影像或重要車機畫面** 時進行操作。

---

## 方式一（推薦、免接電腦）：使用 App 內建「FYT 原廠清理診斷」

請先手動安裝本階段提供的 **原簽章本機診斷候選 APK**（同包名 `com.fyt.autostart`、同原始簽章，可直接覆蓋既有 `v1.3.0-beta.2`，保留全部設定；待後續正式 `v1.3.0-beta.3` 發布時亦可直接原地升級）。

### 最簡操作步驟（約 2 分鐘）
1. **準備 2–3 個無害普通測試 App**：
   - 先手動開啟 2–3 個與行車無關的一般 App（例如：計算機、時鐘、記事本、瀏覽器等），然後回到桌面（讓它們停留在系統最近任務清單與背景中）。
   - **請勿選用** 導航、藍牙電話、收音機、音樂播放器或任何原廠系統服務。
2. **進入診斷頁並開始前測**：
   - 開啟 `FYT AutoStart` → 在「啟動管理」清理卡片點擊 **「FYT 原廠診斷」**（或於「詳細設定」／「設定 → 關於與診斷匯出」進入）。
   - 點 **「選擇測試 App」** 勾選剛才開啟的那 2–3 個無害 App。
   - （選用，建議）若您已於「設定 → 權限中心」開啟 **「使用情況存取權限」**，診斷可額外合法觀測您手動按原廠清理鈕時進入前景的系統套件名稱；未開啟亦可正常執行。
   - 點 **「開始紀錄」**（系統會立即同步保存前測基準，含去識別 ROM 資訊、設定狀態、`FLAG_STOPPED` 旗標與本程式自身 PID）。
3. **手動按一次車機原廠一鍵清理**：
   - 切到您平常使用的車機原廠清理畫面，**手動點一次原廠一鍵清理按鈕**。
   - 觀察系統最近任務卡片是否消失，再回到 `FYT AutoStart`。
   - *若原廠一鍵清理把 `FYT AutoStart` 本身也清掉了：請直接重新點開 `FYT AutoStart`，主畫面會顯示「繼續 FYT 診斷」並自動載入剛才保存的前測紀錄，並記錄本程式 PID 遭終止！*
4. **完成原廠清理後測**：
   - 在診斷頁點擊 **「完成原廠清理」**，快速勾選 3 個單選題（原廠按鈕位置、最近任務卡片是否消失、重開表現）並點「儲存後測」。
5. **同條件對照 FYT-AutoStart 清理（建議）**：
   - 重新開啟 **完全相同** 的那 2–3 個測試 App 後回到 `FYT AutoStart`。
   - 確認測試模式後，在診斷頁點 **「執行同條件 App 對照」**，待清理測試結束後點 **「完成對照紀錄」** 記錄目視結果。
6. **檢視內容並匯出提供給 AGY**：
   - 點 **「檢視內容」** 先行檢查全文確認無任何個資。
   - 點 **「匯出 JSON」**（檔名如 `FYT-OEM-Diag-YYYYMMDD-HHmm.json`）與 **「匯出繁中摘要 (.txt)」**（檔名如 `FYT-OEM-Diag-YYYYMMDD-HHmm.txt`），使用系統檔案選擇器儲存後傳給 AGY。
   - 匯出完成後可隨時點 **「清除紀錄」** 刪除本機暫存。

---

## 方式二（選用、精準 PID 與元件識別）：ADB 唯讀診斷腳本

若您的車機已具備合法授權之 USB/ADB 連線（僅使用本機既有 `adb`，**不掃描區網、不開啟無線 ADB、不需 Root、不會自動執行任何清理指令**），可執行以下腳本取得真實 `pidof`、`dumpsys activity recents` 與限時過濾 `logcat`：

### Debian / Linux
```bash
cd /data/Antigravity/FYT-AutoStart
# 1. 確認裝置已授權（單台可直接執行；多台請加 --serial <ID>）
./tools/fyt-diagnostics/collect_fyt_cleanup_diag.sh \
  --test-pkgs com.example.app1,com.example.app2
```

### Windows（PowerShell）
```powershell
cd <專案路徑>\FYT-AutoStart
.\tools\fyt-diagnostics\collect_fyt_cleanup_diag.ps1 `
  -TestPkgs "com.example.app1,com.example.app2"
```

### 輸出檔案與隱私安全
- 輸出位置（已加入 `.gitignore`，絕不提交 GitHub）：`local-fyt-private/fyt-adb-diag-YYYYMMDD-HHMMSS/`
  - `01_rom_props.txt`：白名單 ROM／硬體屬性（已排除序號、IMEI、MAC 與密鑰欄位）
  - `02_oem_packages.txt`：`com.syu.*`、`com.fyt.*`、`SystemUI`、桌面套件清單
  - `03_before_oem_cleanup.txt`：手動原廠清理前之測試 App `pidof`、`stopped=` 旗標與最近任務標題摘要
  - `04_after_oem_cleanup.txt`：手動原廠清理後之對照快照
  - `05_filtered_logcat.txt`：僅涵蓋操作時間窗且過濾關鍵系統標籤並於本機去識別之日誌
  - `manifest.json`：檔案索引
- **送出前請務必開啟上述文字檔自行檢查**，確認不含個人帳號、照片、通知或敏感資訊。

### 選用：僅在確認原廠清理所屬套件後，唯讀拉取單一原廠 APK
```bash
# 僅在需要分析原廠按鈕實作且您依法持有該車機並同意唯讀分析時執行
./tools/fyt-diagnostics/pull_fyt_oem_apk.sh --package <確認後的原廠套件名稱>
```
- 腳本會列出 `pm path` 並要求手動輸入 `YES` 確認，僅拉取 `.apk` 並記錄 SHA-256 至本機私有目錄 `local-fyt-private/oem-apks/`。**絕不拉取 `/data/data`、私鑰或設定檔，亦絕不上傳原廠 APK 至公開 GitHub。**

---

## 匯出 JSON 結構摘要（`schemaVersion: "fyt_oem_diag_v1"`）

| 頂層欄位 | 內容說明 | 隱私邊界 |
|---|---|---|
| `deviceEnvironment` | App 版本、Android/API、ABI、硬體型號、去識別後 `sanitizedBuildFingerprint`、Home 桌面、系統 OEM 套件版本清單 | 不含裝置序號、IMEI、MAC、帳號 |
| `appConfiguration` | 清理開關／模式／範圍／等待時間、各權限授權布林值、啟動清單套件名 | 不含 Wi-Fi SSID/密碼、藍牙 MAC、歌單搜尋詞 |
| `selectedTestPackages` | 使用者選定的 2–3 個無害測試 App 套件名 | 強制過濾系統／車機關鍵套件 |
| `oemCleanupPhase` | 診斷自身 PID 前後變化（偵測是否被原廠殺掉）、測試 App `FLAG_STOPPED` 前後值、限時套件切換事件（僅授權 Usage Access 時）、使用者目視勾選 | 不含螢幕畫面、文字、通知內容或完整 Intent URI |
| `appCleanupComparisonPhase` | 同測試 App 執行 `FYT-AutoStart` 清理之前後 `FLAG_STOPPED` 與完整 `CleanupResult`（含分開之 RECENTS／PROCESS 確認數） | 同上 |

---

## 簡短可複製回報範本（取得資料後直接貼給 AGY 即可接續）

```text
【FYT L6315 實車診斷回報】
1. 原廠一鍵清理按鈕位置：（例：上方狀態列掃把圖示 / 原廠桌面加速鈕 / 最近任務底部清除鈕）
2. 測試 App（2-3 個無害 App）：
3. 原廠一鍵清理實測結果：
   - 最近任務卡片（RECENTS）：[全部消失 / 部分消失 / 未消失]
   - 測試 App 重開表現（PROCESS 線索）：[重新冷啟動 / 保持原畫面 / 不確定]
   - FYT-AutoStart 本身是否被原廠清理關掉：[是 / 否]
4. FYT-AutoStart 實測對照（實際測過之模式與授權）：
   - 測試模式：[auto / native_bg / recents_a11y / shizuku]
   - 最近任務卡片：[消失 / 未消失]；清理摘要回報：
5. 附件／檔案路徑：
   - App 匯出 JSON / TXT 檔名：FYT-OEM-Diag-________.json / .txt
   - （選用）ADB 唯讀診斷目錄：local-fyt-private/fyt-adb-diag-________/
   - （選用）不含個資之截圖／短片（僅原廠按鈕位置與最近任務前後）：
```
