# FYT-AutoStart v1.3.0 正式版交接文件（HANDOFF）

> **目前專案狀態：`FYT-AutoStart v1.3.0 正式版（Stable，versionCode = 12，versionName = "1.3.0"）已完成開發、自動化測試（44/44 PASS）、Lint（0 錯誤）、DEX/Manifest/依賴樹負向稽核、API 29 AOSP 模擬器升級與視覺驗證（22 張實拍全數 PASS、Logcat 零崩潰零洩漏）及原簽章建置。`**
> - **背景清理研究暫停並獨立保留**：原 Phase 1–3 後台清理與 FYT OEM 實驗診斷代碼、42 項清理專用測試、`tools/fyt-diagnostics/` 與歷史 tag（`v1.3.0-beta.1`、`beta.2`、`diag.1`、`diag.2`、`diag.3`）完整保留於 **`dev/v1.3.0-beta.3`**（`4ffc04f`）及 **`dev/v1.4.0-beta.1`**，供日後 `v1.4.0` Root／免 Root 雙線研究接續。
> - **誠實測試邊界**：實體 **FYT L6315 / SPRD `ums512_1h10`** 車機、**Galaxy S25 Ultra（Android 17）** 與 **Galaxy Tab S9** 屬 **`NOT_TESTED`**；Wi-Fi 單元測試採用 FakeClock 驗證邏輯，不充當實體車機無線環境測量。

---

## 1. 正式版基準、分支與產物資訊

| 項目 | 資訊 |
|---|---|
| Repository | `https://github.com/hmy0901/FYT-AutoStart` |
| 正式主線 / 發布分支 / Tag | `main` / `release/v1.3.0` / annotated tag `v1.3.0`（指向同一正式驗證 commit） |
| 套件與版本 | `com.fyt.autostart`｜`versionName = "1.3.0"`｜`versionCode = 12`｜`minSdk = 26`、`targetSdk = 29` |
| GitHub Stable Release | `https://github.com/hmy0901/FYT-AutoStart/releases/tag/v1.3.0`（`draft=false`, `prerelease=false`, `/releases/latest`） |
| 正式 APK 下載路徑 | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0/FYT-AutoStart-v1.3.0.apk` |
| SHA-256 校驗檔路徑 | `https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0/FYT-AutoStart-v1.3.0.apk.sha256` |
| APK 大小與檔案 SHA-256 | `4,981,521` bytes｜`17340fb6d71bf2920afcfc94044e4265b42c9ca2872c53da79f550f9e189e782` |
| **原始簽章憑證 SHA-256** | `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`（APK Signature Scheme v2，與 `v1.2.3` / `beta.1` / `beta.2` / `diag.1~3` 完全一致） |
| 原始簽章金鑰位置（本機未追蹤） | `/home/mikeyuan/.fyt-autostart-signing/fyt_autostart.jks`（由 gitignored `signing.properties` 指向，透過 `./scripts/build-signed-release.sh` 重現建置） |
| 保留之歷史與未來研究分支 | `dev/v1.3.0-beta.3`（`4ffc04f`，含 Phase 1–3 清理研究與 `diag.3`）｜`dev/v1.4.0-beta.1`（`4ffc04f`，未來 `v1.4.0` 研究起點，`versionCode >= 13`） |

---

## 2. `v1.3.0` 正式版核心變更摘要

1. **完全移除後台清理與實驗清理診斷（非僅隱藏開關）**：
   - 刪除 17 支清理／OEM 診斷類別、4 個資源檔、`tools/fyt-diagnostics/` 及 7 支清理專用測試（保留於 `dev/v1.3.0-beta.3` / `dev/v1.4.0-beta.1`）。
   - 移除 Gradle `dev.rikka.shizuku` 依賴與 Manifest 中 `KILL_BACKGROUND_PROCESSES`、`RecentsCleanupAccessibilityService`、`ShizukuProvider`、`moe.shizuku.privileged.api`。
   - 負向稽核全數通過：Gradle `releaseRuntimeClasspath` 0 筆 Shizuku/Rikka、Manifest 0 筆禁用權限／服務、APK DEX 0 筆清理類別。
   - 舊設定（`pre_launch_cleanup_enabled=true` 等）、舊備份 JSON 與舊 `CLEANUP_IN_PROGRESS` 檢查點皆自動安全忽略／遷移，舊 `ACTION_TEST_CLEANUP` 記錄 `LEGACY_ACTION_IGNORED` 不崩潰不執行。
2. **保留獨立「重建任務」與 Gemini 極簡無障礙**：
   - 單項 opt-in 重建任務（`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`）獨立可用（`<queries>` 已宣告 `app.morphe.android.apps.photos`），無清理或 Root/ADB/Shizuku 依賴。
   - 完整保留 `AssistTriggerAccessibilityService`（`canRetrieveWindowContent="false"`）並於權限中心與網路語音頁誠實顯示授權與連線狀態。
3. **每列「編輯」後獨立啟用開關與統一等待文案**：
   - 每項目依唯一 `id` 持久化 `enabled`（舊版升級／舊備份預設 `true`），涵蓋 App、音量、媒體鍵、歌單搜尋與同套件多項；停用項目完全略過執行與等待秒數；執行中動態關閉立即生效且不重播已派發項。
   - 響應式卡片排版：車機 `≥600dp`（`layout-w600dp/item_launch_app.xml`）單排；手機 `<600dp`（`layout/item_launch_app.xml`）緊湊雙排。
   - 全 App 等待文案統一為「`啟動前等 X 秒`」。
4. **重構並加固 GitHub OTA 更新鏈路（詳見 [reports/OTA-QA.zh-TW.md](reports/OTA-QA.zh-TW.md)）**：
   - 定位 6 項舊版 Beta OTA 失敗根因；支援 GitHub API 分頁（`per_page=100` + `Link` 最多 3 頁）與 `no-cache`、SemVer 2.0.0 比較、排除 `.diag.`/`-diag`、明確區分 403/429 限流與 5xx/逾時錯誤。
   - 改採可控應用內 HTTPS 下載器至 `FileProvider` 私有快取，背景驗簽核對可選 `.sha256`、包名、版本號遞增、`versionName` 吻合與同簽章憑證，並檢查 `canRequestPackageInstalls()`。
5. **事件驅動 Wi-Fi 快速斷線重連（詳見 [reports/WIFI-FAST-RECONNECT.zh-TW.md](reports/WIFI-FAST-RECONNECT.zh-TW.md)）**：
   - **已連線零干預**：任何 Wi-Fi 連線中（含非清單、低優先、無 Internet、Captive Portal）嚴格 `0` 次主動掃描與切換。
   - **斷線立即評估下一個可用目標（A→B）**：單飛保護、短期 per-SSID 冷卻（5s→30s，不永久封鎖）、association/DHCP 保護、遲到 `onLost` 防護、掃描節流退避、連上 B 後不搶回 A。
   - 獨立 `HandlerThread` 執行緒與啟動序列／藍牙／OTA 隔離；支援「極速（1 秒）」與「自訂（1/2/3/5/10 秒）」模式；誠實面對 Android 10+ 平台限制並以會話別名（`SSID#A`/`SSID#B`）去敏診斷。

