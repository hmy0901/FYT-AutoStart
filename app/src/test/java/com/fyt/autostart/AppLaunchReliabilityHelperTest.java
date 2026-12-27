package com.fyt.autostart;

import android.content.Intent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppLaunchReliabilityHelperTest {

    @Test
    public void buildLaunchIntentFlagsRespectsOptInRecreateTask() {
        int normalFlags = AppLaunchReliabilityHelper.buildLaunchIntentFlags(false);
        assertTrue((normalFlags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue((normalFlags & Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) != 0);
        assertEquals(0, normalFlags & Intent.FLAG_ACTIVITY_CLEAR_TASK);

        int recreateFlags = AppLaunchReliabilityHelper.buildLaunchIntentFlags(true);
        assertTrue((recreateFlags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue((recreateFlags & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0);
    }

    @Test
    public void verificationOutcomeIsHonestWithoutUsageAccess() {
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
    public void retryOnlyTriggersOnReliableFailureAndIsBoundedToOnce() {
        // Disabled -> never retry
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                false, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));

        // Unverified (no Usage Access) -> NEVER blindly retry
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED,
                AppLaunchReliabilityHelper.FailureSignal.NONE));

        // Confirmed foreground -> no retry
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.CONFIRMED_FOREGROUND,
                AppLaunchReliabilityHelper.FailureSignal.NONE));

        // Missing package intent -> do not retry uninstalled app
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NO_LAUNCH_INTENT));

        // Reliable failure on attempt 1 -> retry once
        assertTrue(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));
        assertTrue(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 1,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.START_ACTIVITY_EXCEPTION));

        // Attempt 2 -> stop retrying (max 1 retry)
        assertFalse(AppLaunchReliabilityHelper.shouldAutoRetry(
                true, 2,
                AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED,
                AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND));
    }

    @Test
    public void diagnosticLineFormatsCleanSingleLineRecord() {
        String line = AppLaunchReliabilityHelper.formatDiagnosticLine(
                1700000000000L,
                "boot",
                "APP_LAUNCH",
                AppLaunchReliabilityHelper.GOOGLE_PHOTOS_PACKAGE,
                1,
                "INTENT_SENT_UNVERIFIED",
                "mode=recreate_task\nno_usage_access");
        assertFalse(line.contains("\n"));
        assertTrue(line.contains("src=boot"));
        assertTrue(line.contains("evt=APP_LAUNCH"));
        assertTrue(line.contains("pkg=com.google.android.apps.photos"));
        assertTrue(line.contains("try=1"));
        assertTrue(line.contains("res=INTENT_SENT_UNVERIFIED"));
    }
}
