package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackgroundCleanupPolicyTest {

    private static final String OWN_PKG = "com.fyt.autostart";
    private static final Set<String> HOMES = Collections.singleton("com.syu.launcher");
    private static final Set<String> IME_A11Y = new HashSet<>(Arrays.asList(
            "com.google.android.inputmethod.latin",
            "com.example.custom.a11y"
    ));

    @Test
    public void protectsSelfSystemFytCarAndCriticalPackages() {
        List<String> protectedPackages = Arrays.asList(
                OWN_PKG,
                "com.android.systemui",
                "com.google.android.gms",
                "com.google.android.gsf",
                "com.google.android.googlequicksearchbox",
                "com.syu.ms",
                "com.syu.canbus",
                "com.syu.bt",
                "com.syu.radio",
                "com.syu.backcar",
                "com.sprd.engineermode",
                "com.unisoc.carservice",
                "com.fyt.car.settings",
                "com.zjinnova.zlink",
                "com.vendor.unknown.canbus",
                "com.vendor.unknown.rearcam",
                "com.vendor.unknown.steer",
                "com.vendor.unknown.dsp",
                "com.syu.launcher",
                "com.example.custom.a11y"
        );

        Set<String> allInQueue = new HashSet<>(protectedPackages);
        for (String pkg : protectedPackages) {
            BackgroundCleanupPolicy.PackageDescriptor desc =
                    new BackgroundCleanupPolicy.PackageDescriptor(pkg, false, false, false, true);
            BackgroundCleanupPolicy.CleanupDecision dAll = BackgroundCleanupPolicy.evaluatePackage(
                    desc, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG, allInQueue, HOMES, IME_A11Y);
            BackgroundCleanupPolicy.CleanupDecision dQueue = BackgroundCleanupPolicy.evaluatePackage(
                    desc, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG, allInQueue, HOMES, IME_A11Y);
            assertFalse("Expected protected in all_user_apps: " + pkg, dAll.isEligible());
            assertFalse("Expected protected in queue_only: " + pkg, dQueue.isEligible());
        }
    }

    @Test
    public void protectsPersistentAndUnknownSystemAppsConservatively() {
        BackgroundCleanupPolicy.PackageDescriptor persistent =
                new BackgroundCleanupPolicy.PackageDescriptor("com.example.daemon", false, false, true, false);
        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_PERSISTENT,
                BackgroundCleanupPolicy.evaluatePackage(
                        persistent, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.singleton("com.example.daemon"), HOMES, IME_A11Y).disposition);

        BackgroundCleanupPolicy.PackageDescriptor unknownOemSystem =
                new BackgroundCleanupPolicy.PackageDescriptor("cn.oem.mysteryservice", true, false, false, false);
        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_SYSTEM_CONSERVATIVE,
                BackgroundCleanupPolicy.evaluatePackage(
                        unknownOemSystem, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.emptySet(), HOMES, IME_A11Y).disposition);
    }

    @Test
    public void allowsNormalUserBackgroundAppsAndQueuedGooglePhotos() {
        Set<String> queue = new HashSet<>(Arrays.asList(
                "com.google.android.apps.photos",
                "com.spotify.music"
        ));

        BackgroundCleanupPolicy.PackageDescriptor spotify =
                new BackgroundCleanupPolicy.PackageDescriptor("com.spotify.music", false, false, false, true);
        BackgroundCleanupPolicy.PackageDescriptor otherUserApp =
                new BackgroundCleanupPolicy.PackageDescriptor("com.waze", false, false, false, true);
        // Simulate preinstalled GMS Google Photos (FLAG_SYSTEM without UPDATED_SYSTEM_APP)
        BackgroundCleanupPolicy.PackageDescriptor preinstalledPhotos =
                new BackgroundCleanupPolicy.PackageDescriptor("com.google.android.apps.photos", true, false, false, true);

        assertTrue(BackgroundCleanupPolicy.evaluatePackage(
                spotify, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());
        assertTrue(BackgroundCleanupPolicy.evaluatePackage(
                otherUserApp, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());
        assertTrue(BackgroundCleanupPolicy.evaluatePackage(
                preinstalledPhotos, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());

        // In queue_only scope, Waze (not in queue) is skipped, while Spotify and queued Photos are eligible
        assertFalse(BackgroundCleanupPolicy.evaluatePackage(
                otherUserApp, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());
        assertTrue(BackgroundCleanupPolicy.evaluatePackage(
                spotify, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());
        assertTrue(BackgroundCleanupPolicy.evaluatePackage(
                preinstalledPhotos, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG, queue, HOMES, IME_A11Y).isEligible());
    }

    @Test
    public void planCleanupReportsMissingPackageInQueueOnlyScope() {
        List<BackgroundCleanupPolicy.PackageDescriptor> installed = Collections.singletonList(
                new BackgroundCleanupPolicy.PackageDescriptor("com.spotify.music", false, false, false, true));
        Set<String> queue = new HashSet<>(Arrays.asList("com.spotify.music", "com.missing.app"));

        List<BackgroundCleanupPolicy.CleanupDecision> decisions = BackgroundCleanupPolicy.planCleanup(
                installed, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG, queue, HOMES, IME_A11Y);

        assertEquals(2, decisions.size());
        boolean sawMissing = false;
        boolean sawEligible = false;
        for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
            if ("com.missing.app".equals(d.packageName)
                    && d.disposition == BackgroundCleanupPolicy.Disposition.SKIPPED_NOT_INSTALLED) {
                sawMissing = true;
            }
            if ("com.spotify.music".equals(d.packageName) && d.isEligible()) {
                sawEligible = true;
            }
        }
        assertTrue(sawMissing);
        assertTrue(sawEligible);
    }

    @Test
    public void waitSecondsAndScopeNormalization() {
        assertEquals(1, BackgroundCleanupPolicy.normalizeWaitSeconds(1));
        assertEquals(2, BackgroundCleanupPolicy.normalizeWaitSeconds(2));
        assertEquals(3, BackgroundCleanupPolicy.normalizeWaitSeconds(3));
        assertEquals(5, BackgroundCleanupPolicy.normalizeWaitSeconds(5));
        assertEquals(10, BackgroundCleanupPolicy.normalizeWaitSeconds(10));
        assertEquals(2, BackgroundCleanupPolicy.normalizeWaitSeconds(0));
        assertEquals(2, BackgroundCleanupPolicy.normalizeWaitSeconds(7));

        assertEquals(BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, BackgroundCleanupPolicy.normalizeScope(null));
        assertEquals(BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, BackgroundCleanupPolicy.normalizeScope("unknown"));
        assertEquals(BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, BackgroundCleanupPolicy.normalizeScope("queue_only"));
    }

    @Test
    public void respectsUserExclusionsActiveForegroundAndDeviceAdminAndAdas() {
        BackgroundCleanupPolicy.PackageDescriptor navApp =
                new BackgroundCleanupPolicy.PackageDescriptor("com.waze", false, false, false, true);
        BackgroundCleanupPolicy.PackageDescriptor activeApp =
                new BackgroundCleanupPolicy.PackageDescriptor("com.spotify.music", false, false, false, true);
        BackgroundCleanupPolicy.PackageDescriptor adminApp =
                new BackgroundCleanupPolicy.PackageDescriptor("com.corp.mdm", false, false, false, true);
        BackgroundCleanupPolicy.PackageDescriptor adasApp =
                new BackgroundCleanupPolicy.PackageDescriptor("com.vendor.adas.dvr", false, false, false, true);

        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_USER_EXCLUDED,
                BackgroundCleanupPolicy.evaluatePackage(
                        navApp, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.emptySet(), HOMES, IME_A11Y,
                        Collections.emptySet(), Collections.emptySet(),
                        Collections.singleton("com.waze")).disposition);

        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_ACTIVE_OR_FOREGROUND,
                BackgroundCleanupPolicy.evaluatePackage(
                        activeApp, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.emptySet(), HOMES, IME_A11Y,
                        Collections.emptySet(), Collections.singleton("com.spotify.music"),
                        Collections.emptySet()).disposition);

        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_DEVICE_ADMIN,
                BackgroundCleanupPolicy.evaluatePackage(
                        adminApp, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.emptySet(), HOMES, IME_A11Y,
                        Collections.singleton("com.corp.mdm"), Collections.emptySet(),
                        Collections.emptySet()).disposition);

        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_PROTECTED_CRITICAL,
                BackgroundCleanupPolicy.evaluatePackage(
                        adasApp, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.emptySet(), HOMES, IME_A11Y,
                        Collections.emptySet(), Collections.emptySet(),
                        Collections.emptySet()).disposition);
    }

    @Test
    public void protectsRealVehicleExposedPackagesAndAllowsMorphePhotosAndHarmlessApps() {
        Set<String> realVehicleHomes = new HashSet<>(Arrays.asList(
                "ginlemon.flowerfree",
                "com.android.launcher3"
        ));
        List<String> mustProtect = Arrays.asList(
                "com.google.android.apps.googleassistant",
                "com.fvsm.camera",
                "com.fvsm.rearview",
                "com.google.android.verifier",
                "com.fyt.darkmode",
                "ginlemon.flowerfree",
                "com.android.launcher3"
        );
        Set<String> queueWithAll = new HashSet<>(mustProtect);
        for (String pkg : mustProtect) {
            BackgroundCleanupPolicy.PackageDescriptor desc =
                    new BackgroundCleanupPolicy.PackageDescriptor(pkg, false, false, false, true);
            assertFalse("Must protect in all_user_apps: " + pkg,
                    BackgroundCleanupPolicy.evaluatePackage(
                            desc, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                            queueWithAll, realVehicleHomes, IME_A11Y).isEligible());
            assertFalse("Must protect in queue_only: " + pkg,
                    BackgroundCleanupPolicy.evaluatePackage(
                            desc, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG,
                            queueWithAll, realVehicleHomes, IME_A11Y).isEligible());
        }

        // Real vehicle user-installed apps (Morphe Photos + harmless user apps) remain eligible
        List<String> expectedEligible = Arrays.asList(
                AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE,
                "com.metrolist.music",
                "tw.com.ainvest.outpack"
        );
        Set<String> userQueue = new HashSet<>(expectedEligible);
        for (String pkg : expectedEligible) {
            BackgroundCleanupPolicy.PackageDescriptor desc =
                    new BackgroundCleanupPolicy.PackageDescriptor(pkg, false, false, false, true);
            assertTrue("Expected eligible in all_user_apps: " + pkg,
                    BackgroundCleanupPolicy.evaluatePackage(
                            desc, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                            userQueue, realVehicleHomes, IME_A11Y).isEligible());
            assertTrue("Expected eligible in queue_only: " + pkg,
                    BackgroundCleanupPolicy.evaluatePackage(
                            desc, BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY, OWN_PKG,
                            userQueue, realVehicleHomes, IME_A11Y).isEligible());
        }
    }

    @Test
    public void t05_protectsSyuFourCameraFytButtonsSharedUidAndWorkProfile() {
        List<String> additionalCarPkgs = Arrays.asList(
                "com.syu.fourcamera2",
                "com.syu.canbusdvr",
                "com.syu.av",
                "com.syu.carlink",
                "com.syu.frontvideo",
                "com.syu.rightcamera",
                "com.syu.carradio",
                "com.fyt.hidebutton",
                "com.fyt.screenbutton"
        );
        for (String pkg : additionalCarPkgs) {
            BackgroundCleanupPolicy.PackageDescriptor desc =
                    new BackgroundCleanupPolicy.PackageDescriptor(pkg, false, false, false, true);
            assertFalse("Expected protected car pkg: " + pkg,
                    BackgroundCleanupPolicy.evaluatePackage(
                            desc, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                            Collections.singleton(pkg), HOMES, IME_A11Y).isEligible());
        }

        // System sharedUserId package MUST be protected even if user-facing
        BackgroundCleanupPolicy.PackageDescriptor sharedUidPkg =
                new BackgroundCleanupPolicy.PackageDescriptor("com.example.oemhelper", false, false, false, true, true, false);
        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_PROTECTED_CRITICAL,
                BackgroundCleanupPolicy.evaluatePackage(
                        sharedUidPkg, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.singleton("com.example.oemhelper"), HOMES, IME_A11Y).disposition);

        // Work profile / other user package MUST be protected conservatively
        BackgroundCleanupPolicy.PackageDescriptor workProfilePkg =
                new BackgroundCleanupPolicy.PackageDescriptor("com.example.workapp", false, false, false, true, false, true);
        assertEquals(BackgroundCleanupPolicy.Disposition.SKIPPED_PROTECTED_CRITICAL,
                BackgroundCleanupPolicy.evaluatePackage(
                        workProfilePkg, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS, OWN_PKG,
                        Collections.singleton("com.example.workapp"), HOMES, IME_A11Y).disposition);
    }
}
