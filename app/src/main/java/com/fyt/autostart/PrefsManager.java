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
import java.util.List;
import java.util.Locale;

public final class PrefsManager {
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_LAUNCH_QUEUE = "launch_queue_json";
    private static final String KEY_AUTO_START_ENABLED = "auto_start_enabled";
    private static final String KEY_RETURN_HOME_ENABLED = "return_home_enabled";

    // UI Theme
    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";
    private static final String KEY_THEME_MODE = "ui_theme_mode";

    // Legacy cleanup preference keys (removed in v1.3.0 Stable; cleaned up safely on backup import, never executed)
    private static final String[] LEGACY_REMOVED_CLEANUP_KEYS = new String[]{
            "pre_launch_cleanup_enabled",
            "pre_launch_cleanup_mode",
            "pre_launch_cleanup_scope",
            "pre_launch_cleanup_wait_sec",
            "cleanup_excluded_packages_json",
            "shizuku_force_stop_enabled",
            "shizuku_force_stop_consented_json",
            "last_cleanup_result_json"
    };

    // Launch Reliability & Diagnostics
    private static final String KEY_AUTO_RETRY_FAILED_LAUNCH = "auto_retry_failed_launch";
    private static final String KEY_DIAGNOSTIC_LOGS = "launch_diagnostic_logs_json";
    private static final int MAX_DIAGNOSTIC_LOGS = 120;

    // Wi-Fi Guard (Event-Driven Fast Reconnect Engine)
    private static final String KEY_WIFI_GUARD_ENABLED = "wifi_guard_enabled";
    private static final String KEY_WIFI_BOOT_CONNECT_ENABLED = "wifi_boot_connect_enabled";
    private static final String KEY_WIFI_SSID_LIST = "wifi_ssid_list_json";
    private static final String KEY_WIFI_SPEED_MODE = "wifi_speed_mode";
    private static final String KEY_WIFI_CHECK_INTERVAL_SEC = "wifi_check_interval_sec";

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
    private static final String KEY_LAST_OTA_DIAGNOSTIC = "ota_last_diagnostic_summary";

    public static final int CURRENT_BACKUP_FORMAT_VERSION = 4;

    // Default values exposed as constants for deterministic testing
    public static final String DEFAULT_THEME_MODE = THEME_SYSTEM;
    public static final boolean DEFAULT_AUTO_START_ENABLED = true;
    public static final boolean DEFAULT_RETURN_HOME_ENABLED = true;
    public static final boolean DEFAULT_AUTO_RETRY_FAILED_LAUNCH = false;
    public static final boolean DEFAULT_WIFI_GUARD_ENABLED = false;
    public static final boolean DEFAULT_WIFI_BOOT_CONNECT_ENABLED = true;
    public static final String DEFAULT_WIFI_SPEED_MODE = WifiReconnectConfig.MODE_TURBO;
    public static final int DEFAULT_WIFI_CHECK_INTERVAL_SEC = WifiReconnectConfig.DEFAULT_TURBO_INTERVAL_SEC;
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

    public static String getWifiSpeedMode(Context context) {
        return WifiReconnectConfig.normalizeSpeedMode(
                getPrefs(context).getString(KEY_WIFI_SPEED_MODE, DEFAULT_WIFI_SPEED_MODE));
    }

    public static void setWifiSpeedMode(Context context, String mode) {
        getPrefs(context).edit()
                .putString(KEY_WIFI_SPEED_MODE, WifiReconnectConfig.normalizeSpeedMode(mode))
                .apply();
    }

    public static int getWifiCheckIntervalSeconds(Context context) {
        int raw = getPrefs(context).getInt(KEY_WIFI_CHECK_INTERVAL_SEC, DEFAULT_WIFI_CHECK_INTERVAL_SEC);
        return WifiReconnectConfig.normalizeCheckIntervalSec(raw);
    }

