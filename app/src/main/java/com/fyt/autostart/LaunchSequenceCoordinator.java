package com.fyt.autostart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java state machine managing launch sequence trigger deduplication,
 * generation tokens for race-free cancellation, per-item live-disable tracking,
 * and WakeLock timeout budgeting (without any background cleanup phase).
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
     * is accepted as a real ACC sleep/wake cycle.
     */
    public static final long QUICKBOOT_AFTER_FINISH_MIN_GAP_MS = 15_000L;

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

    public static final class LiveToggleOutcome {
        public final boolean cancelCurrentWaitAndAdvance;
        public final int advanceFromIndex;
        public final String reason;

        public LiveToggleOutcome(boolean cancelCurrentWaitAndAdvance, int advanceFromIndex, String reason) {
            this.cancelCurrentWaitAndAdvance = cancelCurrentWaitAndAdvance;
            this.advanceFromIndex = advanceFromIndex;
            this.reason = reason;
        }
    }

    private long generation = 0L;
    private boolean running = false;
    private long lastAutoTriggerElapsedMs = -1L;
    private String lastAutoTriggerSource = "";

    // Immutable run snapshot & live per-item state for the active generation
    private List<LaunchItem> activeSnapshot = Collections.emptyList();
    private final Set<String> disabledDuringRunIds = new HashSet<>();
    private final Set<String> dispatchedItemIds = new HashSet<>();
    private String waitingItemId = "";
    private int waitingItemIndex = -1;

    public synchronized TriggerDecision requestStart(String rawSource, long nowElapsedMs) {
        String source = normalizeSource(rawSource);

        if (SOURCE_SERVICE_RESTART.equals(source)) {
            return new TriggerDecision(false, generation, "service_sticky_restart_ignored");
        }

        if (SOURCE_MANUAL_TEST.equals(source) || SOURCE_CHECKPOINT_RESUME.equals(source)) {
            generation++;
            running = true;
            clearActiveRunTracking();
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
        clearActiveRunTracking();
        return new TriggerDecision(true, generation, "auto_trigger_accepted:" + source);
    }

    /**
     * Captures a deep-copied immutable snapshot of the queue for the given active generation.
     */
    public synchronized List<LaunchItem> attachImmutableSnapshot(long gen, List<LaunchItem> queue) {
        if (!isActiveGeneration(gen)) {
            return Collections.emptyList();
        }
        List<LaunchItem> copy = new ArrayList<>();
        if (queue != null) {
            for (LaunchItem item : queue) {
                if (item != null) {
                    copy.add(item.copy());
                }
            }
        }
        activeSnapshot = Collections.unmodifiableList(copy);
        disabledDuringRunIds.clear();
        dispatchedItemIds.clear();
        waitingItemId = "";
        waitingItemIndex = -1;
        return activeSnapshot;
    }

    public synchronized boolean shouldSkipItem(long gen, LaunchItem item) {
        if (item == null || !isActiveGeneration(gen)) return true;
        return !item.isEnabled() || disabledDuringRunIds.contains(item.getId());
    }

    public synchronized void markWaitingForItem(long gen, int originalIndex, LaunchItem item) {
        if (!isActiveGeneration(gen) || item == null) return;
        waitingItemIndex = originalIndex;
        waitingItemId = item.getId();
    }

    public synchronized void markItemDispatched(long gen, LaunchItem item) {
        if (!isActiveGeneration(gen) || item == null) return;
        dispatchedItemIds.add(item.getId());
        if (item.getId().equals(waitingItemId)) {
            waitingItemId = "";
            waitingItemIndex = -1;
        }
    }

    /**
     * Handles live per-item enabled toggle during an active sequence:
     * - Disabling a currently waiting (not yet dispatched) item cancels its remaining wait and advances.
     * - Disabling a future (not yet reached) item skips it when its turn arrives.
     * - Disabling an already-dispatched item never rewinds or force-stops it.
     * - Re-enabling an item never rewinds passed items or replays media commands; takes effect next run.
     */
    public synchronized LiveToggleOutcome onItemEnabledToggled(String itemId, boolean enabled) {
        if (!running || itemId == null || itemId.trim().isEmpty()) {
            return new LiveToggleOutcome(false, -1, "sequence_not_running");
        }
        String id = itemId.trim();
        if (enabled) {
            return new LiveToggleOutcome(false, -1, "reenable_applies_next_sequence");
        }
        if (dispatchedItemIds.contains(id)) {
            return new LiveToggleOutcome(false, -1, "already_dispatched_no_rewind");
        }
        disabledDuringRunIds.add(id);
        if (id.equals(waitingItemId) && waitingItemIndex >= 0) {
            int idx = waitingItemIndex;
            waitingItemId = "";
            waitingItemIndex = -1;
            return new LiveToggleOutcome(true, idx, "cancelled_waiting_item");
        }
        return new LiveToggleOutcome(false, -1, "marked_skip_future_item");
    }

    public synchronized List<LaunchItem> getActiveSnapshot() {
        return activeSnapshot;
    }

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
        clearActiveRunTracking();
        return generation;
    }

    public synchronized boolean finishSequence(long gen) {
        if (gen != generation) {
            return false;
        }
        running = false;
        clearActiveRunTracking();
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
        clearActiveRunTracking();
    }

    private void clearActiveRunTracking() {
        activeSnapshot = Collections.emptyList();
        disabledDuringRunIds.clear();
        dispatchedItemIds.clear();
        waitingItemId = "";
        waitingItemIndex = -1;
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
     * Computes a bounded WakeLock timeout covering ONLY enabled item delays,
     * optional per-app foreground verification & single retry budget, and return-home delay.
     */
    public static long computeWakeLockTimeoutMs(
            List<LaunchItem> queue,
            boolean autoRetryEnabled,
            boolean returnHomeEnabled) {

        long totalMs = 30_000L; // base safety margin
        int enabledAppCount = 0;
        int enabledCount = 0;

        if (queue != null) {
            for (LaunchItem item : queue) {
                if (item == null || !item.isEnabled()) continue;
                enabledCount++;
                totalMs += Math.max(0, item.getDelaySeconds()) * 1000L;
                if (LaunchItem.TYPE_APP.equals(item.getType())) {
                    enabledAppCount++;
                }
            }
        }

        if (enabledCount == 0) {
            return MIN_WAKELOCK_MS;
        }

        if (autoRetryEnabled && enabledAppCount > 0) {
            long perAppBudget = VERIFY_WINDOW_MS + RETRY_COOLDOWN_MS + VERIFY_WINDOW_MS;
            totalMs += enabledAppCount * perAppBudget;
        }

        if (returnHomeEnabled) {
            totalMs += RETURN_HOME_DELAY_MS + 1_500L;
        }

        return Math.max(MIN_WAKELOCK_MS, Math.min(MAX_WAKELOCK_MS, totalMs));
    }
}
