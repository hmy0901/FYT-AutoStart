# FYT-AutoStart v1.3.0-beta.1 交接文件（HANDOFF）

> **目前狀態：第一階段開發、單元測試、Lint 與未簽章建置已完成，停止於「等待原始簽章金鑰」狀態。**
> 尚未合併 `main`、尚未建立 tag 或 GitHub Release/Prerelease、尚未上傳任何 APK 資產。

---

## 1. 專案與版本基準

- **Repository**：`https://github.com/hmy0901/FYT-AutoStart`
- **工作目錄**：`/data/Antigravity/FYT-AutoStart`
- **主線基準**：`main` @ `cecbca7`（tag `v1.2.3`，`versionCode = 6`，`versionName = "1.2.3"`）
- **開發分支**：`dev/v1.3.0-beta.1`
- **目標版本**：`versionCode = 7`、`versionName = "1.3.0-beta.1"`
- **相容性**：維持 `applicationId = "com.fyt.autostart"`、`minSdk = 26`、`targetSdk = 29`、`compileSdk = 36`

### 可信既有正式 APK 簽章基準（v1.2.3）
下載自 GitHub Release `v1.2.3`（`FYT-AutoStart-v1.2.3.apk`）並以 `apksigner verify --print-certs --verbose` 驗證取得：
- **APK 檔案 SHA-256**：`217bdee2f16af0fe7b750499765b3c23c0e7b82a9c8d46e6f317f1f025d90939`
- **Signer #1 DN**：`CN=FYT AutoStart, OU=CarUnit, O=FYT, L=Taipei, ST=TW, C=TW`
- **Signer #1 Certificate SHA-256**：`8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`
- **Key Algorithm**：RSA 2048-bit（APK Signature Scheme v2）

> [!CAUTION]
> **歷史安全風險紀錄**：原始 `main` 分支（`cecbca7` 及先前提交）的 `app/build.gradle.kts` 曾於公開 Git 歷史中明文記載 keystore 密碼。本次開發已將明文密碼自追蹤的 `app/build.gradle.kts` 移除，改為讀取未追蹤的 `signing.properties` 或環境變數；依規範不改寫公開歷史、亦不自行替換簽章金鑰（避免既有車機用戶無法覆蓋安裝）。建議後續妥善保管原始 `.jks` 檔案本身，避免洩露。

---

## 2. 第一階段產物與校驗資訊

| 產物類型 | 路徑 | applicationId | versionCode / versionName | SHA-256 | 用途說明 |
|---|---|---|---|---|---|
| **未簽章 Release APK** | `app/build/outputs/apk/release/app-release-unsigned.apk` | `com.fyt.autostart` | `7` / `1.3.0-beta.1` | `c814d0cdc8bd3142d807bd45adbd36152612e99c6aec7eafeb463ee79e52561d` | 驗證 Release 建置產出；不可直接安裝或發布 |
| **並存測試用 Debug APK** | `app/build/outputs/apk/debug/app-debug.apk` | `com.fyt.autostart.debug` | `7` / `1.3.0-beta.1-debug` | `820e4c4f58413653f06415e3d9f1c0db54a67eb95320f1e578bef2685119c5f2` | 僅供測試，可與正式版並存安裝（無需解除安裝車機正式版） |

> [!WARNING]
> **Debug 測試版（`com.fyt.autostart.debug`）與正式版（`com.fyt.autostart`）差異揭露**：
> 1. 使用獨立 `applicationId`（`.debug`）與 Android 預設 debug 簽章，**不可**用於覆蓋安裝既有正式版。
> 2. 擁有獨立 `SharedPreferences`、獨立無障礙服務項目與獨立桌面圖示（`FYT 開機序列啟動 (Debug)`）；若同時啟用兩者之「開機自動執行序列」，兩者皆會收到開機廣播，測試時請先暫時關閉正式版自動啟動或僅用「立即測試序列啟動」。
> 3. OTA 下載驗證會檢查套件名稱與簽章相容性，因此 Debug 測試版會正確拒絕安裝 `com.fyt.autostart` 正式版 APK。

---

## 3. 驗證結果摘要與目前阻礙

- **已通過**：
  - `./gradlew :app:testDebugUnitTest --no-daemon`：**25/25 單元測試全數通過**（詳見 `reports/IMPLEMENTATION.zh-TW.md`）。
  - `./gradlew :app:lintDebug --no-daemon`：**0 錯誤**（僅依車機需求停用 `ExpiredTargetSdkVersion`）。
  - `./gradlew :app:assembleRelease --no-daemon`：產出未簽章 Release APK。
  - `./gradlew :app:assembleDebug --no-daemon`：產出並存 Debug 測試 APK。
  - `./gradlew :app:verifyReleaseSigningConfig --no-daemon`：缺少原始金鑰時如預期明確失敗。
  - `./scripts/build-signed-release.sh`（缺金鑰乾跑測試）：立即失敗且無洩漏任何機密。
