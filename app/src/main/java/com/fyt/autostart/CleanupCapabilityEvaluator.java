package com.fyt.autostart;

import java.util.regex.Pattern;

/**
 * Pure-Java capability matrix and state machine for multi-mode safe background cleanup.
 *
 * <p>Distinguishes theoretical API support, authorization state, backend connectivity,
 * ROM verification status, runtime safety conditions, and platform verification status without
 * assuming success from OS version or device brand alone.</p>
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
        public final FytOemEnvironmentInspector.FytRomStatus fytRomStatus;
        public final String fytRomSummary;
        public final RecentsAccessibilityGateway.AccessibilityHealth recentsHealth;

        /**
         * Backward-compatible 10-arg constructor (defaults FYT OEM status to NOT_FYT_DEVICE).
         */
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
            this(apiLevel, isCarHeadUnit, triggerSource, screenLockedOrOff,
                    recentsA11yEnabledInSettings, recentsA11yConnected,
                    shizukuInstalled, shizukuBinderAlive, shizukuPermissionGranted,
                    shizukuForceStopEnabled,
                    isCarHeadUnit
                            ? FytOemEnvironmentInspector.FytRomStatus.OEM_INTERFACE_NOT_VERIFIED
                            : FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE,
                    "",
                    null);
        }

        public DeviceEnvironment(int apiLevel,
                                 boolean isCarHeadUnit,
                                 String triggerSource,
                                 boolean screenLockedOrOff,
                                 boolean recentsA11yEnabledInSettings,
                                 boolean recentsA11yConnected,
                                 boolean shizukuInstalled,
                                 boolean shizukuBinderAlive,
                                 boolean shizukuPermissionGranted,
                                 boolean shizukuForceStopEnabled,
                                 FytOemEnvironmentInspector.FytRomStatus fytRomStatus,
                                 String fytRomSummary) {
            this(apiLevel, isCarHeadUnit, triggerSource, screenLockedOrOff,
                    recentsA11yEnabledInSettings, recentsA11yConnected,
                    shizukuInstalled, shizukuBinderAlive, shizukuPermissionGranted,
                    shizukuForceStopEnabled, fytRomStatus, fytRomSummary, null);
        }

        public DeviceEnvironment(int apiLevel,
                                 boolean isCarHeadUnit,
                                 String triggerSource,
                                 boolean screenLockedOrOff,
                                 boolean recentsA11yEnabledInSettings,
                                 boolean recentsA11yConnected,
                                 boolean shizukuInstalled,
                                 boolean shizukuBinderAlive,
                                 boolean shizukuPermissionGranted,
                                 boolean shizukuForceStopEnabled,
                                 FytOemEnvironmentInspector.FytRomStatus fytRomStatus,
                                 String fytRomSummary,
                                 RecentsAccessibilityGateway.AccessibilityHealth recentsHealth) {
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
            this.fytRomStatus = fytRomStatus == null
                    ? FytOemEnvironmentInspector.FytRomStatus.NOT_FYT_DEVICE : fytRomStatus;
            this.fytRomSummary = fytRomSummary == null ? "" : fytRomSummary;
            this.recentsHealth = recentsHealth;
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
            return !resolvedBackendId.isEmpty()
                    && (status == CleanupMode.BackendStatus.AVAILABLE
                    || status == CleanupMode.BackendStatus.VERIFIED);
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
     * Evaluates an individual concrete backend mode (FYT_OEM, NATIVE_BG, RECENTS_A11Y, or SHIZUKU).
     */
    public static BackendAssessment assessConcreteBackend(String modeId, DeviceEnvironment env) {
        if (CleanupMode.FYT_OEM.equals(modeId)) {
            switch (env.fytRomStatus) {
                case NOT_FYT_DEVICE:
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.UNSUPPORTED,
                            false,
                            CleanupMode.ACTION_KIND_NONE,
                            "非 FYT 裝置",
                            "此裝置未偵測到系統級 FYT/SYU 原廠車機元件，不適用 FYT 原廠清理模式。");
                case UNKNOWN_FYT_ROM:
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.UNKNOWN_ROM,
                            false,
                            CleanupMode.ACTION_KIND_NONE,
                            "未知 ROM・待診斷",
                            "偵測到疑似 FYT 硬體但 ROM 尚未確認，且無已驗證之原廠清理公開介面；請先執行「FYT 原廠清理診斷」。");
                case OEM_SCOPE_UNSAFE:
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.OEM_SCOPE_UNSAFE,
                            false,
                            CleanupMode.ACTION_KIND_NONE,
                            "保護範圍不安全",
                            "此 ROM 原廠清理無法保證保護本程式、使用者排除清單或車機關鍵服務，已封鎖自動與手動調用。");
                case SELF_PRESERVATION_UNVERIFIED:
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.SELF_PRESERVATION_UNVERIFIED,
                            false,
                            CleanupMode.ACTION_KIND_NONE,
                            "原廠全清不保自身",
                            "實車已證實原廠「全部清除」會終止 FYT-AutoStart 自身，且尚無已驗證之第三方背景介面；"
                                    + "目前停用原廠自動全清，請於停車時透過下方診斷頁掃描最近任務結構或測試「最近任務逐卡無障礙」。");
                case VERIFIED_OEM_SAFE:
                    // Even if future verified ROM profile exists, still verify runtime safety (no execution without verified backend)
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.VERIFIED,
                            true,
                            CleanupMode.ACTION_KIND_OEM_CLEANUP,
                            "已驗證可用",
                            "已於此 FYT ROM 驗證合法第三方清理介面與保護政策"
                                    + (env.fytRomSummary.isEmpty() ? "" : "（" + env.fytRomSummary + "）") + "。");
                case OEM_INTERFACE_NOT_VERIFIED:
                default:
                    return new BackendAssessment(
                            CleanupMode.FYT_OEM,
                            CleanupMode.BackendStatus.OEM_INTERFACE_NOT_VERIFIED,
                            false,
                            CleanupMode.ACTION_KIND_NONE,
                            "待實車診斷",
                            "尚未於實體車機確認此 ROM 原廠一鍵清理之合法公開介面、權限等級與實際成效（任務／程序）；"
                                    + "為避免猜測廣播或誤殺車機服務，目前停用不可選，請先使用下方「FYT 原廠清理診斷」收集資料。");
            }
        }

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
            String nativeDetail = env.isCarHeadUnit
                    ? "Android API " + env.apiLevel
                    + " 原生快取回收（實車已證實不等效原廠清理：不移除卡片、不變動 FLAG_STOPPED，且一般權限無法驗證程序終止）。"
                    : "Android API " + env.apiLevel
                    + " 僅能請求回收快取背景程序：不會移除最近任務卡片、不會停止前景服務，且一般權限無法驗證他廠程序是否終止。";
            return new BackendAssessment(
                    CleanupMode.NATIVE_BG,
                    CleanupMode.BackendStatus.AVAILABLE,
                    true,
                    CleanupMode.ACTION_KIND_BG_RECLAIM,
                    env.isCarHeadUnit ? "可用（僅快取、不等效原廠）" : "可用（僅快取回收）",
                    nativeDetail);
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
                        "未有可靠停車訊號前，車機自動開機／喚醒不開啟最近任務介面；請於車輛完全停妥後手動安全測試。");
            }
            if (env.recentsHealth != null && env.recentsHealth.hasContradictionOrUnknown()) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "狀態未確認",
                        "無障礙授權（" + env.recentsHealth.getAuthorizationLabel()
                                + "）與服務連線（" + env.recentsHealth.getConnectionLabel()
                                + "）狀態不一致或無法讀取，已安全暫停操作。");
            }
            if (!env.recentsA11yEnabledInSettings && !env.recentsA11yConnected) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.PERMISSION_REQUIRED,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "無障礙未授權",
                        "無障礙授權：未授權｜服務連線：未連線。請至系統無障礙設定手動開啟「FYT 最近任務清理輔助」（獨立於 Gemini 語音）。");
            }
            if (!env.recentsA11yConnected) {
                return new BackendAssessment(
                        CleanupMode.RECENTS_A11Y,
                        CleanupMode.BackendStatus.BACKEND_OFFLINE,
                        false,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                        "已授權但未連線",
                        "無障礙授權：已授權｜服務連線：未連線。執行前將略過清理不阻礙啟動；請手動重新檢查或至系統無障礙確認。");
            }
            String recentsDesc = env.isCarHeadUnit
                    ? "無障礙授權：已授權｜服務連線：已連線。FYT 逐卡診斷候選（僅停妥手動測試、絕不點全部清除）；是否停止程序須依 FLAG_STOPPED／獨立進程證據，不保證等效原廠。"
                    : "無障礙授權：已授權｜服務連線：已連線。僅於清理期間逐張移除可辨識且未受保護的最近任務卡片（僅 RECENTS 效果，不等同終止程序）。";
            return new BackendAssessment(
                    CleanupMode.RECENTS_A11Y,
                    CleanupMode.BackendStatus.AVAILABLE,
                    true,
                    CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                    env.isCarHeadUnit ? "已連線（停妥手動診斷）" : "已授權可用",
                    recentsDesc);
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
                    ? "Shizuku 已就緒：一般項目採背景回收（am kill），僅對明確同意的項目執行強制停止並以前後 pidof 驗證。"
                    : "Shizuku 已就緒：採用安全背景回收（am kill）並以前後 pidof 驗證程序變化（強制停止預設關閉）。";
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
     * - Prefers FYT OEM backend ONLY when verified safe &amp; runnable on the detected ROM.
     * - On API &lt; 34 (e.g. Android 10): falls back to Native Background Cleanup (safe, zero extra app).
     * - On API &gt;= 34 (e.g. Android 14–17): NEVER picks Native Background Cleanup; selects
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

        // AUTO mode: only use FYT OEM if explicitly verified safe on this ROM
        BackendAssessment fytA = assessConcreteBackend(CleanupMode.FYT_OEM, env);
        if (fytA.executableNow) {
            return new ResolutionResult(
                    CleanupMode.AUTO,
                    CleanupMode.FYT_OEM,
                    fytA.status,
                    fytA.actionKind,
                    "自動選擇「FYT 原廠清理」：" + fytA.detail);
        }

        // Fallback on API < 34: safe non-root native background reclaim (never silently escalates to UI/force-stop)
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
