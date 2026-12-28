package com.fyt.autostart;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Central coordinator that probes device cleanup capabilities and dispatches cleanup requests
 * through the resolved backend while enforcing shared policy, cancellation, and result persistence.
 */
public final class CleanupEngine {
    private static final Map<String, CleanupMode.CleanupBackend> BACKENDS = new HashMap<>();

    static {
        register(new NativeBackgroundCleanupBackend());
        register(new RecentsCleanupAccessibilityService.Backend());
        register(new ShizukuCleanupBackend());
        // NOTE: FYT OEM backend is intentionally NOT registered until a physical FYT ROM's
        // legal third-party cleanup interface and protection scope are verified with real evidence.
    }

    private CleanupEngine() {}

    private static void register(CleanupMode.CleanupBackend backend) {
        BACKENDS.put(backend.getBackendId(), backend);
    }

    public static CleanupCapabilityEvaluator.DeviceEnvironment inspectEnvironment(
            Context context, String triggerSource) {
        boolean lockedOrOff = false;
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                lockedOrOff = true;
            }
            KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                lockedOrOff = true;
            }
        } catch (Exception ignored) {
        }

        FytOemEnvironmentInspector.DeviceSignals signals =
                FytOemEnvironmentInspector.inspectDevice(context);
        FytOemEnvironmentInspector.FytOemAssessment fytAssessment =
                FytOemEnvironmentInspector.evaluate(signals);
        boolean isCarHeadUnit = BackgroundCleanupPolicy.isLikelyCarHeadUnit(context)
                || fytAssessment.isFytHeadUnitDetected;

        return new CleanupCapabilityEvaluator.DeviceEnvironment(
                Build.VERSION.SDK_INT,
                isCarHeadUnit,
                triggerSource,
                lockedOrOff,
                RecentsCleanupAccessibilityService.isEnabledInSettings(context),
                RecentsCleanupAccessibilityService.isConnected(),
                ShizukuCleanupBackend.isShizukuInstalled(context),
                ShizukuCleanupBackend.isBinderAlive(),
                ShizukuCleanupBackend.isPermissionGranted(),
                PrefsManager.isShizukuForceStopEnabled(context),
                fytAssessment.status,
                fytAssessment.romSummary);
    }

    public static CleanupCapabilityEvaluator.ResolutionResult resolveForDevice(
            Context context, String requestedMode, String triggerSource) {
        return CleanupCapabilityEvaluator.resolve(requestedMode, inspectEnvironment(context, triggerSource));
    }

    /**
     * Executes a single cleanup session synchronously on the caller's background thread.
     * MUST NOT be invoked on the UI main thread.
     */
    public static CleanupMode.CleanupResult execute(Context context, CleanupMode.CleanupRequest request) {
        long wallStart = System.currentTimeMillis();
        long monoStart = SystemClock.elapsedRealtime();
        String sessionId = CleanupMode.formatSessionId(request.sessionToken, wallStart);

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                inspectEnvironment(context, request.triggerSource);
        CleanupCapabilityEvaluator.ResolutionResult resolution =
                CleanupCapabilityEvaluator.resolve(request.requestedMode, env);

        CleanupMode.CleanupResult result;
        if (!resolution.hasRunnableBackend()) {
            CleanupMode.CleanupItemStatus itemStatus = mapUnavailableItemStatus(resolution.status);
            result = new CleanupMode.CleanupResult(
                    sessionId,
                    wallStart,
                    request.triggerSource,
                    request.requestedMode,
                    "",
                    resolution.actionKind,
                    CleanupMode.EFFECT_NONE,
                    request.scope,
                    resolution.status,
                    0, 0, 0, 0, 0, 0, 0, 0,
                    false, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    "未執行任何清理動作（狀態=" + resolution.status.name() + "）",
                    resolution.explanation,
                    "未執行清理動作；原始啟動序列仍會正常繼續。",
                    Collections.singletonList(new CleanupMode.CleanupItemResult(
                            "<capability>", itemStatus, resolution.status.name())));
        } else {
            CleanupMode.CleanupBackend backend = BACKENDS.get(resolution.resolvedBackendId);
            if (backend == null) {
                CleanupMode.BackendStatus missingStatus = CleanupMode.FYT_OEM.equals(resolution.resolvedBackendId)
                        ? CleanupMode.BackendStatus.OEM_INTERFACE_NOT_VERIFIED
                        : CleanupMode.BackendStatus.UNSUPPORTED;
                CleanupMode.CleanupItemStatus itemStatus = CleanupMode.FYT_OEM.equals(resolution.resolvedBackendId)
                        ? CleanupMode.CleanupItemStatus.OEM_INTERFACE_NOT_VERIFIED
                        : CleanupMode.CleanupItemStatus.UNSUPPORTED;
                result = new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode,
                        "", CleanupMode.ACTION_KIND_NONE, CleanupMode.EFFECT_NONE,
                        request.scope, missingStatus,
                        0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "後端未註冊或尚未驗證：" + resolution.resolvedBackendId,
                        "此後端尚未驗證完成，已安全略過且未發送任何未證實指令：" + resolution.resolvedBackendId,
                        "",
                        Collections.singletonList(new CleanupMode.CleanupItemResult(
                                "<backend>", itemStatus, missingStatus.name())));
            } else {
                result = backend.execute(context, request);
            }
        }

        PrefsManager.saveLastCleanupResult(context, result);
        return result;
    }

    private static CleanupMode.CleanupItemStatus mapUnavailableItemStatus(CleanupMode.BackendStatus status) {
        if (status == CleanupMode.BackendStatus.PERMISSION_REQUIRED) {
            return CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED;
        }
        if (status == CleanupMode.BackendStatus.OEM_INTERFACE_NOT_VERIFIED
                || status == CleanupMode.BackendStatus.UNKNOWN_ROM) {
            return CleanupMode.CleanupItemStatus.OEM_INTERFACE_NOT_VERIFIED;
        }
        if (status == CleanupMode.BackendStatus.OEM_SCOPE_UNSAFE) {
            return CleanupMode.CleanupItemStatus.OEM_SCOPE_UNSAFE;
        }
        if (status == CleanupMode.BackendStatus.SELF_PRESERVATION_UNVERIFIED) {
            return CleanupMode.CleanupItemStatus.SELF_PRESERVATION_UNVERIFIED;
        }
        return CleanupMode.CleanupItemStatus.UNSUPPORTED;
    }
}
