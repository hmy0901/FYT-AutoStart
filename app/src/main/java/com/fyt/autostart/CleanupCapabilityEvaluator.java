package com.fyt.autostart;

import java.util.regex.Pattern;

/**
 * Pure-Java capability matrix and state machine for multi-mode safe background cleanup.
 *
 * <p>Distinguishes theoretical API support, authorization state, backend connectivity,
 * runtime safety conditions, and platform verification status without assuming success
 * from OS version or device brand alone.</p>
 */
public final class CleanupCapabilityEvaluator {
    /**
     * Android 14 (API 34) restricts ActivityManager.killBackgroundProcesses() to caller's own
     * package for ALL apps regardless of targetSdk.
     */
    public static final int ANDROID_14_API = 34;

    private static final Pattern STRICT_PACKAGE_NAME =
            Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");

    public static final class DeviceEnvironment {
        public final int apiLevel;
        public final boolean isCarHeadUnit;
        public final String triggerSource;
        public final boolean screenLockedOrOff;
        public final boolean recentsA11yEnabledInSettings;
        public final boolean recentsA11yConnected;
        public final boolean shizukuInstalled;
        public final boolean shizukuBinderAlive;
        public final boolean shizukuPermissionGranted;
        public final boolean shizukuForceStopEnabled;

        public DeviceEnvironment(int apiLevel,
                                 boolean isCarHeadUnit,
                                 String triggerSource,
                                 boolean screenLockedOrOff,
                                 boolean recentsA11yEnabledInSettings,
                                 boolean recentsA11yConnected,
                                 boolean shizukuInstalled,
                                 boolean shizukuBinderAlive,
                                 boolean shizukuPermissionGranted,
                                 boolean shizukuForceStopEnabled) {
            this.apiLevel = apiLevel;
            this.isCarHeadUnit = isCarHeadUnit;
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.screenLockedOrOff = screenLockedOrOff;
            this.recentsA11yEnabledInSettings = recentsA11yEnabledInSettings;
            this.recentsA11yConnected = recentsA11yConnected;
            this.shizukuInstalled = shizukuInstalled;
            this.shizukuBinderAlive = shizukuBinderAlive;
            this.shizukuPermissionGranted = shizukuPermissionGranted;
            this.shizukuForceStopEnabled = shizukuForceStopEnabled;
        }
    }

    public static final class BackendAssessment {
        public final String modeId;
        public final CleanupMode.BackendStatus status;
        public final boolean executableNow;
        public final String actionKind;
        public final String statusBadge;
        public final String detail;

        public BackendAssessment(String modeId,
                                 CleanupMode.BackendStatus status,
                                 boolean executableNow,
                                 String actionKind,
                                 String statusBadge,
                                 String detail) {
            this.modeId = modeId;
            this.status = status;
            this.executableNow = executableNow;
            this.actionKind = actionKind;
            this.statusBadge = statusBadge;
            this.detail = detail;
        }
    }

    public static final class ResolutionResult {
        public final String requestedMode;
        public final String resolvedBackendId; // empty if none runnable
        public final CleanupMode.BackendStatus status;
        public final String actionKind;
        public final String explanation;

        public ResolutionResult(String requestedMode,
                                String resolvedBackendId,
                                CleanupMode.BackendStatus status,
                                String actionKind,
                                String explanation) {
            this.requestedMode = requestedMode;
            this.resolvedBackendId = resolvedBackendId == null ? "" : resolvedBackendId;
            this.status = status;
            this.actionKind = actionKind == null ? CleanupMode.ACTION_KIND_NONE : actionKind;
            this.explanation = explanation == null ? "" : explanation;
        }

        public boolean hasRunnableBackend() {
            return !resolvedBackendId.isEmpty() && status == CleanupMode.BackendStatus.AVAILABLE;
        }
    }

    private CleanupCapabilityEvaluator() {}

    /**
     * Strict package name validation before passing any package identifier to shell/Shizuku.
     */
    public static boolean isValidPackageName(String pkg) {
        if (pkg == null) return false;
        String trimmed = pkg.trim();
        if (trimmed.isEmpty() || trimmed.length() > 192) return false;
        return STRICT_PACKAGE_NAME.matcher(trimmed).matches();
    }

    public static boolean isNativeBackgroundKillSupported(int apiLevel) {
        return apiLevel < ANDROID_14_API;
    }

