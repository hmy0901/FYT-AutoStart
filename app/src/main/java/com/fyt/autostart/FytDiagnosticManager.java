package com.fyt.autostart;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Runtime controller for the in-app "FYT 原廠清理診斷" workflow.
 *
 * <p>Strictly read-only observation (never invokes cleanup on start/stop, never requests root,
 * never captures screen text/notifications/passwords/URIs). Commits session snapshots
 * synchronously so baseline state survives even if FYT OEM cleanup kills this app's process.</p>
 */
public final class FytDiagnosticManager {
    private static final String TAG = "FytDiagManager";
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_DIAG_SESSION = "fyt_oem_diag_session_json";
    private static final long MAX_USAGE_EVENT_WINDOW_MS = 5 * 60 * 1000L; // 5 min strict cap

    private FytDiagnosticManager() {}

    public static FytCleanupDiagnosticSession loadSession(Context context) {
        if (context == null) return null;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return FytCleanupDiagnosticSession.fromJson(sp.getString(KEY_DIAG_SESSION, ""));
    }

    public static boolean hasPendingSession(Context context) {
        FytCleanupDiagnosticSession s = loadSession(context);
        return s != null && s.isInProgress();
    }

    public static void saveSessionSync(Context context, FytCleanupDiagnosticSession session) {
        if (context == null || session == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        // Use synchronous commit() so baseline survives immediate OEM process termination.
        sp.edit().putString(KEY_DIAG_SESSION, session.toJson().toString()).commit();
    }

    public static void clearSession(Context context) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sp.edit().remove(KEY_DIAG_SESSION).commit();
    }

