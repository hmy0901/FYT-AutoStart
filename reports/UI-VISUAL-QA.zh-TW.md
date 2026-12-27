# FYT-AutoStart v1.3.0-beta.2 UI 全面重設計與真實畫面視覺驗收報告（UI-VISUAL-QA）

> **誠實狀態聲明**：本報告所有截圖均為 **實際安裝並執行 APK 於 Android 10 (API 29) AOSP 系統**（`yuanav_api29_aosp`，透過官方 `ANDROID_I_WANT_MY_TCG=yes` + SwiftShader 軟體加速啟動，未改動主機 KVM 群組或系統權限）並以 `adb exec-out screencap -p` 實拍取得，非設計稿、非靜態 HTML、非 AI 生成圖。
> 測試清單與 Wi-Fi/藍牙範例為 `com.fyt.autostart.debug` 測試用非敏感 fixture 資料，與正式版 `com.fyt.autostart` 完全隔離；**Galaxy S25 Ultra（Android 17 / One UI）、Tab S9 與 FYT L6315/UIS7862 實體車機螢幕尚未進行實機視覺驗收**，均於文末如實標示為待驗證。

---

## 1. 資訊架構與 Material 3 Expressive × Android Automotive 設計系統

### 1.1 三目的地資訊架構（全面重構）
捨棄舊版「單頁長捲動兩分頁」結構，重構為三個職責清晰的目的地（保留原有 100% 功能，無任何開關或動作被移除）：

| 目的地 | 核心職責 | 手機（`< 600dp`）導覽 | 車機／平板（`≥ 600dp`）導覽 |
|---|---|---|---|
| **啟動管理**（預設首頁） | 自動啟動總覽、啟動順序（App／音量／媒體控制／歌單）、新增與原位編輯、啟動前清理與快速測試、啟動診斷 | BottomNavigationView | 左側 NavigationRailView（無重複導覽） |
| **網路與語音** | Wi-Fi 優先級守護與斷線切換、藍牙自動開啟與斷線重連、Gemini 與方向盤語音鍵（保留原始零螢幕讀取無障礙服務） | BottomNavigationView | 左側 NavigationRailView |
| **設定** | 淺色／深色／跟隨系統主題、一般啟動行為（返回桌面、失敗重試）、權限中心（8 項實際狀態與引導）、JSON 備份與還原、GitHub OTA 更新、關於與隱私安全診斷匯出 | BottomNavigationView | 左側 NavigationRailView |

### 1.2 響應式斷點（以實際可用 `screenWidthDp` 判定，不單靠螢幕方向）
- **Compact（`< 600dp`）**：單欄捲動 + 底部 `BottomNavigationView` + 頂欄快捷設定按鈕。
- **Wide Rail（`≥ 600dp`）**：切換左側 `NavigationRailView` 並隱藏 `BottomNavigationView`，頂欄直接顯示自啟動狀態膠囊與主要「▶ 執行啟動測試」按鈕（同時自動隱藏右欄卡片內重複的「執行啟動測試」按鈕）。
- **Automotive Launch 雙欄（`≥ 720dp`）**：涵蓋 `800×480 @ 160dpi`、`1024×600 @ 160dpi`、`1280×720 @ 160dpi` 及平板橫向；左欄 58% 顯示啟動順序清單、右欄 42% 顯示狀態總覽與啟動前清理控制卡。
- **Network / Settings 雙欄（`≥ 840dp`）**：`1024×600` 與 `1280×720` 等寬螢幕自動分為左右均衡雙欄，徹底解決舊版設定堆疊過長問題。

### 1.3 色彩 Token 與對比度驗算（`res/values/colors.xml` 與 `res/values-night/colors.xml`）