    public static boolean isAutomaticCarTrigger(DeviceEnvironment env) {
        if (env == null || !env.isCarHeadUnit) return false;
        String src = LaunchSequenceCoordinator.normalizeSource(env.triggerSource);
        return LaunchSequenceCoordinator.SOURCE_COLD_BOOT.equals(src)
                || LaunchSequenceCoordinator.SOURCE_WAKE_QUICKBOOT.equals(src)
                || LaunchSequenceCoordinator.SOURCE_ACTIVITY_AUTO.equals(src);
    }

    /**
     * Evaluates an individual concrete backend mode (NATIVE_BG, RECENTS_A11Y, or SHIZUKU).
     */
    public static BackendAssessment assessConcreteBackend(String modeId, DeviceEnvironment env) {
        if (CleanupMode.NATIVE_BG.equals(modeId)) {
            if (!isNativeBackgroundKillSupported(env.apiLevel)) {
                return new BackendAssessment(
                        CleanupMode.NATIVE_BG,
                        CleanupMode.BackendStatus.UNSUPPORTED,
                        false,
                        CleanupMode.ACTION_KIND_NONE,
                        "系統不支援",
                        "Android 14+ (API " + env.apiLevel
                                + ") 禁止第三方 App 回收其他 App 背景程序；請改用「最近使用任務清理」或「Shizuku」。");
            }
            return new BackendAssessment(
                    CleanupMode.NATIVE_BG,
                    CleanupMode.BackendStatus.AVAILABLE,
                    true,
                    CleanupMode.ACTION_KIND_BG_RECLAIM,
                    "可用（免 Root）",
                    "Android API " + env.apiLevel
                            + " 支援請求回收快取背景程序（不影響前景服務與資料；系統不回報他廠程序是否終止）。");
        }

        if (CleanupMode.RECENTS_A11Y.equals(modeId)) {
            if (env.screenLockedOrOff) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "安全暫停",
                        "螢幕鎖定或熄滅時不操作最近使用任務介面。");
            }
            if (isAutomaticCarTrigger(env)) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "車機自動模式停用",
                        "為避免行車或倒車影像期間搶前景，車機自動開機序列不執行最近任務 UI 操作；請使用原生模式或於安全停車時手動測試。");
            }
            if (!env.recentsA11yEnabledInSettings && !env.recentsA11yConnected) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.PERMISSION_REQUIRED,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "需要無障礙授權",
                        "請至系統無障礙設定開啟獨立的「FYT 最近任務清理輔助」（不影響既有 Gemini 語音服務）。");
            }
            if (!env.recentsA11yConnected) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.BACKEND_OFFLINE,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "服務未連線",
                        "無障礙設定已啟用但服務尚未連線，請重新開啟無障礙服務後再試。");
            }
            return new BackendAssessment(
                    CleanupMode.RECENTS_A11Y,
                    CleanupMode.BackendStatus.AVAILABLE,
                    true,
                    CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                    "已授權可用",
                    "僅於清理期間逐張移除可辨識且未受保護的最近任務卡片（不等同強制停止程序）。");
        }

        if (CleanupMode.SHIZUKU.equals(modeId)) {
            if (!env.shizukuInstalled) {
                return new BackendAssessment(
                        CleanupMode.SHIZUKU,
                        CleanupMode.BackendStatus.UNSUPPORTED,
                        false,
                        CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                        "未安裝 Shizuku",
                        "未偵測到 Shizuku App（選用功能；手機可透過無線偵錯啟用，車機免裝）。");
            }
            if (!env.shizukuBinderAlive) {
                return new BackendAssessment(
                        CleanupMode.SHIZUKU,
                        CleanupMode.BackendStatus.BACKEND_OFFLINE,
                        false,
                        CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                        "後端離線",
                        "Shizuku 服務目前未啟動（Android 10 車機重開機後需重新 ADB 啟動）。");
            }
            if (!env.shizukuPermissionGranted) {
                return new BackendAssessment(
                        CleanupMode.SHIZUKU,
                        CleanupMode.BackendStatus.PERMISSION_REQUIRED,
                        false,
                        CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                        "需要 Shizuku 授權",
                        "Shizuku 服務運行中，請點擊授權本 App 使用 Shizuku。");
            }
            String modeDesc = env.shizukuForceStopEnabled
                    ? "Shizuku 已就緒：一般項目採背景回收（am kill），僅對明確同意的項目執行強制停止並以 pidof 驗證。"
                    : "Shizuku 已就緒：採用安全背景回收（am kill）並以 pidof 驗證程序狀態（強制停止預設關閉）。";
            return new BackendAssessment(
                    CleanupMode.SHIZUKU,
                    CleanupMode.BackendStatus.AVAILABLE,
                    true,
                    CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                    "已授權可用",
                    modeDesc);
        }

        return new BackendAssessment(
                modeId,
                CleanupMode.BackendStatus.UNSUPPORTED,
                false,
                CleanupMode.ACTION_KIND_NONE,
                "未知模式",
                "不支援的清理模式");
    }

    /**
     * Resolves which concrete backend to execute for the requested mode.
     *
     * <p>In AUTO mode:
     * - On API &lt; 34 (e.g. Android 10 head unit): prefers Native Background Cleanup (safe, zero extra app).
     * - On API &gt;= 34 (e.g. Android 14–17 phone): NEVER picks Native Background Cleanup; selects
     *   Recents Accessibility if authorized &amp; connected, else Shizuku if authorized &amp; running
     *   (never silently enabling force-stop), else reports clearly why no backend could run.</p>
     */
    public static ResolutionResult resolve(String rawRequestedMode, DeviceEnvironment env) {
        String requested = CleanupMode.normalize(rawRequestedMode);

        if (!CleanupMode.AUTO.equals(requested)) {
            BackendAssessment a = assessConcreteBackend(requested, env);
            return new ResolutionResult(
                    requested,
                    a.executableNow ? a.modeId : "",
                    a.status,
                    a.actionKind,
                    a.detail);
        }

        // AUTO mode selection
        if (isNativeBackgroundKillSupported(env.apiLevel)) {
            BackendAssessment nativeA = assessConcreteBackend(CleanupMode.NATIVE_BG, env);
            if (nativeA.executableNow) {
                return new ResolutionResult(
                        CleanupMode.AUTO,
                        CleanupMode.NATIVE_BG,
                        CleanupMode.BackendStatus.AVAILABLE,
                        nativeA.actionKind,
                        "自動選擇「原生背景程序清理」：" + nativeA.detail);
            }
        }

        // API >= 34 (Android 14–17): native killBackgroundProcesses() is blocked for other apps.
        // Prefer explicitly authorized Recents Accessibility (no extra tools), then Shizuku (safe am kill).
        BackendAssessment recentsA = assessConcreteBackend(CleanupMode.RECENTS_A11Y, env);
        if (recentsA.executableNow) {
            return new ResolutionResult(
                    CleanupMode.AUTO,
                    CleanupMode.RECENTS_A11Y,
                    CleanupMode.BackendStatus.AVAILABLE,
                    recentsA.actionKind,
                    "自動選擇「最近使用任務清理」：" + recentsA.detail);
        }

        BackendAssessment shizukuA = assessConcreteBackend(CleanupMode.SHIZUKU, env);
        if (shizukuA.executableNow) {
            return new ResolutionResult(
                    CleanupMode.AUTO,
                    CleanupMode.SHIZUKU,
                    CleanupMode.BackendStatus.AVAILABLE,
                    shizukuA.actionKind,
                    "自動選擇「Shizuku 進階清理」：" + shizukuA.detail);
        }

        // No authorized runnable backend on API >= 34 -> report honestly, NEVER fake success
        CleanupMode.BackendStatus fallbackStatus =
                (recentsA.status == CleanupMode.BackendStatus.BACKEND_OFFLINE
                        || shizukuA.status == CleanupMode.BackendStatus.BACKEND_OFFLINE)
                        ? CleanupMode.BackendStatus.BACKEND_OFFLINE
                        : CleanupMode.BackendStatus.PERMISSION_REQUIRED;

        return new ResolutionResult(
                CleanupMode.AUTO,
                "",
                fallbackStatus,
                CleanupMode.ACTION_KIND_NONE,
                "未清理：此系統（API " + env.apiLevel
                        + "）不允許原生背景清理他廠 App，且尚未授權「最近使用任務清理」或啟動「Shizuku」；將直接繼續啟動序列。");
    }
}
