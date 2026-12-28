# FYT-AutoStart v1.3.0-beta.3（第一＋第二階段）UI 增量擴充與實機視覺驗收報告（UI-VISUAL-QA）

> **原則遵循**：依 P1 要求完全保留使用者認可之 `v1.3.0-beta.2` Material 3 Expressive × Android Automotive 設計系統、三目的地結構、色票、字體、間距與車機雙欄布局，僅針對第一／二階段必要安全與診斷功能做最小增量擴充，**絕不重新設計既定介面**。
> **誠實狀態聲明**：所有截圖均於 Android 10（API 29）AOSP 軟體模擬器（`yuanav_api29_aosp`）實拍並人工逐張檢視。`beta.2` 原有 20 張基準截圖全數保留於 `reports/screenshots/beta.2/`；`beta.3` 第一階段（11 張）與第二階段新增／變更畫面（6 張）實拍均置於 `reports/screenshots/beta.3/`（合計 17 張）。**FYT L6315 實體車機、Galaxy S25 Ultra（Android 17）與 Tab S9 仍待實機視覺驗收（UNVERIFIED）。**

---

## 1. 增量 UI 變動清單（第一階段 + 第二階段）

| 階段 | 位置 | 變動內容 | 設計原則確認 |
|---|---|---|---|
| **第一階段** | **啟動管理 → 清理卡片**（`fragment_launch_manager.xml`） | 原生背景回收改用資訊圖示與誠實兩行文字；「最近一次清理」分列任務移除／程序回收／stopped 轉變／未驗證數；底列同高度雙鈕並列「查看啟動診斷」與「FYT 原廠診斷」。 | 與 `beta.2` 相同卡片結構與高度，無視覺退化。 |
| **第一階段** | **清理詳細設定抽屜**（`dialog_cleanup_detail.xml`） | 新增「FYT 原廠清理（依裝置支援）」，未驗證或自身保護未證實時停用不可選並提供診斷入口。 | 避免呈現假可用開關。 |
| **第一階段** | **FYT 原廠清理診斷抽屜**（`dialog_fyt_diagnostics.xml`） | 沿用 Material 3 BottomSheet，提供 4 步驟引導與 JSON／繁中摘要匯出。 | 支援車機橫屏短高度與手機直屏捲動，觸控目標 ≥ 48dp。 |
| **第一階段** | **設定 → 關於與診斷匯出**（`fragment_settings.xml`） | 卡片底部增設單顆次要描邊鈕「開啟 FYT 原廠清理診斷（實車對照）」。 | 零新增卡片、不破壞雙欄平衡。 |
| **第二階段** | **啟動管理 → 狀態卡片**（`fragment_launch_manager.xml`） | 新增預設 `gone` 之精簡警告卡片 `cardCheckpointRecovery`（僅在偵測到上次序列因程序意外終止而中斷時出現），呈現中斷階段與剩餘項數，並提供「略過清理，繼續剩餘」與「忽略」雙鈕。 | 平常完全不占空間；出現時採既有 tonal warning 樣式，深淺雙主題與 `fontScale=1.15` 皆清晰無裁切。 |
| **第二階段** | **FYT 原廠清理診斷抽屜**（`dialog_fyt_diagnostics.xml`） | 於步驟 3 與步驟 4 之間新增「免電腦唯讀檢視｜掃描原廠最近任務結構（第二階段）」區塊、即時連線／掃描狀態文字與操作按鈕（未啟用獨立無障礙時顯示引導開啟按鈕）。 | 維持單一捲動抽屜結構，免電腦即可安全取得最近任務 UI 結構。 |

---

## 2. 第二階段實拍截圖驗收矩陣（`reports/screenshots/beta.3/p2-*.png`，共 6 張）

| 截圖檔名 | 裝置 / 視窗 (px) | 密度 / 可用 dp | 主題 | fontScale | 人工視覺檢視結論 |
|---|---|---|---|---|---|
| `p2-signed-diag2-upgraded-launch.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色（系統預設） | `1.0` | **PASS**：原簽章正式包 `com.fyt.autostart` 自 `v1.3.0-beta.2.diag.1` (code 9) 免解除安裝原地覆蓋升級至 `v1.3.0-beta.2.diag.2` (code 10) 後正常啟動；清理卡片誠實呈現「僅系統快取回收／不會移除最近任務卡片，不等效車機原廠清理」，無檢查點中斷時恢復卡片保持隱藏 |
| `p2-car-1024x600-dark-checkpoint-banner.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：左欄 4 項清單（含 Morphe 相簿重建任務與媒體鍵）與右欄檢查點恢復卡片比例平衡；修正文案後清楚呈現「偵測到上次啟動序列於『清理進行中』階段中斷（尚餘 4/4 項）…」，雙鈕無裁切 |
| `p2-car-1024x600-light-checkpoint-banner.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | **PASS**：淺色主題警告底色與深色字體高對比、按鈕圓角與邊界整潔 |
| `p2-car-1024x600-dark-fyt-diag-recents-scan.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：FYT 診斷抽屜捲動後完整顯示「免電腦唯讀檢視｜掃描原廠最近任務結構（第二階段）」說明、無障礙狀態與按鈕，緊鄰步驟 3 與步驟 4 層次清晰 |
| `p2-phone-360dp-light-fs115-checkpoint-banner.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.15` | **PASS**：手機窄寬度搭配系統大字體 `1.15×` 時，檢查點卡片雙鈕自動換行置中、觸控高度充足，零重疊零溢出 |
| `p2-phone-360dp-dark-fyt-diag-recents-scan.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 深色 | `1.0` | **PASS**：手機直向深色診斷抽屜完整呈現步驟 3、最近任務結構唯讀掃描與步驟 4 匯出／清除操作，間距一致 |

---

## 3. 第一階段基準截圖保留清單（`reports/screenshots/beta.3/api29-*.png`，共 11 張）

第一階段實拍之 11 張基準截圖（含 `1024×600` 深淺主題、`800×480` 小車機、`360dp` 手機 `fontScale 1.3×`、清理詳細設定抽屜、設定頁與 `beta.2 → diag.1` 升級截圖）全數保留於 `reports/screenshots/beta.3/`，作為回歸基準；`beta.2` 原有 20 張截圖保留於 `reports/screenshots/beta.2/`。

---

## 4. 實機截圖檢視發現並立即修正之項目

| 階段 | 發現問題 | 根因與修正 | 複驗狀態 |
|---|---|---|---|
| **第一階段** | 主題切換重建時 `NavigationRail` 選取膠囊偶爾未同步 | 於 `MainActivity.onRestoreInstanceState()` 補上 `syncingNavSelection` 保護下之雙導覽選取重同步 | 已複驗 PASS |
| **第一階段** | `CleanupResult.toUiEvidenceLine()` 簡稱優化 | 精簡後端名稱以減少車機右欄換行 | 已複驗 PASS |
| **第二階段** | 實拍 `p2-car-1024x600-dark-checkpoint-banner.png` 發現檢查點警告文字出現重複字樣（`「清理進行中遭中斷」遭中斷`） | 調整 `LaunchSequenceCheckpoint.getStateLabel()` 去除多餘「遭中斷」後綴，並改為「於『清理進行中』階段中斷」 | 已重編 60 項測試、重包 `diag.2` 並重新實拍 `p2-car-1024x600-dark/light-checkpoint-banner.png` 與 `p2-phone-360dp-light-fs115-checkpoint-banner.png` 複驗通過；Logcat `ZERO_CRASHES_AND_ZERO_LEAKS` |
