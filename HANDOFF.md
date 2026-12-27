# FYT-AutoStart v1.3.0-beta.2 交接文件（HANDOFF）

> **目前狀態：`v1.3.0-beta.2` 開發、多模式清理實作、Material 3 × Automotive UI 全面改版、Android 10 實機視覺與執行驗收、35/35 單元測試、Lint（0 錯誤）與原始金鑰正式簽章建置均已完成。**
> `main` 分支（`cecbca7` / `v1.2.3`）與既有 `v1.3.0-beta.1`（`24bbec9`）均保持原狀未異動。

---

## 1. 專案與版本基準

- **Repository**：`https://github.com/hmy0901/FYT-AutoStart`
- **工作目錄**：`/data/Antigravity/FYT-AutoStart`
- **主線正式版（維持不動）**：`main` @ `cecbca7`（tag `v1.2.3`，`versionCode = 6`，`versionName = "1.2.3"`）
- **上一版 Beta（維持不動）**：tag `v1.3.0-beta.1` @ `24bbec9`（`versionCode = 7`，`versionName = "1.3.0-beta.1"`）
- **本次開發分支與 Tag**：`dev/v1.3.0-beta.2` / tag `v1.3.0-beta.2`
- **目標版本**：`versionCode = 8`、`versionName = "1.3.0-beta.2"`
- **相容性**：`applicationId = "com.fyt.autostart"`、`minSdk = 26`、`targetSdk = 29`、`compileSdk = 36`

### 正式簽章與金鑰安全配置
- **原始金鑰位置（Git 工作樹之外）**：`/home/mikeyuan/.fyt-autostart-signing/fyt_autostart.jks`（目錄 `700`、檔案 `600`）
- **本機未追蹤簽章設定**：`/data/Antigravity/FYT-AutoStart/signing.properties`（`600`，已 `.gitignore`，絕不提交或輸出密碼）
- **憑證 SHA-256（與 `v1.2.3` 及 `v1.3.0-beta.1` 完全一致）**：
  `8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa`
- **Signer DN**：`CN=FYT AutoStart, OU=CarUnit, O=FYT, L=Taipei, ST=TW, C=TW`（RSA 2048-bit，APK Signature Scheme v2）

---

## 2. 正式簽章產物與校驗資訊

| 產物 | 路徑 | 大小 | SHA-256 |
|---|---|---|---|
| **正式簽章 Release APK** | `releases/FYT-AutoStart-v1.3.0-beta.2.apk` | `5,000,442` bytes | `49f726dac6931dc8222aa1fd61a76fb15ba890f491f188fe021fc82df6b34071` |
| **校驗檔** | `releases/FYT-AutoStart-v1.3.0-beta.2.apk.sha256` | — | `sha256sum -c` 通過 |

---

## 3. 可重複建置與驗證指令

```bash
cd /data/Antigravity/FYT-AutoStart
export JAVA_HOME=/data/tools/jdk17
export ANDROID_HOME=/data/tools/android-sdk

# 1. 完整單元測試與 Lint（Debug + Release Vital）
./gradlew :app:testDebugUnitTest --rerun-tasks :app:lintDebug :app:lintVitalRelease --no-daemon

# 2. 正式簽章建置 + apksigner 憑證比對 + aapt2 metadata 驗證
./scripts/build-signed-release.sh
```

---

## 4. 本版已通過驗證與待實機驗證項目

- **已通過驗證**：
  - 35/35 單元測試全數通過；`:app:lintDebug` 與 `:app:lintVitalRelease` 均為 0 錯誤。
  - Android 10 (API 29) 實機模擬器（`yuanav_api29_aosp`，官方 `ANDROID_I_WANT_MY_TCG=yes` + SwiftShader）完成 20 張實拍截圖與 3 輪視覺審查修正（淺/深色、800×480、1024×600、1280×720、手機 360dp、彈窗/抽屜/診斷/空清單、fontScale 1.3/2.0），Logcat 零崩潰、零 `WindowLeaked`。
  - Android 10 原生背景清理實測：成功保護 147 項系統套件並實際回收無害背景 App（`com.yuanav.mobile`），App 誠實回報 `REQUEST_SENT_UNVERIFIED`。
  - Android 10 獨立最近任務無障礙服務實測：未見可辨識卡片時安全 Fail-Closed 回報 `UNVERIFIED_ON_PLATFORM`，未盲滑亦未影響既有 Gemini 語音無障礙服務。
  - 正式簽章 `v1.3.0-beta.1`（`versionCode=7`）→ `v1.3.0-beta.2`（`versionCode=8`）實機免解除安裝覆蓋升級驗證通過、啟動零崩潰。
- **尚未實機驗證（交付後待使用者實測）**：
  1. **Samsung Galaxy S25 Ultra（Android 17 / One UI）**：原生受限提示、One UI 最近任務無障礙辨識效果、選用 Shizuku 流程與手機 UI（見 `reports/PHONE-TEST.zh-TW.md`）。
  2. **FYT L6315 / UIS7862 實體車機（Android 10）**：原廠服務保護、冷開機 / ACC 休眠喚醒 4 組各 10 次 Google 相簿對照、Wi-Fi/藍牙/Gemini 方控與橫向 UI（見 `reports/VEHICLE-TEST.zh-TW.md`）。**未經車機實測前不得宣稱 Google 相簿問題已完全修復。**

---

## 5. 回滾方案

- **程式碼層級**：`main` 仍停留在穩定正式版 `v1.2.3`（`cecbca7`），`v1.3.0-beta.1`（`24bbec9`）維持原 tag 與 Release。若需修復可直接於新分支微調並發布 `v1.3.0-beta.3`（`versionCode = 9`）。
- **裝置端回滾**：
  1. 至「設定 → 匯出備份」備份目前 JSON 設定（保留舊版備份尤佳）。
  2. 關閉「接收 Beta 測試版更新」可停止接收後續 Beta 推播（不會強制降級）。
  3. 若需退回 `v1.2.3`（`versionCode = 6`）或 `v1.3.0-beta.1`（`versionCode = 7`），因 Android 不允許低 `versionCode` 直接覆蓋安裝，須先解除安裝 `v1.3.0-beta.2`，再安裝先前版本的正式簽章 APK 並匯入 JSON 備份。

---

## 6. 交付文件索引

- 清理能力研究與平台矩陣：[reports/CLEANUP-CAPABILITY.zh-TW.md](reports/CLEANUP-CAPABILITY.zh-TW.md)
- UI 設計系統與實機視覺驗收報告：[reports/UI-VISUAL-QA.zh-TW.md](reports/UI-VISUAL-QA.zh-TW.md)（截圖目錄：`reports/screenshots/beta.2/`）
- 實作、安全測試與回歸報告：[reports/IMPLEMENTATION.zh-TW.md](reports/IMPLEMENTATION.zh-TW.md)
- 車機實測驗收表（FYT Android 10）：[reports/VEHICLE-TEST.zh-TW.md](reports/VEHICLE-TEST.zh-TW.md)
- 手機實測驗收表（Galaxy S25 Ultra Android 17）：[reports/PHONE-TEST.zh-TW.md](reports/PHONE-TEST.zh-TW.md)
- 簽章建置腳本：[scripts/build-signed-release.sh](scripts/build-signed-release.sh)
