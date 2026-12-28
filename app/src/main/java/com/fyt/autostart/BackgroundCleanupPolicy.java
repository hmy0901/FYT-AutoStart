package com.fyt.autostart;

import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.util.Log;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared safety policy for ALL background cleanup backends (Native, Recents Accessibility, Shizuku).
 *
 * <p>Immutable protection rules can NEVER be overridden by user exclusions or JSON import.
 * Never clears app data, cache, accounts, settings, or disables packages.</p>
 */
public final class BackgroundCleanupPolicy {
    private static final String TAG = "BgCleanupPolicy";

    public static final String SCOPE_ALL_USER_APPS = "all_user_apps";
    public static final String SCOPE_QUEUE_ONLY = "queue_only";

    public static final int DEFAULT_WAIT_SECONDS = 2;
    public static final int[] ALLOWED_WAIT_SECONDS = new int[]{1, 2, 3, 5, 10};

    /**
     * Exact packages that must NEVER be cleaned in any scope or backend.
     */
    private static final Set<String> CRITICAL_EXACT_PACKAGES = new HashSet<>(Arrays.asList(
            "android",
            "com.fyt.autostart",
            "com.fyt.autostart.debug",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.se",
            "com.android.shell",
            "com.android.keychain",
            "com.android.webview",
            "com.android.vending",
            "com.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.android.captiveportallogin",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.gsf.login",
            "com.google.android.webview",
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.googleassistant",
            "com.google.android.verifier",
            "com.google.android.projection.gearhead",
            "com.google.android.carassistant",
            "com.google.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.fyt.darkmode",
            "com.fyt.hidebutton",
            "com.fyt.screenbutton",
            "com.fvsm.camera",
            "com.syu.ms",
            "com.syu.fourcamera2",
            "com.syu.canbus",
            "com.syu.canbusdvr",
            "com.syu.bt",
            "com.syu.steer",
            "com.syu.av",
            "com.syu.carlink",
            "com.syu.frontvideo",
            "com.syu.rightcamera",
            "com.syu.radio",
            "com.syu.carradio",
            "moe.shizuku.privileged.api"
    ));

    /**
     * Package prefixes for OS, GMS core, FYT/SYU, UIS7862 SoC, and common head-unit critical services.
     */
    private static final List<String> CRITICAL_PREFIXES = Arrays.asList(
            "com.fyt.",
            "com.syu.",
            "com.sprd.",
            "com.unisoc.",
            "com.fvsm.",
            "com.android.",
            "com.google.android.inputmethod.",
            "com.google.android.ext.",
            "com.google.android.networkstack",
            "com.google.android.providers.",
            "com.zjinnova.",
            "com.carletter.",
            "com.suding.",
            "com.ts.",
            "com.tw.",
            "com.xyauto.",
            "com.jancar.",
            "com.nwd.",
            "com.forfan.",
            "com.qf.",
            "com.autochips.",
            "com.qualcomm.",
            "com.qti.",
            "com.mediatek.",
            "com.sec.android.app.launcher",
            "com.sec.android.daemonapp",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.samsung.android.honeyboard"
    );

    /**
     * Dot-separated package segments indicating head-unit hardware, ADAS, audio, security, or system services.
     */
    private static final Set<String> CRITICAL_SEGMENTS = new HashSet<>(Arrays.asList(
            "syu",
            "fyt",
            "canbus",
            "backcar",
            "rearcam",
            "camera",
            "reverse",
            "reversecam",
            "avm",
            "avm360",
            "adas",
            "dvr",
            "dashcam",
            "tpms",
            "obd",
            "steer",
            "steerwheel",
            "swc",
            "mcu",
            "carservice",
            "carsettings",
            "carlauncher",
            "carlink",
            "zlink",
            "carplay",
            "btphone",
            "btservice",
            "bluetooth",
            "radio",
            "tuner",
            "systemui",
            "keyguard",
            "telecom",
            "telephony",
            "dialer",
            "incallui",
            "messaging",
            "mms",
            "inputmethod",
            "ime",
            "accessibility",
            "deviceadmin",
            "verifier",
            "packageverifier",
            "firewall",
            "antivirus",
            "googleassistant",
            "voiceassistant",
            "carassistant",
            "darkmode",
            "dsp",
            "frontvideo",
            "backvideo",
            "fourcamera",
            "fourcamera2",
            "rightcamera",
            "carradio",
            "canbusdvr",
            "hidebutton",
            "screenbutton"
    ));

