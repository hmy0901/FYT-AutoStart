package com.fyt.autostart;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java data model, serializer, and privacy-safe report generator for the guided
 * "FYT 原廠清理診斷" workflow.
 *
 * <p>Designed to survive process termination: baseline data is persisted immediately so if
 * FYT's OEM one-click cleanup terminates FYT-AutoStart, reopening the app seamlessly resumes
 * Step 2 and records that the diagnostic process PID changed.</p>
 */
public final class FytCleanupDiagnosticSession {
    public static final String SCHEMA_VERSION = "fyt_oem_diag_v1";

    public static final String STAGE_IDLE = "IDLE";
    public static final String STAGE_WAITING_OEM_CLEAN = "WAITING_OEM_CLEAN";
    public static final String STAGE_OEM_CLEAN_DONE = "OEM_CLEAN_DONE";
    public static final String STAGE_WAITING_APP_COMPARE = "WAITING_APP_COMPARE";
    public static final String STAGE_COMPLETED = "COMPLETED";

    public static final class AppObservableState {
        public final String packageName;
        public final boolean installed;
        public final boolean isSystemApp;
        public final boolean flagStopped;

        public AppObservableState(String packageName, boolean installed, boolean isSystemApp, boolean flagStopped) {
            this.packageName = safe(packageName);
            this.installed = installed;
            this.isSystemApp = isSystemApp;
            this.flagStopped = flagStopped;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("pkg", packageName);
            o.put("installed", installed);
            o.put("isSystemApp", isSystemApp);
            o.put("flagStopped", flagStopped);
            return o;
        }

        public static AppObservableState fromJson(JSONObject o) {
            if (o == null) return null;
            return new AppObservableState(
                    o.optString("pkg", ""),
                    o.optBoolean("installed", false),
                    o.optBoolean("isSystemApp", false),
                    o.optBoolean("flagStopped", false));
        }
    }

    public static final class ObservedForegroundEvent {
        public final String packageName;
        public final String eventType;
        public final long offsetMs;

        public ObservedForegroundEvent(String packageName, String eventType, long offsetMs) {
            this.packageName = safe(packageName);
            this.eventType = safe(eventType);
            this.offsetMs = Math.max(0L, offsetMs);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("pkg", packageName);
            o.put("eventType", eventType);
            o.put("offsetMs", offsetMs);
            return o;
        }

        public static ObservedForegroundEvent fromJson(JSONObject o) {
            if (o == null) return null;
            return new ObservedForegroundEvent(
                    o.optString("pkg", ""),
                    o.optString("eventType", ""),
                    o.optLong("offsetMs", 0L));
        }
    }

    public String schemaVersion = SCHEMA_VERSION;
    public String sessionId = "";
    public String stage = STAGE_IDLE;

    // Timestamps (wall clock ms)
    public long startedWallTimeMs = 0L;
    public long oemCompletedWallTimeMs = 0L;
    public long appCompareStartWallTimeMs = 0L;
    public long appCompareEndWallTimeMs = 0L;

    // Device & ROM metadata (sanitized, zero unique IDs)
    public String appVersionName = "";
    public int appVersionCode = 0;
    public String appPackageName = "";
    public String androidRelease = "";
    public int apiLevel = 0;
    public String securityPatch = "";
    public List<String> supportedAbis = new ArrayList<>();
    public String manufacturer = "";
    public String brand = "";
    public String model = "";
    public String device = "";
    public String board = "";
    public String product = "";
    public String hardware = "";
    public String sanitizedBuildFingerprint = "";
    public boolean hasAutomotiveFeature = false;
    public boolean hasSystemSyuMs = false;
    public String fytRomStatus = FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE.name();
    public List<String> homeLaunchers = new ArrayList<>();
    public List<FytOemEnvironmentInspector.OemPackageRecord> oemPackages = new ArrayList<>();

