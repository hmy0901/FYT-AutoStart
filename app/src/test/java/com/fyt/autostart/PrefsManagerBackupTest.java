package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PrefsManagerBackupTest {

    @Test
    public void defaultSnapshotValuesAreSafe() {
        PrefsManager.BackupSnapshot snapshot = new PrefsManager.BackupSnapshot();
        assertTrue(snapshot.autoStartEnabled);
        assertTrue(snapshot.returnHomeEnabled);
        assertFalse(snapshot.preLaunchCleanupEnabled);
        assertEquals(BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, snapshot.preLaunchCleanupScope);
        assertEquals(2, snapshot.preLaunchCleanupWaitSeconds);
        assertFalse(snapshot.autoRetryFailedLaunch);
        assertFalse(snapshot.includeBetaUpdatesEnabled);
        assertTrue(snapshot.autoCheckUpdateEnabled);
        assertFalse(snapshot.autoDownloadInstallEnabled);
    }

    @Test
    public void v2RoundTripPreservesAllSettingsAndRecreateTask() throws Exception {
        PrefsManager.BackupSnapshot original = new PrefsManager.BackupSnapshot();
        original.autoStartEnabled = true;
        original.returnHomeEnabled = false;
        original.preLaunchCleanupEnabled = true;
        original.preLaunchCleanupScope = BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY;
        original.preLaunchCleanupWaitSeconds = 5;
        original.autoRetryFailedLaunch = true;
        original.launchQueue = Arrays.asList(
                LaunchItem.createApp("com.google.android.apps.photos", "Google 相簿", 4, true),
                LaunchItem.createVolume(70, 1),
                LaunchItem.createMediaKey(LaunchItem.MEDIA_PLAY, LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS, "", 2),
                LaunchItem.createPlaylistSearch("周杰倫", "com.spotify.music", "Spotify", 3)
        );
        original.wifiGuardEnabled = true;
        original.wifiBootConnectEnabled = true;
        original.wifiSsidList = Arrays.asList("CarHotspot1", "PhoneHotspot");
        original.btAutoReconnectEnabled = true;
        original.btTargetAddress = "AA:BB:CC:DD:EE:FF";
        original.btTargetName = "MyPhone";
        original.geminiDirectVoiceMode = true;
        original.autoCheckUpdateEnabled = true;
        original.autoDownloadInstallEnabled = false;
        original.includeBetaUpdatesEnabled = true;

        String json = PrefsManager.serializeBackupSnapshot(original, "1.3.0-beta.1");
        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(json);

        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertEquals(true, parsed.snapshot.preLaunchCleanupEnabled);
        assertEquals(BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, parsed.snapshot.preLaunchCleanupScope);
        assertEquals(5, parsed.snapshot.preLaunchCleanupWaitSeconds);
        assertEquals(true, parsed.snapshot.autoRetryFailedLaunch);
        assertEquals(true, parsed.snapshot.includeBetaUpdatesEnabled);
        assertEquals(4, parsed.snapshot.launchQueue.size());
        assertTrue(parsed.snapshot.launchQueue.get(0).isRecreateTask());
        assertEquals("com.google.android.apps.photos", parsed.snapshot.launchQueue.get(0).getPackageName());
        assertEquals(70, parsed.snapshot.launchQueue.get(1).getVolumePercent());
        assertEquals(Arrays.asList("CarHotspot1", "PhoneHotspot"), parsed.snapshot.wifiSsidList);
    }

    @Test
    public void legacyV1BackupMigratesMissingFieldsToSafeDefaults() {
        String legacyV1Json = "{\n"
                + "  \"backupFormatVersion\": 1,\n"
                + "  \"appVersion\": \"1.2.3\",\n"
                + "  \"autoStartEnabled\": true,\n"
                + "  \"returnHomeEnabled\": false,\n"
                + "  \"launchQueue\": [\n"
                + "    {\"type\": \"app\", \"packageName\": \"com.google.android.apps.photos\", \"appName\": \"Photos\", \"delaySeconds\": 6}\n"
                + "  ],\n"
                + "  \"wifiGuardEnabled\": true,\n"
                + "  \"wifiSsidList\": [\"HomeWifi\"],\n"
                + "  \"includeBetaUpdatesEnabled\": true\n"
                + "}";

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(legacyV1Json);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        // Existing settings preserved
        assertTrue(parsed.snapshot.autoStartEnabled);
        assertFalse(parsed.snapshot.returnHomeEnabled);
        assertTrue(parsed.snapshot.wifiGuardEnabled);
        assertEquals(Collections.singletonList("HomeWifi"), parsed.snapshot.wifiSsidList);
        assertTrue(parsed.snapshot.includeBetaUpdatesEnabled);
        // Missing v1.3.0 fields take safe defaults
        assertFalse(parsed.snapshot.preLaunchCleanupEnabled);
        assertEquals(BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, parsed.snapshot.preLaunchCleanupScope);
        assertEquals(2, parsed.snapshot.preLaunchCleanupWaitSeconds);
        assertFalse(parsed.snapshot.autoRetryFailedLaunch);
        assertEquals(1, parsed.snapshot.launchQueue.size());
        assertFalse(parsed.snapshot.launchQueue.get(0).isRecreateTask());
    }

    @Test
    public void invalidCleanupScopeAndWaitSecondsNormalizeSafely() {
        String json = "{\n"
                + "  \"backupFormatVersion\": 2,\n"
                + "  \"preLaunchCleanupEnabled\": true,\n"
                + "  \"preLaunchCleanupScope\": \"invalid_scope_value\",\n"
                + "  \"preLaunchCleanupWaitSeconds\": 999,\n"
                + "  \"launchQueue\": []\n"
                + "}";

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(json);
        assertTrue(parsed.success);
        assertEquals(BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, parsed.snapshot.preLaunchCleanupScope);
        assertEquals(2, parsed.snapshot.preLaunchCleanupWaitSeconds);
    }

    @Test
    public void corruptOrWrongTypedBackupIsRejectedCleanly() {
        assertFalse(PrefsManager.parseAndValidateBackupJson("").success);
        assertFalse(PrefsManager.parseAndValidateBackupJson("not json").success);
        assertFalse(PrefsManager.parseAndValidateBackupJson("{\"foo\": \"bar\"}").success);

        PrefsManager.BackupParseResult wrongBool = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 2, \"preLaunchCleanupEnabled\": \"yes\"}");
        assertFalse(wrongBool.success);
        assertNull(wrongBool.snapshot);

        PrefsManager.BackupParseResult wrongQueue = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 2, \"launchQueue\": \"corrupt\"}");
        assertFalse(wrongQueue.success);

        PrefsManager.BackupParseResult wrongWifi = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 2, \"wifiSsidList\": [12345]}");
        assertFalse(wrongWifi.success);
    }

    @Test
    public void v3BackupPreservesThemeModeAndExclusionsAndBlocksForceStopEscalation() throws Exception {
        String hostileOrV3Json = "{\n"
                + "  \"backupFormatVersion\": 3,\n"
                + "  \"themeMode\": \"dark\",\n"
                + "  \"preLaunchCleanupEnabled\": true,\n"
                + "  \"preLaunchCleanupMode\": \"recents_a11y\",\n"
                + "  \"preLaunchCleanupScope\": \"queue_only\",\n"
                + "  \"preLaunchCleanupWaitSeconds\": 3,\n"
                + "  \"cleanupExcludedPackages\": [\"com.waze\", \"invalid;shell\"],\n"
                + "  \"shizukuForceStopEnabled\": true,\n"
                + "  \"launchQueue\": []\n"
                + "}";

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(hostileOrV3Json);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertEquals(PrefsManager.THEME_DARK, parsed.snapshot.themeMode);
        assertEquals(CleanupMode.RECENTS_A11Y, parsed.snapshot.preLaunchCleanupMode);
        assertEquals(3, parsed.snapshot.preLaunchCleanupWaitSeconds);
        assertTrue(parsed.snapshot.cleanupExcludedPackages.contains("com.waze"));
        assertFalse(parsed.snapshot.cleanupExcludedPackages.contains("invalid;shell"));
        // High-side-effect force-stop MUST NEVER auto-enable via JSON import
        assertFalse(parsed.snapshot.shizukuForceStopEnabled);
    }
}
