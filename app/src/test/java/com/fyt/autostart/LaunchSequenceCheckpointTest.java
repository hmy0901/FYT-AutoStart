package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class LaunchSequenceCheckpointTest {

    private static List<LaunchItem> sampleQueue() {
        return Arrays.asList(
                LaunchItem.createApp("tw.com.ainvest.outpack", "Outpack", 2, false),
                LaunchItem.createApp("com.metrolist.music", "Metrolist", 3, false),
                LaunchItem.createMediaKey(LaunchItem.MEDIA_PLAY, LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS, "", 1),
                LaunchItem.createApp(AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "Photos", 2, true)
        );
    }

    @Test
    public void checkpointJsonRoundTripPreservesAllFieldsAndStateLabels() {
        List<LaunchItem> queue = sampleQueue();
        String fp = LaunchSequenceCheckpoint.computeQueueFingerprint(queue);

        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-7-1700000000000",
                LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                42,
                fp,
                queue.size(),
                LaunchSequenceCheckpoint.State.CLEANUP_IN_PROGRESS,
                0,
                0,
                true,
                CleanupMode.RECENTS_A11Y,
                "IN_PROGRESS",
                7438,
                1700000000000L,
                1700000001000L,
                1700000600000L,
                false,
                false,
                "pre_launch_cleanup_started");

        String json = cp.toJson().toString();
        LaunchSequenceCheckpoint.Checkpoint restored = LaunchSequenceCheckpoint.Checkpoint.fromJson(json);
        assertNotNull(restored);
        assertEquals(cp.sessionId, restored.sessionId);
        assertEquals(cp.triggerSource, restored.triggerSource);
        assertEquals(42, restored.bootCount);
        assertEquals(fp, restored.queueFingerprint);
        assertEquals(4, restored.queueSize);
        assertEquals(LaunchSequenceCheckpoint.State.CLEANUP_IN_PROGRESS, restored.state);
        assertTrue(restored.cleanupAttempted);
        assertEquals(7438, restored.ownerProcessPid);
        assertFalse(restored.isTerminal());
        assertFalse(LaunchSequenceCheckpoint.getStateLabel(restored.state).isEmpty());
    }

    @Test
    public void queueFingerprintIsDeterministicDetectsEditsAndNeverLeaksSearchQuery() {
        LaunchItem secretPlaylist = LaunchItem.createPlaylistSearch(
                "MyPrivateHomeAddressPlaylist", "com.metrolist.music", "Metrolist", 2);
        List<LaunchItem> q1 = Arrays.asList(
                LaunchItem.createApp(AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "Photos", 3, true),
                secretPlaylist);
        List<LaunchItem> q2 = Arrays.asList(
                LaunchItem.createApp(AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "Photos", 3, true),
                secretPlaylist);
        List<LaunchItem> qEdited = Collections.singletonList(
                LaunchItem.createApp(AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "Photos", 3, true));

        String fp1 = LaunchSequenceCheckpoint.computeQueueFingerprint(q1);
        String fp2 = LaunchSequenceCheckpoint.computeQueueFingerprint(q2);
        String fpEdited = LaunchSequenceCheckpoint.computeQueueFingerprint(qEdited);

        assertEquals(fp1, fp2);
        assertNotEquals(fp1, fpEdited);
        assertFalse(fp1.contains("MyPrivateHomeAddressPlaylist"));
    }

    @Test
    public void cleanupInterruptionNeverAutoReplaysAndWaitsForExplicitUserResume() {
        List<LaunchItem> queue = sampleQueue();
        String fp = LaunchSequenceCheckpoint.computeQueueFingerprint(queue);
        long now = 1700000010000L;

        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-9", LaunchSequenceCoordinator.SOURCE_COLD_BOOT, 12, fp, queue.size(),
                LaunchSequenceCheckpoint.State.CLEANUP_IN_PROGRESS,
                0, 0, true, CleanupMode.NATIVE_BG, "IN_PROGRESS",
                7438, now - 5000L, now - 3000L, now + 300_000L,
                false, false, "cleanup_in_progress");

        // Automatic reopen / START_STICKY in new PID 8983 must WAIT for user, NEVER auto-replay cleanup
        LaunchSequenceCheckpoint.RecoveryDecision passive = LaunchSequenceCheckpoint.evaluateRecovery(
                cp, 12, fp, now, 8983, false, false);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.WAIT_USER_CONFIRMATION, passive.action);
        assertEquals(0, passive.resumeFromIndex);

        // Explicit user confirmation resumes remaining items starting at index 0 (skipping cleanup)
        LaunchSequenceCheckpoint.RecoveryDecision userResume = LaunchSequenceCheckpoint.evaluateRecovery(
                cp, 12, fp, now, 8983, false, true);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING, userResume.action);
        assertEquals(0, userResume.resumeFromIndex);
    }

    @Test
    public void nonIdempotentInterruptedItemIsSkippedOnUserResume() {
        List<LaunchItem> queue = sampleQueue();
        assertTrue(LaunchSequenceCheckpoint.isNonIdempotentItem(queue.get(2))); // TYPE_MEDIA_KEY
        assertFalse(LaunchSequenceCheckpoint.isNonIdempotentItem(queue.get(3))); // TYPE_APP

        String fp = LaunchSequenceCheckpoint.computeQueueFingerprint(queue);
        long now = 1700000020000L;

        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-10", LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, 12, fp, queue.size(),
                LaunchSequenceCheckpoint.State.LAUNCH_ITEM,
                2, 2, true, CleanupMode.NATIVE_BG, "AVAILABLE",
                7438, now - 5000L, now - 1000L, now + 300_000L,
                false, true, "launching_media_key");

        LaunchSequenceCheckpoint.RecoveryDecision userResume = LaunchSequenceCheckpoint.evaluateRecovery(
                cp, 12, fp, now, 8983, false, true);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING, userResume.action);
        // Must skip uncertain media key at index 2 and resume at index 3 (Morphe Photos)
        assertEquals(3, userResume.resumeFromIndex);
    }

    @Test
    public void staleBootExpiredDeadlineEditedQueueAndTerminalStatesAreDiscardedOrIgnored() {
        List<LaunchItem> queue = sampleQueue();
        String fp = LaunchSequenceCheckpoint.computeQueueFingerprint(queue);
        long now = 1700000050000L;

        LaunchSequenceCheckpoint.Checkpoint active = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-11", LaunchSequenceCoordinator.SOURCE_COLD_BOOT, 12, fp, queue.size(),
                LaunchSequenceCheckpoint.State.WAITING,
                1, 1, true, CleanupMode.NATIVE_BG, "AVAILABLE",
                7438, now - 10000L, now - 5000L, now + 60_000L,
                false, false, "waiting");

        // Different bootCount -> discard
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 13, fp, now, 8983, false, false).action);

        // Expired deadline -> discard
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, fp, now + 120_000L, 8983, false, false).action);

        // Modified queue -> discard
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, "different_fp", now, 8983, false, false).action);

        // Owned by currently running same PID -> NONE
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.NONE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, fp, now, 7438, true, false).action);

        // Completed / cancelled -> NONE
        LaunchSequenceCheckpoint.Checkpoint completed = active.withTransition(
                LaunchSequenceCheckpoint.State.COMPLETED, queue.size(), queue.size(),
                true, CleanupMode.NATIVE_BG, "AVAILABLE", false, false, "done", now);
        assertTrue(completed.isTerminal());
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.NONE,
                LaunchSequenceCheckpoint.evaluateRecovery(completed, 12, fp, now, 8983, false, true).action);
    }

    @Test
    public void coordinatorAcceptsExplicitCheckpointResumeButRejectsStartSticky() {
        LaunchSequenceCoordinator coordinator = new LaunchSequenceCoordinator();
        assertFalse(coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_SERVICE_RESTART, 10_000L).shouldStart);
        LaunchSequenceCoordinator.TriggerDecision resume =
                coordinator.requestStart(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME, 11_000L);
        assertTrue(resume.shouldStart);
        assertTrue(coordinator.finishSequence(resume.generation));
    }
}
