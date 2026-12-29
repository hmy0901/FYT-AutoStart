package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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

        LaunchSequenceCoordinator.TriggerDecision activityWhileRunning =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_ACTIVITY_AUTO, 13_000L);
        assertFalse(activityWhileRunning.shouldStart);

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

        long quickWakeTime = 10_000L + 20_000L;
        LaunchSequenceCoordinator.TriggerDecision wake =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_WAKE_QUICKBOOT, quickWakeTime);
        assertTrue(wake.shouldStart);
        assertTrue(wake.generation > boot.generation);
        assertTrue(coordinator.finishSequence(wake.generation));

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
    public void t04_t05_perItemEnabledAppliesToAllItemTypesDuplicatePackagesAndZeroWait() {
        LaunchItem app1 = LaunchItem.createApp("app.morphe.android.apps.photos", "相簿 1", 10, true);
        LaunchItem app1Dup = LaunchItem.createApp("app.morphe.android.apps.photos", "相簿 2", 15, false);
        app1Dup.setEnabled(false); // same package, independently disabled
        LaunchItem vol = LaunchItem.createVolume(70, 0);
        LaunchItem media = LaunchItem.createMediaKey(LaunchItem.MEDIA_PLAY, 5);
        media.setEnabled(false);
        LaunchItem playlist = LaunchItem.createPlaylistSearch("開車歌單", "com.metrolist.music", "Metrolist", 8);
        playlist.setEnabled(false);

        assertNotEquals(app1.getId(), app1Dup.getId());
        List<LaunchItem> queue = Arrays.asList(app1, app1Dup, vol, media, playlist);

        assertEquals(2, LaunchItem.countEnabledItems(queue));
        assertTrue(LaunchItem.hasAnyEnabledItem(queue));
        // Only enabled items (10s + 0s = 10s); disabled 15s + 5s + 8s excluded
        assertEquals(10, LaunchItem.computeEnabledDelayTotalSeconds(queue));

        // WakeLock excludes disabled items completely
        long wakeLock = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(queue, false, false);
        assertEquals(40_000L, wakeLock); // 30s base + 10s enabled only

        // All disabled -> immediate empty budget & hasAnyEnabledItem == false
        app1.setEnabled(false);
        vol.setEnabled(false);
        assertFalse(LaunchItem.hasAnyEnabledItem(queue));
        assertEquals(0, LaunchItem.computeEnabledDelayTotalSeconds(queue));
        assertEquals(LaunchSequenceCoordinator.MIN_WAKELOCK_MS,
                LaunchSequenceCoordinator.computeWakeLockTimeoutMs(queue, true, true));
    }

    @Test
    public void t06_liveDisableSkipsWaitingAndFutureItemsWithoutRewindingDispatchedOrReplaying() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();
        LaunchItem item0 = LaunchItem.createApp("com.app.one", "App 1", 1);
        LaunchItem item1 = LaunchItem.createApp("com.app.two", "App 2", 20);
        LaunchItem item2 = LaunchItem.createMediaKey(LaunchItem.MEDIA_PLAY, 5);
        LaunchItem item3 = LaunchItem.createApp("app.morphe.android.apps.photos", "相簿", 10, true);
        List<LaunchItem> queue = Arrays.asList(item0, item1, item2, item3);

        LaunchSequenceCoordinator.TriggerDecision start =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, 5_000L);
        List<LaunchItem> snapshot = coordinator.attachImmutableSnapshot(start.generation, queue);

        // Mutating original list objects must NOT mutate the immutable snapshot
        item0.setDelaySeconds(99);
        assertEquals(1, snapshot.get(0).getDelaySeconds());

        // Dispatch item0
        coordinator.markWaitingForItem(start.generation, 0, snapshot.get(0));
        coordinator.markItemDispatched(start.generation, snapshot.get(0));

        // Disabling already-dispatched item0 must NOT cancel or rewind
        LaunchSequenceCoordinator.LiveToggleOutcome toggleDispatched =
                coordinator.onItemEnabledToggled(snapshot.get(0).getId(), false);
        assertFalse(toggleDispatched.cancelCurrentWaitAndAdvance);
        assertEquals("already_dispatched_no_rewind", toggleDispatched.reason);

        // Now waiting on item1 (20s) -> disabling item1 cancels wait immediately and advances
        coordinator.markWaitingForItem(start.generation, 1, snapshot.get(1));
        LaunchSequenceCoordinator.LiveToggleOutcome toggleWaiting =
                coordinator.onItemEnabledToggled(snapshot.get(1).getId(), false);
        assertTrue(toggleWaiting.cancelCurrentWaitAndAdvance);
        assertEquals(1, toggleWaiting.advanceFromIndex);
        assertTrue(coordinator.shouldSkipItem(start.generation, snapshot.get(1)));

        // Disabling future item2 (media play) marks it skipped before reaching it
        LaunchSequenceCoordinator.LiveToggleOutcome toggleFuture =
                coordinator.onItemEnabledToggled(snapshot.get(2).getId(), false);
        assertFalse(toggleFuture.cancelCurrentWaitAndAdvance);
        assertTrue(coordinator.shouldSkipItem(start.generation, snapshot.get(2)));

        // Re-enabling passed item1 does NOT rewind or replay in current run
        LaunchSequenceCoordinator.LiveToggleOutcome reenable =
                coordinator.onItemEnabledToggled(snapshot.get(1).getId(), true);
        assertFalse(reenable.cancelCurrentWaitAndAdvance);
        assertEquals("reenable_applies_next_sequence", reenable.reason);

        // Item3 remains enabled
        assertFalse(coordinator.shouldSkipItem(start.generation, snapshot.get(3)));
        assertTrue(coordinator.finishSequence(start.generation));
    }

    @Test
    public void wakeLockBudgetAccountsForEnabledItemsAndRetryWithoutCleanup() {
        LaunchItem a = LaunchItem.createApp("app.morphe.android.apps.photos", "Photos", 5);
        LaunchItem b = LaunchItem.createVolume(60, 2);
        LaunchItem c = LaunchItem.createApp("com.metrolist.music", "Metrolist", 3);
        c.setEnabled(false); // disabled -> excluded from budget
        List<LaunchItem> queue = Arrays.asList(a, b, c);

        long baseOnly = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(queue, false, false);
        long withRetryAndHome = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(queue, true, true);

        assertEquals(37_000L, baseOnly); // 30s base + (5 + 2)s
        assertTrue(withRetryAndHome > baseOnly);
        assertTrue(withRetryAndHome <= LaunchSequenceCoordinator.MAX_WAKELOCK_MS);
    }
}
