package com.fyt.autostart;

import java.util.List;

/**
 * Pure-Java state machine managing launch sequence trigger deduplication,
 * generation tokens for race-free cancellation, and WakeLock timeout budgeting.
 */
public final class LaunchSequenceCoordinator {

    public static final String SOURCE_COLD_BOOT = "boot";
    public static final String SOURCE_WAKE_QUICKBOOT = "quickboot";
    public static final String SOURCE_ACTIVITY_AUTO = "activity_auto";
    public static final String SOURCE_MANUAL_TEST = "manual_test";
    public static final String SOURCE_CHECKPOINT_RESUME = "checkpoint_resume";
    public static final String SOURCE_SERVICE_RESTART = "service_restart";

    /**
     * Window within which repeated automatic triggers (e.g., BOOT_COMPLETED + MainActivity 3s countdown,
     * or LOCKED_BOOT_COMPLETED + BOOT_COMPLETED) are deduplicated into a single launch cycle.
     */
    public static final long AUTO_DEDUP_WINDOW_MS = 60_000L;
    /**
     * Minimum gap after a completed cold boot before a distinct QUICKBOOT_POWERON wake broadcast
     * is accepted as a real ACC sleep/wake cycle (avoids swallowing fast ignition tests while still
     * deduplicating simultaneous cold-boot broadcasts).
     */
    public static final long QUICKBOOT_AFTER_FINISH_MIN_GAP_MS = 15_000L;

    public static final long CLEANUP_HARD_TIMEOUT_MS = 10_000L;
    public static final long VERIFY_WINDOW_MS = 2_500L;
    public static final long RETRY_COOLDOWN_MS = 2_000L;
    public static final long RETURN_HOME_DELAY_MS = 1_500L;
    public static final long MIN_WAKELOCK_MS = 15_000L;
    public static final long MAX_WAKELOCK_MS = 900_000L;

    public static final class TriggerDecision {
        public final boolean shouldStart;
        public final long generation;
        public final String reason;

        public TriggerDecision(boolean shouldStart, long generation, String reason) {
            this.shouldStart = shouldStart;
            this.generation = generation;
            this.reason = reason;
        }
    }

    private long generation = 0L;
    private boolean running = false;
    private long lastAutoTriggerElapsedMs = -1L;
    private String lastAutoTriggerSource = "";

    public synchronized TriggerDecision requestStart(String rawSource, long nowElapsedMs) {
        String source = normalizeSource(rawSource);

        if (SOURCE_SERVICE_RESTART.equals(source)) {
            return new TriggerDecision(false, generation, "service_sticky_restart_ignored");
        }

        if (SOURCE_MANUAL_TEST.equals(source) || SOURCE_CHECKPOINT_RESUME.equals(source)) {
            generation++;
            running = true;
            return new TriggerDecision(true, generation, source + "_explicit_start");
        }

        // Automatic triggers: boot / quickboot / activity_auto
        if (running) {
            return new TriggerDecision(false, generation, "dedup_sequence_already_running");
        }

        if (lastAutoTriggerElapsedMs >= 0L) {
            long elapsedSinceLastAuto = nowElapsedMs - lastAutoTriggerElapsedMs;
            boolean isDistinctQuickbootWake = SOURCE_WAKE_QUICKBOOT.equals(source)
                    && !SOURCE_WAKE_QUICKBOOT.equals(lastAutoTriggerSource)
                    && elapsedSinceLastAuto >= QUICKBOOT_AFTER_FINISH_MIN_GAP_MS;
            if (!isDistinctQuickbootWake && elapsedSinceLastAuto >= 0L
                    && elapsedSinceLastAuto < AUTO_DEDUP_WINDOW_MS) {
                return new TriggerDecision(false, generation,
                        "dedup_recent_auto_cycle:" + lastAutoTriggerSource + ":" + elapsedSinceLastAuto + "ms");
            }
        }

        generation++;
        running = true;
        lastAutoTriggerElapsedMs = nowElapsedMs;
        lastAutoTriggerSource = source;
        return new TriggerDecision(true, generation, "auto_trigger_accepted:" + source);
    }