    // App settings & permissions (privacy-safe: no SSIDs, passwords, or search queries)
    public boolean cleanupEnabled = false;
    public String cleanupMode = CleanupMode.AUTO;
    public String cleanupScope = BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS;
    public int cleanupWaitSeconds = BackgroundCleanupPolicy.DEFAULT_WAIT_SECONDS;
    public int launchQueueCount = 0;
    public List<String> launchQueueAppPackages = new ArrayList<>();
    public int excludedPackagesCount = 0;
    public boolean usageAccessGranted = false;
    public boolean recentsA11yEnabled = false;
    public boolean recentsA11yConnected = false;
    public boolean assistA11yEnabled = false;
    public boolean shizukuInstalled = false;
    public boolean shizukuBinderAlive = false;
    public boolean shizukuGranted = false;

    // Selected 2-3 harmless normal test apps (same set reused across OEM & App comparison)
    public List<String> selectedTestPackages = new ArrayList<>();

    // OEM cleanup phase
    public int diagProcessPidBefore = -1;
    public int diagProcessPidAfter = -1;
    public boolean diagAppRestartedDuringOemClean = false;
    public List<AppObservableState> oemBeforeAppStates = new ArrayList<>();
    public List<AppObservableState> oemAfterAppStates = new ArrayList<>();
    public List<ObservedForegroundEvent> oemObservedEvents = new ArrayList<>();
    public String userObservedOemButtonLocation = "";
    public String userObservedOemRecentsOutcome = "";
    public String userObservedOemReopenBehavior = "";

    // Same-condition FYT-AutoStart cleanup comparison phase
    public String appCompareMode = "";
    public String appCompareScope = "";
    public List<AppObservableState> appCompareBeforeStates = new ArrayList<>();
    public List<AppObservableState> appCompareAfterStates = new ArrayList<>();
    public CleanupMode.CleanupResult appCompareCleanupResult = null;
    public String userObservedAppRecentsOutcome = "";

    // Optional read-only, privacy-redacted Recents UI structure snapshot (zero private card text)
    public String recentsUiStructureJson = "";
    // Phase 3: separated Recents A11y health + bounded lifecycle events JSON (backward-compatible)
    public String recentsA11yHealthJson = "";
    // Phase 3: per-card Launcher3 dismiss trial telemetry JSON (backward-compatible)
    public String perCardTrialJson = "";
    // Clarifies non-app launch queue items (volume / media_key / playlist) vs app packages
    public int launchQueueNonAppCount = 0;

    public boolean isInProgress() {
        return STAGE_WAITING_OEM_CLEAN.equals(stage) || STAGE_WAITING_APP_COMPARE.equals(stage);
    }

    public boolean hasExportableData() {
        return (!STAGE_IDLE.equals(stage) && startedWallTimeMs > 0L)
                || (recentsUiStructureJson != null && !recentsUiStructureJson.trim().isEmpty())
                || (perCardTrialJson != null && !perCardTrialJson.trim().isEmpty())
                || (recentsA11yHealthJson != null && !recentsA11yHealthJson.trim().isEmpty());
    }

