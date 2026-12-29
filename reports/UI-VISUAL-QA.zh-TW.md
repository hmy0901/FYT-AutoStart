# FYT-AutoStart v1.3.0 正式版 UI 視覺驗收與自主修正報告（UI-VISUAL-QA）

> **誠實狀態聲明**：
> - 本報告所有 `v1.3.0` 截圖（共 **22 張**，置於 `reports/screenshots/v1.3.0/`）皆於 **Android 10（API 29）AOSP 軟體模擬器**（`yuanav_api29_aosp`）實機運行正式簽章版 `com.fyt.autostart` 與除錯並存版 `com.fyt.autostart.debug` 實際拍攝，並經人工逐張目視檢視通過。
> - **實體 FYT L6315 車機、Samsung Galaxy S25 Ultra（Android 17 / One UI）與 Galaxy Tab S9 仍屬 `NOT_TESTED`**；模擬器截圖不冒充實體車機或 Android 17 One UI 實機表現。
> - 歷史基準截圖完整保留於 `reports/screenshots/beta.2/`（20 張）與 `reports/screenshots/beta.3/`（23 張）。

---

## 1. 第一輪實拍發現問題與自主修正紀錄（Round 1 → Round 2）

在第一輪實拍全部 17 張截圖並逐張目視檢視後，主動發現並自主修復以下 2 項排版與視覺體驗瑕疵，隨後重新建置正式簽章 APK（`releases/FYT-AutoStart-v1.3.0.apk`）與 Debug APK 並完成第二輪全量重拍複驗：

| 編號 | Round 1 實拍發現之問題 | 根本原因與實際代碼修正 | Round 2 重拍目視驗證結果 |
|---|---|---|---|
| **UI-FIX-1** | 手機直向窄螢幕 `360dp` 下，啟動清單單列並排「圖示＋名稱／秒數＋編輯鈕＋開關」時，名稱與等待秒數可用寬度略偏擠迫 | 拆分為響應式雙佈局：`res/layout/item_launch_app.xml`（`<600dp` 採緊湊雙排卡片，第一排完整顯示拖曳把手、圖示、名稱與「`啟動前等 X 秒`」，第二排右對齊放置「編輯」與獨立啟用開關）及 `res/layout-w600dp/item_launch_app.xml`（`≥600dp` 車機含 `800×480`、`1024×600`、`1280×720` 維持高密度單排卡片） | **PASS**：`phone-360dp-light-launch.png` / `phone-360dp-dark-launch.png` 名稱與等待文字空間充裕、操作區無擁擠；`car-800x480-dark-launch.png` 維持清爽單排 |
| **UI-FIX-2** | 車機 `1024×600` 右側狀態卡副標原文字較長，導致最末單一「秒」字孤立換行 | 精煉 `LaunchManagerFragment.java` 副標文案為 `「已啟用 N/M 項 · 等待共 X 秒」` | **PASS**：`car-1024x600-dark-launch.png` 與 `car-1024x600-light-launch.png` 右欄副標單行俐落呈現，零孤立斷字 |
| **UI-FIX-3** | Round 1 原簽章升級圖因自動倒數 3 秒後成功拉起「系統設定」而拍到系統設定畫面 | Round 2 以 `restorecon` 正確初始化 `diag.3` 偏好（含 `pre_launch_cleanup_enabled=true`、`CLEANUP_IN_PROGRESS` 檢查點、深色主題與 4 個啟動項）並原地升級至正式簽章 `v1.3.0` 後直接於倒數執行期間捕捉主畫面 | **PASS**：`v130-signed-upgraded-from-diag3-launch.png` 完整呈現升級後深色主題、4 項保留預設啟用、`啟動前等 X 秒`、相簿 `重建任務` 與零清理殘留 |

---

## 2. `v1.3.0` 正式版全量實拍截圖驗收矩陣（`reports/screenshots/v1.3.0/`，共 22 張）

