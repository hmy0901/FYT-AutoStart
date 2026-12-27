# FYT-AutoStart v1.3.0-beta.3（第一階段）UI 小幅擴充與實機視覺驗收報告（UI-VISUAL-QA）

> **原則遵循**：依 P1 要求完全保留使用者認可之 `v1.3.0-beta.2` Material 3 Expressive × Android Automotive 設計系統、三目的地結構、色票、字體、間距與車機雙欄布局，**僅針對「FYT 原廠清理模式狀態顯示」與「FYT 原廠清理診斷」進行最小必要擴充**。
> **誠實狀態聲明**：所有截圖均於 Android 10（API 29）AOSP 軟體模擬器（`yuanav_api29_aosp`）實拍並人工逐張檢視。`beta.2` 原有 20 張基準截圖全數保留於 `reports/screenshots/beta.2/`；本階段新增／變更畫面實拍置於 `reports/screenshots/beta.3/`。**FYT L6315 實體車機、Galaxy S25 Ultra（Android 17）與 Tab S9 仍待實機視覺驗收（UNVERIFIED）。**

---

## 1. 本階段最小必要 UI 變動清單

| 位置 | 變動內容 | 設計原則確認 |
|---|---|---|
| **啟動管理 → 清理卡片**（`fragment_launch_manager.xml`） | 原生背景回收模式改用非誤導性資訊圖示與誠實兩行文字（「僅快取回收／不會移除最近任務卡片，結果未驗證」）；「最近一次清理」分列後端、任務移除確認數、程序回收確認數與未驗證數；底列單行雙鈕並列「查看啟動診斷」與「FYT 原廠診斷」（遇未完成診斷自動改顯「繼續 FYT 診斷」）。 | 維持與 `beta.2` 相同卡片結構與高度，不增加長篇說明、不改動其他卡片或導覽。 |
| **清理詳細設定抽屜**（`dialog_cleanup_detail.xml`） | 於模式清單新增「FYT 原廠清理（依裝置支援）」項目，未驗證時明確呈現 `[待實車診斷]` / `[非 FYT 裝置]` 並將單選框設為 `enabled=false`（不可選），下方提供「開啟 FYT 原廠清理診斷」按鈕。 | 避免呈現看似可用卻永遠失敗的假控制項。 |
| **FYT 原廠清理診斷抽屜**（`dialog_fyt_diagnostics.xml`，新增） | 沿用相同 Material 3 圓角 BottomSheet（含拖曳條與強制展開），採 4 步驟精簡操作（選取 2–3 個無害 App 開始紀錄 → 手動原廠清理後完成後測 → 同條件 App 對照 → 檢視／匯出 JSON 與繁中摘要／清除）。 | 支援車機橫屏短高度與手機直屏捲動，觸控目標 ≥ 48dp。 |
| **設定 → 關於與診斷匯出**（`fragment_settings.xml`） | 於原卡片底部增加單顆次要描邊鈕「開啟 FYT 原廠清理診斷（實車對照）」。 | 零新增卡片、不影響既有雙欄平衡。 |

---

## 2. 本階段實拍截圖驗收矩陣（`reports/screenshots/beta.3/`，共 11 張）

| 截圖檔名 | 裝置 / 視窗 (px) | 密度 / 可用 dp | 主題 | fontScale | 人工視覺檢視結論 |
|---|---|---|---|---|---|
| `api29-car-1024x600-dark-launch.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：保留 `beta.2` 雙欄布局；清理卡片誠實顯示非綠燈「僅快取回收」與實測分項摘要（任務移除確認 0・程序回收確認 0・未驗證 1） |
| `api29-car-1024x600-dark-cleanup-sheet.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：`FYT 原廠清理（依裝置支援）` 單選圓圈正確灰階停用、狀態說明清晰，下方「開啟 FYT 原廠清理診斷」按鈕比例協調 |
| `api29-car-1024x600-dark-fyt-diag-sheet.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：全新 FYT 診斷抽屜完整展開，狀態卡、安全提醒、步驟 1/2 層次清楚，未開始前步驟 2 正確停用 |
| `api29-car-1024x600-light-fyt-diag-sheet.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | **PASS**：淺色主題高對比、無縫底色與深色系統導覽列按鈕皆維持 `beta.2` 水準 |
| `api29-car-1024x600-dark-settings.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：版本標籤正確顯示 `v1.3.0-beta.2.diag.1-debug`，雙欄無變形 |
| `api29-car-1024x600-dark-settings-scrolled.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：捲動後「權限中心」與「關於與診斷匯出（versionCode 9）」版面整潔無裁切 |
| `api29-car-800x480-dark-launch.png` | API 29 小車機 `800×480` | `160dpi` / `800×480dp` | 深色 | `1.0` | **PASS**：小螢幕雙欄無重疊或斷裂，啟動清單與清理卡均可正常捲動 |
| `api29-phone-360dp-light-launch.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | **PASS**：手機直向底部導覽列與單欄卡片維持 `beta.2` 視覺品質 |
| `api29-phone-360dp-light-fyt-diag-sheet.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.0` | **PASS**：手機窄螢幕下 FYT 診斷抽屜按鈕與步驟文字完整呈現，無溢出 |
| `api29-phone-360dp-light-font13.png` | API 29 手機 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.3` | **PASS**：系統大字體 1.3× 零重疊、按鈕與底部導覽穩定 |
| `api29-signed-candidate-launch.png` | API 29 車機 `1024×600` | `160dpi` / `1024×600dp` | 淺色（跟隨系統） | `1.0` | **PASS**：原簽章正式包 `com.fyt.autostart` 自 `v1.3.0-beta.2` (code 8) 免解除安裝原地覆蓋升級至 `v1.3.0-beta.2.diag.1` (code 9) 後正常啟動，NavigationRail 高亮正確 |

---

## 3. 本階段視覺檢視發現並修正之項目

| 發現問題 | 根因與修正 | 複驗狀態 |
|---|---|---|
| 主題切換觸發 Activity 重建時，左側 `NavigationRail` 偶爾還原回前一個分頁的膠囊高亮 | 於 `MainActivity.onRestoreInstanceState()` 補上 `syncingNavSelection` 保護下之 `bottomNavigation` / `navigationRail` 選取 ID 同步 | 已於重建編譯後通過 46 項單元測試、Lint 與 `api29-signed-candidate-launch.png` 複驗，Logcat 零崩潰零 `WindowLeaked` |
| `CleanupResult.toUiEvidenceLine()` 原帶冗長後端全名造成小寬度右欄換行較多 | 精簡後端簡稱（如「原生背景回收｜任務移除確認 0・程序回收確認 0・未驗證 1」），維持完整分項誠實資訊同時更易於車機一眼辨讀 | 已於單元測試 `CleanupOutcomeVerificationTest` 與重建後驗證通過 |