    public JSONObject toJson() {
        JSONObject root = new JSONObject();
        try {
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("sessionId", safe(sessionId));
            root.put("stage", safe(stage));

            JSONObject times = new JSONObject();
            times.put("startedWallTimeMs", startedWallTimeMs);
            times.put("oemCompletedWallTimeMs", oemCompletedWallTimeMs);
            times.put("appCompareStartWallTimeMs", appCompareStartWallTimeMs);
            times.put("appCompareEndWallTimeMs", appCompareEndWallTimeMs);
            root.put("timestamps", times);

            JSONObject env = new JSONObject();
            env.put("appVersionName", safe(appVersionName));
            env.put("appVersionCode", appVersionCode);
            env.put("appPackageName", safe(appPackageName));
            env.put("androidRelease", safe(androidRelease));
            env.put("apiLevel", apiLevel);
            env.put("securityPatch", safe(securityPatch));
            env.put("supportedAbis", toJsonArray(supportedAbis));
            env.put("manufacturer", safe(manufacturer));
            env.put("brand", safe(brand));
            env.put("model", safe(model));
            env.put("device", safe(device));
            env.put("board", safe(board));
            env.put("product", safe(product));
            env.put("hardware", safe(hardware));
            env.put("sanitizedBuildFingerprint",
                    FytOemEnvironmentInspector.sanitizeBuildFingerprint(sanitizedBuildFingerprint));
            env.put("hasAutomotiveFeature", hasAutomotiveFeature);
            env.put("hasSystemSyuMs", hasSystemSyuMs);
            env.put("fytRomStatus", safe(fytRomStatus));
            env.put("homeLaunchers", toJsonArray(homeLaunchers));

            JSONArray oemArr = new JSONArray();
            int oemLimit = Math.min(oemPackages.size(), 80);
            for (int i = 0; i < oemLimit; i++) {
                FytOemEnvironmentInspector.OemPackageRecord r = oemPackages.get(i);
                JSONObject ro = new JSONObject();
                ro.put("pkg", r.packageName);
                ro.put("versionName", r.versionName);
                ro.put("versionCode", r.versionCode);
                ro.put("isSystemApp", r.isSystemApp);
                ro.put("isPersistent", r.isPersistent);
                oemArr.put(ro);
            }
            env.put("oemPackages", oemArr);
            root.put("deviceEnvironment", env);

            JSONObject appState = new JSONObject();
            appState.put("cleanupEnabled", cleanupEnabled);
            appState.put("cleanupMode", CleanupMode.normalize(cleanupMode));
            appState.put("cleanupScope", BackgroundCleanupPolicy.normalizeScope(cleanupScope));
            appState.put("cleanupWaitSeconds", cleanupWaitSeconds);
            appState.put("launchQueueCount", launchQueueCount);
            appState.put("launchQueueNonAppCount", launchQueueNonAppCount);
            appState.put("launchQueueAppPackages", toJsonArray(launchQueueAppPackages));
            appState.put("excludedPackagesCount", excludedPackagesCount);
            appState.put("usageAccessGranted", usageAccessGranted);
            appState.put("recentsA11yEnabled", recentsA11yEnabled);
            appState.put("recentsA11yConnected", recentsA11yConnected);
            appState.put("assistA11yEnabled", assistA11yEnabled);
            appState.put("shizukuInstalled", shizukuInstalled);
            appState.put("shizukuBinderAlive", shizukuBinderAlive);
            appState.put("shizukuGranted", shizukuGranted);
            root.put("appConfiguration", appState);

            root.put("selectedTestPackages", toJsonArray(selectedTestPackages));

            JSONObject oemPhase = new JSONObject();
            oemPhase.put("diagProcessPidBefore", diagProcessPidBefore);
            oemPhase.put("diagProcessPidAfter", diagProcessPidAfter);
            oemPhase.put("diagAppRestartedDuringOemClean", diagAppRestartedDuringOemClean);
            oemPhase.put("beforeAppStates", appStatesToJson(oemBeforeAppStates));
            oemPhase.put("afterAppStates", appStatesToJson(oemAfterAppStates));
            JSONArray evArr = new JSONArray();
            int evLimit = Math.min(oemObservedEvents.size(), 80);
            for (int i = 0; i < evLimit; i++) {
                evArr.put(oemObservedEvents.get(i).toJson());
            }
            oemPhase.put("observedUsageEvents", evArr);
            JSONObject userObs = new JSONObject();
            userObs.put("oemButtonLocation", safe(userObservedOemButtonLocation));
            userObs.put("oemRecentsOutcome", safe(userObservedOemRecentsOutcome));
            userObs.put("oemReopenBehavior", safe(userObservedOemReopenBehavior));
            oemPhase.put("userObserved", userObs);
            root.put("oemCleanupPhase", oemPhase);

            JSONObject appCompare = new JSONObject();
            appCompare.put("mode", safe(appCompareMode));
            appCompare.put("scope", safe(appCompareScope));
            appCompare.put("beforeAppStates", appStatesToJson(appCompareBeforeStates));
            appCompare.put("afterAppStates", appStatesToJson(appCompareAfterStates));
            if (appCompareCleanupResult != null) {
                appCompare.put("cleanupResult", appCompareCleanupResult.toJson());
            }
            appCompare.put("userObservedRecentsOutcome", safe(userObservedAppRecentsOutcome));
            root.put("appCleanupComparisonPhase", appCompare);

            if (recentsUiStructureJson != null && !recentsUiStructureJson.trim().isEmpty()) {
                try {
                    root.put("recentsUiStructureSnapshot", new JSONObject(recentsUiStructureJson));
                } catch (JSONException ignored) {
                }
            }
            if (recentsA11yHealthJson != null && !recentsA11yHealthJson.trim().isEmpty()) {
                try {
                    root.put("recentsAccessibilityLifecycle", new JSONObject(recentsA11yHealthJson));
                } catch (JSONException ignored) {
                }
            }
            if (perCardTrialJson != null && !perCardTrialJson.trim().isEmpty()) {
                try {
                    root.put("perCardDismissTrial", new JSONObject(perCardTrialJson));
                } catch (JSONException ignored) {
                }
            }
        } catch (JSONException ignored) {
        }
        return root;
    }

