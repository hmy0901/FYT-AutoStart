# FYT-AutoStart v1.3.0 OTA / Beta 更新鏈路根因排查與驗證報告（OTA-QA）

> **誠實狀態聲明**：
> - 本報告詳列針對過去使用者回報「開啟 Beta 測試版更新卻無法順利更新」所進行的完整代碼與 GitHub Releases API 根因排查、`v1.3.0` 之架構級重構，以及自動化測試（**7/7 PASS**）、API 29 模擬器實測與線上真實 Releases JSON 驗證結果。
> - **舊版 APK 誠實限制（重要）**：已安裝於車機上的舊版（`v1.2.3`、`v1.3.0-beta.1`、`v1.3.0-beta.2`、`v1.3.0-beta.2.diag.1`）因本身執行舊版 OTA 邏輯與舊版 `DownloadManager` 流程，**無法回溯套用 `v1.3.0` 的新版過濾與應用內下載器**；若車機上舊版無法透過 OTA 順利升級，請直接下載本正式版 APK（`FYT-AutoStart-v1.3.0.apk`）手動原地覆蓋安裝（同簽章、保留全部原設定）。

---

## 1. Beta OTA 故障根因定位（逐層盤點）

透過比對 `v1.2.3`（`cecbca7`）、`v1.3.0-beta.2`（`bd81f11`）、`v1.3.0-beta.2.diag.3`（`4ffc04f`）實作與 GitHub Releases 真實回應，確認造成過去 Beta 更新失敗或行為異常的 **6 項明確根因**：

| 編號 | 故障點 | 根因證據（舊版實作問題） | 對使用者之實際症狀 |
|---|---|---|---|
| **R1** | **下載器過度依賴 OEM `DownloadManager` 與動態 Receiver 競態** | 舊版 `downloadAndInstallApk()` 呼叫系統 `DownloadManager.enqueue()` 後，才在主執行緒註冊動態 `BroadcastReceiver`；且 Android 10 FYT 精簡 ROM 常有 `DownloadManager` 跨 GitHub 302 CDN 重導向失敗、靜默卡死或被後台清理殺除的問題，且完全未讀取 `COLUMN_REASON`、未加鎖防連點，並在主執行緒直接解析 APK 簽章。 | 按下下載後無反應、無明確錯誤訊息、下載失敗卻未告知原因，或卡死於安裝前。 |
| **R2** | **歷史版本診斷版過濾落差與「看似已是最新」誤導** | `v1.2.3` / `beta.1` / `beta.2` / `diag.1` 缺乏 `.diag.`/`-diag` 排除規則與精準資產過濾；而 `diag.2` / `diag.3` 加入 `.diag.` 排除後，線上尚無比 `diag.3` 更新的非診斷 Beta 或 Stable，導致開啟 Beta 開關只見「已是最新」而沒有透明的頻道／候選版本診斷摘要。 | 舊版可能誤撈診斷版或無效資產；`diag.2`/`diag.3` 使用者開啟 Beta 卻誤以為檢查壞掉。 |
| **R3** | **缺少分頁支援與快取控制** | 舊版僅請求 `/releases` 預設第 1 頁（30 筆）且未設 `per_page=100`、`Cache-Control: no-cache` 與 `Link: rel="next"` 翻頁。一旦釋出累積超過單頁，較早的 Stable 版本會被新 Prerelease 擠出視野。 | 關閉 Beta 時可能找不到最新 Stable 或讀到舊快取。 |
| **R4** | **HTTP 狀態碼與異常錯誤分類不足** | 舊版未嚴格區分 `HTTP 403/429`（GitHub API Rate Limit）、`5xx` 伺服器錯誤、空回應、逾時／斷網與真正的「已是最新」。 | 遇到限流或網路異常時易與無更新混淆，難以排錯。 |
| **R5** | **開機自動檢查一次失敗即永久鎖死 + 切換 Beta 開關未即時重查** | `SequentialLaunchService` 一開始便將 `hasCheckedOtaThisSession = true` 鎖死，若開機初期網路剛建立時第一次檢查失敗，整個車機啟動週期內不再重試；UI 切換「包含 Beta 測試版」開關時也未立即作廢前次檢查 token 並呈現最新頻道狀態。 | 開機剛連網就失敗，後續不再通知；切換 Beta 開關後畫面仍殘留舊結果。 |
| **R6** | **安裝前完整性驗證與權限檢查不完整** | 舊版未驗證伴隨之 `.sha256` 校驗檔、未核對下載 APK 內 `versionName` 是否與目標 Release 吻合、且未在拉起系統安裝器前檢查 `PackageManager.canRequestPackageInstalls()`（Android 8+ 未知來源安裝權限）。 | 遇檔案截斷／版本錯置風險較高，或未授安裝權限時直接彈失敗而無明確導引。 |

