package com.fyt.autostart;

import android.content.Context;
import android.content.SharedPreferences;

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

    private PrefsManager() {}

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isAutoStartEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_START_ENABLED, true);
    }

    public static void setAutoStartEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_START_ENABLED, enabled).apply();
    }

    public static boolean isReturnHomeEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_RETURN_HOME_ENABLED, true);
    }

    public static void setReturnHomeEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_RETURN_HOME_ENABLED, enabled).apply();
    }

    public static boolean isWifiGuardEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_WIFI_GUARD_ENABLED, false);
    }

    public static void setWifiGuardEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_WIFI_GUARD_ENABLED, enabled).apply();
    }

    public static boolean isWifiBootConnectEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, true);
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
        return getPrefs(context).getBoolean(KEY_BT_AUTO_RECONNECT, false);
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
        return getPrefs(context).getBoolean(KEY_GEMINI_DIRECT_VOICE, true);
    }

    public static void setGeminiDirectVoiceMode(Context context, boolean direct) {
        getPrefs(context).edit().putBoolean(KEY_GEMINI_DIRECT_VOICE, direct).apply();
    }

    public static boolean isAutoCheckUpdateEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_CHECK_UPDATE, true);
    }

    public static void setAutoCheckUpdateEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_CHECK_UPDATE, enabled).apply();
    }

    public static boolean isAutoDownloadInstallEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_AUTO_DOWNLOAD_INSTALL, false);
    }

    public static void setAutoDownloadInstallEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_AUTO_DOWNLOAD_INSTALL, enabled).apply();
    }

    public static boolean isIncludeBetaUpdatesEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_INCLUDE_BETA_UPDATES, false);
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

    private static List<LaunchItem> parseLaunchQueueJson(String json) {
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

    private static LaunchItem parseLaunchItem(JSONObject obj) {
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
                if (!pkg.isEmpty()) {
                    return LaunchItem.createApp(pkg, name, delay);
                }
                return null;
        }
    }

    private static JSONArray serializeLaunchQueue(List<LaunchItem> items) {
        JSONArray array = new JSONArray();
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
                array.put(obj);
            } catch (JSONException ignored) {
            }
        }
        return array;
    }

    public static String exportBackupJson(Context context) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("backupFormatVersion", 1);
        root.put("appVersion", BuildConfig.VERSION_NAME);
        root.put("exportedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));

        root.put("autoStartEnabled", isAutoStartEnabled(context));
        root.put("returnHomeEnabled", isReturnHomeEnabled(context));
        root.put("launchQueue", serializeLaunchQueue(getLaunchQueue(context)));

        root.put("wifiGuardEnabled", isWifiGuardEnabled(context));
        root.put("wifiBootConnectEnabled", isWifiBootConnectEnabled(context));
        JSONArray wifiArr = new JSONArray();
        for (String ssid : getWifiSsidList(context)) {
            wifiArr.put(ssid);
        }
        root.put("wifiSsidList", wifiArr);

        root.put("btAutoReconnectEnabled", isBluetoothAutoReconnectEnabled(context));
        root.put("btTargetAddress", getBluetoothTargetAddress(context));
        root.put("btTargetName", getBluetoothTargetName(context));

        root.put("geminiDirectVoiceMode", isGeminiDirectVoiceMode(context));

        root.put("autoCheckUpdateEnabled", isAutoCheckUpdateEnabled(context));
        root.put("autoDownloadInstallEnabled", isAutoDownloadInstallEnabled(context));
        root.put("includeBetaUpdatesEnabled", isIncludeBetaUpdatesEnabled(context));

        return root.toString(2);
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
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return new BackupImportResult(false, 0, 0, "檔案內容為空");
        }
        try {
            JSONObject root = new JSONObject(jsonStr);
            if (!root.has("launchQueue") && !root.has("wifiSsidList") && !root.has("backupFormatVersion")) {
                return new BackupImportResult(false, 0, 0, "非有效的 FYT-AutoStart 設定備份檔");
            }

            List<LaunchItem> importedQueue = new ArrayList<>();
            if (root.has("launchQueue")) {
                JSONArray queueArr = root.getJSONArray("launchQueue");
                for (int i = 0; i < queueArr.length(); i++) {
                    LaunchItem item = parseLaunchItem(queueArr.getJSONObject(i));
                    if (item != null) {
                        importedQueue.add(item);
                    }
                }
            }

            List<String> importedWifi = new ArrayList<>();
            if (root.has("wifiSsidList")) {
                JSONArray wifiArr = root.getJSONArray("wifiSsidList");
                for (int i = 0; i < wifiArr.length(); i++) {
                    String s = wifiArr.optString(i, "").trim();
                    if (!s.isEmpty()) {
                        importedWifi.add(s);
                    }
                }
            }

            // Validation passed; apply all settings atomically
            SharedPreferences.Editor editor = getPrefs(context).edit();
            if (root.has("autoStartEnabled")) {
                editor.putBoolean(KEY_AUTO_START_ENABLED, root.getBoolean("autoStartEnabled"));
            }
            if (root.has("returnHomeEnabled")) {
                editor.putBoolean(KEY_RETURN_HOME_ENABLED, root.getBoolean("returnHomeEnabled"));
            }
            if (root.has("launchQueue")) {
                editor.putString(KEY_LAUNCH_QUEUE, serializeLaunchQueue(importedQueue).toString());
            }
            if (root.has("wifiGuardEnabled")) {
                editor.putBoolean(KEY_WIFI_GUARD_ENABLED, root.getBoolean("wifiGuardEnabled"));
            }
            if (root.has("wifiBootConnectEnabled")) {
                editor.putBoolean(KEY_WIFI_BOOT_CONNECT_ENABLED, root.getBoolean("wifiBootConnectEnabled"));
            }
            if (root.has("wifiSsidList")) {
                JSONArray arr = new JSONArray();
                for (String s : importedWifi) arr.put(s);
                editor.putString(KEY_WIFI_SSID_LIST, arr.toString());
            }
            if (root.has("btAutoReconnectEnabled")) {
                editor.putBoolean(KEY_BT_AUTO_RECONNECT, root.getBoolean("btAutoReconnectEnabled"));
            }
            if (root.has("btTargetAddress")) {
                editor.putString(KEY_BT_TARGET_ADDRESS, root.optString("btTargetAddress", ""));
            }
            if (root.has("btTargetName")) {
                editor.putString(KEY_BT_TARGET_NAME, root.optString("btTargetName", ""));
            }
            if (root.has("geminiDirectVoiceMode")) {
                editor.putBoolean(KEY_GEMINI_DIRECT_VOICE, root.getBoolean("geminiDirectVoiceMode"));
            }
            if (root.has("autoCheckUpdateEnabled")) {
                editor.putBoolean(KEY_AUTO_CHECK_UPDATE, root.getBoolean("autoCheckUpdateEnabled"));
            }
            if (root.has("autoDownloadInstallEnabled")) {
                editor.putBoolean(KEY_AUTO_DOWNLOAD_INSTALL, root.getBoolean("autoDownloadInstallEnabled"));
            }
            if (root.has("includeBetaUpdatesEnabled")) {
                editor.putBoolean(KEY_INCLUDE_BETA_UPDATES, root.getBoolean("includeBetaUpdatesEnabled"));
            }
            editor.apply();

            return new BackupImportResult(true, importedQueue.size(), importedWifi.size(), null);
        } catch (JSONException e) {
            return new BackupImportResult(false, 0, 0, "JSON 格式解析失敗：" + e.getMessage());
        }
    }
}