    public static FytCleanupDiagnosticSession fromJson(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(jsonStr);
            FytCleanupDiagnosticSession s = new FytCleanupDiagnosticSession();
            s.schemaVersion = root.optString("schemaVersion", SCHEMA_VERSION);
            s.sessionId = root.optString("sessionId", "");
            s.stage = root.optString("stage", STAGE_IDLE);

            JSONObject times = root.optJSONObject("timestamps");
            if (times != null) {
                s.startedWallTimeMs = times.optLong("startedWallTimeMs", 0L);
                s.oemCompletedWallTimeMs = times.optLong("oemCompletedWallTimeMs", 0L);
                s.appCompareStartWallTimeMs = times.optLong("appCompareStartWallTimeMs", 0L);
                s.appCompareEndWallTimeMs = times.optLong("appCompareEndWallTimeMs", 0L);
            }

            JSONObject env = root.optJSONObject("deviceEnvironment");
            if (env != null) {
                s.appVersionName = env.optString("appVersionName", "");
                s.appVersionCode = env.optInt("appVersionCode", 0);
                s.appPackageName = env.optString("appPackageName", "");
                s.androidRelease = env.optString("androidRelease", "");
                s.apiLevel = env.optInt("apiLevel", 0);
                s.securityPatch = env.optString("securityPatch", "");
                s.supportedAbis = fromJsonStringArray(env.optJSONArray("supportedAbis"));
                s.manufacturer = env.optString("manufacturer", "");
                s.brand = env.optString("brand", "");
                s.model = env.optString("model", "");
                s.device = env.optString("device", "");
                s.board = env.optString("board", "");
                s.product = env.optString("product", "");
                s.hardware = env.optString("hardware", "");
                s.sanitizedBuildFingerprint = FytOemEnvironmentInspector.sanitizeBuildFingerprint(
                        env.optString("sanitizedBuildFingerprint", ""));
                s.hasAutomotiveFeature = env.optBoolean("hasAutomotiveFeature", false);
                s.hasSystemSyuMs = env.optBoolean("hasSystemSyuMs", false);
                s.fytRomStatus = env.optString("fytRomStatus",
                        FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE.name());
                s.homeLaunchers = fromJsonStringArray(env.optJSONArray("homeLaunchers"));
                JSONArray oemArr = env.optJSONArray("oemPackages");
                if (oemArr != null) {
                    for (int i = 0; i < oemArr.length(); i++) {
                        JSONObject ro = oemArr.optJSONObject(i);
                        if (ro == null) continue;
                        s.oemPackages.add(new FytOemEnvironmentInspector.OemPackageRecord(
                                ro.optString("pkg", ""),
                                ro.optString("versionName", ""),
                                ro.optLong("versionCode", 0L),
                                ro.optBoolean("isSystemApp", false),
                                ro.optBoolean("isPersistent", false)));
                    }
                }
            }

            JSONObject appState = root.optJSONObject("appConfiguration");
            if (appState != null) {
                s.cleanupEnabled = appState.optBoolean("cleanupEnabled", false);
                s.cleanupMode = CleanupMode.normalize(appState.optString("cleanupMode", CleanupMode.AUTO));
                s.cleanupScope = BackgroundCleanupPolicy.normalizeScope(
                        appState.optString("cleanupScope", BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS));
                s.cleanupWaitSeconds = appState.optInt("cleanupWaitSeconds",
                        BackgroundCleanupPolicy.DEFAULT_WAIT_SECONDS);
                s.launchQueueCount = appState.optInt("launchQueueCount", 0);
                s.launchQueueNonAppCount = appState.optInt("launchQueueNonAppCount", 0);
                s.launchQueueAppPackages = fromJsonStringArray(appState.optJSONArray("launchQueueAppPackages"));
                s.excludedPackagesCount = appState.optInt("excludedPackagesCount", 0);
                s.usageAccessGranted = appState.optBoolean("usageAccessGranted", false);
                s.recentsA11yEnabled = appState.optBoolean("recentsA11yEnabled", false);
                s.recentsA11yConnected = appState.optBoolean("recentsA11yConnected", false);
                s.assistA11yEnabled = appState.optBoolean("assistA11yEnabled", false);
                s.shizukuInstalled = appState.optBoolean("shizukuInstalled", false);
                s.shizukuBinderAlive = appState.optBoolean("shizukuBinderAlive", false);
                s.shizukuGranted = appState.optBoolean("shizukuGranted", false);
            }

            s.selectedTestPackages = fromJsonStringArray(root.optJSONArray("selectedTestPackages"));

            JSONObject oemPhase = root.optJSONObject("oemCleanupPhase");
            if (oemPhase != null) {
                s.diagProcessPidBefore = oemPhase.optInt("diagProcessPidBefore", -1);
                s.diagProcessPidAfter = oemPhase.optInt("diagProcessPidAfter", -1);
                s.diagAppRestartedDuringOemClean = oemPhase.optBoolean("diagAppRestartedDuringOemClean", false);
                s.oemBeforeAppStates = appStatesFromJson(oemPhase.optJSONArray("beforeAppStates"));
                s.oemAfterAppStates = appStatesFromJson(oemPhase.optJSONArray("afterAppStates"));
                JSONArray evArr = oemPhase.optJSONArray("observedUsageEvents");
                if (evArr != null) {
                    for (int i = 0; i < evArr.length(); i++) {
                        ObservedForegroundEvent ev = ObservedForegroundEvent.fromJson(evArr.optJSONObject(i));
                        if (ev != null) s.oemObservedEvents.add(ev);
                    }
                }
                JSONObject userObs = oemPhase.optJSONObject("userObserved");
                if (userObs != null) {
                    s.userObservedOemButtonLocation = userObs.optString("oemButtonLocation", "");
                    s.userObservedOemRecentsOutcome = userObs.optString("oemRecentsOutcome", "");
                    s.userObservedOemReopenBehavior = userObs.optString("oemReopenBehavior", "");
                }
            }

            JSONObject appCompare = root.optJSONObject("appCleanupComparisonPhase");
            if (appCompare != null) {
                s.appCompareMode = appCompare.optString("mode", "");
                s.appCompareScope = appCompare.optString("scope", "");
                s.appCompareBeforeStates = appStatesFromJson(appCompare.optJSONArray("beforeAppStates"));
                s.appCompareAfterStates = appStatesFromJson(appCompare.optJSONArray("afterAppStates"));
                JSONObject resObj = appCompare.optJSONObject("cleanupResult");
                if (resObj != null) {
                    s.appCompareCleanupResult = CleanupMode.CleanupResult.fromJson(resObj.toString());
                }
                s.userObservedAppRecentsOutcome = appCompare.optString("userObservedRecentsOutcome", "");
            }

            JSONObject structSnap = root.optJSONObject("recentsUiStructureSnapshot");
            if (structSnap != null) {
                s.recentsUiStructureJson = structSnap.toString();
            }
            JSONObject a11yLife = root.optJSONObject("recentsAccessibilityLifecycle");
            if (a11yLife != null) {
                s.recentsA11yHealthJson = a11yLife.toString();
            }
            JSONObject perCard = root.optJSONObject("perCardDismissTrial");
            if (perCard != null) {
                s.perCardTrialJson = perCard.toString();
            }
            return s;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Produces a clear Traditional Chinese human-readable diagnostic summary without PII.
     */
    public String toReadableSummary() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        sb.append("========================================\n");
        sb.append("FYT 原廠清理診斷報告（").append(SCHEMA_VERSION).append("）\n");
        sb.append("========================================\n");
        sb.append("會話編號：").append(safe(sessionId)).append('\n');
        sb.append("目前階段：").append(getStageLabel(stage)).append('\n');
        if (startedWallTimeMs > 0L) {
            sb.append("開始時間：").append(sdf.format(new Date(startedWallTimeMs))).append('\n');
        }
        if (oemCompletedWallTimeMs > 0L) {
            sb.append("完成原廠清理時間：").append(sdf.format(new Date(oemCompletedWallTimeMs))).append('\n');
        }
        sb.append('\n');

        sb.append("【1. 裝置與 ROM 環境（已去除裝置唯一識別）】\n");
        sb.append("- App 版本：").append(safe(appVersionName))
                .append(" (versionCode=").append(appVersionCode)
                .append(", pkg=").append(safe(appPackageName)).append(")\n");
        sb.append("- Android：").append(safe(androidRelease))
                .append(" (API ").append(apiLevel)
                .append(", patch=").append(safe(securityPatch)).append(")\n");
        sb.append("- 硬體／型號：").append(safe(brand)).append(" / ").append(safe(model))
                .append(" (device=").append(safe(device))
                .append(", board=").append(safe(board))
                .append(", hw=").append(safe(hardware)).append(")\n");
        sb.append("- ABI：").append(join(supportedAbis, ", ")).append('\n');
        sb.append("- Fingerprint（去識別）：").append(safe(sanitizedBuildFingerprint)).append('\n');
        sb.append("- FYT 偵測狀態：").append(safe(fytRomStatus))
                .append(" (automotive=").append(hasAutomotiveFeature)
                .append(", system_syu_ms=").append(hasSystemSyuMs).append(")\n");
        sb.append("- Home 桌面：").append(homeLaunchers.isEmpty() ? "（無）" : join(homeLaunchers, ", ")).append('\n');
        sb.append("- 偵測之系統／OEM 套件數：").append(oemPackages.size()).append('\n');
        for (FytOemEnvironmentInspector.OemPackageRecord r : oemPackages) {
            sb.append("    * ").append(r.packageName)
                    .append(" v").append(r.versionName)
                    .append(" (code=").append(r.versionCode)
                    .append(", sys=").append(r.isSystemApp)
                    .append(", persistent=").append(r.isPersistent).append(")\n");
        }
        sb.append('\n');

        sb.append("【2. FYT-AutoStart 設定與授權狀態】\n");
        sb.append("- 清理開關：").append(cleanupEnabled)
                .append("｜模式：").append(cleanupMode)
                .append("｜範圍：").append(cleanupScope)
                .append("｜等待：").append(cleanupWaitSeconds).append("s\n");
        sb.append("- 啟動清單項目數：").append(launchQueueCount)
                .append("｜排除數：").append(excludedPackagesCount).append('\n');
        sb.append("- 權限狀態：UsageAccess=").append(usageAccessGranted)
                .append(", RecentsA11y=").append(recentsA11yEnabled).append("/").append(recentsA11yConnected)
                .append(", GeminiA11y=").append(assistA11yEnabled)
                .append(", Shizuku=").append(shizukuInstalled).append("/").append(shizukuBinderAlive)
                .append("/").append(shizukuGranted).append("\n\n");

        sb.append("【3. 測試組 A：FYT 原廠一鍵清理前後觀測】\n");
        sb.append("- 選定無害測試 App：")
                .append(selectedTestPackages.isEmpty() ? "（未選擇）" : join(selectedTestPackages, ", "))
                .append('\n');
        sb.append("- 診斷自身 PID 變化：前=").append(diagProcessPidBefore)
                .append(" → 後=").append(diagProcessPidAfter)
                .append(diagAppRestartedDuringOemClean
                        ? "（★ 原廠清理曾終止本 App 程序，重開後已自動接續前測紀錄）\n"
                        : "（程序存活未重啟）\n");
        appendAppStateComparison(sb, oemBeforeAppStates, oemAfterAppStates);
        sb.append("- 系統可觀測前景切換事件（僅 Usage Access 授權時，僅含套件與事件型別）：\n");
        if (!usageAccessGranted) {
            sb.append("    （未授權使用情況存取，無法在 App 內觀測原廠清理按鈕所屬前景套件）\n");
        } else if (oemObservedEvents.isEmpty()) {
            sb.append("    （此時間窗內未觀測到外部前景切換事件）\n");
        } else {
            for (ObservedForegroundEvent ev : oemObservedEvents) {
                sb.append("    * +").append(ev.offsetMs).append("ms ")
                        .append(ev.eventType).append(" : ").append(ev.packageName).append('\n');
            }
        }
        sb.append("- 使用者實機目視紀錄（標記為 userObserved）：\n");
        sb.append("    * 原廠清理按鈕位置：").append(orUnknown(userObservedOemButtonLocation)).append('\n');
        sb.append("    * 清理後最近任務卡片（RECENTS）：").append(orUnknown(userObservedOemRecentsOutcome)).append('\n');
        sb.append("    * 重開測試 App 表現（PROCESS 線索）：").append(orUnknown(userObservedOemReopenBehavior)).append("\n\n");

        sb.append("【4. 測試組 B：相同測試 App 之 FYT-AutoStart 清理對照】\n");
        if (appCompareCleanupResult == null) {
            sb.append("- 尚未執行同條件 App 清理對照\n");
        } else {
            sb.append("- 測試模式：").append(appCompareMode).append("｜範圍：").append(appCompareScope).append('\n');
            sb.append("- 結果摘要：").append(appCompareCleanupResult.toCompactSummary()).append('\n');
            sb.append("- 證據說明：").append(appCompareCleanupResult.beforeAfterEvidence).append('\n');
            appendAppStateComparison(sb, appCompareBeforeStates, appCompareAfterStates);
            sb.append("- 使用者目視卡片結果（RECENTS）：").append(orUnknown(userObservedAppRecentsOutcome)).append('\n');
        }
        sb.append('\n');
        sb.append("【5. 最近任務介面結構掃描（唯讀去識別，不含私人畫面內容）】\n");
        if (recentsUiStructureJson == null || recentsUiStructureJson.trim().isEmpty()) {
            sb.append("- 尚未掃描（可於安全停車並開啟獨立最近任務無障礙後一鍵掃描）\n");
        } else {
            try {
                JSONObject st = new JSONObject(recentsUiStructureJson);
                sb.append("- 掃描狀態：").append(st.optString("status", "UNKNOWN"))
                        .append("｜Profile：").append(st.optString("profileId", "N/A"))
                        .append("｜Recents 宿主：").append(st.optString("recentsHostPackage", "<none>"))
                        .append("｜活躍視窗：").append(st.optString("activeWindowPackage", "<none>"))
                        .append("｜結構節點數：").append(st.optInt("nodeCount", 0))
                        .append(st.optBoolean("nodesTruncated", false) ? "（已截斷）" : "").append('\n');
            } catch (JSONException e) {
                sb.append("- 已保存結構快照\n");
            }
        }
        sb.append('\n');
        sb.append("【6. 獨立最近任務無障礙生命週期與逐卡試驗紀錄（Phase 3）】\n");
        if (recentsA11yHealthJson != null && !recentsA11yHealthJson.trim().isEmpty()) {
            try {
                JSONObject ah = new JSONObject(recentsA11yHealthJson);
                JSONObject cur = ah.optJSONObject("currentHealth");
                if (cur != null) {
                    sb.append("- 無障礙授權：").append(cur.optString("authorization", "UNKNOWN"))
                            .append("｜服務連線：").append(cur.optString("connection", "UNKNOWN"))
                            .append("｜會話：").append(cur.optString("session", "IDLE"))
                            .append("｜gen=").append(cur.optLong("serviceGeneration", 0L))
                            .append("｜ownPid=").append(cur.optInt("ownPid", -1)).append('\n');
                }
                JSONArray evs = ah.optJSONArray("lifecycleEvents");
                sb.append("- 生命週期事件紀錄數：").append(evs != null ? evs.length() : 0).append('\n');
            } catch (JSONException ignored) {
            }
        } else {
            sb.append("- 無障礙生命週期紀錄：尚未擷取\n");
        }
        if (perCardTrialJson != null && !perCardTrialJson.trim().isEmpty()) {
            try {
                JSONObject pt = new JSONObject(perCardTrialJson);
                sb.append("- 逐卡試驗會話：").append(pt.optString("sessionId", ""))
                        .append("｜Profile=").append(pt.optString("profileId", ""))
                        .append("｜停妥確認=").append(pt.optBoolean("parkedSafetyConfirmed", false))
                        .append("｜嘗試=").append(pt.optInt("attemptedCount", 0))
                        .append("｜任務移除確認=").append(pt.optInt("confirmedTaskRemovedCount", 0))
                        .append("｜stopped轉變=").append(pt.optInt("confirmedStoppedFlagCount", 0))
                        .append("｜未驗證=").append(pt.optInt("unverifiedCount", 0))
                        .append("｜自身PID=").append(pt.optInt("ownPidBefore", -1))
                        .append("->").append(pt.optInt("ownPidAfter", -1)).append('\n');
            } catch (JSONException ignored) {
            }
        } else {
            sb.append("- 逐卡試驗：尚未執行\n");
        }
        sb.append('\n');
        sb.append("※ 隱私聲明：本報告不含螢幕截圖內容、帳密、通知內容、Wi-Fi SSID/密碼、導航目的地或個人照片。\n");
        return sb.toString();
    }

