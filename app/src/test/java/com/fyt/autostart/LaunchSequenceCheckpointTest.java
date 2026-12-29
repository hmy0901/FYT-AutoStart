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
    public void checkpointJsonRoundTripPreservesItemIdAndFields() {
        List<LaunchItem> queue = sampleQueue();
        String fp = LaunchSequenceCheckpoint.computeQueueFingerprint(queue);

        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-7-1700000000000",
                LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                42,
                fp,
                queue.size(),
                LaunchSequenceCheckpoint.State.WAITING,
                1,
                queue.get(1).getId(),
                1,
                7438,
                1700000000000L,
                1700000001000L,
                1700000600000L,
                false,
                false,
                false,
                "waiting_item_1");

        String json = cp.toJson().toString();
        LaunchSequenceCheckpoint.Checkpoint restored = LaunchSequenceCheckpoint.Checkpoint.fromJson(json);
        assertNotNull(restored);
        assertEquals(cp.sessionId, restored.sessionId);
        assertEquals(cp.triggerSource, restored.triggerSource);
        assertEquals(42, restored.bootCount);
        assertEquals(fp, restored.queueFingerprint);
        assertEquals(4, restored.queueSize);
        assertEquals(queue.get(1).getId(), restored.currentItemId);
        assertEquals(LaunchSequenceCheckpoint.State.WAITING, restored.state);
        assertEquals(7438, restored.ownerProcessPid);
        assertFalse(restored.isTerminal());
        assertFalse(LaunchSequenceCheckpoint.getStateLabel(restored.state).isEmpty());
    }

    @Test
    public void t01_t06_legacyDiag3CleanupCheckpointMigratesSafelyAndNeverReplaysCleanup() {
        // Real diag.3 checkpoint captured during CLEANUP_IN_PROGRESS
        String legacyDiag3Json = "{"
                + "\"sessionId\":\"seq-9-1798500000000\","
                + "\"triggerSource\":\"boot\","
                + "\"bootCount\":12,"
                + "\"queueFingerprint\":\"legacy1234\","
                + "\"queueSize\":4,"
                + "\"state\":\"CLEANUP_IN_PROGRESS\","
                + "\"currentIndex\":0,"
                + "\"completedCount\":0,"
                + "\"cleanupAttempted\":true,"
                + "\"cleanupBackend\":\"recents_a11y\","
                + "\"cleanupOutcome\":\"IN_PROGRESS\","
                + "\"ownerProcessPid\":7438,"
                + "\"createdWallTimeMs\":1700000000000,"
                + "\"updatedWallTimeMs\":1700000005000,"
                + "\"deadlineWallTimeMs\":1700000600000,"
                + "\"cancelled\":false,"
                + "\"interruptedNonIdempotent\":true,"
                + "\"reason\":\"cleanup_started\""
                + "}";

        LaunchSequenceCheckpoint.Checkpoint migrated = LaunchSequenceCheckpoint.Checkpoint.fromJson(legacyDiag3Json);
        assertNotNull(migrated);
        assertEquals(LaunchSequenceCheckpoint.State.LEGACY_CLEANUP_REMOVED, migrated.state);
        assertTrue(migrated.migratedFromRemovedCleanup);

        // Passive START_STICKY reopen waits for user confirmation, NEVER runs cleanup
        LaunchSequenceCheckpoint.RecoveryDecision passive = LaunchSequenceCheckpoint.evaluateRecovery(
                migrated, 12, "new-v130-fp", 1700000010000L, 8983, false, false);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.WAIT_USER_CONFIRMATION, passive.action);
        assertEquals(0, passive.resumeFromIndex);

        // Explicit user resume proceeds straight from index 0 with zero cleanup phase
        LaunchSequenceCheckpoint.RecoveryDecision resume = LaunchSequenceCheckpoint.evaluateRecovery(
                migrated, 12, "new-v130-fp", 1700000010000L, 8983, false, true);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING, resume.action);
        assertEquals(0, resume.resumeFromIndex);
    }

    @Test
    public void queueFingerprintTracksEnabledStateDetectsEditsAndNeverLeaksSearchQuery() {
        LaunchItem secretPlaylist = LaunchItem.createPlaylistSearch(
                "MyPrivateHomeAddressPlaylist", "com.metrolist.music", "Metrolist", 2);
        LaunchItem photos = LaunchItem.createApp(AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "Photos", 3, true);
        List<LaunchItem> q1 = Arrays.asList(photos, secretPlaylist);
        String fp1 = LaunchSequenceCheckpoint.computeQueueFingerprint(q1);

        // Toggling enabled changes queue fingerprint so stale checkpoints are invalidated cleanly
        secretPlaylist.setEnabled(false);
        String fpAfterToggle = LaunchSequenceCheckpoint.computeQueueFingerprint(q1);
        assertNotEquals(fp1, fpAfterToggle);
        assertFalse(fp1.contains("MyPrivateHomeAddressPlaylist"));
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
                2, queue.get(2).getId(), 2,
                7438, now - 5000L, now - 1000L, now + 300_000L,
                false, true, false, "launching_media_key");

        LaunchSequenceCheckpoint.RecoveryDecision userResume = LaunchSequenceCheckpoint.evaluateRecovery(
                cp, 12, fp, now, 8983, false, true);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING, userResume.action);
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
                1, queue.get(1).getId(), 1,
                7438, now - 10000L, now - 5000L, now + 60_000L,
                false, false, false, "waiting");

        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 13, fp, now, 8983, false, false).action);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, fp, now + 120_000L, 8983, false, false).action);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, "different_fp", now, 8983, false, false).action);
        assertEquals(LaunchSequenceCheckpoint.RecoveryAction.NONE,
                LaunchSequenceCheckpoint.evaluateRecovery(active, 12, fp, now, 7438, true, false).action);

        LaunchSequenceCheckpoint.Checkpoint completed = active.withTransition(
                LaunchSequenceCheckpoint.State.COMPLETED, queue.size(), "", queue.size(),
                false, false, "done", now);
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