| 色彩角色 | Resource Token | 淺色主題 | 深色主題 | 主要配對對比度驗算 |
|---|---|---|---|---|
| Background / Surface | `md_surface` | `#F5F7FC` | `#101218` | 底色基準 |
| Surface Container | `md_surface_container` | `#FFFFFF` | `#1C2029` | 卡片主容器 |
| Surface Container High | `md_surface_container_high` | `#E9EDF5` | `#262C38` | 清單項目與次層區隔 |
| Primary | `md_primary` | `#365CBA` | `#B8CBFF` | 淺色配 `#FFFFFF` **6.18:1**；深色配 `#102A5D` **9.03:1** |
| Primary Container | `md_primary_container` | `#DCE6FF` | `#2C416D` | 淺色配 `#162B55` **11.15:1**；深色配 `#E0E8FF` **8.19:1** |
| On Surface | `md_on_surface` | `#181D29` | `#E3E7F0` | 淺色對 `#FFFFFF` **16.72:1**；深色對 `#1C2029` **13.06:1** |
| On Surface Variant | `md_on_surface_variant` | `#4C586D` | `#B6C0D0` | 淺色對 `#E9EDF5` **6.07:1**；深色對 `#262C38` **7.73:1** |
| Outline / Variant | `md_outline` / `md_outline_variant` | `#C7CEDC` / `#DDE3EE` | `#495365` / `#31394A` | 低噪音細邊框 |
| Success | `status_success` / container | `#176646` / `#DCF5E7` | `#8DD8AE` / `#173326` | 僅用於正常/可用狀態（皆 ≥ 6.4:1） |
| Warning | `status_warning` / container | `#8A4C00` / `#FFF0D6` | `#FFD19A` / `#3B2810` | 僅用於缺權限/注意提示（皆 ≥ 5.9:1） |
| Error | `status_error` / container | `#B3261E` / `#FCE4E2` | `#FFB4AB` / `#451C1B` | 僅用於不支援/移除動作（皆 ≥ 5.2:1） |

- **主題隔離保證**：透過 `FytAutoStartApp.applySavedThemeMode()` 僅呼叫 App 級 `AppCompatDelegate.setDefaultNightMode()`，提供「跟隨系統（預設）／淺色／深色」持久化選項，**絕不改動 FYT 原廠日夜模式或 `FYT-DarkMode-Switcher`**。
- **字體、間距與觸控規格**：採用 4dp 遞增網格（`res/values/dimens.xml` 與 `res/values-sw600dp/dimens.xml`），頁面標題 24sp（寬螢幕 28sp）、區標 18sp（寬螢幕 20sp）、主項目 16sp（寬螢幕 18sp）、次要資訊 13sp（寬螢幕 14sp）；一般按鈕與點擊目標 ≥ `48dp`，車機寬螢幕按鈕高度 `56dp`；容器圓角 `20dp`、內層項目 `14dp`、按鈕 `16dp`。

---

## 2. 改版前後對照（`v1.3.0-beta.1` vs `v1.3.0-beta.2`）

| 面向 | 舊版 `v1.3.0-beta.1`（`baseline-beta1-api29-1024x600-dark-home.png`） | 新版 `v1.3.0-beta.2`（`api29-car-1024x600-dark-launch.png` / `light-launch.png`） |
|---|---|---|
| **車機 1024×600 首屏效率** | 上方橫向頂欄 + 兩格分頁列 + 3 塊權限橫幅 + 4 組堆疊開關佔滿整個首屏，**完全看不到啟動清單**，底部診斷按鈕於摺線處被腰斬 | 左側緊湊 NavigationRail + 橫向 58%/42% 雙欄：首屏直接完整顯示 4 筆啟動項目（含真實 App 圖示、延遲、重建任務標記、編輯鈕），右欄同步呈現狀態總覽與清理模式能力 |
| **主題與可讀性** | 僅單一偏平深色介面，無淺色模式，狀態文字與次要說明對比層級單一 | 完整 Material 3 淺色與深色雙主題（皆符合 ≥ 4.5:1 對比度），支援狀態圖示 + 文字雙重識別，不單靠顏色判讀 |
| **導覽與設定分組** | Wi-Fi、藍牙、Gemini、備份、OTA 全部擠在單一超長分頁內 | 拆分「啟動管理」「網路與語音」「設定」三目的地，寬螢幕雙欄呈現，權限統一收攏於「權限中心」 |
| **編輯與清理設定互動** | 舊式 AlertDialog 表單層層彈出，清理選項直接塞滿首頁 | 原生 Material 3 圓角 `BottomSheetDialog`（含拖曳把手與強制展開，避免短車機螢幕半收合），保留數字直輸、±1 秒、上/下移非拖曳排序與刪除復原 Snackbar |

---

## 3. 實拍截圖驗收矩陣（全數位於 `reports/screenshots/beta.2/`）

以下 20 張截圖均由實際執行中的 APK 於 Android 10 (API 29) 實拍並逐張人工視覺檢視通過：