    private static void appendAppStateComparison(
            StringBuilder sb, List<AppObservableState> before, List<AppObservableState> after) {
        if (before.isEmpty() && after.isEmpty()) {
            sb.append("- 測試 App 狀態（FLAG_STOPPED 合法公開旗標）：無紀錄\n");
            return;
        }
        Map<String, AppObservableState> beforeMap = new LinkedHashMap<>();
        for (AppObservableState st : before) beforeMap.put(st.packageName, st);
        Map<String, AppObservableState> afterMap = new LinkedHashMap<>();
        for (AppObservableState st : after) afterMap.put(st.packageName, st);

        sb.append("- 測試 App 合法可觀測狀態（ApplicationInfo.FLAG_STOPPED 前→後）：\n");
        for (String pkg : beforeMap.keySet()) {
            AppObservableState b = beforeMap.get(pkg);
            AppObservableState a = afterMap.get(pkg);
            sb.append("    * ").append(pkg)
                    .append(" : 前 stopped=").append(b != null && b.flagStopped)
                    .append(" → 後 stopped=").append(a != null ? String.valueOf(a.flagStopped) : "尚未記錄");
            if (b != null && a != null && !b.flagStopped && a.flagStopped) {
                sb.append("  [偵測進入 FORCE_STOPPED 旗標]");
            }
            sb.append('\n');
        }
    }