---

## 2. `v1.3.0` OTA 重構與防護機制（`GitHubUpdateManager.java`）

1. **分頁與安全 API 存取**：
   - 請求 `https://api.github.com/repos/hmy0901/FYT-AutoStart/releases?per_page=100`，帶 `Accept: application/vnd.github+json`、`Cache-Control: no-cache`、`User-Agent`。
   - 合法跟隨 `Link` header 的 `rel="next"`（最多 3 頁），並強制驗證翻頁 URL 僅限 `https://api.github.com/repos/hmy0901/FYT-AutoStart/...`（防止惡意外部導向）。
   - 清楚區分 `CheckStatus`：`UPDATE_AVAILABLE`、`UP_TO_DATE`、`RATE_LIMITED`（403/429）、`SERVER_ERROR`（5xx）、`HTTP_ERROR`、`NETWORK_ERROR`、`PARSE_ERROR`，**絕不將錯誤偽裝成「已是最新」**。
2. **嚴格 SemVer 2.0.0、頻道分流與診斷版排除**：
   - `draft == true`、非合法 SemVer tag、缺少合法正式 APK（主動排除 `debug` / `unsigned` / 非本 App 命名之 `.apk`）一律跳過。
   - **診斷版排除**：任何含 `.diag.` / `-diag` / `diagnostic` 之版本（如 `v1.3.0-beta.2.diag.1~3`），**即使開啟 Beta 開關亦永不自動推播**。
   - **同主版 Stable 永遠高於 prerelease**：`1.3.0 > 1.3.0-beta.10 > 1.3.0-beta.2.diag.3 > 1.3.0-beta.2 > 1.3.0-beta.1 > 1.2.3`，且 `1.4.0-beta.1 > 1.3.0`。
   - **不降級原則**：已安裝 `1.4.0-beta.1` 時關閉 Beta 開關，絕不降級回 `1.3.0`；已安裝 `1.3.0-beta.2.diag.3`（code 11）時，無論 Beta 開關 ON 或 OFF，均可合法升級至 `1.3.0` Stable（code 12）。
   - **即時作廢舊請求**：切換「包含 Beta 測試版」開關時，立即遞增 `activeCheckToken` 作廢進行中的舊請求並重整回饋狀態；`SequentialLaunchService` 僅於檢查成功收到明確結果（`UPDATE_AVAILABLE` / `UP_TO_DATE`）後才標記本週期已檢查，暫時網路失敗允許後續重試。
3. **可控應用內 HTTPS 下載器 + 背景完整性驗簽**：
   - 捨棄脆弱的 OEM `DownloadManager` 動態廣播路徑，改採獨立背景執行緒 `HttpURLConnection` 串流下載至 App 私有快取目錄（`cacheDir/ota_updates/`，已配置於 `file_paths.xml` 供 `FileProvider` 授權）。
   - 安全跟隨最多 5 次 **純 HTTPS** 重導向（拒絕降級 HTTP），單飛鎖 `downloadInFlight` 防止重複下載，串流同時計算檔案 SHA-256，並上限防護（100 MB）。
   - 若 Release 附帶同名 `.sha256` 檔案，先下載並解析比對 64 字元 hex 雜湊，不符立即中止並刪檔。
   - 於背景執行緒讀取已下載 APK 之 `PackageInfo`（含簽章憑證），逐一核對：
     1. `packageName == com.fyt.autostart`
     2. `downloadedVersionCode > installedVersionCode`
     3. `downloadedVersionName` 與目標 Release 版本一致（去除前導 `v`）
     4. 簽章憑證集合與本機目前安裝版本完全一致（SHA-256 `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`）
   - 驗證全部通過後，檢查 `canRequestPackageInstalls()`（未授權時引導開啟未知來源權限而非無聲失敗），再以 `FileProvider` URI + `FLAG_GRANT_READ_URI_PERMISSION` 喚起系統安裝器。
