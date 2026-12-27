package com.fyt.autostart;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared types, result taxonomy, and backend contract for multi-mode safe background cleanup.
 */
public final class CleanupMode {
    public static final String AUTO = "auto";
    public static final String NATIVE_BG = "native_bg";
    public static final String RECENTS_A11Y = "recents_a11y";
    public static final String SHIZUKU = "shizuku";

    public static final String ACTION_KIND_NONE = "none";
    public static final String ACTION_KIND_BG_RECLAIM = "bg_reclaim";
    public static final String ACTION_KIND_RECENTS_REMOVE = "recents_remove";
    public static final String ACTION_KIND_SHELL_BG_OR_FORCE_STOP = "shell_cleanup";

    private CleanupMode() {}

    public static String normalize(String raw) {
        if (NATIVE_BG.equals(raw)) return NATIVE_BG;
        if (RECENTS_A11Y.equals(raw)) return RECENTS_A11Y;
        if (SHIZUKU.equals(raw)) return SHIZUKU;
        return AUTO;
    }

    public static String getDisplayName(String mode) {
        String m = normalize(mode);
        switch (m) {
            case NATIVE_BG:
                return "原生背景程序清理（免 Root）";
            case RECENTS_A11Y:
                return "最近使用任務清理（獨立無障礙）";
            case SHIZUKU:
                return "Shizuku 進階清理（選用）";
            case AUTO:
            default:
                return "自動選擇（推薦）";
        }
    }

    public static String getActionKindLabel(String actionKind) {
        if (ACTION_KIND_RECENTS_REMOVE.equals(actionKind)) {
            return "移除最近任務卡片（不等同終止程序）";
        }
        if (ACTION_KIND_BG_RECLAIM.equals(actionKind)) {
            return "請求回收快取背景程序（不等同清除任務或強制停止）";
        }
        if (ACTION_KIND_SHELL_BG_OR_FORCE_STOP.equals(actionKind)) {
            return "Shizuku 背景回收／已授權項目強制停止";
        }
        return "未執行清理";
    }

    /**
     * Device-level status of a cleanup backend.
     */
    public enum BackendStatus {
        AVAILABLE,
        PERMISSION_REQUIRED,
        BACKEND_OFFLINE,
        UNSUPPORTED,
        UNVERIFIED_ON_PLATFORM,
        BLOCKED_SAFETY_GUARD
    }

    /**
     * Honest per-item cleanup outcome taxonomy.
     */
    public enum CleanupItemStatus {
        TASK_REMOVED_CONFIRMED,
        PROCESS_GONE_CONFIRMED,
        REQUEST_SENT_UNVERIFIED,
        SKIPPED_PROTECTED,
        SKIPPED_USER_EXCLUDED,
        SKIPPED_ACTIVE_OR_FOREGROUND,
        SKIPPED_UNKNOWN,
        SKIPPED_NOT_INSTALLED,
        UNSUPPORTED,
        PERMISSION_REQUIRED,
        FAILED,
        TIMEOUT,
        CANCELLED
    }

    public static final class CleanupItemResult {
        public final String packageName;
        public final CleanupItemStatus status;
        public final String detail;

        public CleanupItemResult(String packageName, CleanupItemStatus status, String detail) {
            this.packageName = packageName == null ? "" : packageName;
            this.status = status == null ? CleanupItemStatus.FAILED : status;
            this.detail = detail == null ? "" : detail;
        }
    }

    public static final class CleanupRequest {
        public final long sessionToken;
        public final String triggerSource;
        public final String requestedMode;
        public final String scope;
        public final List<LaunchItem> launchQueue;
        public final Set<String> userExcludedPackages;
        public final boolean shizukuForceStopEnabled;
        public final Set<String> shizukuForceStopConsentedPackages;
        public final AtomicBoolean cancelFlag;
        public final long deadlineElapsedMs;

