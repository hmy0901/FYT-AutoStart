# FYT 開機序列啟動器 (FYT-AutoStart)

專為 **方易通（FYT L6315 / UIS7862）Android 車機**（`minSdk = 26`，`targetSdk = 29`，相容 Android 10 車機與新版 Android 手機／平板）開發的免 Root 開機依序延遲啟動、事件驅動 Wi-Fi 守護、藍牙自動重連、方控 Gemini 語音轉發與背景保活工具。

## 背景與用途

在方易通車機上使用原廠「開機自啟動」同時勾選多個應用程式（例如：測速照相、音樂、導航、相簿）時，系統會在開機瞬間同時拉起所有 App，容易造成 CPU 與記憶體搶佔、畫面卡頓或部分 App 無法正常開啟；此外車機常有開機未自動連網、熱點斷線切換緩慢、藍牙未自動重連及方控語音鍵無法直呼 Gemini 等痛點。

**FYT-AutoStart v1.3.0 正式版** 以「免 Root、零破壞性干預、高穩定度」為核心，透過單一入口的前台服務序列排程、每項目獨立啟用開關、單項重建任務、事件驅動 Wi-Fi 斷線重連與強化版 GitHub OTA 更新解決上述問題。

---

## 核心功能（v1.3.0 正式版）

### 分頁 1：啟動管理
- **Material 3 × Android Automotive 響應式介面**：
  - 寬螢幕車機（`≥600dp`，涵蓋 `800×480`、`1024×600`、`1280×720`）採左側 `NavigationRail` 與雙欄卡片排版；手機直向（`360dp`）採底部導覽列與緊湊雙排項目卡片，完整支援淺色／深色／跟隨系統主題與系統大字體（1.3× / 2.0×）。
- **每列獨立啟用開關與統一等待文案**：
  - 每個啟動項目（應用程式、媒體音量、媒體播放控制、歌單搜尋）於「編輯」鈕右側均具獨立啟用開關，依唯一項目 ID 持久化（從舊版升級或匯入舊備份預設全數啟用）。
  - 停用項目會保留原本順序與參數，但執行序列時**完全略過該項目與其啟動前等待秒數**；執行中即時關閉尚未開始的項目也會立即跳過而不重播已執行動作。
  - 全 App 統一採用「**啟動前等 X 秒**」語義（例如 `啟動前等 1 秒`、`啟動前等 20 秒`、`啟動前等 0 秒`），支援長按拖曳、`▲`/`▼` 排序與點擊數字直輸。
- **單項「重建任務」模式（獨立可用、免清理／免 Root）**：
  - 可針對個別 App（例如 Morphe 相簿 `app.morphe.android.apps.photos`）單獨勾選「重建任務」（`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`），不依賴任何後台清理服務或特權授權。
- **系統與媒體控制動作（可與 App 混排）**：
  - **設定媒體音量**（`0% ~ 100%`）、**媒體播放控制**（播放／暫停／下一首／上一首，支援鎖定前一個啟動 App 避免焦點被搶）、**播放指定歌單／關鍵字**。
- **雙重觸發、檢查點續行與一般啟動診斷**：
  - 支援 `BOOT_COMPLETED` / ACC 喚醒與主畫面 3 秒倒數觸發，具防重入、可撤銷與前台服務保活，並可於主畫面檢視／匯出去敏一般啟動診斷紀錄。

### 分頁 2：網路與語音
- **事件驅動 Wi-Fi 快速斷線重連（已連線零干預）**：
  - **絕對不干預任何已連線 Wi-Fi**：不論目前連上的 Wi-Fi 是否在清單內、是否為較低優先序、或是否暫無網際網路／處於 Captive Portal，皆維持 `CONNECTED_IDLE` 狀態，主動掃描與切換次數嚴格為 `0`。
  - **斷線立即評估下一個可用目標（A→B）**：確認 A 斷線後立刻重讀狀態與新鮮掃描快取，直接對可用已儲存目標 B 發起單飛（Single-Flight）連線請求，無固定多秒等待；連上 B 後即使 A 恢復訊號也**絕不搶回 A**。
  - **模式與檢查間隔**：提供「**極速**（斷線立即處理，無可用網路時每 1 秒檢查重試條件）」與「**自訂**（1 / 2 / 3 / 5 / 10 秒）」，並遵守掃描節流退避、短期 per-SSID 冷卻與使用者手動關閉 Wi-Fi 尊重原則。
  - **誠實面對 Android 10+ 系統限制**：全程僅使用公開合法 API（零 hidden API、零 Root、零反覆開關 Wi-Fi），若裝置 ROM 限制第三方 App 切換已儲存網路，將誠實呈現系統受限狀態並提供一鍵開啟系統 Wi-Fi 設定。
- **藍牙自動重連**：
  - 指定已配對藍牙裝置（如手機），於開機或 `ACTION_ACL_DISCONNECTED` 時自動重連 `A2DP` / `Headset`。
- **方控語音鍵轉發 Gemini 助理**：
  - 保留極簡無障礙服務 `AssistTriggerAccessibilityService`（`canRetrieveWindowContent="false"`，不讀取螢幕內容），於權限中心與本頁誠實分離呈現授權與服務連線狀態；亦支援 `GeminiVoiceBridgeActivity` 外部語音喚起與獨立桌面捷徑。

