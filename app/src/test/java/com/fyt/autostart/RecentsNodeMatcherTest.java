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
}
