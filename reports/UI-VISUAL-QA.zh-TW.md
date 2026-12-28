# FYT-AutoStart v1.3.0-beta.3（第一＋二＋三階段）UI 增量擴充與實機視覺驗收報告（UI-VISUAL-QA）

> **原則遵循**：完整保留 `v1.3.0-beta.2` Material 3 Expressive × Android Automotive 設計系統、三目的地結構、雙主題、車機雙欄與大點擊區，僅於既有卡片與抽屜做最小增量擴充，**絕不重新改版 UI**。
> **誠實狀態聲明**：所有截圖皆於 Android 10（API 29）AOSP 軟體模擬器（`yuanav_api29_aosp`）實際運行 APK 拍攝並人工逐張檢視，共保留 `beta.2` 基準 20 張（`reports/screenshots/beta.2/`）＋ `beta.3` 累積 23 張（第一階段 11 張、第二階段 6 張、Phase 3 6 張，置於 `reports/screenshots/beta.3/`）。**FYT L6315 實體車機、Galaxy S25 Ultra（Android 17）與 Tab S9 仍屬 `NOT_TESTED`。**

---

## 1. Phase 3 新增／微調 UI 元件清單

| 位置 | 變動內容 | 設計確認 |
|---|---|---|
| **設定 → 權限中心**（`fragment_settings.xml` / `SettingsFragment.java`） | 標題列右側新增精簡 tonal 鈕「重新檢查狀態」；第 6 項「獨立最近任務清理無障礙（選用）」改以兩行獨立呈現「無障礙授權：…｜服務連線：…」與更新時間／可測試狀態；第 7 項 Gemini 語音無障礙完全分離不動。 | 保持原權限列高度與雙欄平衡，不增加工程 debug 雜訊。 |
| **清理詳細設定抽屜**（`dialog_cleanup_detail.xml` / `LaunchManagerFragment.java`） | 於最近任務模式下方新增分離狀態膠囊列（`tvRecentsA11yHealthSeparate`）、並排雙鈕「無障礙設定」／「重新檢查狀態」與「安全停車逐卡測試（先試 1 張無害 App）」（服務未就緒時自動停用並標示「服務未就緒」）。 | 不新增危險「強制停止全部」或「自動重開無障礙」控制。 |
| **FYT 原廠診斷抽屜**（`dialog_fyt_diagnostics.xml` / `LaunchManagerFragment.java`） | 整合為「免電腦安全驗證｜最近任務結構掃描與單卡測試（Phase 3）」，顯示獨立之授權／連線行，並提供唯讀結構掃描與停妥單卡試驗雙鈕，無需重複執行原廠全部清除。 | 在 `800×480` 小車機與 `360dp` 手機皆可順暢捲動無裁切。 |

---

## 2. Phase 3 實拍截圖驗收矩陣（`reports/screenshots/beta.3/p3-*.png`，共 6 張）

| 截圖檔名 | 模擬器 / 視窗 (px) | 密度 / 可用 dp | 主題 | fontScale | 人工目視檢視結論 |
|---|---|---|---|---|---|
| `p3-signed-diag3-upgraded-launch.png` | API 29 AOSP 模擬器 `1024×600` | `160dpi` / `1024×600dp` | 淺色（系統預設） | `1.0` | **PASS**：原簽章正式包 `com.fyt.autostart` 自 `diag.2` (code 10) 免解除安裝原地升級至 `diag.3` (code 11) 後正常啟動，雙欄結構與誠實快取回收說明零退化 |
| `p3-car-1024x600-dark-cleanup-sheet-a11y-health.png` | API 29 AOSP 模擬器 `1024×600` | `160dpi` / `1024×600dp` | 深色 | `1.0` | **PASS**：清理詳細設定清楚呈現分離狀態膠囊（「無障礙授權：未授權｜服務連線：未連線／狀態更新：尚未連線｜目前不可執行逐卡動作」）、並排「無障礙設定」／「重新檢查狀態」鈕與已停用之「服務未就緒」逐卡測試鈕，下方 Shizuku 預設關閉完整保留 |
| `p3-car-1024x600-light-settings-perm-center.png` | API 29 AOSP 模擬器 `1024×600` | `160dpi` / `1024×600dp` | 淺色 | `1.0` | **PASS**：權限中心清楚呈現第 6 項分離兩行「無障礙授權：未授權｜服務連線：未連線」與第 7 項「Gemini 語音浮層無障礙」完全隔離，高對比零截斷 |
| `p3-car-800x480-dark-fyt-diag-single-card.png` | API 29 AOSP 模擬器 `800×480` | `160dpi` / `800×480dp` | 深色 | `1.0` | **PASS**：小尺寸車機下 Phase 3 免電腦安全驗證區完整呈現說明、分離狀態行、唯讀掃描鈕與單卡測試鈕，上下步驟層次分明 |
| `p3-phone-360dp-light-fs13-cleanup-sheet.png` | API 29 AOSP 模擬器 `720×1560` | `320dpi` / `360×780dp` | 淺色 | `1.3` | **PASS**：手機窄寬度搭配系統大字體 `1.3×` 排版換行自然，按鈕高度充足、零重疊零溢出 |
| `p3-phone-360dp-dark-settings-perm-center.png` | API 29 AOSP 模擬器 `720×1560` | `320dpi` / `360×780dp` | 深色 | `1.0` | **PASS**：手機直向深色設定頁完整顯示外觀主題、一般啟動行為與「權限中心 ＋ 重新檢查狀態」標題列，底部三導覽列一致 |

---

## 3. 實測 Logcat 與歷史基準保留

- 本階段所有模擬器升級與 6 張 UI 場景實拍完成後，Logcat 查核回傳 **`LOGCAT_CHECK=ZERO_CRASHES_AND_ZERO_LEAKS`**（零 `FATAL EXCEPTION`、零 `AndroidRuntime` 崩潰、零 `StrictMode` 違規）。
- 第一階段（11 張 `api29-*.png`）與第二階段（6 張 `p2-*.png`）實拍截圖全數保留於 `reports/screenshots/beta.3/` 作為回歸基準；`beta.2` 原有 20 張截圖保留於 `reports/screenshots/beta.2/`。
