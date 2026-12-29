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
        assertFalse(snapshot.autoRetryFailedLaunch);
        assertFalse(snapshot.wifiGuardEnabled);
        assertTrue(snapshot.wifiBootConnectEnabled);
        assertEquals(WifiReconnectConfig.MODE_TURBO, snapshot.wifiSpeedMode);
        assertEquals(1, snapshot.wifiCheckIntervalSeconds);
        assertFalse(snapshot.includeBetaUpdatesEnabled);
        assertTrue(snapshot.autoCheckUpdateEnabled);
        assertFalse(snapshot.autoDownloadInstallEnabled);
    }

    @Test
    public void t07_t27_v4RoundTripPreservesItemEnabledIdsRecreateTaskAndWifiSpeedMode() throws Exception {
        PrefsManager.BackupSnapshot original = new PrefsManager.BackupSnapshot();
        original.themeMode = PrefsManager.THEME_DARK;
        original.autoStartEnabled = true;
        original.returnHomeEnabled = false;
        original.autoRetryFailedLaunch = true;

        LaunchItem photos = LaunchItem.createApp(
                AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "相簿", 10, true);
        LaunchItem vol = LaunchItem.createVolume(70, 1);
        LaunchItem media = LaunchItem.createMediaKey(
                LaunchItem.MEDIA_PLAY, LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS, "", 5);
        media.setEnabled(false); // explicitly disabled item
        LaunchItem playlist = LaunchItem.createPlaylistSearch("周杰倫", "com.metrolist.music", "Metrolist", 3);
        original.launchQueue = Arrays.asList(photos, vol, media, playlist);

        original.wifiGuardEnabled = true;
        original.wifiBootConnectEnabled = true;
        original.wifiSpeedMode = WifiReconnectConfig.MODE_CUSTOM;
        original.wifiCheckIntervalSeconds = 3;
        original.wifiSsidList = Arrays.asList("CarHotspot1", "我的手機熱點");
        original.btAutoReconnectEnabled = true;
        original.btTargetAddress = "AA:BB:CC:DD:EE:FF";
        original.btTargetName = "MyPhone";
        original.geminiDirectVoiceMode = true;
        original.autoCheckUpdateEnabled = true;
        original.autoDownloadInstallEnabled = false;
        original.includeBetaUpdatesEnabled = true;

        String json = PrefsManager.serializeBackupSnapshot(original, "1.3.0");
        // Verify Stable backup never exports removed cleanup keys
        assertFalse(json.contains("preLaunchCleanupEnabled"));
        assertFalse(json.contains("shizukuForceStopEnabled"));

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(json);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertFalse(parsed.snapshot.ignoredLegacyCleanupFields);
        assertEquals(PrefsManager.THEME_DARK, parsed.snapshot.themeMode);
        assertTrue(parsed.snapshot.autoRetryFailedLaunch);
        assertTrue(parsed.snapshot.includeBetaUpdatesEnabled);
        assertEquals(WifiReconnectConfig.MODE_CUSTOM, parsed.snapshot.wifiSpeedMode);
        assertEquals(3, parsed.snapshot.wifiCheckIntervalSeconds);
        assertEquals(Arrays.asList("CarHotspot1", "我的手機熱點"), parsed.snapshot.wifiSsidList);

        assertEquals(4, parsed.snapshot.launchQueue.size());
        assertTrue(parsed.snapshot.launchQueue.get(0).isEnabled());
        assertTrue(parsed.snapshot.launchQueue.get(0).isRecreateTask());
        assertEquals(photos.getId(), parsed.snapshot.launchQueue.get(0).getId());
        assertEquals(70, parsed.snapshot.launchQueue.get(1).getVolumePercent());
        assertFalse(parsed.snapshot.launchQueue.get(2).isEnabled());
        assertEquals(5, parsed.snapshot.launchQueue.get(2).getDelaySeconds());
        assertTrue(parsed.snapshot.launchQueue.get(3).isEnabled());
    }

    @Test
    public void t07_legacyV1BackupMigratesMissingItemEnabledToTrueAndWifiSpeedToSafeDefaults() {
        String legacyV1Json = "{\n"
                + "  \"backupFormatVersion\": 1,\n"
                + "  \"appVersion\": \"1.2.3\",\n"
                + "  \"autoStartEnabled\": true,\n"
                + "  \"returnHomeEnabled\": false,\n"
                + "  \"launchQueue\": [\n"
                + "    {\"type\": \"app\", \"packageName\": \"app.morphe.android.apps.photos\", \"appName\": \"Photos\", \"delaySeconds\": 6},\n"
                + "    {\"type\": \"media_key\", \"mediaAction\": \"play\", \"delaySeconds\": 3}\n"
                + "  ],\n"
                + "  \"wifiGuardEnabled\": false,\n"
                + "  \"wifiSsidList\": [\"HomeWifi\"],\n"
                + "  \"includeBetaUpdatesEnabled\": true\n"
                + "}";

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(legacyV1Json);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertTrue(parsed.snapshot.autoStartEnabled);
        assertFalse(parsed.snapshot.returnHomeEnabled);
        // Existing Wi-Fi guard OFF state MUST be preserved (never silently turned ON!)
        assertFalse(parsed.snapshot.wifiGuardEnabled);
        assertEquals(WifiReconnectConfig.MODE_TURBO, parsed.snapshot.wifiSpeedMode);
        assertEquals(1, parsed.snapshot.wifiCheckIntervalSeconds);
        assertEquals(Collections.singletonList("HomeWifi"), parsed.snapshot.wifiSsidList);
        assertTrue(parsed.snapshot.includeBetaUpdatesEnabled);

        assertEquals(2, parsed.snapshot.launchQueue.size());
        // Missing enabled field MUST default to true for all legacy items
        assertTrue(parsed.snapshot.launchQueue.get(0).isEnabled());
        assertFalse(parsed.snapshot.launchQueue.get(0).isRecreateTask());
        assertTrue(parsed.snapshot.launchQueue.get(1).isEnabled());
    }

    @Test
    public void t01_t07_diag3BackupWithActiveCleanupFieldsImportsCleanlyWhileIgnoringAllCleanupSettings() {
        String diag3BackupJson = "{\n"
                + "  \"backupFormatVersion\": 3,\n"
                + "  \"appVersion\": \"1.3.0-beta.2.diag.3\",\n"
                + "  \"themeMode\": \"dark\",\n"
                + "  \"preLaunchCleanupEnabled\": true,\n"
                + "  \"preLaunchCleanupMode\": \"recents_a11y\",\n"
                + "  \"preLaunchCleanupScope\": \"all_user_apps\",\n"
                + "  \"preLaunchCleanupWaitSeconds\": 5,\n"
                + "  \"cleanupExcludedPackages\": [\"com.waze\"],\n"
                + "  \"shizukuForceStopEnabled\": true,\n"
                + "  \"autoRetryFailedLaunch\": true,\n"
                + "  \"launchQueue\": [\n"
                + "    {\"type\": \"app\", \"packageName\": \"app.morphe.android.apps.photos\", \"appName\": \"相簿\", \"delaySeconds\": 10, \"recreateTask\": true}\n"
                + "  ],\n"
                + "  \"wifiGuardEnabled\": true,\n"
                + "  \"wifiSsidList\": [\"SSID_A\", \"SSID_B\"]\n"
                + "}";

        PrefsManager.BackupParseResult parsed = PrefsManager.parseAndValidateBackupJson(diag3BackupJson);
        assertTrue(parsed.success);
        assertNotNull(parsed.snapshot);
        assertTrue(parsed.snapshot.ignoredLegacyCleanupFields);
        assertEquals(PrefsManager.THEME_DARK, parsed.snapshot.themeMode);
        assertTrue(parsed.snapshot.autoRetryFailedLaunch);
        assertTrue(parsed.snapshot.wifiGuardEnabled);
        assertEquals(Arrays.asList("SSID_A", "SSID_B"), parsed.snapshot.wifiSsidList);
        assertEquals(1, parsed.snapshot.launchQueue.size());
        assertTrue(parsed.snapshot.launchQueue.get(0).isEnabled());
        assertTrue(parsed.snapshot.launchQueue.get(0).isRecreateTask());
    }

    @Test
    public void t07_corruptOrWrongTypedBackupIsRejectedCleanly() {
        assertFalse(PrefsManager.parseAndValidateBackupJson("").success);
        assertFalse(PrefsManager.parseAndValidateBackupJson("not json").success);
        assertFalse(PrefsManager.parseAndValidateBackupJson("{\"foo\": \"bar\"}").success);

        PrefsManager.BackupParseResult wrongBool = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 4, \"autoStartEnabled\": \"yes\"}");
        assertFalse(wrongBool.success);
        assertNull(wrongBool.snapshot);

        PrefsManager.BackupParseResult wrongItemEnabled = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 4, \"launchQueue\": [{\"type\":\"app\",\"packageName\":\"a.b\",\"enabled\":\"nope\"}]}");
        assertFalse(wrongItemEnabled.success);

        PrefsManager.BackupParseResult wrongQueue = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 4, \"launchQueue\": \"corrupt\"}");
        assertFalse(wrongQueue.success);

        PrefsManager.BackupParseResult wrongWifi = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 4, \"wifiSsidList\": [12345]}");
        assertFalse(wrongWifi.success);

        PrefsManager.BackupParseResult wrongInterval = PrefsManager.parseAndValidateBackupJson(
                "{\"backupFormatVersion\": 4, \"wifiCheckIntervalSeconds\": \"fast\"}");
        assertFalse(wrongInterval.success);
    }
}