| 截圖檔名 | 視窗 / 密度 | 主題 | fontScale | 驗證重點與人工目視結論 |
|---|---|---|---|---|
| `v130-signed-upgraded-from-diag3-launch.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS（原簽章升級實拍）**：自 `diag.3` (code 11) 原地覆蓋至 `v1.3.0` (code 12)，保留深色主題與 4 個項目（全預設啟用、相簿 `重建任務`），實時顯示 `啟動前等 15 秒：神盾測速照相 (1/4)`，零清理執行與零清理 UI |
| `car-1024x600-dark-launch.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS（Round 2 修正後）**：每列「編輯」後具開關、第 3 項媒體鍵呈清晰停用低強調態（`已停用`）、統一 `啟動前等 X 秒`、右欄 `已啟用 3/4 項 · 等待共 31 秒` 單行不換行、零清理卡 |
| `car-1024x600-light-launch.png` | `1024×600` @ `160dpi` | 淺色 | `1.0` | **PASS（Round 2 修正後）**：淺色雙欄高對比、停用列視覺層次清楚、零清理殘留 |
| `car-1024x600-dark-edit-sheet.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS**：原位編輯 BottomSheet 含單項啟用開關、`啟動前等幾秒（0 ~ 300 秒）`、數字直輸與單項「重建任務」選項 |
| `car-1024x600-dark-diagnostics.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS**：一般啟動診斷對話框清楚呈現版本資訊與去敏啟動紀錄，完全無歷史實驗清理段落 |
| `car-1024x600-dark-network-turbo.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS**：網路與語音雙欄頁清楚呈現 Wi-Fi「僅在 Wi-Fi 未連線時嘗試指定網路；已連線時不切換」、「極速模式 (1 秒)」、藍牙與 Gemini 誠實無障礙狀態 |
| `car-1024x600-light-network-custom.png` | `1024×600` @ `160dpi` | 淺色 | `1.0` | **PASS**：淺色網路頁切換「自訂間隔」後顯示 `1/2/3/5/10 秒` 節奏說明與控制項 |
| `car-1024x600-light-network-custom-scrolled.png` | `1024×600` @ `160dpi` | 淺色 | `1.0` | **PASS（Round 2）**：捲動呈現自訂 3 秒間隔說明與右欄 Gemini 極簡無障礙（`授權：未開啟 \| 服務：未連線（選用，零螢幕讀取權限）`） |
| `car-1024x600-dark-settings.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS**：深色設定雙欄頁（主題切換、一般啟動行為、備份還原、Beta 更新分流開關），零後台清理與零 Shizuku 區塊 |
| `car-1024x600-dark-settings-perm-center.png` | `1024×600` @ `160dpi` | 深色 | `1.0` | **PASS（Round 2）**：呈現權限中心與「重新檢查狀態」、OTA 驗簽摘要（「自動驗證 SHA-256、套件名稱、版本號與原簽章憑證相容性」）與關於卡（`v1.3.0-debug (versionCode 12)`、`免 Root／免 ADB`） |
| `car-1024x600-light-settings.png` | `1024×600` @ `160dpi` | 淺色 | `1.0` | **PASS**：淺色設定雙欄頁排版平衡、對比清晰 |
| `car-1024x600-light-settings-perm-bottom.png` | `1024×600` @ `160dpi` | 淺色 | `1.0` | **PASS（Round 2）**：淺色設定頁 Beta 更新分流說明（`目前頻道：正式版 + Beta 測試版（優先安裝較新合法版本，排除診斷版）`）與權限中心清單完整無誤 |
| `car-800x480-dark-launch.png` | `800×480` @ `160dpi` | 深色 | `1.0` | **PASS（Round 2 修正後）**：小車機寬度 800dp 命中 `layout-w600dp` 單排項目卡，拖曳把手、圖示、名稱、編輯與開關全無裁切重疊 |
| `car-1280x720-dark-launch.png` | `1280×720` @ `160dpi` | 深色 | `1.0` | **PASS**：高解析寬螢幕車機雙欄留白協調、列表一覽無遺 |
| `phone-360dp-light-launch.png` | `720×1560` @ `320dpi` | 淺色 | `1.0` | **PASS（Round 2 修正後）**：手機 `360dp` 命中緊湊雙排項目卡，第二列放置「編輯」與「開關」，零擁擠零重疊 |
| `phone-360dp-dark-launch.png` | `720×1560` @ `320dpi` | 深色 | `1.0` | **PASS（Round 2 修正後）**：深色手機直向雙排項目卡對比清楚、觸控目標充足 |
| `phone-360dp-dark-network-custom.png` | `720×1560` @ `320dpi` | 深色 | `1.0` | **PASS**：手機直向深色網路與語音頁，極速／自訂間隔與 SSID 控制自然捲動無截斷 |
| `phone-360dp-light-settings.png` | `720×1560` @ `320dpi` | 淺色 | `1.0` | **PASS**：手機直向淺色設定頁與底部三導覽列一致 |
| `phone-360dp-light-launch-fs13.png` | `720×1560` @ `320dpi` | 淺色 | `1.3` | **PASS（Round 2）**：大字體 `1.3×` 下啟動管理卡片與按鈕高度自適應，無文字遮蓋 |
| `phone-360dp-light-network-fs13.png` | `720×1560` @ `320dpi` | 淺色 | `1.3` | **PASS（Round 2）**：大字體 `1.3×` 下網路與語音頁開關與文案自然換行無重疊 |
| `phone-360dp-light-network-fs20.png` | `720×1560` @ `320dpi` | 淺色 | `2.0` | **PASS（Round 2）**：極大字體 `2.0×` 下 Wi-Fi 守護標題、說明與狀態膠囊皆可讀且不崩潰 |
| `phone-360dp-light-settings-fs20.png` | `720×1560` @ `320dpi` | 淺色 | `2.0` | **PASS（Round 2）**：極大字體 `2.0×` 下設定頁一般啟動行為卡片文字與開關對齊、零重疊 |

---

## 3. Logcat 崩潰與記憶體洩漏查核

- 第一輪與第二輪全程模擬器升級、跨解析度切換、深淺主題切換與大字體 `1.3×` / `2.0×` 驗證結束後執行 Logcat 稽核：
  - 查核規則：`FATAL EXCEPTION | ANR in com.fyt.autostart | WindowLeaked.*com.fyt.autostart | AndroidRuntime.*com.fyt.autostart`
  - 實際結果：**`LOGCAT_CHECK=ZERO_CRASHES_AND_ZERO_LEAKS`**（0 崩潰、0 ANR、0 WindowLeaked）。