    /**
     * Step 1: Capture baseline device/ROM/config info and observable state of 2–3 harmless test apps
     * before the user manually triggers the FYT OEM one-click cleanup button.
     */
    public static FytCleanupDiagnosticSession startOemBaseline(
            Context context, List<String> selectedTestPackages) {

        long now = System.currentTimeMillis();
        FytCleanupDiagnosticSession session = new FytCleanupDiagnosticSession();
        session.sessionId = "fytdiag-" + now;
        session.stage = FytCleanupDiagnosticSession.STAGE_WAITING_OEM_CLEAN;
        session.startedWallTimeMs = now;

        // Device & ROM metadata (sanitized)
        session.appVersionName = BuildConfig.VERSION_NAME;
        session.appVersionCode = BuildConfig.VERSION_CODE;
        session.appPackageName = context.getPackageName();
        session.androidRelease = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE;
        session.apiLevel = Build.VERSION.SDK_INT;
        session.securityPatch = Build.VERSION.SECURITY_PATCH == null ? "" : Build.VERSION.SECURITY_PATCH;
        session.supportedAbis = Build.SUPPORTED_ABIS == null
                ? new ArrayList<>() : new ArrayList<>(Arrays.asList(Build.SUPPORTED_ABIS));

        FytOemEnvironmentInspector.DeviceSignals signals =
                FytOemEnvironmentInspector.inspectDevice(context);
        FytOemEnvironmentInspector.FytOemAssessment fytAssess =
                FytOemEnvironmentInspector.evaluate(signals);

        session.manufacturer = signals.manufacturer;
        session.brand = signals.brand;
        session.model = signals.model;
        session.device = signals.device;
        session.board = signals.board;
        session.product = signals.product;
        session.hardware = signals.hardware;
        session.sanitizedBuildFingerprint = signals.sanitizedFingerprint;
        session.hasAutomotiveFeature = signals.hasAutomotiveFeature;
        session.hasSystemSyuMs = signals.hasSystemSyuMs;
        session.fytRomStatus = fytAssess.status.name();
        session.homeLaunchers = new ArrayList<>(signals.homeLauncherPackages);
        session.oemPackages = new ArrayList<>(signals.detectedOemPackages);

        // App settings & authorization snapshot (zero private SSID/search data)
        session.cleanupEnabled = PrefsManager.isPreLaunchCleanupEnabled(context);
        session.cleanupMode = PrefsManager.getPreLaunchCleanupMode(context);
        session.cleanupScope = PrefsManager.getPreLaunchCleanupScope(context);
        session.cleanupWaitSeconds = PrefsManager.getPreLaunchCleanupWaitSeconds(context);
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(context);
        session.launchQueueCount = queue.size();
        session.launchQueueAppPackages = new ArrayList<>(BackgroundCleanupPolicy.extractQueueAppPackages(queue));
        int nonAppCount = 0;
        for (LaunchItem li : queue) {
            if (li != null && !LaunchItem.TYPE_APP.equals(li.getType())) nonAppCount++;
        }
        session.launchQueueNonAppCount = nonAppCount;
        session.excludedPackagesCount = PrefsManager.getCleanupExcludedPackages(context).size();
        session.usageAccessGranted = AppLaunchReliabilityHelper.hasUsageStatsPermission(context);
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
        if (gw != null) {
            RecentsAccessibilityGateway.AccessibilityHealth h = gw.snapshot();
            session.recentsA11yEnabled = h.authorization == RecentsAccessibilityGateway.AuthorizationState.GRANTED;
            session.recentsA11yConnected = h.connection == RecentsAccessibilityGateway.ConnectionState.CONNECTED;
            session.recentsA11yHealthJson = buildAccessibilityLifecycleSnapshotJson(gw, h).toString();
        } else {
            session.recentsA11yEnabled = RecentsCleanupAccessibilityService.isEnabledInSettings(context);
            session.recentsA11yConnected = RecentsCleanupAccessibilityService.isConnected();
        }
        session.assistA11yEnabled = AssistTriggerAccessibilityService.isServiceEnabled(context);
        session.shizukuInstalled = ShizukuCleanupBackend.isShizukuInstalled(context);
        session.shizukuBinderAlive = ShizukuCleanupBackend.isBinderAlive();
        session.shizukuGranted = ShizukuCleanupBackend.isPermissionGranted();

        // Filter test packages defensively to reject critical/system car packages
        List<String> safeTestPkgs = new ArrayList<>();
        if (selectedTestPackages != null) {
            for (String pkg : selectedTestPackages) {
                if (pkg == null) continue;
                String trimmed = pkg.trim();
                if (CleanupCapabilityEvaluator.isValidPackageName(trimmed)
                        && !BackgroundCleanupPolicy.isCriticalPackageName(trimmed)
                        && !trimmed.equals(context.getPackageName())
                        && !safeTestPkgs.contains(trimmed)) {
                    safeTestPkgs.add(trimmed);
                }
            }
        }
        session.selectedTestPackages = safeTestPkgs;

        session.diagProcessPidBefore = Process.myPid();
        session.oemBeforeAppStates = captureObservableAppStates(context, safeTestPkgs);

        saveSessionSync(context, session);
        return session;
    }

    /**
     * Step 2: Called after the user manually presses the FYT OEM one-click clean button and returns
     * (even if FYT-AutoStart was killed and relaunched).
     */
    public static FytCleanupDiagnosticSession completeOemClean(
            Context context,
            String userButtonLocation,
            String userRecentsOutcome,
            String userReopenBehavior) {

        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            return null;
        }
        long now = System.currentTimeMillis();
        session.oemCompletedWallTimeMs = now;
        session.diagProcessPidAfter = Process.myPid();
        session.diagAppRestartedDuringOemClean = (session.diagProcessPidBefore > 0
                && session.diagProcessPidAfter != session.diagProcessPidBefore);
        session.oemAfterAppStates = captureObservableAppStates(context, session.selectedTestPackages);

        // Record strictly time-bounded package-only foreground events if Usage Access is already granted
        session.usageAccessGranted = AppLaunchReliabilityHelper.hasUsageStatsPermission(context);
        if (session.usageAccessGranted) {
            long queryStart = Math.max(session.startedWallTimeMs, now - MAX_USAGE_EVENT_WINDOW_MS);
            session.oemObservedEvents = queryTimeBoundedPackageEvents(context, queryStart, now);
        } else {
            session.oemObservedEvents = new ArrayList<>();
        }

