package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RecentsNodeMatcherTest {

    @Test
    public void matchesOnlyUnambiguousEligiblePackages() {
        Map<String, String> installedLabels = new HashMap<>();
        installedLabels.put("com.google.android.apps.photos", "Google 相簿");
        installedLabels.put("com.spotify.music", "Spotify");
        installedLabels.put("com.example.dup1", "Music");
        installedLabels.put("com.example.dup2", "Music");
        installedLabels.put("com.syu.ms", "SYU Service");

        Set<String> eligible = new HashSet<>(Arrays.asList(
                "com.google.android.apps.photos",
                "com.spotify.music",
                "com.example.dup1",
                "com.example.dup2"
        ));

        Map<String, String> unique =
                RecentsCleanupAccessibilityService.buildUniqueEligibleLabelMap(installedLabels, eligible);

        assertEquals("com.google.android.apps.photos",
                RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("Google 相簿", unique));
        assertEquals("com.google.android.apps.photos",
                RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("移除 Google 相簿", unique));
        assertEquals("com.spotify.music",
                RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("Dismiss Spotify", unique));
        // Duplicate label across two packages MUST NOT match either one
        assertNull(RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("Music", unique));
        // Protected / non-eligible package MUST NOT match
        assertNull(RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("SYU Service", unique));
        assertNull(RecentsCleanupAccessibilityService.matchUnambiguousEligiblePackage("Unknown App", unique));
    }

    @Test
    public void detectsAndBlocksGlobalClearAllButtons() {
        assertTrue(RecentsCleanupAccessibilityService.isClearAllButtonText("Clear all"));
        assertTrue(RecentsCleanupAccessibilityService.isClearAllButtonText("Close all"));
        assertTrue(RecentsCleanupAccessibilityService.isClearAllButtonText("全部關閉"));
        assertTrue(RecentsCleanupAccessibilityService.isClearAllButtonText("清除全部"));
        assertFalse(RecentsCleanupAccessibilityService.isClearAllButtonText("Google 相簿"));
        assertFalse(RecentsCleanupAccessibilityService.isClearAllButtonText("Spotify"));
    }

    @Test
    public void blocksGlobalClearAllByViewIdAndChineseVariants() {
        assertTrue(RecentsCleanupAccessibilityService.isGlobalClearAllControl(
                "", "com.android.launcher3:id/clear_all"));
        assertTrue(RecentsCleanupAccessibilityService.isGlobalClearAllControl(
                "", "com.android.systemui:id/clear_all_button"));
        assertTrue(RecentsCleanupAccessibilityService.isGlobalClearAllControl(
                "全部清除", "com.android.launcher3:id/action_btn"));
        assertTrue(RecentsCleanupAccessibilityService.isGlobalClearAllControl(
                "一鍵清理", ""));
        assertFalse(RecentsCleanupAccessibilityService.isGlobalClearAllControl(
                "Photos", "com.android.launcher3:id/task_view"));
    }

    @Test
    public void diagnosticRoleClassifierNeverLeaksPrivateScreenText() {
        Map<String, String> uniqueLabels = new HashMap<>();
        uniqueLabels.put("photos", AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE);
        uniqueLabels.put("metrolist", "com.metrolist.music");

        assertEquals("<CLEAR_ALL_CONTROL_BLOCKED>",
                RecentsCleanupAccessibilityService.classifyDiagnosticSemanticRole(
                        "全部清除", "com.android.launcher3:id/clear_all", uniqueLabels));
        assertEquals("<APP_CARD:" + AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE + ">",
                RecentsCleanupAccessibilityService.classifyDiagnosticSemanticRole(
                        "Photos", "com.android.launcher3:id/task_view", uniqueLabels));

        String sensitive = "銀行密碼 123456 私人訊息";
        String classified = RecentsCleanupAccessibilityService.classifyDiagnosticSemanticRole(
                sensitive, "com.android.launcher3:id/snapshot_text", uniqueLabels);
        assertEquals("<TEXT_REDACTED:len=" + sensitive.length() + ">", classified);
        assertFalse(classified.contains("銀行"));
        assertFalse(classified.contains("123456"));
    }
}
