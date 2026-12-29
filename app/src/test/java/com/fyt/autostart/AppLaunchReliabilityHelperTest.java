package com.fyt.autostart;

import android.content.Intent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppLaunchReliabilityHelperTest {

    @Test
    public void t03_buildLaunchIntentFlagsRespectsOptInRecreateTaskForMorphePhotosAndNormalApps() {
        int normalFlags = AppLaunchReliabilityHelper.buildLaunchIntentFlags(false);
        assertTrue((normalFlags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue((normalFlags & Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) != 0);
        assertEquals(0, normalFlags & Intent.FLAG_ACTIVITY_CLEAR_TASK);

        int recreateFlags = AppLaunchReliabilityHelper.buildLaunchIntentFlags(true);
        assertTrue((recreateFlags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue((recreateFlags & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0);

        // Verify per-item opt-in for Morphe Photos does not generalize to other apps
        LaunchItem photos = LaunchItem.createApp(
                AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE, "相簿", 10, true);
        LaunchItem other = LaunchItem.createApp("com.example.nav", "導航", 5, false);
        assertEquals("app.morphe.android.apps.photos", photos.getPackageName());
        assertTrue(photos.isRecreateTask());
        assertFalse(other.isRecreateTask());
    }

    @Test
    public void t03_verificationOutcomeIsHonestWithoutUsageAccess() {
        assertEquals(
                AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED,
                AppLaunchReliabilityHelper.resolveVerificationOutcome(false, false));
        assertEquals(
                AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED,
                AppLaunchReliabilityHelper.resolveVerificationOutcome(false, true));
        assertEquals(
                AppLaunchReliabilityHelper.LaunchOutcome.CONFIRMED_FOREGROUND,
                AppLaunchReliabilityHelper.resolveVerificationOutcome(true, true));
        assertEquals(
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.resolveVerificationOutcome(true, false));
    }

    @Test
    public void t03_retryOnlyTriggersOnReliableFailureAndIsBoundedToOnce() {
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                false, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));

        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED,
                AppLaunchReliabilityHelper.FailureSignal.NONE));

        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.CONFIRMED_FOREGROUND,
                AppLaunchReliabilityHelper.FailureSignal.NONE));

        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NO_LAUNCH_INTENT));

        assertTrue(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));
        assertTrue(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.START_ACTIVITY_EXCEPTION));

        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 2,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));
    }

    @Test
    public void t29_diagnosticLineFormatsCleanSingleLineRecord() {
        String line = AppLaunchReliabilityHelper.formatDiagnosticLine(
                1700000000000L,
                "boot",
                "APP_LAUNCH",
                AppLaunchReliabilityHelper.MORPHE_PHOTOS_PACKAGE,
                1,
                "INTENT_SENT_UNVERIFIED",
                "mode=recreate_task\nno_usage_access");
        assertFalse(line.contains("\n"));
        assertTrue(line.contains("src=boot"));
        assertTrue(line.contains("evt=APP_LAUNCH"));
        assertTrue(line.contains("pkg=app.morphe.android.apps.photos"));
        assertTrue(line.contains("try=1"));
        assertTrue(line.contains("res=INTENT_SENT_UNVERIFIED"));
    }
}