        session.userObservedOemButtonLocation = userButtonLocation == null ? "" : userButtonLocation.trim();
        session.userObservedOemRecentsOutcome = userRecentsOutcome == null ? "" : userRecentsOutcome.trim();
        session.userObservedOemReopenBehavior = userReopenBehavior == null ? "" : userReopenBehavior.trim();
        session.stage = FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE;

        saveSessionSync(context, session);
        return session;
    }

    /**
     * Step 3a: Capture pre-cleanup state using the EXACT SAME selected test apps before testing
     * FYT-AutoStart's own cleanup backend.
     */
    public static FytCleanupDiagnosticSession startAppComparisonBaseline(Context context) {
        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            return null;
        }
        session.appCompareStartWallTimeMs = System.currentTimeMillis();
        session.appCompareMode = PrefsManager.getPreLaunchCleanupMode(context);
        session.appCompareScope = PrefsManager.getPreLaunchCleanupScope(context);
        session.appCompareBeforeStates = captureObservableAppStates(context, session.selectedTestPackages);
        session.stage = FytCleanupDiagnosticSession.STAGE_WAITING_APP_COMPARE;
        saveSessionSync(context, session);
        return session;
    }

    /**
     * Step 3b: Record after-state and the CleanupResult produced by FYT-AutoStart's cleanup test.
     */
    public static FytCleanupDiagnosticSession completeAppComparison(
            Context context,
            CleanupMode.CleanupResult cleanupResult,
            String userAppRecentsOutcome) {
        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            return null;
        }
        session.appCompareEndWallTimeMs = System.currentTimeMillis();
        session.appCompareAfterStates = captureObservableAppStates(context, session.selectedTestPackages);
        session.appCompareCleanupResult = cleanupResult != null
                ? cleanupResult : PrefsManager.getLastCleanupResult(context);
        session.userObservedAppRecentsOutcome = userAppRecentsOutcome == null ? "" : userAppRecentsOutcome.trim();
        session.stage = FytCleanupDiagnosticSession.STAGE_COMPLETED;
        saveSessionSync(context, session);
        return session;
    }

    /**
     * Saves a one-shot, privacy-redacted Recents UI structure snapshot (captured on background
     * thread via {@link RecentsCleanupAccessibilityService#captureRecentsStructureDiagnostic})
     * into the current or newly initialized diagnostic session so the user can export it cleanly.
     */
    public static FytCleanupDiagnosticSession saveRecentsStructureSnapshot(
            Context context, org.json.JSONObject structureJson) {
        if (context == null || structureJson == null) return null;
        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            session = startOemBaseline(context, Collections.emptyList());
            session.stage = FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE;
        }
        session.recentsUiStructureJson = structureJson.toString();
        refreshAccessibilityLifecycleIntoSession(context, session);
        saveSessionSync(context, session);
        return session;
    }

    /**
     * Saves Phase 3 per-card trial telemetry and refreshed accessibility health into the diagnostic
     * session (creates a lightweight session automatically if none existed, so the user does NOT
     * need to re-run Phase 1 OEM Clear All!).
     */
    public static FytCleanupDiagnosticSession savePerCardTrialTelemetry(
            Context context, org.json.JSONObject trialJson) {
        if (context == null || trialJson == null) return null;
        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            session = startOemBaseline(context, Collections.emptyList());
            session.stage = FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE;
        }
        session.perCardTrialJson = trialJson.toString();
        refreshAccessibilityLifecycleIntoSession(context, session);
        saveSessionSync(context, session);
        return session;
    }

    /**
     * Captures current separated Recents A11y authorization/connection health and bounded lifecycle
     * events even when the accessibility service is disabled or disconnected.
     */
    public static FytCleanupDiagnosticSession refreshAccessibilityLifecycleSnapshot(Context context) {
        if (context == null) return null;
        FytCleanupDiagnosticSession session = loadSession(context);
        if (session == null || session.startedWallTimeMs <= 0L) {
            session = startOemBaseline(context, Collections.emptyList());
            session.stage = FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE;
        }
        refreshAccessibilityLifecycleIntoSession(context, session);
        saveSessionSync(context, session);
        return session;
    }

    private static void refreshAccessibilityLifecycleIntoSession(
            Context context, FytCleanupDiagnosticSession session) {
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
        if (gw != null && session != null) {
            RecentsAccessibilityGateway.AccessibilityHealth h = gw.snapshot();
            session.recentsA11yEnabled = h.authorization == RecentsAccessibilityGateway.AuthorizationState.GRANTED;
            session.recentsA11yConnected = h.connection == RecentsAccessibilityGateway.ConnectionState.CONNECTED;
            session.recentsA11yHealthJson = buildAccessibilityLifecycleSnapshotJson(gw, h).toString();
        }
    }

    public static org.json.JSONObject buildAccessibilityLifecycleSnapshotJson(
            RecentsAccessibilityGateway gw,
            RecentsAccessibilityGateway.AccessibilityHealth health) {
        org.json.JSONObject obj = new org.json.JSONObject();
        try {
            if (health != null) {
                obj.put("currentHealth", health.toJson());
            }
            if (gw != null) {
                obj.put("lifecycleEvents", gw.exportLifecycleEventsJson());
            }
        } catch (org.json.JSONException ignored) {
        }
        return obj;
    }

    /**
     * Reads strictly public PackageManager ApplicationInfo flags (specifically FLAG_STOPPED)
     * for the user-selected harmless test packages.
     */
    public static List<FytCleanupDiagnosticSession.AppObservableState> captureObservableAppStates(
            Context context, List<String> packages) {
        List<FytCleanupDiagnosticSession.AppObservableState> out = new ArrayList<>();
        if (context == null || packages == null) return out;
        PackageManager pm = context.getPackageManager();
        if (pm == null) return out;

        for (String pkg : packages) {
            if (pkg == null || pkg.trim().isEmpty()) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean flagStopped = (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;
                out.add(new FytCleanupDiagnosticSession.AppObservableState(pkg, true, isSystem, flagStopped));
            } catch (PackageManager.NameNotFoundException e) {
                out.add(new FytCleanupDiagnosticSession.AppObservableState(pkg, false, false, false));
            } catch (Exception e) {
                Log.w(TAG, "Failed inspecting package state: " + pkg, e);
            }
        }
        return out;
    }

    /**
     * Queries strictly packageName + lifecycle event type within the short diagnostic window
     * (never records class names, screen text, notifications, or intent URIs).
     */
    private static List<FytCleanupDiagnosticSession.ObservedForegroundEvent> queryTimeBoundedPackageEvents(
            Context context, long startMs, long endMs) {
        List<FytCleanupDiagnosticSession.ObservedForegroundEvent> list = new ArrayList<>();
        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return Collections.emptyList();
            UsageEvents events = usm.queryEvents(startMs, endMs + 250L);
            if (events == null) return Collections.emptyList();

            UsageEvents.Event ev = new UsageEvents.Event();
            while (events.hasNextEvent() && list.size() < 60) {
                events.getNextEvent(ev);
                int t = ev.getEventType();
                String label = mapSafeEventType(t);
                if (label == null) continue;
                String pkg = ev.getPackageName();
                if (pkg == null || pkg.trim().isEmpty()) continue;
                long offset = Math.max(0L, ev.getTimeStamp() - startMs);
                list.add(new FytCleanupDiagnosticSession.ObservedForegroundEvent(pkg, label, offset));
            }
        } catch (Exception e) {
            Log.w(TAG, "Time-bounded usage event query unavailable", e);
        }
        return list;
    }

    private static String mapSafeEventType(int type) {
        if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) return "ACTIVITY_RESUMED";
        if (type == UsageEvents.Event.MOVE_TO_BACKGROUND) return "ACTIVITY_PAUSED";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) return "ACTIVITY_RESUMED";
            if (type == UsageEvents.Event.ACTIVITY_PAUSED) return "ACTIVITY_PAUSED";
            if (type == UsageEvents.Event.ACTIVITY_STOPPED) return "ACTIVITY_STOPPED";
        }
        return null;
    }
}