    /**
     * Well-known user-facing Google apps that may ship preinstalled on GMS images as system apps
     * (without being updated yet). Only eligible when explicitly placed in the user's launch queue.
     */
    private static final Set<String> KNOWN_USER_FACING_GMS_APPS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.photos",
            "com.google.android.apps.maps",
            "com.google.android.youtube",
            "com.google.android.apps.youtube.music"
    ));

    public enum Disposition {
        ELIGIBLE,
        SKIPPED_SELF,
        SKIPPED_PROTECTED_CRITICAL,
        SKIPPED_PERSISTENT,
        SKIPPED_HOME_LAUNCHER,
        SKIPPED_IME_OR_A11Y,
        SKIPPED_DEVICE_ADMIN,
        SKIPPED_ACTIVE_OR_FOREGROUND,
        SKIPPED_USER_EXCLUDED,
        SKIPPED_SYSTEM_CONSERVATIVE,
        SKIPPED_NOT_IN_QUEUE,
        SKIPPED_NOT_INSTALLED
    }

    public enum ExecutionStatus {
        ATTEMPTED_UNVERIFIABLE,
        SKIPPED_PROTECTED,
        SKIPPED_NOT_INSTALLED,
        FAILED,
        CANCELLED
    }

    public static final class PackageDescriptor {
        public final String packageName;
        public final boolean isSystemApp;
        public final boolean isUpdatedSystemApp;
        public final boolean isPersistent;
        public final boolean hasLauncherActivity;
        public final boolean hasSystemSharedUid;
        public final boolean isNonPrimaryUserOrWorkProfile;

        public PackageDescriptor(String packageName, boolean isSystemApp, boolean isUpdatedSystemApp,
                                 boolean isPersistent, boolean hasLauncherActivity) {
            this(packageName, isSystemApp, isUpdatedSystemApp, isPersistent, hasLauncherActivity, false, false);
        }

        public PackageDescriptor(String packageName, boolean isSystemApp, boolean isUpdatedSystemApp,
                                 boolean isPersistent, boolean hasLauncherActivity,
                                 boolean hasSystemSharedUid, boolean isNonPrimaryUserOrWorkProfile) {
            this.packageName = packageName == null ? "" : packageName.trim();
            this.isSystemApp = isSystemApp;
            this.isUpdatedSystemApp = isUpdatedSystemApp;
            this.isPersistent = isPersistent;
            this.hasLauncherActivity = hasLauncherActivity;
            this.hasSystemSharedUid = hasSystemSharedUid;
            this.isNonPrimaryUserOrWorkProfile = isNonPrimaryUserOrWorkProfile;
        }
    }

    public static final class CleanupDecision {
        public final String packageName;
        public final Disposition disposition;
        public final String reason;

        public CleanupDecision(String packageName, Disposition disposition, String reason) {
            this.packageName = packageName;
            this.disposition = disposition;
            this.reason = reason;
        }

        public boolean isEligible() {
            return disposition == Disposition.ELIGIBLE;
        }
    }

    public static final class PackageExecutionResult {
        public final String packageName;
        public final ExecutionStatus status;
        public final String detail;

        public PackageExecutionResult(String packageName, ExecutionStatus status, String detail) {
            this.packageName = packageName;
            this.status = status;
            this.detail = detail;
        }
    }

    public static final class CleanupReport {
        public final String scope;
        public final int attemptedCount;
        public final int skippedProtectedCount;
        public final int skippedNotInstalledCount;
        public final int failedCount;
        public final boolean cancelled;
        public final boolean timedOut;
        public final long durationMs;
        public final List<PackageExecutionResult> details;
        public final String limitationNote;

        public CleanupReport(String scope, int attemptedCount, int skippedProtectedCount,
                             int skippedNotInstalledCount, int failedCount,
                             boolean cancelled, boolean timedOut, long durationMs,
                             List<PackageExecutionResult> details, String limitationNote) {
            this.scope = scope;
            this.attemptedCount = attemptedCount;
            this.skippedProtectedCount = skippedProtectedCount;
            this.skippedNotInstalledCount = skippedNotInstalledCount;
            this.failedCount = failedCount;
            this.cancelled = cancelled;
            this.timedOut = timedOut;
            this.durationMs = durationMs;
            this.details = Collections.unmodifiableList(new ArrayList<>(details));
            this.limitationNote = limitationNote;
        }

        public String toSummaryString() {
            StringBuilder sb = new StringBuilder();
            sb.append("範圍=").append(SCOPE_QUEUE_ONLY.equals(scope) ? "僅啟動清單" : "全部一般背景App");
            sb.append(", 已送出清理=").append(attemptedCount);
            sb.append(", 保護跳過=").append(skippedProtectedCount);
            if (skippedNotInstalledCount > 0) {
                sb.append(", 未安裝=").append(skippedNotInstalledCount);
            }
            if (failedCount > 0) {
                sb.append(", 失敗=").append(failedCount);
            }
            if (cancelled) {
                sb.append(", 已取消");
            }
            if (timedOut) {
                sb.append(", 逾時繼續");
            }
            sb.append(" (").append(durationMs).append("ms)");
            return sb.toString();
        }
    }

    public static final class CleanupPreview {
        public final String scope;
        public final List<String> eligiblePackages;
        public final List<CleanupDecision> protectedDecisions;
        public final List<String> userExcludedPackages;
        public final List<String> activeOrForegroundPackages;
        public final List<String> missingPackages;

        public CleanupPreview(String scope,
                              List<String> eligiblePackages,
                              List<CleanupDecision> protectedDecisions,
                              List<String> userExcludedPackages,
                              List<String> activeOrForegroundPackages,
                              List<String> missingPackages) {
            this.scope = scope;
            this.eligiblePackages = Collections.unmodifiableList(eligiblePackages);
            this.protectedDecisions = Collections.unmodifiableList(protectedDecisions);
            this.userExcludedPackages = Collections.unmodifiableList(userExcludedPackages);
            this.activeOrForegroundPackages = Collections.unmodifiableList(activeOrForegroundPackages);
            this.missingPackages = Collections.unmodifiableList(missingPackages);
        }
    }

    private BackgroundCleanupPolicy() {}

    public static String normalizeScope(String raw) {
        if (SCOPE_QUEUE_ONLY.equals(raw)) {
            return SCOPE_QUEUE_ONLY;
        }
        return SCOPE_ALL_USER_APPS;
    }

    public static int normalizeWaitSeconds(int seconds) {
        for (int allowed : ALLOWED_WAIT_SECONDS) {
            if (allowed == seconds) {
                return seconds;
            }
        }
        return DEFAULT_WAIT_SECONDS;
    }

    /**
     * Backward-compatible 6-arg evaluator (preserves beta.1 callers and unit tests).
     */
    public static CleanupDecision evaluatePackage(
            PackageDescriptor pkg,
            String scope,
            String ownPackageName,
            Set<String> queueAppPackages,
            Set<String> homeLauncherPackages,
            Set<String> imeAndA11yPackages) {
        return evaluatePackage(
                pkg, scope, ownPackageName, queueAppPackages, homeLauncherPackages,
                imeAndA11yPackages, Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
    }

    /**
     * Full pure-Java eligibility decision shared across all backends.
     */
    public static CleanupDecision evaluatePackage(
            PackageDescriptor pkg,
            String scope,
            String ownPackageName,
            Set<String> queueAppPackages,
            Set<String> homeLauncherPackages,
            Set<String> imeAndA11yPackages,
            Set<String> deviceAdminPackages,
            Set<String> activeOrForegroundPackages,
            Set<String> userExcludedPackages) {

        String name = pkg == null ? "" : pkg.packageName;
        if (name.isEmpty()) {
            return new CleanupDecision("", Disposition.SKIPPED_NOT_INSTALLED, "empty_package");
        }

        String normalizedScope = normalizeScope(scope);
        String lower = name.toLowerCase(Locale.US);

        if (ownPackageName != null && name.equals(ownPackageName)) {
            return new CleanupDecision(name, Disposition.SKIPPED_SELF, "self_package");
        }

        if (pkg.isPersistent) {
            return new CleanupDecision(name, Disposition.SKIPPED_PERSISTENT, "persistent_flag");
        }

        if (pkg.hasSystemSharedUid) {
            return new CleanupDecision(name, Disposition.SKIPPED_PROTECTED_CRITICAL, "system_shared_uid");
        }

        if (pkg.isNonPrimaryUserOrWorkProfile) {
            return new CleanupDecision(name, Disposition.SKIPPED_PROTECTED_CRITICAL, "work_profile_or_other_user");
        }

        if (homeLauncherPackages != null && homeLauncherPackages.contains(name)) {
            return new CleanupDecision(name, Disposition.SKIPPED_HOME_LAUNCHER, "home_launcher");
        }

        if (imeAndA11yPackages != null && imeAndA11yPackages.contains(name)) {
            return new CleanupDecision(name, Disposition.SKIPPED_IME_OR_A11Y, "active_ime_or_a11y");
        }

        if (deviceAdminPackages != null && deviceAdminPackages.contains(name)) {
            return new CleanupDecision(name, Disposition.SKIPPED_DEVICE_ADMIN, "device_admin");
        }

        if (isCriticalPackageName(lower)) {
            return new CleanupDecision(name, Disposition.SKIPPED_PROTECTED_CRITICAL, "critical_allowlist_protection");
        }

        if (activeOrForegroundPackages != null && activeOrForegroundPackages.contains(name)) {
            return new CleanupDecision(name, Disposition.SKIPPED_ACTIVE_OR_FOREGROUND, "active_or_foreground");
        }

        if (userExcludedPackages != null && userExcludedPackages.contains(name)) {
            return new CleanupDecision(name, Disposition.SKIPPED_USER_EXCLUDED, "user_excluded");
        }

        boolean inQueue = queueAppPackages != null && queueAppPackages.contains(name);

        if (SCOPE_QUEUE_ONLY.equals(normalizedScope) && !inQueue) {
            return new CleanupDecision(name, Disposition.SKIPPED_NOT_IN_QUEUE, "not_in_launch_queue");
        }

        if (pkg.isSystemApp) {
            // Conservatively exclude all system/OEM apps unless explicitly in the launch queue
            // and either updated as a user-facing launcher app or a known standard Google user app.
            boolean allowedQueuedUserFacing = inQueue
                    && pkg.hasLauncherActivity
                    && (pkg.isUpdatedSystemApp || KNOWN_USER_FACING_GMS_APPS.contains(lower));
            if (!allowedQueuedUserFacing) {
                return new CleanupDecision(name, Disposition.SKIPPED_SYSTEM_CONSERVATIVE,
                        pkg.isUpdatedSystemApp ? "updated_system_app_conservative" : "system_app_conservative");
            }
        }

        return new CleanupDecision(name, Disposition.ELIGIBLE, "eligible_user_background_app");
    }

    public static boolean isCriticalPackageName(String packageNameLower) {
        if (packageNameLower == null || packageNameLower.isEmpty()) {
            return true;
        }
        String lower = packageNameLower.toLowerCase(Locale.US);
        if (CRITICAL_EXACT_PACKAGES.contains(lower)) {
            return true;
        }
        for (String prefix : CRITICAL_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return true;
            }
        }
        String[] segments = lower.split("\\.");
        for (String segment : segments) {
            if (CRITICAL_SEGMENTS.contains(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Backward-compatible 6-arg planner.
     */
    public static List<CleanupDecision> planCleanup(
            List<PackageDescriptor> installedPackages,
            String scope,
            String ownPackageName,
            Set<String> queueAppPackages,
            Set<String> homeLauncherPackages,
            Set<String> imeAndA11yPackages) {
        return planCleanup(
                installedPackages, scope, ownPackageName, queueAppPackages,
                homeLauncherPackages, imeAndA11yPackages,
                Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
    }

    /**
     * Full pure-Java planner evaluating installed packages and missing queue packages.
     */
    public static List<CleanupDecision> planCleanup(
            List<PackageDescriptor> installedPackages,
            String scope,
            String ownPackageName,
            Set<String> queueAppPackages,
            Set<String> homeLauncherPackages,
            Set<String> imeAndA11yPackages,
            Set<String> deviceAdminPackages,
            Set<String> activeOrForegroundPackages,
            Set<String> userExcludedPackages) {

        String normalizedScope = normalizeScope(scope);
        Map<String, PackageDescriptor> installedMap = new LinkedHashMap<>();
        if (installedPackages != null) {
            for (PackageDescriptor desc : installedPackages) {
                if (desc != null && !desc.packageName.isEmpty()) {
                    installedMap.put(desc.packageName, desc);
                }
            }
        }

        List<CleanupDecision> decisions = new ArrayList<>();
        if (SCOPE_QUEUE_ONLY.equals(normalizedScope)) {
            if (queueAppPackages != null) {
                for (String pkgName : queueAppPackages) {
                    if (pkgName == null || pkgName.trim().isEmpty()) continue;
                    String trimmed = pkgName.trim();
                    PackageDescriptor desc = installedMap.get(trimmed);
                    if (desc == null) {
                        decisions.add(new CleanupDecision(trimmed,
                                Disposition.SKIPPED_NOT_INSTALLED, "not_installed"));
                    } else {
                        decisions.add(evaluatePackage(desc, normalizedScope, ownPackageName,
                                queueAppPackages, homeLauncherPackages, imeAndA11yPackages,
                                deviceAdminPackages, activeOrForegroundPackages, userExcludedPackages));
                    }
                }
            }
        } else {
            for (PackageDescriptor desc : installedMap.values()) {
                decisions.add(evaluatePackage(desc, normalizedScope, ownPackageName,
                        queueAppPackages, homeLauncherPackages, imeAndA11yPackages,
                        deviceAdminPackages, activeOrForegroundPackages, userExcludedPackages));
            }
        }
        return decisions;
    }

    /**
     * Collects live device package metadata and computes shared policy decisions without mutating any app.
     */
    public static List<CleanupDecision> planCleanupForDevice(
            Context context,
            String scope,
            List<LaunchItem> queue,
            Set<String> userExcludedPackages) {

        PackageManager pm = context.getPackageManager();
        if (pm == null) return Collections.emptyList();

        Set<String> queueApps = extractQueueAppPackages(queue);
        Set<String> homePackages = queryHomeLauncherPackages(pm);
        Set<String> imeAndA11yPackages = queryProtectedImeAndA11yPackages(context);
        Set<String> adminPackages = queryDeviceAdminPackages(context);
        Set<String> activePackages = queryRecentlyActiveForegroundPackages(context);
        Set<String> launcherPackages = queryLauncherActivityPackages(pm);

        List<PackageDescriptor> installed = new ArrayList<>();
        int myUserId = android.os.Process.myUid() / 100000;
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        if (apps != null) {
            for (ApplicationInfo ai : apps) {
                if (ai == null || ai.packageName == null) continue;
                boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean isUpdatedSystem = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                boolean isPersistent = (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;
                boolean hasLauncher = launcherPackages.contains(ai.packageName);
                int pkgUserId = ai.uid / 100000;
                boolean otherUser = (pkgUserId != myUserId);
                boolean sharedSysUid = isSystemSharedUidPackage(pm, ai.packageName, ai.uid);
                installed.add(new PackageDescriptor(
                        ai.packageName, isSystem, isUpdatedSystem, isPersistent, hasLauncher,
                        sharedSysUid, otherUser));
            }
        }

        return planCleanup(
                installed,
                scope,
                context.getPackageName(),
                queueApps,
                homePackages,
                imeAndA11yPackages,
                adminPackages,
                activePackages,
                userExcludedPackages);
    }

    /**
     * Dry-run preview of cleanup decisions for UI inspection. Never touches or launches any other app.
     */
    public static CleanupPreview previewCleanup(
            Context context,
            String scope,
            List<LaunchItem> queue,
            Set<String> userExcludedPackages) {

        String normScope = normalizeScope(scope);
        List<CleanupDecision> decisions = planCleanupForDevice(context, normScope, queue, userExcludedPackages);
        List<String> eligible = new ArrayList<>();
        List<CleanupDecision> protectedList = new ArrayList<>();
        List<String> userExcluded = new ArrayList<>();
        List<String> activeList = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        for (CleanupDecision d : decisions) {
            switch (d.disposition) {
                case ELIGIBLE:
                    eligible.add(d.packageName);
                    break;
                case SKIPPED_USER_EXCLUDED:
                    userExcluded.add(d.packageName);
                    break;
                case SKIPPED_ACTIVE_OR_FOREGROUND:
                    activeList.add(d.packageName);
                    break;
                case SKIPPED_NOT_INSTALLED:
                    missing.add(d.packageName);
                    break;
                case SKIPPED_NOT_IN_QUEUE:
                    break;
                default:
                    protectedList.add(d);
                    break;
            }
        }
        return new CleanupPreview(normScope, eligible, protectedList, userExcluded, activeList, missing);
    }

    /**
     * Legacy helper retained for backward compatibility with direct native execution callers.
     */
    public static CleanupReport executeCleanup(
            Context context,
            String scope,
            List<LaunchItem> queue,
            AtomicBoolean cancelFlag) {

        long startMs = System.currentTimeMillis();
        String normalizedScope = normalizeScope(scope);
        List<PackageExecutionResult> results = new ArrayList<>();
        int attempted = 0;
        int skippedProtected = 0;
        int skippedNotInstalled = 0;
        int failed = 0;
        boolean cancelled = false;

        String limitation = "Android 10 一般權限僅能呼叫 killBackgroundProcesses() 請求回收快取背景程序，"
                + "無法強制停止前景服務或驗證他廠程序是否已終止，且不清除資料或快取。";

        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return new CleanupReport(normalizedScope, 0, 0, 0, 1,
                        false, false, System.currentTimeMillis() - startMs,
                        Collections.singletonList(new PackageExecutionResult(
                                "<system>", ExecutionStatus.FAILED, "ActivityManager_null")),
                        limitation);
            }

            List<CleanupDecision> decisions = planCleanupForDevice(
                    context, normalizedScope, queue, PrefsManager.getCleanupExcludedPackages(context));

            for (CleanupDecision decision : decisions) {
                if (cancelFlag != null && cancelFlag.get()) {
                    cancelled = true;
                    results.add(new PackageExecutionResult(
                            decision.packageName, ExecutionStatus.CANCELLED, "cancelled_by_caller"));
                    break;
                }

                if (decision.disposition == Disposition.SKIPPED_NOT_INSTALLED) {
                    skippedNotInstalled++;
                    results.add(new PackageExecutionResult(
                            decision.packageName, ExecutionStatus.SKIPPED_NOT_INSTALLED, decision.reason));
                    continue;
                }

                if (!decision.isEligible()) {
                    if (decision.disposition != Disposition.SKIPPED_NOT_IN_QUEUE) {
                        skippedProtected++;
                        results.add(new PackageExecutionResult(
                                decision.packageName, ExecutionStatus.SKIPPED_PROTECTED, decision.reason));
                    }
                    continue;
                }

                try {
                    am.killBackgroundProcesses(decision.packageName);
                    attempted++;
                    results.add(new PackageExecutionResult(
                            decision.packageName,
                            ExecutionStatus.ATTEMPTED_UNVERIFIABLE,
                            "killBackgroundProcesses_called_unverifiable"));
                } catch (SecurityException se) {
                    failed++;
                    results.add(new PackageExecutionResult(
                            decision.packageName, ExecutionStatus.FAILED, "SecurityException:" + se.getMessage()));
                    Log.w(TAG, "SecurityException killing background process: " + decision.packageName, se);
                } catch (Exception e) {
                    failed++;
                    results.add(new PackageExecutionResult(
                            decision.packageName, ExecutionStatus.FAILED, e.getClass().getSimpleName()));
                    Log.w(TAG, "Failed killing background process: " + decision.packageName, e);
                }
            }
        } catch (Exception e) {
            failed++;
            results.add(new PackageExecutionResult(
                    "<cleanup>", ExecutionStatus.FAILED, e.getClass().getSimpleName() + ":" + e.getMessage()));
            Log.e(TAG, "Unexpected error during background cleanup", e);
        }

        long durationMs = Math.max(0L, System.currentTimeMillis() - startMs);
        CleanupReport report = new CleanupReport(
                normalizedScope, attempted, skippedProtected, skippedNotInstalled, failed,
                cancelled, false, durationMs, results, limitation);
        Log.i(TAG, "Cleanup completed: " + report.toSummaryString());
        return report;
    }

    public static Set<String> extractQueueAppPackages(List<LaunchItem> queue) {
        Set<String> pkgs = new LinkedHashSet<>();
        if (queue != null) {
            for (LaunchItem item : queue) {
                if (item != null && LaunchItem.TYPE_APP.equals(item.getType())) {
                    String pkg = item.getPackageName().trim();
                    if (!pkg.isEmpty()) {
                        pkgs.add(pkg);
                    }
                }
            }
        }
        return pkgs;
    }

    public static boolean isLikelyCarHeadUnit(Context context) {
        if (context == null) return false;
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) return false;
            if (pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) {
                return true;
            }
            // Check known FYT / SYU core service package ONLY when installed as a system package
            // (never blindly trust a third-party app whose name contains syu/fyt)
            try {
                ApplicationInfo ai = pm.getApplicationInfo("com.syu.ms", 0);
                if (ai != null && ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)) {
                    return true;
                }
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static Set<String> queryHomeLauncherPackages(PackageManager pm) {
        Set<String> homes = new HashSet<>();
        if (pm == null) return homes;
        try {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        homes.add(ri.activityInfo.packageName);
                    }
                }
            }
            ResolveInfo def = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            if (def != null && def.activityInfo != null && def.activityInfo.packageName != null) {
                homes.add(def.activityInfo.packageName);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query home launcher packages", e);
        }
        return homes;
    }

    private static Set<String> queryLauncherActivityPackages(PackageManager pm) {
        Set<String> pkgs = new HashSet<>();
        try {
            Intent mainIntent = new Intent(Intent.ACTION_MAIN);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(mainIntent, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        pkgs.add(ri.activityInfo.packageName);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query launchable packages", e);
        }
        return pkgs;
    }

    private static Set<String> queryProtectedImeAndA11yPackages(Context context) {
        Set<String> protectedPkgs = new HashSet<>();
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                List<InputMethodInfo> imis = imm.getEnabledInputMethodList();
                if (imis != null) {
                    for (InputMethodInfo imi : imis) {
                        if (imi != null && imi.getPackageName() != null) {
                            protectedPkgs.add(imi.getPackageName());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query enabled IME packages", e);
        }

        try {
            String enabledA11y = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabledA11y != null && !enabledA11y.trim().isEmpty()) {
                String[] parts = enabledA11y.split(":");
                for (String part : parts) {
                    int slash = part.indexOf('/');
                    if (slash > 0) {
                        protectedPkgs.add(part.substring(0, slash).trim());
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query enabled accessibility service packages", e);
        }

        return protectedPkgs;
    }

    private static Set<String> queryDeviceAdminPackages(Context context) {
        Set<String> admins = new HashSet<>();
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null) {
                List<ComponentName> list = dpm.getActiveAdmins();
                if (list != null) {
                    for (ComponentName cn : list) {
                        if (cn != null && cn.getPackageName() != null) {
                            admins.add(cn.getPackageName());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query device admin packages", e);
        }
        return admins;
    }

    private static boolean isSystemSharedUidPackage(PackageManager pm, String packageName, int uid) {
        int appId = uid % 100000;
        if (appId > 0 && appId < 10000) {
            // Core OS / phone / system / radio / bluetooth / nfc / shell UIDs
            return true;
        }
        try {
            android.content.pm.PackageInfo pi = pm.getPackageInfo(packageName, 0);
            if (pi != null && pi.sharedUserId != null) {
                String su = pi.sharedUserId.trim().toLowerCase(Locale.US);
                return su.startsWith("android.uid.") || su.contains("system")
                        || su.contains("syu") || su.contains("fyt");
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Best-effort detection of currently foreground package (only when Usage Access is granted)
     * so we avoid disrupting an app the user is actively interacting with.
     */
    public static Set<String> queryRecentlyActiveForegroundPackages(Context context) {
        Set<String> active = new HashSet<>();
        if (!AppLaunchReliabilityHelper.hasUsageStatsPermission(context)) {
            return active;
        }
        try {
            UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return active;
            long now = System.currentTimeMillis();
            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 10_000L, now);
            if (stats == null) return active;
            String mostRecentPkg = null;
            long mostRecentTime = 0L;
            for (UsageStats s : stats) {
                if (s == null || s.getPackageName() == null) continue;
                if (s.getLastTimeUsed() > mostRecentTime && (now - s.getLastTimeUsed()) <= 5_000L) {
                    mostRecentTime = s.getLastTimeUsed();
                    mostRecentPkg = s.getPackageName();
                }
            }
            if (mostRecentPkg != null && !mostRecentPkg.equals(context.getPackageName())) {
                active.add(mostRecentPkg);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to query active foreground package", e);
        }
        return active;
    }

    public static List<String> getImmutableProtectionSummaryLines() {
        return Arrays.asList(
                "本程式自身與 Debug 測試版（com.fyt.autostart / .debug）",
                "系統常駐（FLAG_PERSISTENT）、未知系統／特權服務",
                "所有已安裝之系統桌面（Home Launcher）與 SystemUI",
                "已啟用之輸入法（IME）、無障礙服務與裝置管理員",
                "Google Play 服務（GMS / GSF）、套件驗證器（verifier）、WebView、Google 語音助理核心",
                "FYT / SYU / UIS7862 原廠服務（com.syu.*、com.fyt.*、com.fyt.darkmode、com.sprd.*、com.unisoc.*）",
                "CAN Bus、倒車影像、車載攝影機（camera / com.fvsm.*）、環景 AVM、行車紀錄 DVR、ADAS、胎壓 TPMS、方控、藍牙電話、收音機與 DSP 音訊服務",
                "目前正在前景使用中之應用程式（具使用情況存取權限時）"
        );
    }
}
