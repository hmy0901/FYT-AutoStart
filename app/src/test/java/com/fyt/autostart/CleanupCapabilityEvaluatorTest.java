package com.fyt.autostart;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CleanupCapabilityEvaluatorTest {

    @Test
    public void api29HeadUnitPrefersNativeAndBlocksRecentsUiOnAutoBoot() {
        CleanupCapabilityEvaluator.DeviceEnvironment env =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                        false, true, true, false, false, false, false);

        CleanupCapabilityEvaluator.ResolutionResult autoRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, env);
        assertTrue(autoRes.hasRunnableBackend());
        assertEquals(CleanupMode.NATIVE_BG, autoRes.resolvedBackendId);
        assertEquals(CleanupMode.ACTION_KIND_BG_RECLAIM, autoRes.actionKind);

        // Explicitly selecting Recents A11y on car automatic boot must be blocked by driving safety guard
        CleanupCapabilityEvaluator.ResolutionResult recentsBoot =
                CleanupCapabilityEvaluator.resolve(CleanupMode.RECENTS_A11Y, env);
        assertFalse(recentsBoot.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD, recentsBoot.status);

        // On safe manual test (parked), Recents A11y is allowed if authorized & connected
        CleanupCapabilityEvaluator.DeviceEnvironment parkedManual =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, true, true, false, false, false, false);
        CleanupCapabilityEvaluator.ResolutionResult recentsManual =
                CleanupCapabilityEvaluator.resolve(CleanupMode.RECENTS_A11Y, parkedManual);
        assertTrue(recentsManual.hasRunnableBackend());
        assertEquals(CleanupMode.RECENTS_A11Y, recentsManual.resolvedBackendId);
    }

    @Test
    public void api34PlusAndroid17NeverSelectsRestrictedNativeApi() {
        // Android 17 (API 37) phone with neither A11y nor Shizuku authorized
        CleanupCapabilityEvaluator.DeviceEnvironment noPermPhone =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        37, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, false, false, false, false);

        CleanupCapabilityEvaluator.ResolutionResult nativeRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.NATIVE_BG, noPermPhone);
        assertFalse(nativeRes.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.UNSUPPORTED, nativeRes.status);

        CleanupCapabilityEvaluator.ResolutionResult autoRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, noPermPhone);
        assertFalse(autoRes.hasRunnableBackend());
        assertEquals("", autoRes.resolvedBackendId);
        assertEquals(CleanupMode.BackendStatus.PERMISSION_REQUIRED, autoRes.status);
    }

    @Test
    public void api34PlusAutoPrefersAuthorizedRecentsThenShizuku() {
        CleanupCapabilityEvaluator.DeviceEnvironment phoneWithA11y =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        37, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, true, true, true, true, true, false);
        CleanupCapabilityEvaluator.ResolutionResult resA11y =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, phoneWithA11y);
        assertTrue(resA11y.hasRunnableBackend());
        assertEquals(CleanupMode.RECENTS_A11Y, resA11y.resolvedBackendId);

        CleanupCapabilityEvaluator.DeviceEnvironment phoneWithShizukuOnly =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        37, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, true, true, true, false);
        CleanupCapabilityEvaluator.ResolutionResult resShizuku =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, phoneWithShizukuOnly);
        assertTrue(resShizuku.hasRunnableBackend());
        assertEquals(CleanupMode.SHIZUKU, resShizuku.resolvedBackendId);

        // Shizuku installed but offline -> BACKEND_OFFLINE
        CleanupCapabilityEvaluator.DeviceEnvironment shizukuOffline =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        36, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, true, false, false, false);
        assertEquals(CleanupMode.BackendStatus.BACKEND_OFFLINE,
                CleanupCapabilityEvaluator.resolve(CleanupMode.SHIZUKU, shizukuOffline).status);
    }

    @Test
    public void screenLockedBlocksRecentsA11y() {
        CleanupCapabilityEvaluator.DeviceEnvironment locked =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        35, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        true, true, true, false, false, false, false);
        CleanupCapabilityEvaluator.ResolutionResult res =
                CleanupCapabilityEvaluator.resolve(CleanupMode.RECENTS_A11Y, locked);
        assertFalse(res.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD, res.status);
    }

    @Test
    public void strictPackageValidationBlocksShellInjection() {
        assertTrue(CleanupCapabilityEvaluator.isValidPackageName("com.google.android.apps.photos"));
        assertTrue(CleanupCapabilityEvaluator.isValidPackageName("com.spotify.music"));
        assertTrue(CleanupCapabilityEvaluator.isValidPackageName("org.example_1.app2"));

        assertFalse(CleanupCapabilityEvaluator.isValidPackageName(null));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName(""));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("singleword"));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("com.foo; rm -rf /"));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("com.foo && id"));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("com.foo|cat"));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("../etc/passwd"));
        assertFalse(CleanupCapabilityEvaluator.isValidPackageName("com.foo bar"));
    }

    @Test
    public void cleanupResultRoundTripsThroughJsonWithDistinctStatuses() {
        CleanupMode.CleanupResult original = new CleanupMode.CleanupResult(
                1700000000000L,
                LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                CleanupMode.AUTO,
                CleanupMode.RECENTS_A11Y,
                CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                CleanupMode.BackendStatus.AVAILABLE,
                2, 5, 2, 1, 1, 0,
                false, false, 1250L,
                "已確認移除 1 張最近任務卡片",
                "不等同終止背景程序",
                Collections.singletonList(new CleanupMode.CleanupItemResult(
                        "com.spotify.music",
                        CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED,
                        "card_verified_removed_processes_unverified")));

        String json = original.toJson().toString();
        CleanupMode.CleanupResult restored = CleanupMode.CleanupResult.fromJson(json);
        assertNotNull(restored);
        assertEquals(CleanupMode.RECENTS_A11Y, restored.actualBackend);
        assertEquals(CleanupMode.ACTION_KIND_RECENTS_REMOVE, restored.actionKind);
        assertEquals(1, restored.confirmedCount);
        assertEquals(1, restored.unverifiedCount);
        assertEquals(1, restored.items.size());
        assertEquals(CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED, restored.items.get(0).status);
    }
}
