package com.fyt.autostart;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Helpers for app launch intent strategy, honest foreground verification via optional Usage Access,
 * bounded retry eligibility, and privacy-safe diagnostic event formatting.
 */
public final class AppLaunchReliabilityHelper {
    private static final String TAG = "LaunchReliability";

    public static final String GOOGLE_PHOTOS_PACKAGE = "com.google.android.apps.photos";
    /** Actual Photos package observed on the target FYT L6315 vehicle; never hardcoded into queue. */
    public static final String MORPHE_PHOTOS_PACKAGE = "app.morphe.android.apps.photos";
    public static final int MAX_ATTEMPTS_WITH_RETRY = 2; // initial attempt + at most 1 retry

    /**
     * Explicit, honest outcome classification for launching an app.
     */
    public enum LaunchOutcome {
        /** Verified via UsageStatsManager that target package entered foreground after launch. */
        CONFIRMED_FOREGROUND,
        /** startActivity() succeeded without error, but Usage Access is unavailable so foreground cannot be verified. */
        INTENT_SENT_UNVERIFIED,
        /** Reliable failure signal: missing launch intent, exception on startActivity, or UsageStats confirmed no foreground transition. */
        LAUNCH_FAILED,
        /** Sequence was cancelled before verification completed. */
        CANCELLED
    }

    public enum FailureSignal {
        NONE,
        NO_LAUNCH_INTENT,
        START_ACTIVITY_EXCEPTION,
        NOT_OBSERVED_IN_FOREGROUND
    }

    public static final class DispatchResult {
        public final boolean intentSent;
        public final FailureSignal failureSignal;
        public final String detail;
        public final long dispatchWallTimeMs;

        public DispatchResult(boolean intentSent, FailureSignal failureSignal,
                              String detail, long dispatchWallTimeMs) {
            this.intentSent = intentSent;
            this.failureSignal = failureSignal;
            this.detail = detail;
            this.dispatchWallTimeMs = dispatchWallTimeMs;
        }
    }

    private AppLaunchReliabilityHelper() {}

    /**
     * Builds the activity launch flags for a target app item.
     * Recreate-task mode (NEW_TASK | CLEAR_TASK) is strictly opt-in per item and never applied
     * unconditionally to all apps.
     */
    public static int buildLaunchIntentFlags(boolean recreateTask) {
        if (recreateTask) {
            return Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK;
        }
        return Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED;
    }

    /**
     * Determines whether an automatic retry should be performed.
     * Retries ONLY when:
     * 1. User enabled auto-retry,
     * 2. Current attempt is still below MAX_ATTEMPTS_WITH_RETRY (max 1 retry),
     * 3. A reliable retryable failure signal exists (never retries on INTENT_SENT_UNVERIFIED
     *    or CONFIRMED_FOREGROUND or NO_LAUNCH_INTENT for uninstalled apps unless transient).
     */
    public static boolean shouldAutoRetry(
            boolean autoRetryEnabled,
            int attemptNumber,
            LaunchOutcome outcome,
            FailureSignal failureSignal) {

        if (!autoRetryEnabled) {
            return false;
        }
        if (attemptNumber >= MAX_ATTEMPTS_WITH_RETRY) {
            return false;
        }
        if (outcome != LaunchOutcome.LAUNCH_FAILED) {
            return false;
        }
        return failureSignal == FailureSignal.START_ACTIVITY_EXCEPTION
                || failureSignal == FailureSignal.NOT_OBSERVED_IN_FOREGROUND;
    }

    /**
     * Resolves the post-dispatch outcome based on whether Usage Access verification was available
     * and whether the package was observed in foreground.
     */
    public static LaunchOutcome resolveVerificationOutcome(
            boolean usageAccessAvailable,
            boolean observedInForeground) {
        if (!usageAccessAvailable) {
            return LaunchOutcome.INTENT_SENT_UNVERIFIED;
        }
        return observedInForeground
                ? LaunchOutcome.CONFIRMED_FOREGROUND
                : LaunchOutcome.LAUNCH_FAILED;
    }

    /**
     * Checks whether the user has explicitly granted Usage Access (PACKAGE_USAGE_STATS).
     */
    public static boolean hasUsageStatsPermission(Context context) {
        if (context == null) return false;
        try {
            AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mode = appOps.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName());
            } else {
                //noinspection deprecation
                mode = appOps.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            Log.w(TAG, "Failed to check PACKAGE_USAGE_STATS permission", e);
            return false;
        }
    }

    /**
     * Queries UsageStatsManager for an ACTIVITY_RESUMED / MOVE_TO_FOREGROUND event for the target
     * package between {@code sinceWallTimeMs} and now.
     *
     * @return {@code Boolean.TRUE} if confirmed foreground, {@code Boolean.FALSE} if Usage Access
     *         is active and no foreground event was observed, or {@code null} if unverifiable
     *         (no Usage Access permission or manager unavailable).
     */
    public static Boolean verifyForegroundViaUsageStats(
            Context context,
            String targetPackage,
            long sinceWallTimeMs) {

        if (context == null || targetPackage == null || targetPackage.trim().isEmpty()) {
            return null;
        }
        if (!hasUsageStatsPermission(context)) {
            return null;
        }

        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) {
                return null;
            }
            long now = System.currentTimeMillis();
            long queryStart = Math.max(0L, sinceWallTimeMs - 500L);
            UsageEvents events = usm.queryEvents(queryStart, now + 500L);
            if (events == null) {
                return null;
            }

            UsageEvents.Event event = new UsageEvents.Event();
            boolean sawTargetForeground = false;
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                boolean isForegroundEvent = (type == UsageEvents.Event.MOVE_TO_FOREGROUND);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    isForegroundEvent = isForegroundEvent || (type == UsageEvents.Event.ACTIVITY_RESUMED);
                }
                if (isForegroundEvent
                        && targetPackage.equals(event.getPackageName())
                        && event.getTimeStamp() >= queryStart) {
                    sawTargetForeground = true;
                }
            }
            return sawTargetForeground;
        } catch (SecurityException se) {
            Log.w(TAG, "UsageStatsManager query denied", se);
            return null;
        } catch (Exception e) {
            Log.w(TAG, "UsageStatsManager query failed", e);
            return null;
        }
    }

    /**
     * Formats a single privacy-safe diagnostic record (timestamp, source, event, package, attempt, outcome).
     * Never includes search queries, SSIDs, accounts, or user data.
     */
    public static String formatDiagnosticLine(
            long wallTimeMs,
            String source,
            String eventType,
            String packageName,
            int attempt,
            String outcome,
            String detail) {

        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date(wallTimeMs));
        String safeSource = sanitizeToken(source);
        String safeEvent = sanitizeToken(eventType);
        String safePkg = sanitizeToken(packageName);
        String safeOutcome = sanitizeToken(outcome);
        String safeDetail = detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ').trim();
        if (safeDetail.length() > 160) {
            safeDetail = safeDetail.substring(0, 160);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("[").append(ts).append("] ");
        sb.append("src=").append(safeSource);
        sb.append(" evt=").append(safeEvent);
        if (!safePkg.isEmpty()) {
            sb.append(" pkg=").append(safePkg);
        }
        if (attempt > 0) {
            sb.append(" try=").append(attempt);
        }
        sb.append(" res=").append(safeOutcome);
        if (!safeDetail.isEmpty()) {
            sb.append(" (").append(safeDetail).append(")");
        }
        return sb.toString();
    }

    private static String sanitizeToken(String s) {
        if (s == null) return "";
        return s.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
