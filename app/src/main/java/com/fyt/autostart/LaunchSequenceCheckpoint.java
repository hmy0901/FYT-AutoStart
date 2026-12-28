package com.fyt.autostart;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java + synchronous-commit sequence checkpoint for safe recovery after legitimate process
 * termination/reopen without ever attempting to bypass Android force-stop semantics.
 *
 * <p>Strictly isolated from {@link FytCleanupDiagnosticSession}: opening diagnostics never creates
 * or resumes a launch sequence checkpoint.</p>
 */
public final class LaunchSequenceCheckpoint {
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_SEQUENCE_CHECKPOINT = "launch_sequence_checkpoint_json";

    public enum State {
        IDLE,
        PREPARED,
        CLEANUP_IN_PROGRESS,
        CLEANUP_VERIFIED,
        CLEANUP_UNVERIFIED,
        CLEANUP_ABORTED,
        WAITING,
        LAUNCH_ITEM,
        COMPLETED,
        CANCELLED,
        INTERRUPTED_UNKNOWN
    }

    public enum RecoveryAction {
        NONE,
        DISCARD_STALE,
        WAIT_USER_CONFIRMATION,
        SAFE_RESUME_REMAINING
    }

    public static final class Checkpoint {
        public final String sessionId;
        public final String triggerSource;
        public final int bootCount;
        public final String queueFingerprint;
        public final int queueSize;
        public final State state;
        public final int currentIndex;
        public final int completedCount;
        public final boolean cleanupAttempted;
        public final String cleanupBackend;
        public final String cleanupOutcome;
        public final int ownerProcessPid;
        public final long createdWallTimeMs;
        public final long updatedWallTimeMs;
        public final long deadlineWallTimeMs;
        public final boolean cancelled;
        public final boolean interruptedNonIdempotent;
        public final String reason;

        public Checkpoint(String sessionId,
                          String triggerSource,
                          int bootCount,
                          String queueFingerprint,
                          int queueSize,
                          State state,
                          int currentIndex,
                          int completedCount,
                          boolean cleanupAttempted,
                          String cleanupBackend,
                          String cleanupOutcome,
                          int ownerProcessPid,
                          long createdWallTimeMs,
                          long updatedWallTimeMs,
                          long deadlineWallTimeMs,
                          boolean cancelled,
                          boolean interruptedNonIdempotent,
                          String reason) {
            this.sessionId = safe(sessionId);
            this.triggerSource = safe(triggerSource);
            this.bootCount = bootCount;
            this.queueFingerprint = safe(queueFingerprint);
            this.queueSize = Math.max(0, queueSize);
            this.state = state == null ? State.IDLE : state;
            this.currentIndex = Math.max(0, currentIndex);
            this.completedCount = Math.max(0, completedCount);
            this.cleanupAttempted = cleanupAttempted;
            this.cleanupBackend = safe(cleanupBackend);
            this.cleanupOutcome = safe(cleanupOutcome);
            this.ownerProcessPid = ownerProcessPid;
            this.createdWallTimeMs = createdWallTimeMs;
            this.updatedWallTimeMs = updatedWallTimeMs;
            this.deadlineWallTimeMs = deadlineWallTimeMs;
            this.cancelled = cancelled;
            this.interruptedNonIdempotent = interruptedNonIdempotent;
            this.reason = safe(reason);
        }

        public boolean isTerminal() {
            return state == State.IDLE || state == State.COMPLETED || state == State.CANCELLED;
        }

        public Checkpoint withTransition(State nextState,
                                         int nextIndex,
                                         int nextCompletedCount,
                                         boolean nextCleanupAttempted,
                                         String nextCleanupBackend,
                                         String nextCleanupOutcome,
                                         boolean nextCancelled,
                                         boolean nextNonIdempotent,
                                         String nextReason,
                                         long nowWallMs) {
            return new Checkpoint(
                    sessionId,
                    triggerSource,
                    bootCount,
                    queueFingerprint,
                    queueSize,
                    nextState,
                    nextIndex,
                    nextCompletedCount,
                    nextCleanupAttempted,
                    nextCleanupBackend,
                    nextCleanupOutcome,
                    ownerProcessPid,
                    createdWallTimeMs,
                    nowWallMs,
                    deadlineWallTimeMs,
                    nextCancelled,
                    nextNonIdempotent,
                    nextReason);
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("sessionId", sessionId);
                o.put("triggerSource", triggerSource);
                o.put("bootCount", bootCount);
                o.put("queueFingerprint", queueFingerprint);
                o.put("queueSize", queueSize);
                o.put("state", state.name());
                o.put("currentIndex", currentIndex);
                o.put("completedCount", completedCount);
                o.put("cleanupAttempted", cleanupAttempted);
                o.put("cleanupBackend", cleanupBackend);
                o.put("cleanupOutcome", cleanupOutcome);
                o.put("ownerProcessPid", ownerProcessPid);
                o.put("createdWallTimeMs", createdWallTimeMs);
                o.put("updatedWallTimeMs", updatedWallTimeMs);
                o.put("deadlineWallTimeMs", deadlineWallTimeMs);
                o.put("cancelled", cancelled);
                o.put("interruptedNonIdempotent", interruptedNonIdempotent);
                o.put("reason", reason);
            } catch (JSONException ignored) {
            }
            return o;
        }