    /**
     * Checks whether MainActivity should skip displaying the 3-second auto countdown
     * because an automatic launch sequence is already running or just ran in this cycle.
     */
    public synchronized boolean shouldSuppressActivityAutoCountdown(long nowElapsedMs) {
        if (running) {
            return true;
        }
        if (lastAutoTriggerElapsedMs >= 0L) {
            long elapsedSinceLastAuto = nowElapsedMs - lastAutoTriggerElapsedMs;
            return elapsedSinceLastAuto >= 0L && elapsedSinceLastAuto < AUTO_DEDUP_WINDOW_MS;
        }
        return false;
    }

    public synchronized long cancelActiveSequence() {
        generation++;
        running = false;
        return generation;
    }

    public synchronized boolean finishSequence(long gen) {
        if (gen != generation) {
            return false;
        }
        running = false;
        return true;
    }

    public synchronized boolean isActiveGeneration(long gen) {
        return running && gen == generation;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized long getCurrentGeneration() {
        return generation;
    }

    public synchronized void resetForTests() {
        generation = 0L;
        running = false;
        lastAutoTriggerElapsedMs = -1L;
        lastAutoTriggerSource = "";
    }

    public static String normalizeSource(String rawSource) {
        if (rawSource == null || rawSource.trim().isEmpty()) {
            return SOURCE_SERVICE_RESTART;
        }
        String s = rawSource.trim();
        if (SOURCE_COLD_BOOT.equals(s)
                || SOURCE_WAKE_QUICKBOOT.equals(s)
                || SOURCE_ACTIVITY_AUTO.equals(s)
                || SOURCE_MANUAL_TEST.equals(s)
                || SOURCE_CHECKPOINT_RESUME.equals(s)
                || SOURCE_SERVICE_RESTART.equals(s)) {
            return s;
        }
        return SOURCE_ACTIVITY_AUTO;
    }

    public static boolean isBootLikeSource(String rawSource) {
        String s = normalizeSource(rawSource);
        return SOURCE_COLD_BOOT.equals(s) || SOURCE_WAKE_QUICKBOOT.equals(s);
    }

    /**
     * Computes a bounded WakeLock timeout covering all item delays, pre-launch cleanup + wait,
     * optional per-app foreground verification & single retry budget, and return-home delay.
     */
    public static long computeWakeLockTimeoutMs(
            List<LaunchItem> queue,
            boolean cleanupEnabled,
            int cleanupWaitSeconds,
            boolean autoRetryEnabled,
            boolean returnHomeEnabled) {

        long totalMs = 30_000L; // base safety margin
        int appCount = 0;

        if (queue != null) {
            for (LaunchItem item : queue) {
                if (item == null) continue;
                totalMs += Math.max(0, item.getDelaySeconds()) * 1000L;
                if (LaunchItem.TYPE_APP.equals(item.getType())) {
                    appCount++;
                }
            }
        }

        if (cleanupEnabled) {
            int safeWait = BackgroundCleanupPolicy.normalizeWaitSeconds(cleanupWaitSeconds);
            totalMs += CLEANUP_HARD_TIMEOUT_MS + (safeWait * 1000L);
        }

        if (autoRetryEnabled && appCount > 0) {
            long perAppBudget = VERIFY_WINDOW_MS + RETRY_COOLDOWN_MS + VERIFY_WINDOW_MS;
            totalMs += appCount * perAppBudget;
        }

        if (returnHomeEnabled) {
            totalMs += RETURN_HOME_DELAY_MS + 1_500L;
        }

        return Math.max(MIN_WAKELOCK_MS, Math.min(MAX_WAKELOCK_MS, totalMs));
    }
}