- **尚未驗證 / 阻礙**：
  1. **原始簽章金鑰缺失**：尚未取得原始 `keystore/fyt_autostart.jks` 與密碼，無法產出正式簽章 APK 及發布 `v1.3.0-beta.1` Prerelease。
  2. **Android 10 模擬器權限限制**：本機雖有 `yuanav_api29_gms`（Android 10 API 29），但目前系統帳號不屬於 `kvm` 群組（`/etc/group` 為 `kvm:x:993:`），x86_64 模擬器無法啟動；依規範未更動系統全域權限。
  3. **FYT 實車測試尚未執行**：冷開機/休眠喚醒、Google 相簿 10 次以上重複啟動、FYT 原廠關鍵服務相容性、OTA 實際下載覆蓋安裝等，均須待實車驗證（見 `reports/VEHICLE-TEST.zh-TW.md`）。

---

## 4. 第二階段接續操作指南（取得原始簽章金鑰後）

### 步驟 A：放置金鑰與設定（不提交至 Git）
1. 將原始金鑰檔放至未追蹤路徑（預設為 `/data/Antigravity/FYT-AutoStart/keystore/fyt_autostart.jks`；`keystore/` 已在 `.gitignore`）。
2. 擇一方式提供憑證（**嚴禁寫入追蹤檔案或輸出於終端/報告**）：
   - **方式 1（建議）**：複製 `signing.properties.example` 為 `signing.properties`（已 `.gitignore`），填入實際 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`，並 `chmod 600 signing.properties`。
   - **方式 2**：於執行 shell 中設定環境變數 `FYT_KEYSTORE_PATH`、`FYT_KEYSTORE_PASSWORD`、`FYT_KEY_ALIAS`、`FYT_KEY_PASSWORD`。

### 步驟 B：執行可重複正式簽章建置與憑證比對
```bash
cd /data/Antigravity/FYT-AutoStart
# 可選擇傳入可信 v1.2.3 APK 做動態基準比對（預設已內建 v1.2.3 憑證 SHA-256 校驗）
./scripts/build-signed-release.sh
```
腳本會自動：
1. 確認金鑰與憑證設定存在（缺少即中止，不印密碼）。
2. 重跑單元測試、Lint 與 `:app:assembleSignedRelease`。
3. 使用 `apksigner verify --print-certs --verbose` 比對新 APK 憑證 SHA-256 是否與 v1.2.3（`8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`）**完全一致**；不符立即中止。
4. 使用 `aapt2 dump badging` 確認 `applicationId=com.fyt.autostart`、`versionCode=7`、`versionName=1.3.0-beta.1`、`minSdk=26`、`targetSdk=29`。
5. 複製正式簽章檔至 `releases/FYT-AutoStart-v1.3.0-beta.1.apk`（已 `.gitignore`）並輸出 SHA-256。

### 步驟 C：使用者明確授權後整合與發布 GitHub Prerelease
1. 確認工作樹乾淨、無敏感檔案被 `git status` 追蹤。
2. 依安全流程將 `dev/v1.3.0-beta.1` 整合至 `main`（不 force push、不改寫歷史）。
3. 建立 tag `v1.3.0-beta.1` 並發布 **Prerelease**（必須加上 `--prerelease`），資產檔名須為 `FYT-AutoStart-v1.3.0-beta.1.apk`（符合 OTA 命名與資產驗證規則），附上 SHA-256 校驗值；**若尚無實車測試結果，發布說明必須明確標示「待車機實測驗證，尚未宣稱已根治 Google 相簿偶發未啟動問題」**。
4. 透過 GitHub Releases API 驗證 `tag_name=v1.3.0-beta.1`、`prerelease=true`、`draft=false` 及資產下載連結。

---

## 5. 回滾方案

- **程式碼回滾**：`main` 在第一階段完全未動（維持 `cecbca7` / `v1.2.3`）。若第二階段整合後發現嚴重回歸，可於 `main` 使用 `git revert` 還原合併提交（禁止 force push）。
- **車機端回滾**：
  1. 在 App 內「網路 / 語音與更新」先匯出目前設定 JSON 備份（或保留先前 v1.2.3 備份）。
  2. 關閉「接收 Beta 測試版更新」可避免繼續收到後續 Beta 推播（關閉不會強制降級）。
  3. 若需退回 `v1.2.3`（`versionCode = 6`），因 Android 不允許低版本號直接覆蓋安裝，須先解除安裝 `v1.3.0-beta.1`，重新安裝 GitHub Release 的 `FYT-AutoStart-v1.2.3.apk`，再匯入設定備份並重新授權權限。

---

## 6. 相關文件索引

- 技術實作與測試報告：[reports/IMPLEMENTATION.zh-TW.md](reports/IMPLEMENTATION.zh-TW.md)
- 車機實測清單與紀錄表：[reports/VEHICLE-TEST.zh-TW.md](reports/VEHICLE-TEST.zh-TW.md)
- 簽章建置腳本：[scripts/build-signed-release.sh](scripts/build-signed-release.sh)
- 簽章設定無秘密範本：[signing.properties.example](signing.properties.example)
