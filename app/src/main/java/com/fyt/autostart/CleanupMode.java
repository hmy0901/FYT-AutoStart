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
    public static final String FYT_OEM = "fyt_oem";
    public static final String NATIVE_BG = "native_bg";
    public static final String RECENTS_A11Y = "recents_a11y";
    public static final String SHIZUKU = "shizuku";

    public static final String ACTION_KIND_NONE = "none";
    public static final String ACTION_KIND_OEM_CLEANUP = "oem_cleanup";
    public static final String ACTION_KIND_BG_RECLAIM = "bg_reclaim";
    public static final String ACTION_KIND_RECENTS_REMOVE = "recents_remove";
    public static final String ACTION_KIND_SHELL_BG_OR_FORCE_STOP = "shell_cleanup";

    public static final String EFFECT_NONE = "NONE";
    public static final String EFFECT_RECENTS_ONLY = "RECENTS_ONLY";
    public static final String EFFECT_PROCESS_RECLAIM = "PROCESS_RECLAIM";
    public static final String EFFECT_PROCESS_OR_FORCE_STOP = "PROCESS_OR_FORCE_STOP_OPT_IN";
    public static final String EFFECT_OEM_UNVERIFIED = "OEM_UNVERIFIED";

    private CleanupMode() {}

    public static String normalize(String raw) {
        if (FYT_OEM.equals(raw)) return FYT_OEM;
        if (NATIVE_BG.equals(raw)) return NATIVE_BG;
        if (RECENTS_A11Y.equals(raw)) return RECENTS_A11Y;
        if (SHIZUKU.equals(raw)) return SHIZUKU;
        return AUTO;
    }

    public static String formatSessionId(long sessionToken, long wallTimeMs) {
        return "cln-" + sessionToken + "-" + wallTimeMs;
    }

    public static String getDisplayName(String mode) {
        String m = normalize(mode);
        switch (m) {
            case FYT_OEM:
                return "FYT 原廠清理（依裝置支援）";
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
        if (ACTION_KIND_OEM_CLEANUP.equals(actionKind)) {
            return "FYT 原廠清理介面（須經實車 ROM 與權限驗證）";
        }
        if (ACTION_KIND_RECENTS_REMOVE.equals(actionKind)) {
            return "移除最近任務卡片（僅 RECENTS，不等同終止程序）";
        }
        if (ACTION_KIND_BG_RECLAIM.equals(actionKind)) {
            return "請求回收快取背景程序（不移除卡片，無法驗證程序終止）";
        }
        if (ACTION_KIND_SHELL_BG_OR_FORCE_STOP.equals(actionKind)) {
            return "Shizuku 背景回收／已同意項目強制停止（以 pidof 驗證）";
        }
        return "未執行清理";
    }

    /**
     * Device-level capability & execution status of a cleanup backend.
     */
    public enum BackendStatus {
        AVAILABLE,
        PERMISSION_REQUIRED,
        BACKEND_OFFLINE,
        UNSUPPORTED,
        UNVERIFIED_ON_PLATFORM,
        BLOCKED_SAFETY_GUARD,
        NOT_FOUND,
        COMPATIBLE_UNVERIFIED,
        CONNECTED,
        VERIFIED,
        DENIED,
        UNKNOWN_ROM,
        OEM_INTERFACE_NOT_VERIFIED,
        OEM_SCOPE_UNSAFE,
        SELF_PRESERVATION_UNVERIFIED
    }

    /**
     * Honest per-item cleanup outcome taxonomy separating RECENTS, PROCESS, STOPPED_FLAG, and USER_OBSERVED.
     */
    public enum CleanupItemStatus {
        TASK_REMOVED_CONFIRMED,
        PROCESS_GONE_CONFIRMED,
        STOPPED_FLAG_TRANSITION_CONFIRMED,
        FORCE_STOP_CONFIRMED,
        USER_OBSERVED,
        PROCESS_RESTARTED_OBSERVED,
        REQUEST_SENT_UNVERIFIED,
        SKIPPED_NOT_RUNNING,
        SKIPPED_PROTECTED,
        SKIPPED_USER_EXCLUDED,
        SKIPPED_ACTIVE_OR_FOREGROUND,
        SKIPPED_UNKNOWN,
        SKIPPED_NOT_INSTALLED,
        UNSUPPORTED,
        PERMISSION_REQUIRED,
        OEM_INTERFACE_NOT_VERIFIED,
        OEM_SCOPE_UNSAFE,
        SELF_PRESERVATION_UNVERIFIED,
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
        public final Set<String> explicitTargetPackages;
        public final boolean parkedSafetyConfirmed;
        public final int maxCardsPerSession;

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
            this(sessionToken, triggerSource, requestedMode, scope, launchQueue, userExcludedPackages,
                    shizukuForceStopEnabled, shizukuForceStopConsentedPackages, cancelFlag,
                    deadlineElapsedMs, Collections.emptySet(), false, 18);
        }

        public CleanupRequest(long sessionToken,
                              String triggerSource,
                              String requestedMode,
                              String scope,
                              List<LaunchItem> launchQueue,
                              Set<String> userExcludedPackages,
                              boolean shizukuForceStopEnabled,
                              Set<String> shizukuForceStopConsentedPackages,
                              AtomicBoolean cancelFlag,
                              long deadlineElapsedMs,
                              Set<String> explicitTargetPackages,
                              boolean parkedSafetyConfirmed,
                              int maxCardsPerSession) {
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
            this.explicitTargetPackages = explicitTargetPackages == null
                    ? Collections.emptySet()
                    : Collections.unmodifiableSet(new java.util.LinkedHashSet<>(explicitTargetPackages));
            this.parkedSafetyConfirmed = parkedSafetyConfirmed;
            this.maxCardsPerSession = Math.max(1, Math.min(18, maxCardsPerSession));
        }
    }

    public static final class CleanupResult {
        public final String sessionId;
        public final long wallTimeMs;
        public final String triggerSource;
        public final String requestedMode;
        public final String actualBackend;
        public final String actionKind;
        public final String requestedEffect;
        public final String scope;
        public final BackendStatus backendStatus;
        public final int candidateCount;
        public final int excludedCount;
        public final int attemptedCount;
        public final int confirmedCount;
        public final int confirmedTaskRemovedCount;
        public final int confirmedProcessGoneCount;
        public final int confirmedStoppedFlagCount;
        public final int restartedProcessCount;
        public final int unverifiedCount;
        public final int failedCount;
        public final boolean cancelled;
        public final boolean timedOut;
        public final long durationMs;
        public final String beforeAfterEvidence;
        public final String summaryReason;
        public final String limitationNote;
        public final List<CleanupItemResult> items;

        /**
         * Backward-compatible 19-arg constructor (derives split RECENTS / PROCESS counts from items).
         */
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
            this(
                    formatSessionId(0L, wallTimeMs),
                    wallTimeMs,
                    triggerSource,
                    requestedMode,
                    actualBackend,
                    actionKind,
                    inferEffectFromActionKind(actionKind),
                    scope,
                    backendStatus,
                    candidateCount,
                    excludedCount,
                    attemptedCount,
                    deriveTaskConfirmed(items, actionKind, confirmedCount),
                    deriveProcessConfirmed(items, actionKind, confirmedCount),
                    countByStatus(items, CleanupItemStatus.PROCESS_RESTARTED_OBSERVED),
                    unverifiedCount,
                    failedCount,
                    cancelled,
                    timedOut,
                    durationMs,
                    "",
                    summaryReason,
                    limitationNote,
                    items);
        }

        /**
         * 24-arg constructor (derives confirmedStoppedFlagCount from items; preserves Phase 1 callers).
         */
        public CleanupResult(String sessionId,
                             long wallTimeMs,
                             String triggerSource,
                             String requestedMode,
                             String actualBackend,
                             String actionKind,
                             String requestedEffect,
                             String scope,
                             BackendStatus backendStatus,
                             int candidateCount,
                             int excludedCount,
                             int attemptedCount,
                             int confirmedTaskRemovedCount,
                             int confirmedProcessGoneCount,
                             int restartedProcessCount,
                             int unverifiedCount,
                             int failedCount,
                             boolean cancelled,
                             boolean timedOut,
                             long durationMs,
                             String beforeAfterEvidence,
                             String summaryReason,
                             String limitationNote,
                             List<CleanupItemResult> items) {
            this(sessionId, wallTimeMs, triggerSource, requestedMode, actualBackend, actionKind,
                    requestedEffect, scope, backendStatus, candidateCount, excludedCount, attemptedCount,
                    confirmedTaskRemovedCount, confirmedProcessGoneCount,
                    countDistinctPackagesByStatus(items, CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED),
                    restartedProcessCount, unverifiedCount, failedCount, cancelled, timedOut, durationMs,
                    beforeAfterEvidence, summaryReason, limitationNote, items);
        }

        /**
         * Full constructor with explicit sessionId, requestedEffect, before/after evidence, and
         * strictly separated RECENTS, PROCESS, and STOPPED_FLAG confirmed counters.
         */
        public CleanupResult(String sessionId,
                             long wallTimeMs,
                             String triggerSource,
                             String requestedMode,
                             String actualBackend,
                             String actionKind,
                             String requestedEffect,
                             String scope,
                             BackendStatus backendStatus,
                             int candidateCount,
                             int excludedCount,
                             int attemptedCount,
                             int confirmedTaskRemovedCount,
                             int confirmedProcessGoneCount,
                             int confirmedStoppedFlagCount,
                             int restartedProcessCount,
                             int unverifiedCount,
                             int failedCount,
                             boolean cancelled,
                             boolean timedOut,
                             long durationMs,
                             String beforeAfterEvidence,
                             String summaryReason,
                             String limitationNote,
                             List<CleanupItemResult> items) {
            this.sessionId = (sessionId == null || sessionId.isEmpty())
                    ? formatSessionId(0L, wallTimeMs) : sessionId;
            this.wallTimeMs = wallTimeMs;
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.requestedMode = normalize(requestedMode);
            this.actualBackend = actualBackend == null ? "" : actualBackend;
            this.actionKind = actionKind == null ? ACTION_KIND_NONE : actionKind;
            this.requestedEffect = (requestedEffect == null || requestedEffect.isEmpty())
                    ? inferEffectFromActionKind(this.actionKind) : requestedEffect;
            this.scope = BackgroundCleanupPolicy.normalizeScope(scope);
            this.backendStatus = backendStatus == null ? BackendStatus.UNSUPPORTED : backendStatus;
            this.candidateCount = candidateCount;
            this.excludedCount = excludedCount;
            this.attemptedCount = attemptedCount;
            this.confirmedTaskRemovedCount = Math.max(0, confirmedTaskRemovedCount);
            this.confirmedProcessGoneCount = Math.max(0, confirmedProcessGoneCount);
            this.confirmedStoppedFlagCount = Math.max(0, confirmedStoppedFlagCount);
            this.restartedProcessCount = Math.max(0, restartedProcessCount);
            // Deduplicate distinct confirmed packages so one app having both RECENTS and STOPPED_FLAG
            // is NEVER double-counted in confirmedCount.
            int distinctConfirmedPkgs = countDistinctConfirmedPackages(items);
            this.confirmedCount = distinctConfirmedPkgs > 0
                    ? distinctConfirmedPkgs
                    : Math.max(Math.max(this.confirmedTaskRemovedCount, this.confirmedProcessGoneCount),
                    this.confirmedStoppedFlagCount);
            this.unverifiedCount = unverifiedCount;
            this.failedCount = failedCount;
            this.cancelled = cancelled;
            this.timedOut = timedOut;
            this.durationMs = Math.max(0L, durationMs);
            this.beforeAfterEvidence = beforeAfterEvidence == null ? "" : beforeAfterEvidence;
            this.summaryReason = summaryReason == null ? "" : summaryReason;
            this.limitationNote = limitationNote == null ? "" : limitationNote;
            this.items = items == null
                    ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(items));
        }

        private static String inferEffectFromActionKind(String actionKind) {
            if (ACTION_KIND_RECENTS_REMOVE.equals(actionKind)) return EFFECT_RECENTS_ONLY;
            if (ACTION_KIND_BG_RECLAIM.equals(actionKind)) return EFFECT_PROCESS_RECLAIM;
            if (ACTION_KIND_SHELL_BG_OR_FORCE_STOP.equals(actionKind)) return EFFECT_PROCESS_OR_FORCE_STOP;
            if (ACTION_KIND_OEM_CLEANUP.equals(actionKind)) return EFFECT_OEM_UNVERIFIED;
            return EFFECT_NONE;
        }

        private static int countDistinctPackagesByStatus(List<CleanupItemResult> list, CleanupItemStatus target) {
            if (list == null) return 0;
            java.util.HashSet<String> pkgs = new java.util.HashSet<>();
            for (CleanupItemResult item : list) {
                if (item != null && item.status == target && !item.packageName.isEmpty()) {
                    pkgs.add(item.packageName);
                }
            }
            return pkgs.size();
        }

        private static int countDistinctConfirmedPackages(List<CleanupItemResult> list) {
            if (list == null) return 0;
            java.util.HashSet<String> pkgs = new java.util.HashSet<>();
            for (CleanupItemResult item : list) {
                if (item == null || item.packageName.isEmpty()) continue;
                if (item.status == CleanupItemStatus.TASK_REMOVED_CONFIRMED
                        || item.status == CleanupItemStatus.PROCESS_GONE_CONFIRMED
                        || item.status == CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED
                        || item.status == CleanupItemStatus.FORCE_STOP_CONFIRMED) {
                    pkgs.add(item.packageName);
                }
            }
            return pkgs.size();
        }

        private static int countByStatus(List<CleanupItemResult> list, CleanupItemStatus target) {
            if (list == null) return 0;
            int c = 0;
            for (CleanupItemResult item : list) {
                if (item != null && item.status == target) c++;
            }
            return c;
        }

        private static int deriveTaskConfirmed(List<CleanupItemResult> list, String actionKind, int fallback) {
            int fromItems = countByStatus(list, CleanupItemStatus.TASK_REMOVED_CONFIRMED);
            if (fromItems > 0) return fromItems;
            return ACTION_KIND_RECENTS_REMOVE.equals(actionKind) ? Math.max(0, fallback) : 0;
        }

        private static int deriveProcessConfirmed(List<CleanupItemResult> list, String actionKind, int fallback) {
            int fromItems = countByStatus(list, CleanupItemStatus.PROCESS_GONE_CONFIRMED)
                    + countByStatus(list, CleanupItemStatus.FORCE_STOP_CONFIRMED);
            if (fromItems > 0) return fromItems;
            return ACTION_KIND_SHELL_BG_OR_FORCE_STOP.equals(actionKind) ? Math.max(0, fallback) : 0;
        }

        public String toCompactSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("會話=").append(sessionId);
            sb.append(", 後端=").append(actualBackend.isEmpty() ? "<none>" : actualBackend);
            sb.append(", 狀態=").append(backendStatus.name());
            sb.append(", 候選=").append(candidateCount);
            sb.append(", 排除=").append(excludedCount);
            sb.append(", 嘗試=").append(attemptedCount);
            sb.append(", 任務移除確認=").append(confirmedTaskRemovedCount);
            sb.append(", 程序回收確認=").append(confirmedProcessGoneCount);
            if (confirmedStoppedFlagCount > 0) sb.append(", stopped轉變=").append(confirmedStoppedFlagCount);
            if (restartedProcessCount > 0) sb.append(", 程序重啟=").append(restartedProcessCount);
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

        /**
         * Concise, honest UI caption separating backend, RECENTS confirmed, PROCESS confirmed, and unverified.
         */
        public String toUiEvidenceLine() {
            String backendLabel;
            if (actualBackend.isEmpty()) {
                backendLabel = "無可用後端";
            } else if (NATIVE_BG.equals(actualBackend)) {
                backendLabel = "原生背景回收";
            } else if (RECENTS_A11Y.equals(actualBackend)) {
                backendLabel = "最近任務無障礙";
            } else if (SHIZUKU.equals(actualBackend)) {
                backendLabel = "Shizuku";
            } else if (FYT_OEM.equals(actualBackend)) {
                backendLabel = "FYT 原廠";
            } else {
                backendLabel = actualBackend;
            }
            StringBuilder sb = new StringBuilder();
            sb.append(backendLabel);
            sb.append("｜任務移除確認 ").append(confirmedTaskRemovedCount);
            sb.append("・程序回收確認 ").append(confirmedProcessGoneCount);
            if (confirmedStoppedFlagCount > 0) {
                sb.append("・stopped轉變 ").append(confirmedStoppedFlagCount);
            }
            if (restartedProcessCount > 0) {
                sb.append("・重啟 ").append(restartedProcessCount);
            }
            sb.append("・未驗證 ").append(unverifiedCount);
            if (failedCount > 0) {
                sb.append("・失敗 ").append(failedCount);
            }
            return sb.toString();
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("sessionId", sessionId);
                obj.put("wallTimeMs", wallTimeMs);
                obj.put("triggerSource", triggerSource);
                obj.put("requestedMode", requestedMode);
                obj.put("actualBackend", actualBackend);
                obj.put("actionKind", actionKind);
                obj.put("requestedEffect", requestedEffect);
                obj.put("scope", scope);
                obj.put("backendStatus", backendStatus.name());
                obj.put("candidateCount", candidateCount);
                obj.put("excludedCount", excludedCount);
                obj.put("attemptedCount", attemptedCount);
                obj.put("confirmedCount", confirmedCount);
                obj.put("confirmedTaskRemovedCount", confirmedTaskRemovedCount);
                obj.put("confirmedProcessGoneCount", confirmedProcessGoneCount);
                obj.put("confirmedStoppedFlagCount", confirmedStoppedFlagCount);
                obj.put("restartedProcessCount", restartedProcessCount);
                obj.put("unverifiedCount", unverifiedCount);
                obj.put("failedCount", failedCount);
                obj.put("cancelled", cancelled);
                obj.put("timedOut", timedOut);
                obj.put("durationMs", durationMs);
                obj.put("beforeAfterEvidence", beforeAfterEvidence);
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
                obj.put("itemsTotalCount", items.size());
                obj.put("itemsTruncated", items.size() > limit);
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
                String actionKind = obj.optString("actionKind", ACTION_KIND_NONE);
                int legacyConfirmed = obj.optInt("confirmedCount", 0);
                int taskConf = obj.has("confirmedTaskRemovedCount")
                        ? obj.optInt("confirmedTaskRemovedCount", 0)
                        : deriveTaskConfirmed(list, actionKind, legacyConfirmed);
                int procConf = obj.has("confirmedProcessGoneCount")
                        ? obj.optInt("confirmedProcessGoneCount", 0)
                        : deriveProcessConfirmed(list, actionKind, legacyConfirmed);
                int stoppedConf = obj.has("confirmedStoppedFlagCount")
                        ? obj.optInt("confirmedStoppedFlagCount", 0)
                        : countDistinctPackagesByStatus(list, CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED);
                int restarted = obj.optInt("restartedProcessCount",
                        countByStatus(list, CleanupItemStatus.PROCESS_RESTARTED_OBSERVED));
                long wallMs = obj.optLong("wallTimeMs", 0L);

                return new CleanupResult(
                        obj.optString("sessionId", formatSessionId(0L, wallMs)),
                        wallMs,
                        obj.optString("triggerSource", ""),
                        obj.optString("requestedMode", AUTO),
                        obj.optString("actualBackend", ""),
                        actionKind,
                        obj.optString("requestedEffect", inferEffectFromActionKind(actionKind)),
                        obj.optString("scope", BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS),
                        status,
                        obj.optInt("candidateCount", 0),
                        obj.optInt("excludedCount", 0),
                        obj.optInt("attemptedCount", 0),
                        taskConf,
                        procConf,
                        stoppedConf,
                        restarted,
                        obj.optInt("unverifiedCount", 0),
                        obj.optInt("failedCount", 0),
                        obj.optBoolean("cancelled", false),
                        obj.optBoolean("timedOut", false),
                        obj.optLong("durationMs", 0L),
                        obj.optString("beforeAfterEvidence", ""),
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
