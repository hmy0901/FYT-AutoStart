package com.fyt.autostart;

import java.util.Map;

/**
 * Pure-Java configuration helpers for the event-driven Wi-Fi fast reconnect guard.
 */
public final class WifiReconnectConfig {
    public static final String MODE_TURBO = "turbo";
    public static final String MODE_CUSTOM = "custom";

    public static final int[] ALLOWED_CUSTOM_INTERVALS_SEC = new int[]{1, 2, 3, 5, 10};
    public static final int DEFAULT_TURBO_INTERVAL_SEC = 1;
    public static final int DEFAULT_CUSTOM_INTERVAL_SEC = 2;

    private WifiReconnectConfig() {}

    public static String normalizeSpeedMode(String raw) {
        if (MODE_CUSTOM.equalsIgnoreCase(raw == null ? "" : raw.trim())) {
            return MODE_CUSTOM;
        }
        return MODE_TURBO;
    }

    public static int normalizeCheckIntervalSec(int raw) {
        if (raw <= 1) return 1;
        if (raw == 2) return 2;
        if (raw == 3) return 3;
        if (raw <= 6) return 5;
        return 10;
    }

    public static int effectiveCheckIntervalSec(String speedMode, int customIntervalSec) {
        if (MODE_CUSTOM.equals(normalizeSpeedMode(speedMode))) {
            return normalizeCheckIntervalSec(customIntervalSec);
        }
        return DEFAULT_TURBO_INTERVAL_SEC;
    }

    public static String getModeDisplayLabel(String speedMode, int customIntervalSec) {
        if (MODE_CUSTOM.equals(normalizeSpeedMode(speedMode))) {
            return "自訂模式（無可用網路時每 " + normalizeCheckIntervalSec(customIntervalSec) + " 秒檢查）";
        }
        return "極速模式（斷線立即處理，無可用網路時每 1 秒檢查）";
    }

    /**
     * Normalizes Android WifiInfo/WifiConfiguration quoted SSIDs while strictly preserving case,
     * spaces, and Unicode characters. Returns empty string for unknown/redacted placeholders.
     */
    public static String normalizeSsid(String raw) {
        if (raw == null) return "";
        String s = raw;
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        if ("<unknown ssid>".equalsIgnoreCase(s.trim()) || "0x".equalsIgnoreCase(s.trim())) {
            return "";
        }
        return s;
    }

    /**
     * Privacy-safe session alias for diagnostic logs (never leaks real SSIDs or passwords).
     */
    public static String aliasSsid(String ssid, Map<String, String> sessionAliasMap) {
        String normalized = normalizeSsid(ssid);
        if (normalized.isEmpty()) return "<none>";
        if (sessionAliasMap == null) return "<redacted>";
        String existing = sessionAliasMap.get(normalized);
        if (existing != null) return existing;
        int idx = sessionAliasMap.size();
        String suffix = idx < 26 ? String.valueOf((char) ('A' + idx)) : String.valueOf(idx + 1);
        String alias = "SSID#" + suffix;
        sessionAliasMap.put(normalized, alias);
        return alias;
    }
}
