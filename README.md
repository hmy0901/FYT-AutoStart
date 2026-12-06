# FYT 開機序列啟動器 (FYT-AutoStart)

專為 **方易通（FYT L6315 / UIS7862）Android 車機**（相容 Android 10 / API 29）開發的輕量級開機依序延遲啟動、網路/藍牙守護、方控語音轉發與背景防殺保活工具。

## 背景與用途

在方易通車機上使用原廠「開機自啟動」功能同時勾選多個應用程式（例如：導航、測速照相、音樂、車聯網工具）時，系統會在開機瞬間同時拉起所有 App，容易造成 CPU 與記憶體搶佔、畫面卡頓甚至部分 App 啟動失敗；此外車機常有開機不自動連網、Wi-Fi 斷線不自動切換備援熱點、藍牙不自動重連及方控語音無法直呼 Gemini 等痛點。

**FYT-AutoStart** 透過「單一入口 + 前台服務序列排程 + 網路/藍牙背景守護」一次解決上述問題。

---

## 核心功能（v1.2.3）

### 分頁 1：開機序列啟動
- **直向 / 橫向自適應介面**：
  - 全域 `NestedScrollView` 捲動支援，橫向寬螢幕與直向手機皆可順暢滑動。
  - 直向採用雙排卡片排版，橫向採用單排水平排版，確保圖示與按鈕完整不裁切。
  - 支援螢幕旋轉防誤觸發保護（`configChanges` + `savedInstanceState == null`），旋轉或從設定頁返回不會重新觸發自動啟動倒數。
- **彈性序列編排與原位編輯**：
  - 支援長按拖曳排序（含震動回饋與防手勢衝突）、`▲` / `▼` 排序按鈕及「`✎` 原位編輯」按鈕。
  - 每個項目可獨立設定「啟動前延遲秒數」（支援 `-` / `+` 微調或點擊數字直接輸入）。
- **系統與媒體控制動作（可與 App 混排）**：
  - **設定媒體音量**：支援 `0% ~ 100%` 設定，透過 `AudioManager` 套用 `STREAM_MUSIC`。
  - **媒體播放控制**：支援發送播放、暫停、下一首、上一首，並可指定接收按鍵的目標播放器（預設「自動鎖定前一個啟動的 App」、亦可指定特定 App 或全域發送），透過定向 `ACTION_MEDIA_BUTTON` 廣播與 `dispatchMediaKeyEvent` 雙重觸發，避免被背景 Spotify 搶走焦點。
  - **播放指定歌單 / 關鍵字**：透過 `INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` 帶入搜尋關鍵字，並可指定目標播放器或交由系統預設。
- **雙重觸發與 FYT 防殺保活**：
  - 支援系統 `BOOT_COMPLETED` 廣播與主畫面開啟 3 秒倒數觸發（附帶取消按鈕）。
  - 使用 `Foreground Service`（`IMPORTANCE_LOW` 低干擾常駐通知）與 `START_STICKY` 保活，啟動目標 App 時強制帶入 `Intent.FLAG_ACTIVITY_NEW_TASK`。

### 分頁 2：網路 / 語音與更新
- **Wi-Fi 多組 SSID 優先級守護 & 斷線秒切（Failover）**：
  - 支援手動輸入或掃描附近 Wi-Fi（需授權精確定位權限）建立優先級清單。
  - 透過 `ConnectivityManager.NetworkCallback` 與 `NETWORK_STATE_CHANGED_ACTION`（含 2.5 秒防抖動冷卻），開機未連線或斷線時自動啟用 Wi-Fi 並依序切換至下一組可用熱點。
- **藍牙自動開啟與斷線重連**：
  - 可指定已配對藍牙裝置（如手機），開機或偵測到 `ACTION_ACL_DISCONNECTED` 時自動開啟藍牙並重連 `A2DP` / `Headset`。
- **方控語音鍵轉發 Gemini 助理（模擬系統級 OK Google 浮層）**：
  - 新增極簡無障礙服務 `AssistTriggerAccessibilityService`（`canRetrieveWindowContent="false"`，零耗電、不讀取螢幕內容），呼叫 `performGlobalAction(GLOBAL_ACTION_ASSIST)` 模擬系統級 OK Google 指令直接彈出底部語音收音浮層。
  - 未開啟無障礙時，`GeminiVoiceBridgeActivity` 自動查詢外部 `ACTION_VOICE_ASSIST` / `ACTION_ASSIST` 元件（主動排除本 App 防止自我迴圈）並優先喚起 `com.google.android.googlequicksearchbox` 語音浮層。
  - 支援系統預設數位助理攔截（`ASSIST` / `VOICE_COMMAND`），並提供獨立桌面捷徑「**啟動 Gemini 語音**」供方易通方向盤按鍵學習綁定。
- **設定檔備份與還原（JSON）**：
  - 透過 Android SAF 匯出 / 匯入完整設定檔（`FYT-AutoStart-Backup-YYYYMMDD.json`），匯入前自動驗證格式避免覆蓋損毀。
- **GitHub 線上檢查更新（OTA）**：
  - 支援開機/連網自動檢查、自動下載並透過 `FileProvider` 觸發系統安裝，以及「正式版 / Beta 測試版」分流切換。

---

## 車機安裝後必要設定

1. **授權必要權限**：
   - 分頁 1：開啟 **「懸浮窗權限」** 與 **「忽略電池最佳化（白名單）」**。
   - 分頁 2：若使用 Wi-Fi 守護，請授權 **「精確定位權限」**；若使用線上自動更新，請開啟 **「安裝未知應用程式權限」**。
2. **調整方易通原廠開機自啟動設定**：
   - 在車機「原廠設定 / 自啟動管理」中，**僅勾選加入 `FYT 開機序列啟動`**，並關閉原廠清單中其他重複的自啟動 App。
3. **加入方易通休眠 / 清理白名單**：
   - 將本 App 加入系統加速球或 `com.syu.ms` 休眠白名單，避免背景保活服務被誤殺。

---

## 建置與 GitHub Release 發布規範

### 本地建置
於專案根目錄執行（使用 `keystore/fyt_autostart.jks` 固定簽名，確保跨版本可直接覆蓋安裝）：

```powershell
.\gradlew.bat assembleDebug --no-daemon
```

### GitHub 正式版 / Beta 版分流規範
為配合 App 內「包含 Beta 測試版更新 (Prerelease)」分流開關，發布 GitHub Release 時須遵守以下規則：
- **正式版**：使用語意化 Tag `vX.Y.Z`（例如 `v1.2.0`），並執行 `gh release create v1.2.0 ...`（**不可加** `--prerelease`）。
- **Beta 測試版**：使用 Tag `vX.Y.Z-beta.N`（例如 `v1.3.0-beta.1`），並**必須加上 `--prerelease`** 標記為 Pre-release。