        public CleanupRequest(long sessionToken,
                              String triggerSource,
                              String requestedMode,
                              String scope,
                              List<LaunchItem> launchQueue,
                              Set<String> userExcludedPackages,
                              boolean shizukuForceStopEnabled,
                              Set<String> shizukuForceStopConsentedPackages,
                              AtomicBoolean cancelFlag,
                              long deadlineElapsedMs) {
            this.sessionToken = sessionToken;
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.requestedMode = normalize(requestedMode);
            this.scope = BackgroundCleanupPolicy.normalizeScope(scope);
            this.launchQueue = launchQueue == null
                    ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(launchQueue));
            this.userExcludedPackages = userExcludedPackages == null
                    ? Collections.emptySet() : Collections.unmodifiableSet(userExcludedPackages);
            this.shizukuForceStopEnabled = shizukuForceStopEnabled;
            this.shizukuForceStopConsentedPackages = shizukuForceStopConsentedPackages == null
                    ? Collections.emptySet() : Collections.unmodifiableSet(shizukuForceStopConsentedPackages);
            this.cancelFlag = cancelFlag == null ? new AtomicBoolean(false) : cancelFlag;
            this.deadlineElapsedMs = deadlineElapsedMs;
        }
    }

    public static final class CleanupResult {
        public final long wallTimeMs;
        public final String triggerSource;
        public final String requestedMode;
        public final String actualBackend;
        public final String actionKind;
        public final String scope;
        public final BackendStatus backendStatus;
        public final int candidateCount;
        public final int excludedCount;
        public final int attemptedCount;
        public final int confirmedCount;
        public final int unverifiedCount;
        public final int failedCount;
        public final boolean cancelled;
        public final boolean timedOut;
        public final long durationMs;
        public final String summaryReason;
        public final String limitationNote;
        public final List<CleanupItemResult> items;

        public CleanupResult(long wallTimeMs,
                             String triggerSource,
                             String requestedMode,
                             String actualBackend,
                             String actionKind,
                             String scope,
                             BackendStatus backendStatus,
                             int candidateCount,
                             int excludedCount,
                             int attemptedCount,
                             int confirmedCount,
                             int unverifiedCount,
                             int failedCount,
                             boolean cancelled,
                             boolean timedOut,
                             long durationMs,
                             String summaryReason,
                             String limitationNote,
                             List<CleanupItemResult> items) {
            this.wallTimeMs = wallTimeMs;
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.requestedMode = normalize(requestedMode);
            this.actualBackend = actualBackend == null ? "" : actualBackend;
            this.actionKind = actionKind == null ? ACTION_KIND_NONE : actionKind;
            this.scope = BackgroundCleanupPolicy.normalizeScope(scope);
            this.backendStatus = backendStatus == null ? BackendStatus.UNSUPPORTED : backendStatus;
            this.candidateCount = candidateCount;
            this.excludedCount = excludedCount;
            this.attemptedCount = attemptedCount;
            this.confirmedCount = confirmedCount;
            this.unverifiedCount = unverifiedCount;
            this.failedCount = failedCount;
            this.cancelled = cancelled;
            this.timedOut = timedOut;
            this.durationMs = Math.max(0L, durationMs);
            this.summaryReason = summaryReason == null ? "" : summaryReason;
            this.limitationNote = limitationNote == null ? "" : limitationNote;
            this.items = items == null
                    ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(items));
        }

        public String toCompactSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("模式=").append(actualBackend.isEmpty() ? requestedMode : actualBackend);
            sb.append(", 狀態=").append(backendStatus.name());
            sb.append(", 候選=").append(candidateCount);
            sb.append(", 排除=").append(excludedCount);
            sb.append(", 嘗試=").append(attemptedCount);
            sb.append(", 已確認=").append(confirmedCount);
            sb.append(", 未驗證=").append(unverifiedCount);
            if (failedCount > 0) sb.append(", 失敗=").append(failedCount);
            if (cancelled) sb.append(", 已取消");
            if (timedOut) sb.append(", 逾時");
            sb.append(" (").append(durationMs).append("ms)");
            if (!summaryReason.isEmpty()) {
                sb.append(" — ").append(summaryReason);
            }
            return sb.toString();
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("wallTimeMs", wallTimeMs);
                obj.put("triggerSource", triggerSource);
                obj.put("requestedMode", requestedMode);
                obj.put("actualBackend", actualBackend);
                obj.put("actionKind", actionKind);
                obj.put("scope", scope);
                obj.put("backendStatus", backendStatus.name());
                obj.put("candidateCount", candidateCount);
                obj.put("excludedCount", excludedCount);
                obj.put("attemptedCount", attemptedCount);
                obj.put("confirmedCount", confirmedCount);
                obj.put("unverifiedCount", unverifiedCount);
                obj.put("failedCount", failedCount);
                obj.put("cancelled", cancelled);
                obj.put("timedOut", timedOut);
                obj.put("durationMs", durationMs);
                obj.put("summaryReason", summaryReason);
                obj.put("limitationNote", limitationNote);
                JSONArray arr = new JSONArray();
                int limit = Math.min(items.size(), 60);
                for (int i = 0; i < limit; i++) {
                    CleanupItemResult item = items.get(i);
                    JSONObject io = new JSONObject();
                    io.put("pkg", item.packageName);
                    io.put("status", item.status.name());
                    io.put("detail", item.detail);
                    arr.put(io);
                }
                obj.put("items", arr);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        public static CleanupResult fromJson(String jsonStr) {
            if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
            try {
                JSONObject obj = new JSONObject(jsonStr);
                BackendStatus status;
                try {
                    status = BackendStatus.valueOf(obj.optString("backendStatus", BackendStatus.UNSUPPORTED.name()));
                } catch (IllegalArgumentException e) {
                    status = BackendStatus.UNSUPPORTED;
                }
                List<CleanupItemResult> list = new ArrayList<>();
                JSONArray arr = obj.optJSONArray("items");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject io = arr.optJSONObject(i);
                        if (io == null) continue;
                        CleanupItemStatus st;
                        try {
                            st = CleanupItemStatus.valueOf(io.optString("status", CleanupItemStatus.FAILED.name()));
                        } catch (IllegalArgumentException e) {
                            st = CleanupItemStatus.FAILED;
                        }
                        list.add(new CleanupItemResult(
                                io.optString("pkg", ""), st, io.optString("detail", "")));
                    }
                }
                return new CleanupResult(
                        obj.optLong("wallTimeMs", 0L),
                        obj.optString("triggerSource", ""),
                        obj.optString("requestedMode", AUTO),
                        obj.optString("actualBackend", ""),
                        obj.optString("actionKind", ACTION_KIND_NONE),
                        obj.optString("scope", BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS),
                        status,
                        obj.optInt("candidateCount", 0),
                        obj.optInt("excludedCount", 0),
                        obj.optInt("attemptedCount", 0),
                        obj.optInt("confirmedCount", 0),
                        obj.optInt("unverifiedCount", 0),
                        obj.optInt("failedCount", 0),
                        obj.optBoolean("cancelled", false),
                        obj.optBoolean("timedOut", false),
                        obj.optLong("durationMs", 0L),
                        obj.optString("summaryReason", ""),
                        obj.optString("limitationNote", ""),
                        list);
            } catch (JSONException e) {
                return null;
            }
        }
    }

    public interface CleanupBackend {
        String getBackendId();
        CleanupResult execute(android.content.Context context, CleanupRequest request);
    }
}
