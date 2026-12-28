package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CleanupOutcomeVerificationTest {

    @Test
    public void shizukuProcessClassifierNeverCountsNotRunningOrRestartedAsConfirmedGone() {
        // Not running before -> SKIPPED_NOT_RUNNING (NOT PROCESS_GONE_CONFIRMED!)
        ShizukuCleanupBackend.ProcessCheckOutcome notRunning =
                ShizukuCleanupBackend.classifyProcessOutcome("", "", false);
        assertEquals(CleanupMode.CleanupItemStatus.SKIPPED_NOT_RUNNING, notRunning.status);

        // Running before, gone after -> PROCESS_GONE_CONFIRMED
        ShizukuCleanupBackend.ProcessCheckOutcome gone =
                ShizukuCleanupBackend.classifyProcessOutcome("4321", "", false);
        assertEquals(CleanupMode.CleanupItemStatus.PROCESS_GONE_CONFIRMED, gone.status);

        // Running before, different PID after -> PROCESS_RESTARTED_OBSERVED (NOT confirmed gone!)
        ShizukuCleanupBackend.ProcessCheckOutcome restarted =
                ShizukuCleanupBackend.classifyProcessOutcome("4321", "9876", false);
        assertEquals(CleanupMode.CleanupItemStatus.PROCESS_RESTARTED_OBSERVED, restarted.status);

        // Running before, same PID still present -> REQUEST_SENT_UNVERIFIED
        ShizukuCleanupBackend.ProcessCheckOutcome stillAlive =
                ShizukuCleanupBackend.classifyProcessOutcome("4321 4322", "4322", true);
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, stillAlive.status);

        // pidof unavailable (null) -> REQUEST_SENT_UNVERIFIED
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                ShizukuCleanupBackend.classifyProcessOutcome(null, "", false).status);
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                ShizukuCleanupBackend.classifyProcessOutcome("4321", null, false).status);
    }

    @Test
    public void recentsDismissVerificationRequiresReadableRecentsWindow() {
        // Verified Recents window active & card absent -> TASK_REMOVED_CONFIRMED
        assertEquals(CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED,
                RecentsCleanupAccessibilityService.resolveDismissVerification(Boolean.FALSE));

        // Card still visible -> REQUEST_SENT_UNVERIFIED
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                RecentsCleanupAccessibilityService.resolveDismissVerification(Boolean.TRUE));

        // Window unreadable / null / shifted away -> MUST NOT falsely report TASK_REMOVED_CONFIRMED
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                RecentsCleanupAccessibilityService.resolveDismissVerification(null));
    }

    @Test
    public void cleanupResultSeparatesRecentsAndProcessCountsThroughJson() {
        CleanupMode.CleanupResult res = new CleanupMode.CleanupResult(
                "cln-42-1700000000000",
                1700000000000L,
                LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                CleanupMode.SHIZUKU,
                CleanupMode.SHIZUKU,
                CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                CleanupMode.EFFECT_PROCESS_OR_FORCE_STOP,
                BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                CleanupMode.BackendStatus.AVAILABLE,
                3, 10, 3,
                0, // confirmedTaskRemovedCount (RECENTS)
                1, // confirmedProcessGoneCount (PROCESS)
                0, // confirmedStoppedFlagCount (FLAG_STOPPED)
                1, // restartedProcessCount
                1, // unverifiedCount
                0,
                false, false, 300L,
                "pidof before/after checked",
                "部分確認",
                "不移除卡片",
                Arrays.asList(
                        new CleanupMode.CleanupItemResult("com.a.app", CleanupMode.CleanupItemStatus.PROCESS_GONE_CONFIRMED, "gone"),
                        new CleanupMode.CleanupItemResult("com.b.app", CleanupMode.CleanupItemStatus.PROCESS_RESTARTED_OBSERVED, "restarted"),
                        new CleanupMode.CleanupItemResult("com.c.app", CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, "alive")
                ));

        assertEquals(0, res.confirmedTaskRemovedCount);
        assertEquals(1, res.confirmedProcessGoneCount);
        assertEquals(1, res.restartedProcessCount);
        assertEquals(1, res.confirmedCount);
        assertTrue(res.toCompactSummary().contains("任務移除確認=0"));
        assertTrue(res.toCompactSummary().contains("程序回收確認=1"));
        assertTrue(res.toCompactSummary().contains("程序重啟=1"));
        assertTrue(res.toUiEvidenceLine().contains("任務移除確認 0"));
        assertTrue(res.toUiEvidenceLine().contains("程序回收確認 1"));

        CleanupMode.CleanupResult restored = CleanupMode.CleanupResult.fromJson(res.toJson().toString());
        assertNotNull(restored);
        assertEquals("cln-42-1700000000000", restored.sessionId);
        assertEquals(0, restored.confirmedTaskRemovedCount);
        assertEquals(1, restored.confirmedProcessGoneCount);
        assertEquals(1, restored.restartedProcessCount);
        assertEquals("pidof before/after checked", restored.beforeAfterEvidence);
    }

    @Test
    public void localDiagnosticCandidateVersionUpgradesFromBeta2AndUpgradesToFinalBeta3() throws Exception {
        assertTrue(GitHubUpdateManager.isValidSemVer("1.3.0-beta.2.diag.1"));
        assertTrue(GitHubUpdateManager.isPrereleaseVersion("1.3.0-beta.2.diag.1"));

        // Candidate > beta.2, and final beta.3 > candidate, and stable 1.3.0 > beta.3
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.1", "1.3.0-beta.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.3", "1.3.0-beta.2.diag.1") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.3") > 0);

        // Verify metadata check accepts candidate -> final beta.3 upgrade (code 9 -> 10)
        assertTrue(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 9, "1.3.0-beta.2.diag.1", Collections.singleton("CERT1"),
                "com.fyt.autostart", 10, "1.3.0-beta.3", Collections.singleton("CERT1")).valid);

        // Turning Beta OFF on diagnostic candidate does NOT downgrade to 1.2.3
        String releases = "["
                + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"browser_download_url\":\"https://example.com/1.2.3.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.3\",\"draft\":false,\"prerelease\":true,\"body\":\"beta3\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.3.apk\",\"browser_download_url\":\"https://example.com/beta3.apk\"}]}"
                + "]";
        assertEquals(null, GitHubUpdateManager.selectBestRelease(releases, "1.3.0-beta.2.diag.1", false));
        GitHubUpdateManager.ReleaseInfo betaUpgrade =
                GitHubUpdateManager.selectBestRelease(releases, "1.3.0-beta.2.diag.1", true);
        assertNotNull(betaUpgrade);
        assertEquals("v1.3.0-beta.3", betaUpgrade.tagName);
    }

    @Test
    public void backupImportCannotForgeOemVerificationOrForceStopPrivilege() {
        String json = "{\n"
                + "  \"backupFormatVersion\": 3,\n"
                + "  \"preLaunchCleanupEnabled\": true,\n"
                + "  \"preLaunchCleanupMode\": \"fyt_oem\",\n"
                + "  \"fytOemVerified\": true,\n"
                + "  \"shizukuForceStopEnabled\": true,\n"
                + "  \"launchQueue\": []\n"
                + "}";
        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(json);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertFalse(parsed.snapshot.shizukuForceStopEnabled);
        assertEquals(CleanupMode.FYT_OEM, parsed.snapshot.preLaunchCleanupMode);

        // Even if mode=fyt_oem was restored, evaluator still refuses unverified execution
        CleanupCapabilityEvaluator.DeviceEnvironment unverifiedFyt =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                        false, false, false, false, false, false, false,
                        FytOemEnvironmentInspector.FytRomStatus.OEM_INTERFACE_NOT_VERIFIED, "FYT");
        assertFalse(CleanupCapabilityEvaluator.resolve(parsed.snapshot.preLaunchCleanupMode, unverifiedFyt)
                .hasRunnableBackend());
    }

    @Test
    public void fourClassEvidenceSeparatesRecentsProcessStoppedFlagAndDeduplicatesConfirmedPackages() {
        CleanupMode.CleanupResult res = new CleanupMode.CleanupResult(
                "cln-99-1700000099000",
                1700000099000L,
                LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                CleanupMode.RECENTS_A11Y,
                CleanupMode.RECENTS_A11Y,
                CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                CleanupMode.EFFECT_RECENTS_ONLY,
                BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                CleanupMode.BackendStatus.AVAILABLE,
                2, 50, 2,
                1, // confirmedTaskRemovedCount
                0, // confirmedProcessGoneCount
                1, // confirmedStoppedFlagCount (same package as task removed!)
                0, // restartedProcessCount
                1, // unverifiedCount
                0,
                false, false, 1800L,
                "ownPid=7438->7438",
                "已移除 1 張卡片，1 個進入 FLAG_STOPPED",
                "逐張移除卡片，絕不點全部清除",
                Arrays.asList(
                        new CleanupMode.CleanupItemResult("com.metrolist.music",
                                CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED, "card_removed"),
                        new CleanupMode.CleanupItemResult("com.metrolist.music",
                                CleanupMode.CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED, "flag_stopped_false_to_true"),
                        new CleanupMode.CleanupItemResult("tw.com.ainvest.outpack",
                                CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, "still_visible")
                ));

        assertEquals(1, res.confirmedTaskRemovedCount);
        assertEquals(0, res.confirmedProcessGoneCount);
        assertEquals(1, res.confirmedStoppedFlagCount);
        // Same package confirmed by both RECENTS and FLAG_STOPPED must NOT double-count confirmedCount!
        assertEquals(1, res.confirmedCount);
        assertTrue(res.toCompactSummary().contains("stopped轉變=1"));
        assertTrue(res.toUiEvidenceLine().contains("stopped轉變 1"));

        CleanupMode.CleanupResult restored = CleanupMode.CleanupResult.fromJson(res.toJson().toString());
        assertNotNull(restored);
        assertEquals(1, restored.confirmedStoppedFlagCount);
        assertEquals(1, restored.confirmedCount);
        assertEquals(CleanupMode.CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED, restored.items.get(1).status);
    }
}
