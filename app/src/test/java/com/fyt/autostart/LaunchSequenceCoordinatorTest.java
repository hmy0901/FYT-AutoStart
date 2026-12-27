package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LaunchSequenceCoordinatorTest {

    @Test
    public void deduplicatesBootAndActivityCountdownInSameCycle() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();

        LaunchSequenceCoordinator.TriggerDecision boot =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_COLD_BOOT, 10_000L);
        assertTrue(boot.shouldStart);
        assertTrue(coordinator.isRunning());
        assertTrue(coordinator.shouldSuppressActivityAutoCountdown(13_000L));

        // MainActivity 3-second countdown fires while boot sequence is running -> deduplicated
        LaunchSequenceCoordinator.TriggerDecision activityWhileRunning =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_ACTIVITY_AUTO, 13_000L);
        assertFalse(activityWhileRunning.shouldStart);

        // Even right after boot sequence finishes, another auto trigger within 60s window is deduplicated
        assertTrue(coordinator.finishSequence(boot.generation));
        assertFalse(coordinator.isRunning());
        assertTrue(coordinator.shouldSuppressActivityAutoCountdown(20_000L));

        LaunchSequenceCoordinator.TriggerDecision activitySoonAfter =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_ACTIVITY_AUTO, 20_000L);
        assertFalse(activitySoonAfter.shouldStart);
    }

    @Test
    public void allowsWakeQuickbootAfterDedupWindow() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();

        LaunchSequenceCoordinator.TriggerDecision boot =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_COLD_BOOT, 10_000L);
        assertTrue(boot.shouldStart);
        assertTrue(coordinator.finishSequence(boot.generation));

        // Head unit wakes from sleep 20 seconds after cold boot finished -> distinct quickboot accepted
        long quickWakeTime = 10_000L + 20_000L;
        LaunchSequenceCoordinator.TriggerDecision wake =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_WAKE_QUICKBOOT, quickWakeTime);
        assertTrue(wake.shouldStart);
        assertTrue(wake.generation > boot.generation);
        assertTrue(coordinator.finishSequence(wake.generation));

        // Another wake 5 minutes later also succeeds
        long laterWakeTime = quickWakeTime + 300_000L;
        assertFalse(coordinator.shouldSuppressActivityAutoCountdown(laterWakeTime));
        LaunchSequenceCoordinator.TriggerDecision wake2 =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_WAKE_QUICKBOOT, laterWakeTime);
        assertTrue(wake2.shouldStart);
    }

    @Test
    public void ignoresStartStickyServiceRestart() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();
        LaunchSequenceCoordinator.TriggerDecision sticky =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_SERVICE_RESTART, 50_000L);
        assertFalse(sticky.shouldStart);
        assertFalse(coordinator.isRunning());

        LaunchSequenceCoordinator.TriggerDecision nullSource =
                coordinator.requestStart(null, 55_000L);
        assertFalse(nullSource.shouldStart);
    }

    @Test
    public void manualTestAlwaysOverridesAndInvalidatesPreviousGeneration() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();

        LaunchSequenceCoordinator.TriggerDecision boot =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_COLD_BOOT, 10_000L);
        assertTrue(boot.shouldStart);

        LaunchSequenceCoordinator.TriggerDecision manual =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, 12_000L);
        assertTrue(manual.shouldStart);
        assertTrue(manual.generation > boot.generation);
        assertFalse(coordinator.isActiveGeneration(boot.generation));
        assertTrue(coordinator.isActiveGeneration(manual.generation));
        assertFalse(coordinator.finishSequence(boot.generation));
        assertTrue(coordinator.isRunning());
        assertTrue(coordinator.finishSequence(manual.generation));
        assertFalse(coordinator.isRunning());
    }

    @Test
    public void cancelInvalidatesActiveGeneration() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();
        LaunchSequenceCoordinator.TriggerDecision start =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, 1_000L);
        assertTrue(coordinator.isActiveGeneration(start.generation));

        long cancelledGen = coordinator.cancelActiveSequence();
        assertTrue(cancelledGen > start.generation);
        assertFalse(coordinator.isRunning());
        assertFalse(coordinator.isActiveGeneration(start.generation));
        assertFalse(coordinator.finishSequence(start.generation));
    }

    @Test
    public void wakeLockBudgetAccountsForCleanupAndRetry() {
        List<LaunchItem> queue = Arrays.asList(
                LaunchItem.createApp("com.google.android.apps.photos", "Photos", 5),
                LaunchItem.createVolume(60, 2),
                LaunchItem.createApp("com.spotify.music", "Spotify", 3)
        );

        long baseOnly = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                queue, false, 2, false, false);
        long withCleanup = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                queue, true, 5, false, false);
        long withCleanupAndRetry = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                queue, true, 5, true, true);

        assertEquals(40_000L, baseOnly); // 30s base + (5+2+3)s
        assertTrue(withCleanup > baseOnly);
        assertTrue(withCleanupAndRetry > withCleanup);
        assertTrue(withCleanupAndRetry <= LaunchSequenceCoordinator.MAX_WAKELOCK_MS);
    }
}