### 分頁 3：設定、備份與 OTA 更新
- **權限中心（精簡透明）**：
  - 一覽懸浮窗、忽略電池最佳化、精確定位、安裝未知應用程式、使用情況存取（選用）與 Gemini 語音無障礙（選用）共 6 項合法權限狀態與設定入口；`v1.3.0` 正式版已完整移除所有後台清理、獨立清理無障礙與 Shizuku 依賴。
- **設定檔備份與還原（JSON v4）**：
  - 透過 Android SAF 匯出／匯入完整設定（含項目 `id`、`enabled`、`recreateTask`、Wi-Fi 模式與間隔等），完全向後相容 v1/v2/v3 舊備份，並安全忽略歷史實驗清理欄位。
- **強化版 GitHub 線上更新（OTA）**：
  - 支援 GitHub Releases API 分頁與 `no-cache`、嚴格 SemVer 2.0.0 比對、穩定版／Beta 分流且永不自動推播 `.diag.`/`-diag` 診斷版。
  - 改採可控應用內 HTTPS 下載器至 `FileProvider` 私有快取，於背景執行緒完成可選 `.sha256` 校驗、包名、版本遞增、`versionName` 吻合與同簽章憑證驗證，並檢查未知來源安裝權限後才喚起系統安裝器。
  - *註：舊版 APK（`v1.2.3`、`v1.3.0-beta.1`、`beta.2`、`diag.1`）無法回溯套用新版 OTA 過濾與下載器；若車機上舊版無法 OTA 更新，請直接下載新版正式 APK 手動原地覆蓋。*

---

## 車機安裝後建議設定

1. **先備份再覆蓋升級**：已有舊版者請先匯出 JSON 備份，再直接覆蓋安裝同簽章 `FYT-AutoStart-v1.3.0.apk`（無須解除安裝，原設定完整保留）。
2. **開啟必要權限**：於「設定 → 權限中心」開啟 **懸浮窗** 與 **忽略電池最佳化**；使用 Wi-Fi 守護請授 **精確定位**；使用線上更新請授 **安裝未知應用程式**；使用方控 Gemini 請依需求授權 **Gemini 語音無障礙**。
3. **調整原廠開機自啟動與白名單**：僅於原廠自啟動管理勾選 `FYT AutoStart`，並將本 App 加入系統加速球／`com.syu.ms` 保活白名單。

---

## 建置與 GitHub Release 發布規範

### 本地測試與原簽章建置
本專案透過未追蹤的 `signing.properties`（參考 `signing.properties.example`）載入正式簽章金鑰，確保與官方歷史憑證 SHA-256（`8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`）完全一致，切勿提交任何金鑰或密碼至 Git：

```bash
# 單元測試與 Lint
./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon
./gradlew :app:lintDebug :app:lintVitalRelease --no-daemon

# 建置並以 apksigner / aapt2 驗證原簽章正式 APK 與 .sha256
./scripts/build-signed-release.sh
```

### GitHub 正式版 / Beta / 診斷版分流規則
- **正式版（Stable）**：Tag `vX.Y.Z`（如 `v1.3.0`），發布時**不可加** `--prerelease`，標記為最新正式版（`/releases/latest`）。
- **Beta 測試版**：Tag `vX.Y.Z-beta.N`（如未來 `v1.4.0-beta.1`），**必須加 `--prerelease`**。
- **實車診斷候選**：含 `.diag.` / `-diag` 標記，僅供手動診斷安裝，OTA 更新器即使開啟 Beta 亦永不自動推播。

---

## 歷史實驗研究與未來 `v1.4.0` 路線索引

`v1.3.0` 正式版已完整移除後台清理、獨立清理無障礙與 Shizuku 依賴，專注提供穩定免 Root 體驗。先前針對 FYT L6315 原廠清理機制之 Phase 1–3 研究成果、實驗程式碼、42 項清理專用測試與實車診斷紀錄完整保留於：
- 歷史研究分支：`dev/v1.3.0-beta.3`（基準 commit `4ffc04f`、`v1.3.0-beta.2.diag.3`）
- 未來研究起點分支：`dev/v1.4.0-beta.1`（供後續 `v1.4.0` Root／免 Root 雙線研究接續）
- 專案報告索引：
  - `v1.3.0` 正式版報告：[IMPLEMENTATION.zh-TW.md](reports/IMPLEMENTATION.zh-TW.md)、[WIFI-FAST-RECONNECT.zh-TW.md](reports/WIFI-FAST-RECONNECT.zh-TW.md)、[OTA-QA.zh-TW.md](reports/OTA-QA.zh-TW.md)、[UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)、[VEHICLE-TEST.zh-TW.md](reports/VEHICLE-TEST.zh-TW.md)、[PHONE-TEST.zh-TW.md](reports/PHONE-TEST.zh-TW.md)
  - 歷史實驗清理研究存檔：[FYT-OEM-CLEANUP-RESEARCH.zh-TW.md](reports/FYT-OEM-CLEANUP-RESEARCH.zh-TW.md)、[CLEANUP-CAPABILITY.zh-TW.md](reports/CLEANUP-CAPABILITY.zh-TW.md)、[ACCESSIBILITY-LIFECYCLE.zh-TW.md](reports/ACCESSIBILITY-LIFECYCLE.zh-TW.md)、[FYT-DIAGNOSTICS-GUIDE.zh-TW.md](reports/FYT-DIAGNOSTICS-GUIDE.zh-TW.md)
