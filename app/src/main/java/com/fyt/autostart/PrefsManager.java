package com.fyt.autostart;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class PrefsManager {
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_LAUNCH_QUEUE = "launch_queue_json";
    private static final String KEY_AUTO_START_ENABLED = "auto_start_enabled";
    private static final String KEY_RETURN_HOME_ENABLED = "return_home_enabled";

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

    public static List<LaunchItem> getLaunchQueue(Context context) {
        List<LaunchItem> items = new ArrayList<>();
        String json = getPrefs(context).getString(KEY_LAUNCH_QUEUE, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                // Backward compatibility: v1.0.0 entries omit "type" -> default to TYPE_APP
                String type = obj.optString("type", LaunchItem.TYPE_APP);
                int delay = obj.optInt("delaySeconds", 5);

                switch (type) {
                    case LaunchItem.TYPE_VOLUME:
                        items.add(LaunchItem.createVolume(obj.optInt("volumePercent", 50), delay));
                        break;
                    case LaunchItem.TYPE_MEDIA_KEY:
                        items.add(LaunchItem.createMediaKey(
                                obj.optString("mediaAction", LaunchItem.MEDIA_PLAY), delay));
                        break;
                    case LaunchItem.TYPE_PLAYLIST_SEARCH:
                        String query = obj.optString("searchQuery", "");
                        if (!query.isEmpty()) {
                            items.add(LaunchItem.createPlaylistSearch(
                                    query,
                                    obj.optString("targetPackage", ""),
                                    obj.optString("targetAppName", ""),
                                    delay));
                        }
                        break;
                    case LaunchItem.TYPE_APP:
                    default:
                        String pkg = obj.optString("packageName", "");
                        String name = obj.optString("appName", pkg);
                        if (!pkg.isEmpty()) {
                            items.add(LaunchItem.createApp(pkg, name, delay));
                        }
                        break;
                }
            }
        } catch (JSONException ignored) {
        }
        return items;
    }

    public static void saveLaunchQueue(Context context, List<LaunchItem> items) {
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
        getPrefs(context).edit().putString(KEY_LAUNCH_QUEUE, array.toString()).apply();
    }
}
