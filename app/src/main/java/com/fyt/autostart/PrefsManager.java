package com.fyt.autostart;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class PrefsManager {
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_LAUNCH_QUEUE = "launch_queue_json";
    private static final String KEY_AUTO_START_ENABLED = "auto_start_enabled";
    private static final String KEY_RETURN_HOME_ENABLED = "return_home_enabled";

    // UI Theme (v1.3.0-beta.2)
    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";
    private static final String KEY_THEME_MODE = "ui_theme_mode";

    // Pre-launch Background Cleanup (v1.3.0-beta.1 & beta.2)
    private static final String KEY_PRE_LAUNCH_CLEANUP_ENABLED = "pre_launch_cleanup_enabled";
    private static final String KEY_PRE_LAUNCH_CLEANUP_MODE = "pre_launch_cleanup_mode";
    private static final String KEY_PRE_LAUNCH_CLEANUP_SCOPE = "pre_launch_cleanup_scope";
    private static final String KEY_PRE_LAUNCH_CLEANUP_WAIT_SEC = "pre_launch_cleanup_wait_sec";
    private static final String KEY_CLEANUP_EXCLUDED_PACKAGES = "cleanup_excluded_packages_json";
    private static final String KEY_SHIZUKU_FORCE_STOP_ENABLED = "shizuku_force_stop_enabled";
    private static final String KEY_SHIZUKU_FORCE_STOP_CONSENTED = "shizuku_force_stop_consented_json";
    private static final String KEY_LAST_CLEANUP_RESULT = "last_cleanup_result_json";

    // Launch Reliability (v1.3.0)
    private static final String KEY_AUTO_RETRY_FAILED_LAUNCH = "auto_retry_failed_launch";
    private static final String KEY_DIAGNOSTIC_LOGS = "launch_diagnostic_logs_json";
    private static final int MAX_DIAGNOSTIC_LOGS = 120;

    // Wi-Fi Guard
    private static final String KEY_WIFI_GUARD_ENABLED = "wifi_guard_enabled";
    private static final String KEY_WIFI_BOOT_CONNECT_ENABLED = "wifi_boot_connect_enabled";
    private static final String KEY_WIFI_SSID_LIST = "wifi_ssid_list_json";

    // Bluetooth Reconnect
    private static final String KEY_BT_AUTO_RECONNECT = "bt_auto_reconnect_enabled";
    private static final String KEY_BT_TARGET_ADDRESS = "bt_target_address";
    private static final String KEY_BT_TARGET_NAME = "bt_target_name";

    // Gemini Voice
    private static final String KEY_GEMINI_DIRECT_VOICE = "gemini_direct_voice_mode";

    // OTA Update
    private static final String KEY_AUTO_CHECK_UPDATE = "ota_auto_check_enabled";
    private static final String KEY_AUTO_DOWNLOAD_INSTALL = "ota_auto_download_install";
    private static final String KEY_INCLUDE_BETA_UPDATES = "ota_include_beta";

    public static final int CURRENT_BACKUP_FORMAT_VERSION = 3;

    // Default values exposed as constants for deterministic testing
    public static final String DEFAULT_THEME_MODE = THEME_SYSTEM;
    public static final boolean DEFAULT_AUTO_START_ENABLED = true;
    public static final boolean DEFAULT_RETURN_HOME_ENABLED = true;
    public static final boolean DEFAULT_PRE_LAUNCH_CLEANUP_ENABLED = false;
    public static final String DEFAULT_PRE_LAUNCH_CLEANUP_MODE = CleanupMode.AUTO;
    public static final String DEFAULT_PRE_LAUNCH_CLEANUP_SCOPE = BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS;
    public static final int DEFAULT_PRE_LAUNCH_CLEANUP_WAIT_SEC = BackgroundCleanupPolicy.DEFAULT_WAIT_SECONDS;
    public static final boolean DEFAULT_SHIZUKU_FORCE_STOP_ENABLED = false;
    public static final boolean DEFAULT_AUTO_RETRY_FAILED_LAUNCH = false;
    public static final boolean DEFAULT_WIFI_GUARD_ENABLED = false;
    public static final boolean DEFAULT_WIFI_BOOT_CONNECT_ENABLED = true;
    public static final boolean DEFAULT_BT_AUTO_RECONNECT = false;
    public static final boolean DEFAULT_GEMINI_DIRECT_VOICE = true;
    public static final boolean DEFAULT_AUTO_CHECK_UPDATE = true;
    public static final boolean DEFAULT_AUTO_DOWNLOAD_INSTALL = false;
    public static final boolean DEFAULT_INCLUDE_BETA_UPDATES = false;

    private PrefsManager() {}

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String normalizeThemeMode(String raw) {
        if (THEME_LIGHT.equals(raw)) return THEME_LIGHT;
        if (THEME_DARK.equals(raw)) return THEME_DARK;
        return THEME_SYSTEM;
    }

    public static String getThemeMode(Context context) {
        return normalizeThemeMode(getPrefs(context).getString(KEY_THEME_MODE, DEFAULT_THEME_MODE));
    }

    public static void setThemeMode(Context context, String mode) {
        getPrefs(context).edit().putString(KEY_THEME_MODE, normalizeThemeMode(mode)).apply();
    }

    public static boolean isAutoStartEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_START_ENABLED, DEFAULT_AUTO_START_ENABLED);
    }

    public static void setAutoStartEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_START_ENABLED, enabled).apply();
    }

    public static boolean isReturnHomeEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_RETURN_HOME_ENABLED, DEFAULT_RETURN_HOME_ENABLED);
    }

    public static void setReturnHomeEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_RETURN_HOME_ENABLED, enabled).apply();
    }

    public static boolean isPreLaunchCleanupEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_PRE_LAUNCH_CLEANUP_ENABLED, DEFAULT_PRE_LAUNCH_CLEANUP_ENABLED);
    }

    public static void setPreLaunchCleanupEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_PRE_LAUNCH_CLEANUP_ENABLED, enabled).apply();
    }

    public static String getPreLaunchCleanupMode(Context context) {
        return CleanupMode.normalize(
                getPrefs(context).getString(KEY_PRE_LAUNCH_CLEANUP_MODE, DEFAULT_PRE_LAUNCH_CLEANUP_MODE));
    }

    public static void setPreLaunchCleanupMode(Context context, String mode) {
        getPrefs(context).edit()
                .putString(KEY_PRE_LAUNCH_CLEANUP_MODE, CleanupMode.normalize(mode))
                .apply();
    }

    public static String getPreLaunchCleanupScope(Context context) {
        String raw = getPrefs(context).getString(KEY_PRE_LAUNCH_CLEANUP_SCOPE, DEFAULT_PRE_LAUNCH_CLEANUP_SCOPE);
        return BackgroundCleanupPolicy.normalizeScope(raw);
    }

    public static void setPreLaunchCleanupScope(Context context, String scope) {
        getPrefs(context).edit()
                .putString(KEY_PRE_LAUNCH_CLEANUP_SCOPE, BackgroundCleanupPolicy.normalizeScope(scope))
                .apply();
    }

    public static int getPreLaunchCleanupWaitSeconds(Context context) {
        int raw = getPrefs(context).getInt(KEY_PRE_LAUNCH_CLEANUP_WAIT_SEC, DEFAULT_PRE_LAUNCH_CLEANUP_WAIT_SEC);
        return BackgroundCleanupPolicy.normalizeWaitSeconds(raw);
    }

    public static void setPreLaunchCleanupWaitSeconds(Context context, int seconds) {
        getPrefs(context).edit()
                .putInt(KEY_PRE_LAUNCH_CLEANUP_WAIT_SEC, BackgroundCleanupPolicy.normalizeWaitSeconds(seconds))
                .apply();
    }

    public static Set<String> getCleanupExcludedPackages(Context context) {
        return readStringSetJson(getPrefs(context).getString(KEY_CLEANUP_EXCLUDED_PACKAGES, "[]"));
    }

    public static void saveCleanupExcludedPackages(Context context, Set<String> packages) {
        getPrefs(context).edit()
                .putString(KEY_CLEANUP_EXCLUDED_PACKAGES, writeStringSetJson(packages).toString())
                .apply();
    }

    public static boolean isShizukuForceStopEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_SHIZUKU_FORCE_STOP_ENABLED, DEFAULT_SHIZUKU_FORCE_STOP_ENABLED);
    }

    public static void setShizukuForceStopEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_SHIZUKU_FORCE_STOP_ENABLED, enabled).apply();
    }

    public static Set<String> getShizukuForceStopConsentedPackages(Context context) {
        return readStringSetJson(getPrefs(context).getString(KEY_SHIZUKU_FORCE_STOP_CONSENTED, "[]"));
    }

    public static void saveShizukuForceStopConsentedPackages(Context context, Set<String> packages) {
        getPrefs(context).edit()
                .putString(KEY_SHIZUKU_FORCE_STOP_CONSENTED, writeStringSetJson(packages).toString())
                .apply();
    }

    public static void saveLastCleanupResult(Context context, CleanupMode.CleanupResult result) {
        if (context == null || result == null) return;
        getPrefs(context).edit()
                .putString(KEY_LAST_CLEANUP_RESULT, result.toJson().toString())
                .apply();
    }

    public static CleanupMode.CleanupResult getLastCleanupResult(Context context) {
        if (context == null) return null;
        return CleanupMode.CleanupResult.fromJson(getPrefs(context).getString(KEY_LAST_CLEANUP_RESULT, ""));
    }

    public static void clearLastCleanupResult(Context context) {
        if (context == null) return;
        getPrefs(context).edit().remove(KEY_LAST_CLEANUP_RESULT).apply();
    }

    public static boolean isAutoRetryFailedLaunchEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_RETRY_FAILED_LAUNCH, DEFAULT_AUTO_RETRY_FAILED_LAUNCH);
    }

    public static void setAutoRetryFailedLaunchEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_RETRY_FAILED_LAUNCH, enabled).apply();
    }

    public static boolean isWifiGuardEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_WIFI_GUARD_ENABLED, DEFAULT_WIFI_GUARD_ENABLED);
    }

    public static void setWifiGuardEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_WIFI_GUARD_ENABLED, enabled).apply();
    }

    public static boolean isWifiBootConnectEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, DEFAULT_WIFI_BOOT_CONNECT_ENABLED);
    }

    public static void setWifiBootConnectEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, enabled).apply();
    }

    public static List<String> getWifiSsidList(Context context) {
        List<String> list = new ArrayList<>();
        String json = getPrefs(context).getString(KEY_WIFI_SSID_LIST, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String ssid = array.optString(i, "").trim();
                if (!ssid.isEmpty()) {
                    list.add(ssid);
                }
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public static void saveWifiSsidList(Context context, List<String> ssids) {
        JSONArray array = new JSONArray();
        for (String s : ssids) {
            if (s != null && !s.trim().isEmpty()) {
                array.put(s.trim());
            }
        }
        getPrefs(context).edit().putString(KEY_WIFI_SSID_LIST, array.toString()).apply();
    }

    public static boolean isBluetoothAutoReconnectEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_BT_AUTO_RECONNECT, DEFAULT_BT_AUTO_RECONNECT);
    }

    public static void setBluetoothAutoReconnectEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_BT_AUTO_RECONNECT, enabled).apply();
    }

    public static String getBluetoothTargetAddress(Context context) {
        return getPrefs(context).getString(KEY_BT_TARGET_ADDRESS, "");
    }

    public static void setBluetoothTargetAddress(Context context, String address) {
        getPrefs(context).edit().putString(KEY_BT_TARGET_ADDRESS, address == null ? "" : address).apply();
    }

    public static String getBluetoothTargetName(Context context) {
        return getPrefs(context).getString(KEY_BT_TARGET_NAME, "");
    }

    public static void setBluetoothTargetName(Context context, String name) {
        getPrefs(context).edit().putString(KEY_BT_TARGET_NAME, name == null ? "" : name).apply();
    }

    public static boolean isGeminiDirectVoiceMode(Context context) {
        return getPrefs(context).getBoolean(KEY_GEMINI_DIRECT_VOICE, DEFAULT_GEMINI_DIRECT_VOICE);
    }

    public static void setGeminiDirectVoiceMode(Context context, boolean direct) {
        getPrefs(context).edit().putBoolean(KEY_GEMINI_DIRECT_VOICE, direct).apply();
    }

    public static boolean isAutoCheckUpdateEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_CHECK_UPDATE, DEFAULT_AUTO_CHECK_UPDATE);
    }

    public static void setAutoCheckUpdateEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_CHECK_UPDATE, enabled).apply();
    }

    public static boolean isAutoDownloadInstallEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_DOWNLOAD_INSTALL, DEFAULT_AUTO_DOWNLOAD_INSTALL);
    }

    public static void setAutoDownloadInstallEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_DOWNLOAD_INSTALL, enabled).apply();
    }

    public static boolean isIncludeBetaUpdatesEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_INCLUDE_BETA_UPDATES, DEFAULT_INCLUDE_BETA_UPDATES);
    }

    public static void setIncludeBetaUpdatesEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_INCLUDE_BETA_UPDATES, enabled).apply();
    }

    public static List<LaunchItem> getLaunchQueue(Context context) {
        return parseLaunchQueueJson(getPrefs(context).getString(KEY_LAUNCH_QUEUE, "[]"));
    }

    public static void saveLaunchQueue(Context context, List<LaunchItem> items) {
        getPrefs(context).edit().putString(KEY_LAUNCH_QUEUE, serializeLaunchQueue(items).toString()).apply();
    }

    public static synchronized void appendDiagnosticLog(Context context, String line) {
        if (context == null || line == null || line.trim().isEmpty()) return;
        List<String> logs = getDiagnosticLogs(context);
        logs.add(line);
        while (logs.size() > MAX_DIAGNOSTIC_LOGS) {
            logs.remove(0);
        }
        JSONArray arr = new JSONArray();
        for (String entry : logs) {
            arr.put(entry);
        }
        getPrefs(context).edit().putString(KEY_DIAGNOSTIC_LOGS, arr.toString()).apply();
    }

    public static synchronized List<String> getDiagnosticLogs(Context context) {
        List<String> logs = new ArrayList<>();
        if (context == null) return logs;
        String json = getPrefs(context).getString(KEY_DIAGNOSTIC_LOGS, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                String entry = arr.optString(i, "");
                if (!entry.isEmpty()) {
                    logs.add(entry);
                }
            }
        } catch (JSONException ignored) {
        }
        return logs;
    }

    public static synchronized void clearDiagnosticLogs(Context context) {
        if (context == null) return;
        getPrefs(context).edit().putString(KEY_DIAGNOSTIC_LOGS, "[]").apply();
    }

    /**
     * Exports privacy-safe diagnostic text (no passwords, SSIDs, search queries, or screen content).
     */
    public static String exportPrivacySafeDiagnosticsText(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("FYT-AutoStart 診斷報告\n");
        sb.append("App Version: ").append(BuildConfig.VERSION_NAME)
                .append(" (code=").append(BuildConfig.VERSION_CODE).append(")\n");
        sb.append("Package: ").append(context.getPackageName()).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Exported At: ")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                .append("\n\n");

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                CleanupEngine.inspectEnvironment(context, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST);
        String reqMode = getPreLaunchCleanupMode(context);
        CleanupCapabilityEvaluator.ResolutionResult res = CleanupCapabilityEvaluator.resolve(reqMode, env);
        CleanupCapabilityEvaluator.BackendAssessment fytAssess =
                CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.FYT_OEM, env);

        sb.append("=== 清理能力狀態 ===\n");
        sb.append("清理開關: ").append(isPreLaunchCleanupEnabled(context)).append('\n');
        sb.append("選擇模式: ").append(reqMode).append('\n');
        sb.append("FYT 原廠模式狀態: ").append(fytAssess.status.name())
                .append(" (").append(fytAssess.statusBadge).append(")\n");
        sb.append("實際解析後端: ").append(res.resolvedBackendId.isEmpty() ? "<none>" : res.resolvedBackendId)
                .append(" (").append(res.status.name()).append(")\n");
        sb.append("說明: ").append(res.explanation).append('\n');
        sb.append("範圍: ").append(getPreLaunchCleanupScope(context))
                .append(", 等待: ").append(getPreLaunchCleanupWaitSeconds(context)).append("s\n");
        sb.append("自動重試: ").append(isAutoRetryFailedLaunchEnabled(context))
                .append(", Usage Access: ").append(AppLaunchReliabilityHelper.hasUsageStatsPermission(context))
                .append("\n\n");

        RecentsAccessibilityGateway recentsGw = AndroidRecentsAccessibilityGateway.getGateway(context);
        if (recentsGw != null) {
            RecentsAccessibilityGateway.AccessibilityHealth h = recentsGw.snapshot();
            sb.append("=== 獨立最近任務無障礙狀態與生命週期 ===\n");
            sb.append("無障礙授權: ").append(h.authorization.name())
                    .append(" (").append(h.getAuthorizationLabel()).append(")")
                    .append("｜服務連線: ").append(h.connection.name())
                    .append(" (").append(h.getConnectionLabel()).append(")\n");
            sb.append("會話狀態: ").append(h.session.name())
                    .append("｜gen=").append(h.serviceGeneration)
                    .append("｜ownPid=").append(h.ownPid)
                    .append("｜矛盾/未知=").append(h.hasContradictionOrUnknown()).append('\n');
            sb.append("最近事件來源: ").append(h.lastEventSource)
                    .append("｜原因: ").append(h.lastReason).append('\n');
            List<RecentsAccessibilityGateway.LifecycleEvent> evs = recentsGw.getRecentLifecycleEvents();
            int startIdx = Math.max(0, evs.size() - 15);
            for (int i = evs.size() - 1; i >= startIdx; i--) {
                RecentsAccessibilityGateway.LifecycleEvent ev = evs.get(i);
                sb.append("  * ").append(ev.eventType)
                        .append(" auth=").append(ev.authBefore.name()).append("->").append(ev.authAfter.name())
                        .append(" conn=").append(ev.connBefore.name()).append("->").append(ev.connAfter.name())
                        .append(" gen=").append(ev.serviceGeneration)
                        .append(" pid=").append(ev.pidBefore).append("->").append(ev.pidAfter)
                        .append(" (").append(ev.reason).append(")\n");
            }
            sb.append('\n');
        }

        CleanupMode.CleanupResult last = getLastCleanupResult(context);
        sb.append("=== 最近一次清理結果 ===\n");
        if (last == null) {
            sb.append("尚未執行清理\n\n");
        } else {
            sb.append(last.toCompactSummary()).append('\n');
            sb.append("作用類型: ").append(CleanupMode.getActionKindLabel(last.actionKind)).append('\n');
            sb.append("分項確認: 任務移除(RECENTS)=").append(last.confirmedTaskRemovedCount)
                    .append(", 程序回收(PROCESS)=").append(last.confirmedProcessGoneCount)
                    .append(", stopped旗標轉變=").append(last.confirmedStoppedFlagCount)
                    .append(", 程序重啟=").append(last.restartedProcessCount)
                    .append(", 未驗證=").append(last.unverifiedCount).append('\n');
            if (!last.beforeAfterEvidence.isEmpty()) {
                sb.append("前後證據: ").append(last.beforeAfterEvidence).append('\n');
            }
            if (!last.limitationNote.isEmpty()) {
                sb.append("限制說明: ").append(last.limitationNote).append('\n');
            }
            for (CleanupMode.CleanupItemResult item : last.items) {
                sb.append("  - ").append(item.packageName)
                        .append(" : ").append(item.status.name())
                        .append(" (").append(item.detail).append(")\n");
            }
            sb.append('\n');
        }

        FytCleanupDiagnosticSession fytSession = FytDiagnosticManager.loadSession(context);
        if (fytSession != null && fytSession.hasExportableData()) {
            sb.append("=== FYT 原廠清理診斷紀錄狀態 ===\n");
            sb.append("會話: ").append(fytSession.sessionId)
                    .append("｜階段: ").append(FytCleanupDiagnosticSession.getStageLabel(fytSession.stage))
                    .append("｜測試 App 數: ").append(fytSession.selectedTestPackages.size()).append("\n\n");
        }

        LaunchSequenceCheckpoint.Checkpoint cp = LaunchSequenceCheckpoint.load(context);
        if (cp != null && !cp.isTerminal()) {
            sb.append("=== 啟動序列持久化檢查點（Checkpoint） ===\n");
            sb.append("會話: ").append(cp.sessionId)
                    .append("｜狀態: ").append(cp.state.name())
                    .append(" (").append(LaunchSequenceCheckpoint.getStateLabel(cp.state)).append(")\n");
            sb.append("進度: index=").append(cp.currentIndex)
                    .append("/").append(cp.queueSize)
                    .append("｜清理已嘗試: ").append(cp.cleanupAttempted)
                    .append(" (").append(cp.cleanupBackend).append(" / ").append(cp.cleanupOutcome).append(")\n");
            sb.append("ownerPid=").append(cp.ownerProcessPid)
                    .append("｜bootCount=").append(cp.bootCount)
                    .append("｜reason=").append(cp.reason).append("\n\n");
        }

        sb.append("=== 啟動與序列診斷紀錄 ===\n");
        List<String> logs = getDiagnosticLogs(context);
        if (logs.isEmpty()) {
            sb.append("（無紀錄）\n");
        } else {
            for (int i = logs.size() - 1; i >= 0; i--) {
                sb.append(logs.get(i)).append('\n');
            }
        }
        return sb.toString();
    }

    private static Set<String> readStringSetJson(String json) {
        Set<String> set = new LinkedHashSet<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String v = array.optString(i, "").trim();
                if (!v.isEmpty()) {
                    set.add(v);
                }
            }
        } catch (JSONException ignored) {
        }
        return set;
    }

    private static JSONArray writeStringSetJson(Set<String> values) {
        JSONArray array = new JSONArray();
        if (values != null) {
            for (String v : values) {
                if (v != null && !v.trim().isEmpty()) {
                    array.put(v.trim());
                }
            }
        }
        return array;
    }

    public static List<LaunchItem> parseLaunchQueueJson(String json) {
        List<LaunchItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                LaunchItem item = parseLaunchItem(obj);
                if (item != null) {
                    items.add(item);
                }
            }
        } catch (JSONException ignored) {
        }
        return items;
    }

    public static LaunchItem parseLaunchItem(JSONObject obj) {
        String type = obj.optString("type", LaunchItem.TYPE_APP);
        int delay = obj.optInt("delaySeconds", 5);
        switch (type) {
            case LaunchItem.TYPE_VOLUME:
                return LaunchItem.createVolume(obj.optInt("volumePercent", 50), delay);
            case LaunchItem.TYPE_MEDIA_KEY:
                return LaunchItem.createMediaKey(
                        obj.optString("mediaAction", LaunchItem.MEDIA_PLAY),
                        obj.optString("targetPackage", LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS),
                        obj.optString("targetAppName", ""),
                        delay);
            case LaunchItem.TYPE_PLAYLIST_SEARCH:
                String query = obj.optString("searchQuery", "");
                if (!query.isEmpty()) {
                    return LaunchItem.createPlaylistSearch(
                            query,
                            obj.optString("targetPackage", ""),
                            obj.optString("targetAppName", ""),
                            delay);
                }
                return null;
            case LaunchItem.TYPE_APP:
            default:
                String pkg = obj.optString("packageName", "");
                String name = obj.optString("appName", pkg);
                boolean recreateTask = obj.optBoolean("recreateTask", false);
                if (!pkg.isEmpty()) {
                    return LaunchItem.createApp(pkg, name, delay, recreateTask);
                }
                return null;
        }
    }

    public static JSONArray serializeLaunchQueue(List<LaunchItem> items) {
        JSONArray array = new JSONArray();
        if (items == null) return array;
        for (LaunchItem item : items) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("type", item.getType());
                obj.put("delaySeconds", item.getDelaySeconds());
                obj.put("packageName", item.getPackageName());
                obj.put("appName", item.getAppName());
                obj.put("volumePercent", item.getVolumePercent());
                obj.put("mediaAction", item.getMediaAction());
                obj.put("searchQuery", item.getSearchQuery());
                obj.put("targetPackage", item.getTargetPackage());
                obj.put("targetAppName", item.getTargetAppName());
                obj.put("recreateTask", item.isRecreateTask());
                array.put(obj);
            } catch (JSONException ignored) {
            }
        }
        return array;
    }

    /**
     * Pure-Java representation of backed-up preferences.
     * High-side-effect force-stop privileges and OS permission states are NEVER trusted from JSON import.
     */
    public static final class BackupSnapshot {
        public String themeMode = DEFAULT_THEME_MODE;
        public boolean autoStartEnabled = DEFAULT_AUTO_START_ENABLED;
        public boolean returnHomeEnabled = DEFAULT_RETURN_HOME_ENABLED;
        public boolean preLaunchCleanupEnabled = DEFAULT_PRE_LAUNCH_CLEANUP_ENABLED;
        public String preLaunchCleanupMode = DEFAULT_PRE_LAUNCH_CLEANUP_MODE;
        public String preLaunchCleanupScope = DEFAULT_PRE_LAUNCH_CLEANUP_SCOPE;
        public int preLaunchCleanupWaitSeconds = DEFAULT_PRE_LAUNCH_CLEANUP_WAIT_SEC;
        public Set<String> cleanupExcludedPackages = new LinkedHashSet<>();
        public boolean shizukuForceStopEnabled = false; // always false after import until locally confirmed
        public boolean autoRetryFailedLaunch = DEFAULT_AUTO_RETRY_FAILED_LAUNCH;
        public List<LaunchItem> launchQueue = new ArrayList<>();

        public boolean wifiGuardEnabled = DEFAULT_WIFI_GUARD_ENABLED;
        public boolean wifiBootConnectEnabled = DEFAULT_WIFI_BOOT_CONNECT_ENABLED;
        public List<String> wifiSsidList = new ArrayList<>();

        public boolean btAutoReconnectEnabled = DEFAULT_BT_AUTO_RECONNECT;
        public String btTargetAddress = "";
        public String btTargetName = "";

        public boolean geminiDirectVoiceMode = DEFAULT_GEMINI_DIRECT_VOICE;

        public boolean autoCheckUpdateEnabled = DEFAULT_AUTO_CHECK_UPDATE;
        public boolean autoDownloadInstallEnabled = DEFAULT_AUTO_DOWNLOAD_INSTALL;
        public boolean includeBetaUpdatesEnabled = DEFAULT_INCLUDE_BETA_UPDATES;

        public boolean hasLaunchQueue = false;
        public boolean hasWifiSsidList = false;
    }

    public static final class BackupParseResult {
        public final boolean success;
        public final BackupSnapshot snapshot;
        public final String errorMessage;

        public BackupParseResult(boolean success, BackupSnapshot snapshot, String errorMessage) {
            this.success = success;
            this.snapshot = snapshot;
            this.errorMessage = errorMessage;
        }
    }

    public static String serializeBackupSnapshot(BackupSnapshot snapshot, String appVersion) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("backupFormatVersion", CURRENT_BACKUP_FORMAT_VERSION);
        root.put("appVersion", appVersion == null ? "" : appVersion);
        root.put("exportedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));

        root.put("themeMode", normalizeThemeMode(snapshot.themeMode));
        root.put("autoStartEnabled", snapshot.autoStartEnabled);
        root.put("returnHomeEnabled", snapshot.returnHomeEnabled);
        root.put("preLaunchCleanupEnabled", snapshot.preLaunchCleanupEnabled);
        root.put("preLaunchCleanupMode", CleanupMode.normalize(snapshot.preLaunchCleanupMode));
        root.put("preLaunchCleanupScope", BackgroundCleanupPolicy.normalizeScope(snapshot.preLaunchCleanupScope));
        root.put("preLaunchCleanupWaitSeconds",
                BackgroundCleanupPolicy.normalizeWaitSeconds(snapshot.preLaunchCleanupWaitSeconds));
        root.put("cleanupExcludedPackages", writeStringSetJson(snapshot.cleanupExcludedPackages));
        root.put("autoRetryFailedLaunch", snapshot.autoRetryFailedLaunch);
        root.put("launchQueue", serializeLaunchQueue(snapshot.launchQueue));

        root.put("wifiGuardEnabled", snapshot.wifiGuardEnabled);
        root.put("wifiBootConnectEnabled", snapshot.wifiBootConnectEnabled);
        JSONArray wifiArr = new JSONArray();
        if (snapshot.wifiSsidList != null) {
            for (String ssid : snapshot.wifiSsidList) {
                if (ssid != null && !ssid.trim().isEmpty()) {
                    wifiArr.put(ssid.trim());
                }
            }
        }
        root.put("wifiSsidList", wifiArr);

        root.put("btAutoReconnectEnabled", snapshot.btAutoReconnectEnabled);
        root.put("btTargetAddress", snapshot.btTargetAddress == null ? "" : snapshot.btTargetAddress);
        root.put("btTargetName", snapshot.btTargetName == null ? "" : snapshot.btTargetName);

        root.put("geminiDirectVoiceMode", snapshot.geminiDirectVoiceMode);

        root.put("autoCheckUpdateEnabled", snapshot.autoCheckUpdateEnabled);
        root.put("autoDownloadInstallEnabled", snapshot.autoDownloadInstallEnabled);
        root.put("includeBetaUpdatesEnabled", snapshot.includeBetaUpdatesEnabled);

        return root.toString(2);
    }

    /**
     * Parses and validates a backup JSON string (v1, v2, or v3) without mutating persisted state.
     * High-side-effect force-stop flags cannot be enabled via JSON import and require local consent.
     */
    public static BackupParseResult parseAndValidateBackupJson(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return new BackupParseResult(false, null, "檔案內容為空");
        }
        try {
            JSONObject root = new JSONObject(jsonStr);
            if (!root.has("launchQueue") && !root.has("wifiSsidList") && !root.has("backupFormatVersion")) {
                return new BackupParseResult(false, null, "非有效的 FYT-AutoStart 設定備份檔");
            }

            BackupSnapshot snapshot = new BackupSnapshot();

            if (root.has("themeMode")) {
                Object rawTheme = root.get("themeMode");
                if (!(rawTheme instanceof String)) {
                    return new BackupParseResult(false, null, "欄位 themeMode 型別錯誤");
                }
                snapshot.themeMode = normalizeThemeMode((String) rawTheme);
            }
            if (root.has("autoStartEnabled")) {
                snapshot.autoStartEnabled = requireBoolean(root, "autoStartEnabled");
            }
            if (root.has("returnHomeEnabled")) {
                snapshot.returnHomeEnabled = requireBoolean(root, "returnHomeEnabled");
            }
            if (root.has("preLaunchCleanupEnabled")) {
                snapshot.preLaunchCleanupEnabled = requireBoolean(root, "preLaunchCleanupEnabled");
            }
            if (root.has("preLaunchCleanupMode")) {
                Object rawMode = root.get("preLaunchCleanupMode");
                if (!(rawMode instanceof String)) {
                    return new BackupParseResult(false, null, "欄位 preLaunchCleanupMode 型別錯誤");
                }
                snapshot.preLaunchCleanupMode = CleanupMode.normalize((String) rawMode);
            }
            if (root.has("preLaunchCleanupScope")) {
                Object rawScope = root.get("preLaunchCleanupScope");
                if (!(rawScope instanceof String)) {
                    return new BackupParseResult(false, null, "欄位 preLaunchCleanupScope 型別錯誤");
                }
                snapshot.preLaunchCleanupScope = BackgroundCleanupPolicy.normalizeScope((String) rawScope);
            }
            if (root.has("preLaunchCleanupWaitSeconds")) {
                snapshot.preLaunchCleanupWaitSeconds = BackgroundCleanupPolicy.normalizeWaitSeconds(
                        requireInt(root, "preLaunchCleanupWaitSeconds"));
            }
            if (root.has("cleanupExcludedPackages")) {
                JSONArray exclArr = root.getJSONArray("cleanupExcludedPackages");
                for (int i = 0; i < exclArr.length(); i++) {
                    Object entry = exclArr.get(i);
                    if (!(entry instanceof String)) {
                        return new BackupParseResult(false, null, "欄位 cleanupExcludedPackages 包含非字串項目");
                    }
                    String pkg = ((String) entry).trim();
                    if (CleanupCapabilityEvaluator.isValidPackageName(pkg)) {
                        snapshot.cleanupExcludedPackages.add(pkg);
                    }
                }
            }
            // Security invariant: high-side-effect force-stop NEVER auto-enables from JSON import
            snapshot.shizukuForceStopEnabled = false;

            if (root.has("autoRetryFailedLaunch")) {
                snapshot.autoRetryFailedLaunch = requireBoolean(root, "autoRetryFailedLaunch");
            }

            if (root.has("launchQueue")) {
                JSONArray queueArr = root.getJSONArray("launchQueue");
                snapshot.hasLaunchQueue = true;
                for (int i = 0; i < queueArr.length(); i++) {
                    JSONObject itemObj = queueArr.getJSONObject(i);
                    LaunchItem item = parseLaunchItem(itemObj);
                    if (item != null) {
                        snapshot.launchQueue.add(item);
                    }
                }
            }

            if (root.has("wifiGuardEnabled")) {
                snapshot.wifiGuardEnabled = requireBoolean(root, "wifiGuardEnabled");
            }
            if (root.has("wifiBootConnectEnabled")) {
                snapshot.wifiBootConnectEnabled = requireBoolean(root, "wifiBootConnectEnabled");
            }
            if (root.has("wifiSsidList")) {
                JSONArray wifiArr = root.getJSONArray("wifiSsidList");
                snapshot.hasWifiSsidList = true;
                for (int i = 0; i < wifiArr.length(); i++) {
                    Object entry = wifiArr.get(i);
                    if (!(entry instanceof String)) {
                        return new BackupParseResult(false, null, "欄位 wifiSsidList 包含非字串項目");
                    }
                    String s = ((String) entry).trim();
                    if (!s.isEmpty()) {
                        snapshot.wifiSsidList.add(s);
                    }
                }
            }

            if (root.has("btAutoReconnectEnabled")) {
                snapshot.btAutoReconnectEnabled = requireBoolean(root, "btAutoReconnectEnabled");
            }
            if (root.has("btTargetAddress")) {
                snapshot.btTargetAddress = root.optString("btTargetAddress", "");
            }
            if (root.has("btTargetName")) {
                snapshot.btTargetName = root.optString("btTargetName", "");
            }
            if (root.has("geminiDirectVoiceMode")) {
                snapshot.geminiDirectVoiceMode = requireBoolean(root, "geminiDirectVoiceMode");
            }
            if (root.has("autoCheckUpdateEnabled")) {
                snapshot.autoCheckUpdateEnabled = requireBoolean(root, "autoCheckUpdateEnabled");
            }
            if (root.has("autoDownloadInstallEnabled")) {
                snapshot.autoDownloadInstallEnabled = requireBoolean(root, "autoDownloadInstallEnabled");
            }
            if (root.has("includeBetaUpdatesEnabled")) {
                snapshot.includeBetaUpdatesEnabled = requireBoolean(root, "includeBetaUpdatesEnabled");
            }

            return new BackupParseResult(true, snapshot, null);
        } catch (JSONException e) {
            return new BackupParseResult(false, null, "JSON 格式解析失敗：" + e.getMessage());
        }
    }

    private static boolean requireBoolean(JSONObject obj, String key) throws JSONException {
        Object val = obj.get(key);
        if (val instanceof Boolean) {
            return (Boolean) val;
        }
        throw new JSONException("欄位 " + key + " 必須為布林值");
    }

    private static int requireInt(JSONObject obj, String key) throws JSONException {
        Object val = obj.get(key);
        if (val instanceof Number) {
            return ((Number) val).intValue();
        }
        throw new JSONException("欄位 " + key + " 必須為整數");
    }

    public static String exportBackupJson(Context context) throws JSONException {
        BackupSnapshot snapshot = new BackupSnapshot();
        snapshot.themeMode = getThemeMode(context);
        snapshot.autoStartEnabled = isAutoStartEnabled(context);
        snapshot.returnHomeEnabled = isReturnHomeEnabled(context);
        snapshot.preLaunchCleanupEnabled = isPreLaunchCleanupEnabled(context);
        snapshot.preLaunchCleanupMode = getPreLaunchCleanupMode(context);
        snapshot.preLaunchCleanupScope = getPreLaunchCleanupScope(context);
        snapshot.preLaunchCleanupWaitSeconds = getPreLaunchCleanupWaitSeconds(context);
        snapshot.cleanupExcludedPackages = getCleanupExcludedPackages(context);
        snapshot.autoRetryFailedLaunch = isAutoRetryFailedLaunchEnabled(context);
        snapshot.launchQueue = getLaunchQueue(context);

        snapshot.wifiGuardEnabled = isWifiGuardEnabled(context);
        snapshot.wifiBootConnectEnabled = isWifiBootConnectEnabled(context);
        snapshot.wifiSsidList = getWifiSsidList(context);

        snapshot.btAutoReconnectEnabled = isBluetoothAutoReconnectEnabled(context);
        snapshot.btTargetAddress = getBluetoothTargetAddress(context);
        snapshot.btTargetName = getBluetoothTargetName(context);

        snapshot.geminiDirectVoiceMode = isGeminiDirectVoiceMode(context);

        snapshot.autoCheckUpdateEnabled = isAutoCheckUpdateEnabled(context);
        snapshot.autoDownloadInstallEnabled = isAutoDownloadInstallEnabled(context);
        snapshot.includeBetaUpdatesEnabled = isIncludeBetaUpdatesEnabled(context);

        return serializeBackupSnapshot(snapshot, BuildConfig.VERSION_NAME);
    }

    public static class BackupImportResult {
        public final boolean success;
        public final int queueCount;
        public final int wifiCount;
        public final String errorMessage;

        public BackupImportResult(boolean success, int queueCount, int wifiCount, String errorMessage) {
            this.success = success;
            this.queueCount = queueCount;
            this.wifiCount = wifiCount;
            this.errorMessage = errorMessage;
        }
    }

    public static BackupImportResult importBackupJson(Context context, String jsonStr) {
        BackupParseResult parsed = parseAndValidateBackupJson(jsonStr);
        if (!parsed.success || parsed.snapshot == null) {
            return new BackupImportResult(false, 0, 0, parsed.errorMessage);
        }

        BackupSnapshot s = parsed.snapshot;
        // Validation passed completely; apply all settings atomically
        SharedPreferences.Editor editor = getPrefs(context).edit();
        editor.putString(KEY_THEME_MODE, normalizeThemeMode(s.themeMode));
        editor.putBoolean(KEY_AUTO_START_ENABLED, s.autoStartEnabled);
        editor.putBoolean(KEY_RETURN_HOME_ENABLED, s.returnHomeEnabled);
        editor.putBoolean(KEY_PRE_LAUNCH_CLEANUP_ENABLED, s.preLaunchCleanupEnabled);
        editor.putString(KEY_PRE_LAUNCH_CLEANUP_MODE, CleanupMode.normalize(s.preLaunchCleanupMode));
        editor.putString(KEY_PRE_LAUNCH_CLEANUP_SCOPE,
                BackgroundCleanupPolicy.normalizeScope(s.preLaunchCleanupScope));
        editor.putInt(KEY_PRE_LAUNCH_CLEANUP_WAIT_SEC,
                BackgroundCleanupPolicy.normalizeWaitSeconds(s.preLaunchCleanupWaitSeconds));
        editor.putString(KEY_CLEANUP_EXCLUDED_PACKAGES,
                writeStringSetJson(s.cleanupExcludedPackages).toString());
        // Always require fresh local confirmation for high-side-effect force-stop
        editor.putBoolean(KEY_SHIZUKU_FORCE_STOP_ENABLED, false);
        editor.putString(KEY_SHIZUKU_FORCE_STOP_CONSENTED, "[]");
        editor.putBoolean(KEY_AUTO_RETRY_FAILED_LAUNCH, s.autoRetryFailedLaunch);

        if (s.hasLaunchQueue) {
            editor.putString(KEY_LAUNCH_QUEUE, serializeLaunchQueue(s.launchQueue).toString());
        }
        editor.putBoolean(KEY_WIFI_GUARD_ENABLED, s.wifiGuardEnabled);
        editor.putBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, s.wifiBootConnectEnabled);
        if (s.hasWifiSsidList) {
            JSONArray arr = new JSONArray();
            for (String ssid : s.wifiSsidList) arr.put(ssid);
            editor.putString(KEY_WIFI_SSID_LIST, arr.toString());
        }
        editor.putBoolean(KEY_BT_AUTO_RECONNECT, s.btAutoReconnectEnabled);
        editor.putString(KEY_BT_TARGET_ADDRESS, s.btTargetAddress);
        editor.putString(KEY_BT_TARGET_NAME, s.btTargetName);
        editor.putBoolean(KEY_GEMINI_DIRECT_VOICE, s.geminiDirectVoiceMode);
        editor.putBoolean(KEY_AUTO_CHECK_UPDATE, s.autoCheckUpdateEnabled);
        editor.putBoolean(KEY_AUTO_DOWNLOAD_INSTALL, s.autoDownloadInstallEnabled);
        editor.putBoolean(KEY_INCLUDE_BETA_UPDATES, s.includeBetaUpdatesEnabled);
        editor.apply();

        return new BackupImportResult(true, s.launchQueue.size(), s.wifiSsidList.size(), null);
    }
}