---

## 3. 驗證總結與報告索引

- **單元測試**：`44/44 PASS`（0 失敗、0 錯誤、0 略過；覆蓋 T01–T29）— [reports/IMPLEMENTATION.zh-TW.md](reports/IMPLEMENTATION.zh-TW.md)
- **Lint**：`:app:lintDebug` 與 `:app:lintVitalRelease` 均 **0 錯誤**
- **API 29 AOSP 模擬器升級與視覺 QA**：
  - `v1.2.3 (6) → v1.3.0 (12)` 與 `v1.3.0-beta.2 (8) → diag.3 (11) → v1.3.0 (12)` 原地覆蓋升級全數通過，設定保留無遺失。
  - 22 張實拍截圖（`800×480`、`1024×600`、`1280×720`、`360dp`、深淺主題、`fontScale 1.3 / 2.0`、含 Round 1→2 自主修正）全數通過；Logcat `ZERO_CRASHES_AND_ZERO_LEAKS` — [reports/UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)
- **Wi-Fi 專項報告**：[reports/WIFI-FAST-RECONNECT.zh-TW.md](reports/WIFI-FAST-RECONNECT.zh-TW.md)
- **OTA 專項報告**：[reports/OTA-QA.zh-TW.md](reports/OTA-QA.zh-TW.md)
- **實體車機與手機驗收表（目前皆 `NOT_TESTED`）**：[reports/VEHICLE-TEST.zh-TW.md](reports/VEHICLE-TEST.zh-TW.md)、[reports/PHONE-TEST.zh-TW.md](reports/PHONE-TEST.zh-TW.md)

---

## 4. 已知限制與未來 `v1.4.0` 研究線交接

### `v1.3.0` 正式版已知限制
1. **實體車機與實體手機尚未實測**：所有 FYT L6315 與 S25 Ultra (Android 17) / Tab S9 實機行為須待使用者按驗收表實測確認。
2. **Android 10+ 平台 Wi-Fi 選網限制**：標準 Android 10–17 限制一般第三方 App 呼叫 `getConfiguredNetworks()` / `enableNetwork()`；若特定車機 ROM 亦受限，本版將誠實顯示「系統限制」並提供系統 Wi-Fi 設定入口，不宣稱必能由 App 強制切網，也不保證 1 秒檢查間隔等同於 1 秒取得 IP。
3. **舊版 APK OTA 無法回溯套用新過濾**：已安裝於車機上的 `v1.2.3` / `beta.1` / `beta.2` / `diag.1` 若無法經由舊版 OTA 更新，請直接下載 `FYT-AutoStart-v1.3.0.apk` 原地覆蓋安裝。
4. **Morphe 相簿長期成功率**：使用者已在實車確認單獨「重建任務」可可靠重開，但尚缺乏多樣本冷開機／ACC 統計，不宣稱 100% 長期修復率。
5. **Gemini 無障礙 OEM 撤銷**：本版誠實分離呈現授權與連線狀態，不繞過亦不宣稱解決 OEM 可能撤銷無障礙授權之行為。

### 未來 `v1.4.0` 清理研究接續（起點分支 `dev/v1.4.0-beta.1`、`versionCode >= 13`）
- 未來如需重啟後台清理研究，應自 `dev/v1.4.0-beta.1`（合併 `v1.3.0` Stable 之穩定架構更新後）以獨立雙線推進：
  1. **免 Root 線**：延續 `diag.3` 之 Launcher3 逐卡安全試驗、無障礙生命週期事件追蹤與明確降級邊界（`RECENTS_ONLY` 不可冒充原廠全清）。
  2. **選用 Root / 特權線**：僅在使用者明確開啟且具合法授權時評估，絕不回流干擾免 Root Stable 預設路徑。