| 截圖檔名 | 裝置 / 視窗 (px) | 密度 / 可用 dp | 主題 | fontScale | 畫面與驗證重點 |
|---|---|---|---|---|---|
| `baseline-beta1-api29-1024x600-dark-home.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 舊版深色 | `1.0` | `v1.3.0-beta.1` 正式版改版前基準對照 |
| `api29-car-1024x600-light-launch.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | 啟動管理雙欄 + NavigationRail + 淺色系統導覽列深色圖示 |
| `api29-car-1024x600-light-network.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | 網路與語音雙欄（Wi-Fi SSID 清單、藍牙、Gemini 零讀取語音服務） |
| `api29-car-1024x600-light-settings.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | 設定雙欄（主題切換、一般行為、權限中心、JSON 備份、GitHub OTA） |
| `api29-car-1024x600-dark-launch.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | 啟動管理深色雙欄，對比度與狀態色票完整驗證 |
| `api29-car-1024x600-dark-network.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | 網路與語音深色雙欄 |
| `api29-car-1024x600-dark-settings.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | 設定深色雙欄（確認 `✓ 深色` 晶片選取持久化） |
| `api29-car-1024x600-dark-cleanup-sheet.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | 啟動前清理詳細設定 BottomSheet（完全展開、圓角與拖曳把手） |
| `api29-car-1024x600-dark-diagnostics.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | 啟動與清理診斷紀錄視窗（顯示真實 API 29 清理執行回報與即時摘要） |
| `api29-car-800x480-dark-launch.png` | API 29 小車機 `800×480` | `160dpi` / `800×480dp` | 深色 | `1.0` | 小車機橫向雙欄邊界測試（無裁切、無重疊、長名稱正確省略） |
| `api29-car-1280x720-dark-settings.png` | API 29 HD 車機 `1280×720` | `160dpi` / `1280×720dp` | 深色 | `1.0` | HD 車機／平板橫向寬螢幕設定雙欄（含權限中心與 OTA 完整展開） |
| `api29-phone-360dp-light-launch.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | 手機直向單欄 + BottomNavigationView + 頂欄設定快捷鍵 |
| `api29-phone-360dp-dark-launch.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 深色 | `1.0` | 手機直向深色首頁 |
| `api29-phone-360dp-light-settings.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | 手機直向設定頁（主題、一般啟動行為、權限中心） |
| `api29-phone-360dp-light-edit-sheet.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | 單項編輯 BottomSheet（淺色圓角、延遲步進、上下移、重建任務、移除/儲存） |
| `api29-phone-360dp-dark-edit-sheet.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 深色 | `1.0` | 單項編輯 BottomSheet（深色圓角、拖曳把手、破壞性紅色描邊移除鈕） |
| `api29-phone-360dp-light-picker.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | App 選擇器對話框（搜尋列、系統應用核取、真實圖示、統一無斷層底色） |
| `api29-phone-360dp-light-empty-queue.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | 空清單狀態引導卡片 |
| `api29-phone-360dp-light-font13.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.3` | 系統大字體 1.3× 可讀性檢查（零重疊、按鈕完整） |
| `api29-phone-360dp-light-font20.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `2.0` | 系統超大字體 2.0× 無障礙可讀性檢查（零截斷、主操作按鈕與導覽列穩定） |

---

## 4. 三輪視覺檢查實際檢出並修正的問題紀錄

| 輪次 | 檢出之真實視覺／UI 缺陷 | 根因與修正內容 | 重截圖複驗結果 |
|---|---|---|---|
| **第 1 輪** | 車機寬螢幕（`≥ 720dp`）同時在頂欄與右欄狀態卡出現兩顆重複的「▶ 執行啟動測試」按鈕 | 於 `LaunchManagerFragment.applyResponsiveLayout()` 在 `twoPane == true` 時隱藏卡片內重複按鈕並收合容器間距 | 已於 `api29-car-1024x600-light-launch.png` 複驗消除重複 |
| **第 1 輪** | 1024×600 右欄清理能力說明文字過長佔 3 行擠壓下方按鈕；Debug 標題「FYT 開機序列啟動 (Debug)」佔寬 | 精簡能力摘要為 2 行（模式可用性 + 實際作用說明），Debug 標題縮短為 `FYT AutoStart (Debug)` | 已於 `1024×600` 與 `800×480` 複驗排版平衡 |
| **第 2 輪** | 淺色主題底部系統導覽列為白底配白色按鈕圖示，導致返回／首頁／總覽鍵幾乎看不見 | 於 `res/values/themes.xml` 補上 `android:windowLightNavigationBar="true"`（`values-night` 設 `false`，`tools:targetApi="o_mr1"`） | 已於全部淺色截圖複驗深灰系統按鈕清晰可辨 |
| **第 2 輪** | `BottomSheetDialog` 在 600dp 矮高度車機橫螢幕開啟時預設半收合（peek 高度僅露兩行標題） | 於 `showItemEditorSheet()` 與 `showCleanupDetailSheet()` 強制設 `STATE_EXPANDED` + `setSkipCollapsed(true)` | 已於 `api29-car-1024x600-dark-cleanup-sheet.png` 複驗完整展開 |
| **第 3 輪（關鍵真實缺陷）** | 線上即時切換「淺色 → 深色」時，`MainActivity` 重建後又被切回淺色模式 | `SettingsFragment` 原於 `onViewCreated()` 綁定 `ChipGroup` 監聽器，隨後系統 `onViewStateRestored()` 還原舊 `chipThemeLight` 選取狀態並觸發監聽器覆寫 `PrefsManager`！修正為三個 Fragment 統一於 `onViewStateRestored()` 才從 `PrefsManager` 同步狀態並掛載監聽器 | 已於全部 `dark-*` 截圖與 `api29-car-1024x600-dark-settings.png` 複驗深色持久化生效 |
| **第 3 輪** | 視窗尺寸切換導致 Activity 重建時，開啟中的 `BottomSheetDialog` 在 logcat 出現 `android.view.WindowLeaked` | 於 `LaunchManagerFragment` 追蹤 `activeBottomSheet` 並於 `onDestroyView()` 安全 `dismiss()` | 第 3 輪 logcat 實測：`ZERO_CRASHES_AND_ZERO_LEAKS` |
| **第 3 輪** | 切換寬窄螢幕（NavigationRail ↔ BottomNavigationView）後，目標導覽膠囊高亮狀態偶發未重繪 | `MainActivity.onCreate()` 先執行 `applyResponsiveChrome()` 再 `setupFragments()`，並於 `applyResponsiveChrome()` 重同步選取項目 ID | 已於車機 Rail 與手機 BottomNav 全數截圖複驗高亮正常 |
| **第 3 輪** | App 選擇器 `MaterialAlertDialog` 出現灰—白—灰雙色色帶；`BottomSheetDialog` 頂部圓角被內層 `NestedScrollView` 背景色方角蓋掉 | 移除 `dialog_app_picker.xml`、`dialog_edit_item.xml`、`dialog_cleanup_detail.xml` 根節點硬編碼背景色，並加入原生 `BottomSheetDragHandleView` 拖曳條 | 已於 `light-picker.png`、`light-edit-sheet.png`、`dark-edit-sheet.png` 複驗單一無縫表面與 28dp 頂部圓角 |

---

## 5. 實際互動操作驗證（非僅靜態截圖）

於 Android 10 (API 29) 實機模擬器實際送出操作事件驗證：
- **返回鍵導覽**：停留在「設定（tab 2）」按系統返回鍵（`KEYCODE_BACK`）→ 正確退回「啟動管理（tab 0）」而非直接跳出 App。
- **硬體方向鍵焦點**：於「啟動管理」送出 `DPAD_DOWN` / `DPAD_RIGHT` 焦點移動事件 → 正常聚焦無崩潰。
- **真實點擊「測試清理」按鈕**：以 `uiautomator dump` 定位 `btnTestCleanupNow`（座標 `904, 482`）執行真實 `input tap` → 觸發前台服務執行原生清理、回報即時狀態並更新畫面「最近一次清理」與診斷紀錄視窗（`api29-car-1024x600-dark-diagnostics.png`）。
- **Logcat 檢查**：整輪操作與主題/解析度切換後無任何 `FATAL EXCEPTION` 或 `WindowLeaked`。

---

## 6. 尚未驗證之平台與螢幕（誠實揭露）

1. **Samsung Galaxy S25 Ultra（Android 17 / One UI）實機**：尚未在實體機檢查高解析度直向顯示、動態系統欄 insets、One UI 深色模式與獨立最近任務清理畫面（見 `reports/PHONE-TEST.zh-TW.md`）。
2. **FYT L6315 / UIS7862 實體車機螢幕**：尚未在真實車機實測 1024×600 / 1280×720 原廠 DPI、實體方向盤按鍵焦點、與 FYT 原廠日夜模式切換器併行外觀（見 `reports/VEHICLE-TEST.zh-TW.md`）。
3. **Samsung Tab S9 與 1920×1080 寬螢幕實機**：已透過 `1280×720 @ 160dpi`（`1280×720dp`）驗證 `≥ 840dp` 雙欄斷點，但尚未在 1920×1080 或實體平板實測。