    public static void setWifiCheckIntervalSeconds(Context context, int seconds) {
        getPrefs(context).edit()
                .putInt(KEY_WIFI_CHECK_INTERVAL_SEC, WifiReconnectConfig.normalizeCheckIntervalSec(seconds))
                .apply();
    }

    public static List<String> getWifiSsidList(Context context) {
        List<String> list = new ArrayList<>();
        String json = getPrefs(context).getString(KEY_WIFI_SSID_LIST, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String ssid = WifiReconnectConfig.normalizeSsid(array.optString(i, ""));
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
        if (ssids != null) {
            for (String s : ssids) {
                String normalized = WifiReconnectConfig.normalizeSsid(s);
                if (!normalized.isEmpty()) {
                    array.put(normalized);
                }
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

    public static void saveLastOtaDiagnostic(Context context, String summary) {
        if (context == null) return;
        getPrefs(context).edit()
                .putString(KEY_LAST_OTA_DIAGNOSTIC, summary == null ? "" : summary)
                .apply();
    }

    public static String getLastOtaDiagnostic(Context context) {
        if (context == null) return "";
        return getPrefs(context).getString(KEY_LAST_OTA_DIAGNOSTIC, "");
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
     * Exports privacy-safe diagnostic text (no passwords, real SSIDs, BSSID/MAC, search queries,
     * tokens, or screen content).
     */
    public static String exportPrivacySafeDiagnosticsText(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("FYT-AutoStart 啟動與網路診斷報告\n");
        sb.append("App Version: ").append(BuildConfig.VERSION_NAME)
                .append(" (code=").append(BuildConfig.VERSION_CODE).append(")\n");
        sb.append("Package: ").append(context.getPackageName()).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Exported At: ")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                .append("\n\n");

        List<LaunchItem> queue = getLaunchQueue(context);
        int enabledCount = LaunchItem.countEnabledItems(queue);
        int totalEnabledWait = LaunchItem.computeEnabledDelayTotalSeconds(queue);

        sb.append("=== 啟動序列狀態 ===\n");
        sb.append("開機自動執行: ").append(isAutoStartEnabled(context))
                .append("｜啟動完畢返回桌面: ").append(isReturnHomeEnabled(context)).append('\n');
        sb.append("啟動清單: 已啟用 ").append(enabledCount).append(" / 共 ").append(queue.size()).append(" 項")
                .append("｜總設定等待時間: ").append(totalEnabledWait).append(" 秒（僅計已啟用項目）\n");
        sb.append("啟動失敗自動重試: ").append(isAutoRetryFailedLaunchEnabled(context))
                .append("｜Usage Access: ").append(AppLaunchReliabilityHelper.hasUsageStatsPermission(context))
                .append('\n');
        sb.append("Gemini 語音無障礙: ").append(AssistTriggerAccessibilityService.getHonestStatusSummary(context))
                .append("\n\n");

        sb.append("=== Wi-Fi 守護引擎摘要（SSID 已預設去敏） ===\n");
        sb.append("Wi-Fi 守護: ").append(isWifiGuardEnabled(context))
                .append("｜開機連線: ").append(isWifiBootConnectEnabled(context)).append('\n');
        String wifiMode = getWifiSpeedMode(context);
        int wifiInterval = getWifiCheckIntervalSeconds(context);
        sb.append("重連節奏: ").append(WifiReconnectConfig.getModeDisplayLabel(wifiMode, wifiInterval)).append('\n');
        sb.append("已指定 SSID 數量: ").append(getWifiSsidList(context).size()).append('\n');
        String wifiTelemetry = SequentialLaunchService.getWifiGuardDiagnosticSummary();
        if (!wifiTelemetry.isEmpty()) {
            sb.append(wifiTelemetry).append('\n');
        }
        sb.append('\n');

        sb.append("=== OTA 更新摘要 ===\n");
        sb.append("自動檢查: ").append(isAutoCheckUpdateEnabled(context))
                .append("｜接收 Beta: ").append(isIncludeBetaUpdatesEnabled(context))
                .append("｜自動下載安裝: ").append(isAutoDownloadInstallEnabled(context)).append('\n');
        String lastOta = getLastOtaDiagnostic(context);
        sb.append("最近檢查: ").append(lastOta.isEmpty() ? "尚未紀錄" : lastOta).append("\n\n");

        LaunchSequenceCheckpoint.Checkpoint cp = LaunchSequenceCheckpoint.load(context);
        if (cp != null && !cp.isTerminal()) {
            sb.append("=== 啟動序列持久化檢查點（Checkpoint） ===\n");
            sb.append("會話: ").append(cp.sessionId)
                    .append("｜狀態: ").append(cp.state.name())
                    .append(" (").append(LaunchSequenceCheckpoint.getStateLabel(cp.state)).append(")\n");
            sb.append("進度: index=").append(cp.currentIndex)
                    .append("/").append(cp.queueSize)
                    .append("｜itemId=").append(cp.currentItemId)
                    .append("｜ownerPid=").append(cp.ownerProcessPid)
                    .append("｜bootCount=").append(cp.bootCount)
                    .append("｜reason=").append(cp.reason).append("\n\n");
        }

        sb.append("=== 啟動與系統診斷紀錄 ===\n");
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

    public static List<LaunchItem> parseLaunchQueueJson(String json) {
        List<LaunchItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                LaunchItem item = parseLaunchItem(obj, false);
                if (item != null) {
                    items.add(item);
                }
            }
        } catch (JSONException ignored) {
        }
        return items;
    }

    public static LaunchItem parseLaunchItem(JSONObject obj) {
        try {
            return parseLaunchItem(obj, false);
        } catch (JSONException e) {
            return null;
        }
    }

    public static LaunchItem parseLaunchItem(JSONObject obj, boolean strictValidation) throws JSONException {
        String type = obj.optString("type", LaunchItem.TYPE_APP);
        int delay = obj.optInt("delaySeconds", 5);
        if (strictValidation && obj.has("delaySeconds") && !(obj.get("delaySeconds") instanceof Number)) {
            throw new JSONException("啟動項目欄位 delaySeconds 必須為整數");
        }
        boolean enabled = true;
        if (obj.has("enabled")) {
            Object rawEnabled = obj.get("enabled");
            if (rawEnabled instanceof Boolean) {
                enabled = (Boolean) rawEnabled;
            } else if (strictValidation) {
                throw new JSONException("啟動項目欄位 enabled 必須為布林值");
            }
        }
        String stableId = obj.optString("id", "").trim();

        LaunchItem item;
        switch (type) {
            case LaunchItem.TYPE_VOLUME:
                item = LaunchItem.createVolume(obj.optInt("volumePercent", 50), delay);
                break;
            case LaunchItem.TYPE_MEDIA_KEY:
                item = LaunchItem.createMediaKey(
                        obj.optString("mediaAction", LaunchItem.MEDIA_PLAY),
                        obj.optString("targetPackage", LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS),
                        obj.optString("targetAppName", ""),
                        delay);
                break;
            case LaunchItem.TYPE_PLAYLIST_SEARCH: {
                String query = obj.optString("searchQuery", "");
                if (query.isEmpty()) return null;
                item = LaunchItem.createPlaylistSearch(
                        query,
                        obj.optString("targetPackage", ""),
                        obj.optString("targetAppName", ""),
                        delay);
                break;
            }
            case LaunchItem.TYPE_APP:
            default: {
                String pkg = obj.optString("packageName", "");
                String name = obj.optString("appName", pkg);
                boolean recreateTask = obj.optBoolean("recreateTask", false);
                if (strictValidation && obj.has("recreateTask") && !(obj.get("recreateTask") instanceof Boolean)) {
                    throw new JSONException("啟動項目欄位 recreateTask 必須為布林值");
                }
                if (pkg.isEmpty()) return null;
                item = LaunchItem.createApp(pkg, name, delay, recreateTask);
                break;
            }
        }

        if (!stableId.isEmpty()) {
            item.setId(stableId);
        }
        item.setEnabled(enabled);
        return item;
    }

    public static JSONArray serializeLaunchQueue(List<LaunchItem> items) {
        JSONArray array = new JSONArray();
        if (items == null) return array;
        for (LaunchItem item : items) {
            if (item == null) continue;
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", item.getId());
                obj.put("type", item.getType());
                obj.put("delaySeconds", item.getDelaySeconds());
                obj.put("enabled", item.isEnabled());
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
     * Legacy background cleanup keys from v1.3.0-beta.1..diag.3 are intentionally ignored in v1.3.0 Stable.
     */
    public static final class BackupSnapshot {
        public String themeMode = DEFAULT_THEME_MODE;
        public boolean autoStartEnabled = DEFAULT_AUTO_START_ENABLED;
        public boolean returnHomeEnabled = DEFAULT_RETURN_HOME_ENABLED;
        public boolean autoRetryFailedLaunch = DEFAULT_AUTO_RETRY_FAILED_LAUNCH;
        public List<LaunchItem> launchQueue = new ArrayList<>();

        public boolean wifiGuardEnabled = DEFAULT_WIFI_GUARD_ENABLED;
        public boolean wifiBootConnectEnabled = DEFAULT_WIFI_BOOT_CONNECT_ENABLED;
        public String wifiSpeedMode = DEFAULT_WIFI_SPEED_MODE;
        public int wifiCheckIntervalSeconds = DEFAULT_WIFI_CHECK_INTERVAL_SEC;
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
        public boolean ignoredLegacyCleanupFields = false;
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
        root.put("autoRetryFailedLaunch", snapshot.autoRetryFailedLaunch);
        root.put("launchQueue", serializeLaunchQueue(snapshot.launchQueue));

        root.put("wifiGuardEnabled", snapshot.wifiGuardEnabled);
        root.put("wifiBootConnectEnabled", snapshot.wifiBootConnectEnabled);
        root.put("wifiSpeedMode", WifiReconnectConfig.normalizeSpeedMode(snapshot.wifiSpeedMode));
        root.put("wifiCheckIntervalSeconds",
                WifiReconnectConfig.normalizeCheckIntervalSec(snapshot.wifiCheckIntervalSeconds));
        JSONArray wifiArr = new JSONArray();
        if (snapshot.wifiSsidList != null) {
            for (String ssid : snapshot.wifiSsidList) {
                String normalized = WifiReconnectConfig.normalizeSsid(ssid);
                if (!normalized.isEmpty()) {
                    wifiArr.put(normalized);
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
     * Parses and validates a backup JSON string (v1, v2, v3, or v4) without mutating persisted state.
     * Legacy cleanup fields (e.g. preLaunchCleanupEnabled, preLaunchCleanupMode, shizukuForceStopEnabled)
     * are safely ignored and never reactivate any removed cleanup behavior.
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

            if (root.has("preLaunchCleanupEnabled")
                    || root.has("preLaunchCleanupMode")
                    || root.has("preLaunchCleanupScope")
                    || root.has("preLaunchCleanupWaitSeconds")
                    || root.has("cleanupExcludedPackages")
                    || root.has("shizukuForceStopEnabled")) {
                snapshot.ignoredLegacyCleanupFields = true;
            }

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
            if (root.has("autoRetryFailedLaunch")) {
                snapshot.autoRetryFailedLaunch = requireBoolean(root, "autoRetryFailedLaunch");
            }

            if (root.has("launchQueue")) {
                JSONArray queueArr = root.getJSONArray("launchQueue");
                snapshot.hasLaunchQueue = true;
                for (int i = 0; i < queueArr.length(); i++) {
                    JSONObject itemObj = queueArr.getJSONObject(i);
                    LaunchItem item = parseLaunchItem(itemObj, true);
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
            if (root.has("wifiSpeedMode")) {
                Object rawMode = root.get("wifiSpeedMode");
                if (!(rawMode instanceof String)) {
                    return new BackupParseResult(false, null, "欄位 wifiSpeedMode 型別錯誤");
                }
                snapshot.wifiSpeedMode = WifiReconnectConfig.normalizeSpeedMode((String) rawMode);
            }
            if (root.has("wifiCheckIntervalSeconds")) {
                snapshot.wifiCheckIntervalSeconds = WifiReconnectConfig.normalizeCheckIntervalSec(
                        requireInt(root, "wifiCheckIntervalSeconds"));
            }
            if (root.has("wifiSsidList")) {
                JSONArray wifiArr = root.getJSONArray("wifiSsidList");
                snapshot.hasWifiSsidList = true;
                for (int i = 0; i < wifiArr.length(); i++) {
                    Object entry = wifiArr.get(i);
                    if (!(entry instanceof String)) {
                        return new BackupParseResult(false, null, "欄位 wifiSsidList 包含非字串項目");
                    }
                    String s = WifiReconnectConfig.normalizeSsid((String) entry);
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
        snapshot.autoRetryFailedLaunch = isAutoRetryFailedLaunchEnabled(context);
        snapshot.launchQueue = getLaunchQueue(context);

        snapshot.wifiGuardEnabled = isWifiGuardEnabled(context);
        snapshot.wifiBootConnectEnabled = isWifiBootConnectEnabled(context);
        snapshot.wifiSpeedMode = getWifiSpeedMode(context);
        snapshot.wifiCheckIntervalSeconds = getWifiCheckIntervalSeconds(context);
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
        public final boolean ignoredLegacyCleanupFields;
        public final String errorMessage;

        public BackupImportResult(boolean success, int queueCount, int wifiCount,
                                  boolean ignoredLegacyCleanupFields, String errorMessage) {
            this.success = success;
            this.queueCount = queueCount;
            this.wifiCount = wifiCount;
            this.ignoredLegacyCleanupFields = ignoredLegacyCleanupFields;
            this.errorMessage = errorMessage;
        }
    }

    public static BackupImportResult importBackupJson(Context context, String jsonStr) {
        BackupParseResult parsed = parseAndValidateBackupJson(jsonStr);
        if (!parsed.success || parsed.snapshot == null) {
            return new BackupImportResult(false, 0, 0, false, parsed.errorMessage);
        }

        BackupSnapshot s = parsed.snapshot;
        SharedPreferences.Editor editor = getPrefs(context).edit();
        // Remove any legacy cleanup keys so old diag/beta data can never linger in active prefs
        for (String legacyKey : LEGACY_REMOVED_CLEANUP_KEYS) {
            editor.remove(legacyKey);
        }

        editor.putString(KEY_THEME_MODE, normalizeThemeMode(s.themeMode));
        editor.putBoolean(KEY_AUTO_START_ENABLED, s.autoStartEnabled);
        editor.putBoolean(KEY_RETURN_HOME_ENABLED, s.returnHomeEnabled);
        editor.putBoolean(KEY_AUTO_RETRY_FAILED_LAUNCH, s.autoRetryFailedLaunch);

        if (s.hasLaunchQueue) {
            editor.putString(KEY_LAUNCH_QUEUE, serializeLaunchQueue(s.launchQueue).toString());
        }
        editor.putBoolean(KEY_WIFI_GUARD_ENABLED, s.wifiGuardEnabled);
        editor.putBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, s.wifiBootConnectEnabled);
        editor.putString(KEY_WIFI_SPEED_MODE, WifiReconnectConfig.normalizeSpeedMode(s.wifiSpeedMode));
        editor.putInt(KEY_WIFI_CHECK_INTERVAL_SEC,
                WifiReconnectConfig.normalizeCheckIntervalSec(s.wifiCheckIntervalSeconds));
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

        return new BackupImportResult(true, s.launchQueue.size(), s.wifiSsidList.size(),
                s.ignoredLegacyCleanupFields, null);
    }
}
