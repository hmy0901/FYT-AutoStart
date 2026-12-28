package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class FytOemCleanupAndDiagnosticsTest {

    @Test
    public void nonFytDeviceIsReportedUnsupportedAndNotMisidentified() {
        FytOemEnvironmentInspector.DeviceSignals phoneSignals =
                new FytOemEnvironmentInspector.DeviceSignals(
                        37, "samsung", "samsung", "SM-S938B", "pa3q", "s5e9955",
                        "pa3qxxx", "qcom", "samsung/pa3qxxx/pa3q:17/TEST/1:user/release-keys",
                        false, false, Collections.emptyList(),
                        Collections.singletonList("com.sec.android.app.launcher"));

        FytOemEnvironmentInspector.FytOemAssessment assess =
                FytOemEnvironmentInspector.evaluate(phoneSignals);
        assertEquals(FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE, assess.status);
        assertFalse(assess.isFytHeadUnitDetected);

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        37, false, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, false, false, false, false,
                        assess.status, assess.romSummary);

        CleanupCapabilityEvaluator.BackendAssessment fytA =
                CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.FYT_OEM, env);
        assertFalse(fytA.executableNow);
        assertEquals(CleanupMode.BackendStatus.UNSUPPORTED, fytA.status);
    }

    @Test
    public void userInstalledSpoofedSyuOrFytPackageIsNeverTrustedAsOfficialOem() {
        FytOemEnvironmentInspector.OemPackageRecord fakeUserSyu =
                new FytOemEnvironmentInspector.OemPackageRecord("com.syu.ms", "1.0", 1, false, false);
        FytOemEnvironmentInspector.OemPackageRecord fakeUserFyt =
                new FytOemEnvironmentInspector.OemPackageRecord("com.fyt.cleaner", "1.0", 1, false, false);

        FytOemEnvironmentInspector.DeviceSignals spoofedSignals =
                new FytOemEnvironmentInspector.DeviceSignals(
                        29, "generic", "generic", "Pixel", "generic", "generic",
                        "sdk", "ranchu", "generic/sdk/generic:10/Q/1:userdebug/test-keys",
                        false, false, Arrays.asList(fakeUserSyu, fakeUserFyt),
                        Collections.singletonList("com.android.launcher3"));

        FytOemEnvironmentInspector.FytOemAssessment assess =
                FytOemEnvironmentInspector.evaluate(spoofedSignals);
        assertEquals(FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE, assess.status);
        assertFalse(assess.isFytHeadUnitDetected);
    }

    @Test
    public void systemFytHeadUnitReportsOemInterfaceNotVerifiedAndAutoFallsBackSafely() {
        FytOemEnvironmentInspector.OemPackageRecord sysSyuMs =
                new FytOemEnvironmentInspector.OemPackageRecord("com.syu.ms", "1.0", 100, true, true);

        FytOemEnvironmentInspector.DeviceSignals fytSignals =
                new FytOemEnvironmentInspector.DeviceSignals(
                        29, "FYT", "FYT", "L6315", "uis7862", "sp9863a",
                        "uis7862_1h10", "uis7862", "FYT/uis7862/l6315:10/QP1A/1:user/release-keys",
                        true, true, Collections.singletonList(sysSyuMs),
                        Collections.singletonList("com.android.launcher66"));

        FytOemEnvironmentInspector.FytOemAssessment assess =
                FytOemEnvironmentInspector.evaluate(fytSignals);
        assertEquals(FytOemEnvironmentInspector.FytRomStatus.OEM_INTERFACE_NOT_VERIFIED, assess.status);
        assertTrue(assess.isFytHeadUnitDetected);

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                        false, true, true, false, false, false, false,
                        assess.status, assess.romSummary);

        // Explicit FYT_OEM request must NOT execute when unverified
        CleanupCapabilityEvaluator.ResolutionResult explicitFyt =
                CleanupCapabilityEvaluator.resolve(CleanupMode.FYT_OEM, env);
        assertFalse(explicitFyt.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.OEM_INTERFACE_NOT_VERIFIED, explicitFyt.status);

        // AUTO mode on API 29 head unit safely falls back to native_bg (never unverified OEM, never UI on boot)
        CleanupCapabilityEvaluator.ResolutionResult autoRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, env);
        assertTrue(autoRes.hasRunnableBackend());
        assertEquals(CleanupMode.NATIVE_BG, autoRes.resolvedBackendId);
    }

    @Test
    public void unknownFytRomAndUnsafeOemScopeAreBlockedExplicitly() {
        FytOemEnvironmentInspector.DeviceSignals unknownRomSignals =
                new FytOemEnvironmentInspector.DeviceSignals(
                        29, "Vendor", "Vendor", "UIS7862_Car", "uis7862", "ums512",
                        "car", "ums512", "Vendor/car/uis7862:10/Q/1:user/release-keys",
                        true, false, Collections.emptyList(), Collections.emptyList());

        FytOemEnvironmentInspector.FytOemAssessment unknownAssess =
                FytOemEnvironmentInspector.evaluate(unknownRomSignals);
        assertEquals(FytOemEnvironmentInspector.FytRomStatus.UNKNOWN_FYT_ROM, unknownAssess.status);

        CleanupCapabilityEvaluator.DeviceEnvironment unknownEnv =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, false, false, false, false,
                        FytOemEnvironmentInspector.FytRomStatus.UNKNOWN_FYT_ROM, "unknown");
        assertEquals(CleanupMode.BackendStatus.UNKNOWN_ROM,
                CleanupCapabilityEvaluator.resolve(CleanupMode.FYT_OEM, unknownEnv).status);

        CleanupCapabilityEvaluator.DeviceEnvironment unsafeScopeEnv =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, false, false, false, false,
                        FytOemEnvironmentInspector.FytRomStatus.OEM_SCOPE_UNSAFE, "unsafe");
        CleanupCapabilityEvaluator.ResolutionResult unsafeRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.FYT_OEM, unsafeScopeEnv);
        assertFalse(unsafeRes.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.OEM_SCOPE_UNSAFE, unsafeRes.status);
    }

    @Test
    public void fingerprintSanitizerRedactsMacAndLongHexIds() {
        String raw = "FYT/uis7862/dev:10/QP1A/aa:bb:cc:dd:ee:ff/0123456789abcdef1234:user/release-keys";
        String sanitized = FytOemEnvironmentInspector.sanitizeBuildFingerprint(raw);
        assertFalse(sanitized.contains("aa:bb:cc:dd:ee:ff"));
        assertFalse(sanitized.contains("0123456789abcdef1234"));
        assertTrue(sanitized.contains("FYT/uis7862"));
        assertTrue(sanitized.contains("<redacted_id>"));
    }

    @Test
    public void diagnosticSessionRoundTripsThroughJsonAcrossProcessRestartAndProducesReadableSummary() {
        FytCleanupDiagnosticSession s = new FytCleanupDiagnosticSession();
        s.sessionId = "fytdiag-1700000000000";
        s.stage = FytCleanupDiagnosticSession.STAGE_COMPLETED;
        s.startedWallTimeMs = 1700000000000L;
        s.oemCompletedWallTimeMs = 1700000012000L;
        s.appVersionName = "1.3.0-beta.2.diag.1";
        s.appVersionCode = 9;
        s.appPackageName = "com.fyt.autostart";
        s.androidRelease = "10";
        s.apiLevel = 29;
        s.brand = "FYT";
        s.model = "L6315";
        s.hardware = "uis7862";
        s.sanitizedBuildFingerprint = "FYT/uis7862/l6315:10/QP1A/aa:bb:cc:dd:ee:ff:user/release-keys";
        s.hasSystemSyuMs = true;
        s.fytRomStatus = FytOemEnvironmentInspector.FytRomStatus.OEM_INTERFACE_NOT_VERIFIED.name();
        s.selectedTestPackages = Arrays.asList("com.example.calc", "com.example.notes");
        s.diagProcessPidBefore = 4100;
        s.diagProcessPidAfter = 5220;
        s.diagAppRestartedDuringOemClean = true;
        s.oemBeforeAppStates = Collections.singletonList(
                new FytCleanupDiagnosticSession.AppObservableState("com.example.calc", true, false, false));
        s.oemAfterAppStates = Collections.singletonList(
                new FytCleanupDiagnosticSession.AppObservableState("com.example.calc", true, false, true));
        s.usageAccessGranted = true;
        s.oemObservedEvents = Collections.singletonList(
                new FytCleanupDiagnosticSession.ObservedForegroundEvent("com.android.systemui", "ACTIVITY_RESUMED", 3200L));
        s.userObservedOemButtonLocation = "狀態列／導覽列一鍵清理鈕";
        s.userObservedOemRecentsOutcome = "卡片全部消失";
        s.appCompareMode = CleanupMode.NATIVE_BG;
        s.appCompareScope = BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS;
        s.appCompareCleanupResult = new CleanupMode.CleanupResult(
                "cln-1-1700000020000", 1700000020000L, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                CleanupMode.NATIVE_BG, CleanupMode.NATIVE_BG, CleanupMode.ACTION_KIND_BG_RECLAIM,
                CleanupMode.EFFECT_PROCESS_RECLAIM, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                CleanupMode.BackendStatus.AVAILABLE, 2, 120, 2, 0, 0, 0, 0, 2, 0,
                false, false, 45L, "RECENTS=0, PROCESS=2 unverified", "已送出 2 筆", "限制",
                Collections.emptyList());

        String json = s.toJson().toString();
        assertFalse(json.contains("aa:bb:cc:dd:ee:ff"));

        FytCleanupDiagnosticSession restored = FytCleanupDiagnosticSession.fromJson(json);
        assertNotNull(restored);
        assertEquals(FytCleanupDiagnosticSession.SCHEMA_VERSION, restored.schemaVersion);
        assertEquals(FytCleanupDiagnosticSession.STAGE_COMPLETED, restored.stage);
        assertTrue(restored.diagAppRestartedDuringOemClean);
        assertEquals(2, restored.selectedTestPackages.size());
        assertEquals(1, restored.oemAfterAppStates.size());
        assertTrue(restored.oemAfterAppStates.get(0).flagStopped);
        assertNotNull(restored.appCompareCleanupResult);
        assertEquals(0, restored.appCompareCleanupResult.confirmedTaskRemovedCount);
        assertEquals(0, restored.appCompareCleanupResult.confirmedProcessGoneCount);

        String summary = restored.toReadableSummary();
        assertTrue(summary.contains("FYT 原廠清理診斷報告"));
        assertTrue(summary.contains("偵測進入 FORCE_STOPPED 旗標"));
        assertTrue(summary.contains("原廠清理曾終止本 App 程序"));
        assertTrue(summary.contains("com.android.systemui"));
    }

    @Test
    public void observedSprdUms512RomReportsSelfPreservationUnverifiedAndBlocksOemAutomation() {
        // Anonymized fixture matching real FYT L6315 / SPRD ums512_1h10 API 29 diagnostics
        FytOemEnvironmentInspector.OemPackageRecord sysSyuMs =
                new FytOemEnvironmentInspector.OemPackageRecord("com.syu.ms", "26.0817", 2126081711L, true, false);
        FytOemEnvironmentInspector.DeviceSignals observedRom =
                new FytOemEnvironmentInspector.DeviceSignals(
                        29, "SPRD", "SPRD", "ums512_1h10_Natv", "ums512_1h10", "ums512_1h10",
                        "ums512_1h10_Natv", "ums512_1h10",
                        "SPRD/ums512_1h10_Natv/ums512_1h10:10/QP1A.190711.020/47109:user/release-keys",
                        false, true, Collections.singletonList(sysSyuMs),
                        Arrays.asList("com.android.launcher3", "ginlemon.flowerfree"));

        FytOemEnvironmentInspector.FytOemAssessment assess =
                FytOemEnvironmentInspector.evaluate(observedRom);
        assertTrue(assess.isFytHeadUnitDetected);
        assertEquals(FytOemEnvironmentInspector.FytRomStatus.SELF_PRESERVATION_UNVERIFIED, assess.status);

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                new CleanupCapabilityEvaluator.DeviceEnvironment(
                        29, true, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        false, false, false, false, false, false, false,
                        assess.status, assess.romSummary);

        // Explicit FYT_OEM MUST remain blocked because OEM Clear All kills AutoStart itself
        CleanupCapabilityEvaluator.ResolutionResult fytRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.FYT_OEM, env);
        assertFalse(fytRes.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.SELF_PRESERVATION_UNVERIFIED, fytRes.status);

        // AUTO falls back safely to NATIVE_BG without attempting unverified Clear All
        CleanupCapabilityEvaluator.ResolutionResult autoRes =
                CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, env);
        assertTrue(autoRes.hasRunnableBackend());
        assertEquals(CleanupMode.NATIVE_BG, autoRes.resolvedBackendId);
    }

    @Test
    public void recentsUiStructureSnapshotRoundTripsAndCountsAsExportable() {
        FytCleanupDiagnosticSession s = new FytCleanupDiagnosticSession();
        s.sessionId = "fytdiag-structure-only";
        s.stage = FytCleanupDiagnosticSession.STAGE_IDLE;
        s.recentsUiStructureJson = "{\"status\":\"OK\",\"recentsHostPackage\":\"com.android.launcher3\",\"nodeCount\":12}";
        assertTrue(s.hasExportableData());

        FytCleanupDiagnosticSession restored = FytCleanupDiagnosticSession.fromJson(s.toJson().toString());
        assertNotNull(restored);
        assertTrue(restored.hasExportableData());
        assertTrue(restored.recentsUiStructureJson.contains("com.android.launcher3"));
        assertTrue(restored.toReadableSummary().contains("最近任務介面結構掃描"));
    }
}