        public static Checkpoint fromJson(String jsonStr) {
            if (jsonStr == null || jsonStr.trim().isEmpty()) return null;
            try {
                JSONObject o = new JSONObject(jsonStr);
                State st;
                try {
                    st = State.valueOf(o.optString("state", State.IDLE.name()));
                } catch (IllegalArgumentException e) {
                    st = State.INTERRUPTED_UNKNOWN;
                }
                return new Checkpoint(
                        o.optString("sessionId", ""),
                        o.optString("triggerSource", ""),
                        o.optInt("bootCount", -1),
                        o.optString("queueFingerprint", ""),
                        o.optInt("queueSize", 0),
                        st,
                        o.optInt("currentIndex", 0),
                        o.optInt("completedCount", 0),
                        o.optBoolean("cleanupAttempted", false),
                        o.optString("cleanupBackend", ""),
                        o.optString("cleanupOutcome", ""),
                        o.optInt("ownerProcessPid", -1),
                        o.optLong("createdWallTimeMs", 0L),
                        o.optLong("updatedWallTimeMs", 0L),
                        o.optLong("deadlineWallTimeMs", 0L),
                        o.optBoolean("cancelled", false),
                        o.optBoolean("interruptedNonIdempotent", false),
                        o.optString("reason", ""));
            } catch (JSONException e) {
                return null;
            }
        }
    }

    public static final class RecoveryDecision {
        public final RecoveryAction action;
        public final int resumeFromIndex;
        public final String reason;

        public RecoveryDecision(RecoveryAction action, int resumeFromIndex, String reason) {
            this.action = action == null ? RecoveryAction.NONE : action;
            this.resumeFromIndex = Math.max(0, resumeFromIndex);
            this.reason = safe(reason);
        }
    }

    private LaunchSequenceCheckpoint() {}

    /**
     * Computes a privacy-safe deterministic fingerprint of the launch queue structure
     * (never embeds raw user search queries).
     */
    public static String computeQueueFingerprint(List<LaunchItem> queue) {
        if (queue == null || queue.isEmpty()) return "empty";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < queue.size(); i++) {
            LaunchItem item = queue.get(i);
            if (item == null) continue;
            sb.append(i).append(':')
                    .append(safe(item.getType())).append(':')
                    .append(safe(item.getPackageName())).append(':')
                    .append(item.getDelaySeconds()).append(':')
                    .append(item.getVolumePercent()).append(':')
                    .append(safe(item.getMediaAction())).append(':')
                    .append(safe(item.getTargetPackage())).append(':')
                    .append(item.isRecreateTask()).append(':')
                    .append(safe(item.getSearchQuery()).length()).append(';');
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8 && i < digest.length; i++) {
                hex.append(String.format(Locale.US, "%02x", digest[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            return String.valueOf(sb.toString().hashCode());
        }
    }

    /**
     * Non-idempotent items (media playback keys, playlist search) MUST NOT be silently replayed
     * when process death left their execution status uncertain.
     */
    public static boolean isNonIdempotentItem(LaunchItem item) {
        if (item == null) return false;
        String type = item.getType();
        return LaunchItem.TYPE_MEDIA_KEY.equals(type)
                || LaunchItem.TYPE_PLAYLIST_SEARCH.equals(type);
    }

    /**
     * Pure-Java recovery policy evaluator.
     *
     * <p>Key safety invariants:
     * <ul>
     *   <li>Never replays cleanup automatically after interruption.</li>
     *   <li>Never replays non-idempotent actions (media keys / playlist search) automatically.</li>
     *   <li>Invalidates checkpoints across boot sessions, expired deadlines, or edited queues.</li>
     *   <li>On START_STICKY restart, NEVER blindly re-cleans or restarts ambiguous sequences.</li>
     * </ul>
     * </p>
     */
    public static RecoveryDecision evaluateRecovery(
            Checkpoint cp,
            int currentBootCount,
            String currentQueueFingerprint,
            long nowWallMs,
            int currentPid,
            boolean serviceCurrentlyRunning,
            boolean explicitUserResume) {

        if (cp == null || cp.isTerminal() || cp.cancelled) {
            return new RecoveryDecision(RecoveryAction.NONE, 0, "no_active_checkpoint");
        }
        if (serviceCurrentlyRunning && cp.ownerProcessPid == currentPid) {
            return new RecoveryDecision(RecoveryAction.NONE, cp.currentIndex, "owned_by_active_process");
        }
        if (cp.bootCount >= 0 && currentBootCount >= 0 && cp.bootCount != currentBootCount) {
            return new RecoveryDecision(RecoveryAction.DISCARD_STALE, 0,
                    "stale_boot_session:" + cp.bootCount + "->" + currentBootCount);
        }
        if (cp.deadlineWallTimeMs > 0L && nowWallMs > cp.deadlineWallTimeMs) {
            return new RecoveryDecision(RecoveryAction.DISCARD_STALE, 0, "checkpoint_deadline_expired");
        }
        if (currentQueueFingerprint == null || !currentQueueFingerprint.equals(cp.queueFingerprint)) {
            return new RecoveryDecision(RecoveryAction.DISCARD_STALE, 0, "queue_modified_since_checkpoint");
        }
        if (cp.currentIndex >= cp.queueSize || cp.queueSize == 0) {
            return new RecoveryDecision(RecoveryAction.DISCARD_STALE, 0, "no_remaining_items");
        }

        // If process died during cleanup or non-idempotent step, NEVER auto-replay cleanup or media keys.
        boolean ambiguousState = cp.state == State.CLEANUP_IN_PROGRESS
                || cp.state == State.CLEANUP_ABORTED
                || cp.state == State.INTERRUPTED_UNKNOWN
                || cp.interruptedNonIdempotent;

        int safeResumeIndex = cp.currentIndex;
        if (cp.interruptedNonIdempotent && cp.state == State.LAUNCH_ITEM) {
            // Skip the uncertain non-idempotent item if user later confirms resume
            safeResumeIndex = Math.min(cp.queueSize, cp.currentIndex + 1);
        }

        if (explicitUserResume) {
            if (safeResumeIndex >= cp.queueSize) {
                return new RecoveryDecision(RecoveryAction.DISCARD_STALE, safeResumeIndex,
                        "only_uncertain_last_item_remained");
            }
            return new RecoveryDecision(RecoveryAction.SAFE_RESUME_REMAINING, safeResumeIndex,
                    "user_confirmed_resume_skipping_cleanup_from_index_" + safeResumeIndex);
        }

        if (ambiguousState) {
            return new RecoveryDecision(RecoveryAction.WAIT_USER_CONFIRMATION, safeResumeIndex,
                    "interrupted_in_ambiguous_or_cleanup_phase:" + cp.state.name());
        }

        // Even for deterministic states (WAITING / CLEANUP_VERIFIED / CLEANUP_UNVERIFIED / PREPARED),
        // wait for explicit user confirmation rather than silently re-running on UI reopen or START_STICKY.
        return new RecoveryDecision(RecoveryAction.WAIT_USER_CONFIRMATION, safeResumeIndex,
                "interrupted_process_died:" + cp.ownerProcessPid + "->" + currentPid + ":" + cp.state.name());
    }

    public static int readDeviceBootCount(Context context) {
        if (context == null) return -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            } catch (Exception ignored) {
            }
        }
        return -1;
    }

    public static void saveSync(Context context, Checkpoint checkpoint) {
        if (context == null || checkpoint == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        // Synchronous commit() ensures state survives unexpected process termination.
        sp.edit().putString(KEY_SEQUENCE_CHECKPOINT, checkpoint.toJson().toString()).commit();
    }

    public static Checkpoint load(Context context) {
        if (context == null) return null;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return Checkpoint.fromJson(sp.getString(KEY_SEQUENCE_CHECKPOINT, ""));
    }

    public static void clearSync(Context context) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sp.edit().remove(KEY_SEQUENCE_CHECKPOINT).commit();
    }

    public static int currentPid() {
        try {
            return Process.myPid();
        } catch (Throwable t) {
            return -1;
        }
    }

    public static String getStateLabel(State state) {
        if (state == null) return "閒置";
        switch (state) {
            case PREPARED: return "已準備序列";
            case CLEANUP_IN_PROGRESS: return "清理進行中";
            case CLEANUP_VERIFIED: return "清理已確認";
            case CLEANUP_UNVERIFIED: return "清理已完成（未驗證）";
            case CLEANUP_ABORTED: return "清理中止";
            case WAITING: return "等待啟動下一項";
            case LAUNCH_ITEM: return "啟動項目執行中";
            case COMPLETED: return "已完成";
            case CANCELLED: return "已取消";
            case INTERRUPTED_UNKNOWN: return "程序意外中斷";
            case IDLE:
            default:
                return "閒置";
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