4. **透明可檢查診斷摘要**：
   - 每次檢查將去敏摘要（`channel=stable|beta+stable status=... http=... current=... candidate=...`）寫入一般啟動診斷紀錄與設定頁回饋文字，方便排錯。

---

## 3. 分流與異常處理驗證矩陣（單元測試 7/7 PASS）

執行指令：`./gradlew :app:testDebugUnitTest --rerun-tasks --no-daemon`（`GitHubUpdateManagerTest`）

| 測試項目 | 條件 | 預期行為 | 結果 |
|---|---|---|---|
| **SemVer 排序（T09）** | `1.4.0-beta.1 > 1.3.0 > 1.3.0-beta.10 > 1.3.0-beta.2.diag.3 > 1.3.0-beta.2 > 1.2.3` | 數字語義比較正確，支援雙位數 beta 與 `-debug` 正規化 | **PASS** |
| **完整頻道分流矩陣（T09）** | 涵蓋 `1.2.3` / `1.3.0-beta.2` / `1.3.0-beta.2.diag.3` / `1.3.0` / `1.4.0-beta.1` × Beta OFF / ON | <ul><li>`v1.2.3` / `beta.2` / `diag.3`（Beta OFF）→ 選 `v1.3.0` Stable</li><li>上述（Beta ON + 模擬 `1.4.0-beta.1` fixture）→ 選 `v1.4.0-beta.1`</li><li>`v1.3.0`（Beta OFF）→ 已是最新；Beta ON（無 1.4.0）→ 已是最新（排除 diag）</li><li>`1.4.0-beta.1` 關閉 Beta → 不降級</li></ul> | **PASS** |
| **同主版 Stable 優先（T09）** | 僅有 `1.3.0` + `1.3.0-beta.2` + `diag.3`，即使 Beta ON | 穩定版 `v1.3.0` 永遠勝出且 `diag.3` 遭排除 | **PASS** |
| **精準診斷過濾（T09）** | `.diag.1` / `.diag.3` / `-diag.1` / `-diagnostic.2` vs `-beta.1` / `-rc.1` / `-alpha.2` | 僅排除診斷版，不誤傷正常 Beta / RC / Alpha | **PASS** |
| **資產過濾與 `.sha256` 配對（T10）** | 混入 `unrelated-helper.apk`、`*-unsigned.apk`、正式 `.apk` 與 `.apk.sha256` | 精準選取正式 `FYT-AutoStart-*.apk` 與其 `.sha256` 校驗檔 URL | **PASS** |
| **分頁與錯誤分類（T10）** | 2 頁 `Link` 翻頁、HTTP 403/429、HTTP 500、空回應、SocketTimeout、非 GitHub 惡意分頁 URL | 正確翻頁；403/429→`RATE_LIMITED`；500→`SERVER_ERROR`；空→`PARSE_ERROR`；逾時→`NETWORK_ERROR`；惡意 host 拒絕 | **PASS** |
| **安裝前 APK 驗簽與雜湊（T10）** | 核對合法升級、SHA-256 不符、`versionName` 不符、包名偽造、`versionCode` 未遞增、簽章憑證不符 | 合法升級通過；所有異常情境一律拒絕安裝 | **PASS** |

---

## 4. 真實 GitHub Releases API 與模擬器實測紀錄

### 4.1 API 29 AOSP 模擬器實機連線檢查（發布前）
- 於 `emulator-5562` 實際安裝簽章版 `com.fyt.autostart` `v1.3.0`（code 12），開啟 `ota_include_beta = true` 連線真實 GitHub Releases API：
  - 診斷紀錄實測輸出：`src=ota evt=OTA_CHECK res=UP_TO_DATE (channel=beta+stable status=UP_TO_DATE http=200 current=1.3.0 candidate=<none>)`
  - 證實可正常存取 `api.github.com`、解析線上全部 11 筆 Release、正確排除既有 `diag.1~3` 且無誤報降級。

### 4.2 發布後線上真實 Releases JSON 與實檔重下載驗證
- *（待完成 `v1.3.0` 正式 GitHub Release 後立即補記實測輸出與 SHA-256 比對結果。）*