    public static String getStageLabel(String stage) {
        if (STAGE_WAITING_OEM_CLEAN.equals(stage)) return "等待完成原廠清理（已保存前測）";
        if (STAGE_OEM_CLEAN_DONE.equals(stage)) return "已完成原廠清理前後紀錄（可匯出或進行 App 對照）";
        if (STAGE_WAITING_APP_COMPARE.equals(stage)) return "等待完成 FYT-AutoStart 同條件對照";
        if (STAGE_COMPLETED.equals(stage)) return "已完成原廠與 App 雙組對照（可檢視並匯出）";
        return "尚未開始";
    }

    private static JSONArray toJsonArray(List<String> list) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (String s : list) {
                if (s != null) arr.put(s);
            }
        }
        return arr;
    }

    private static List<String> fromJsonStringArray(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "").trim();
                if (!v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    private static JSONArray appStatesToJson(List<AppObservableState> list) throws JSONException {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (AppObservableState st : list) {
                if (st != null) arr.put(st.toJson());
            }
        }
        return arr;
    }

    private static List<AppObservableState> appStatesFromJson(JSONArray arr) {
        List<AppObservableState> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                AppObservableState st = AppObservableState.fromJson(arr.optJSONObject(i));
                if (st != null) out.add(st);
            }
        }
        return out;
    }

    private static String join(List<String> list, String sep) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String orUnknown(String s) {
        return (s == null || s.trim().isEmpty()) ? "未填寫／未知" : s.trim();
    }
}
