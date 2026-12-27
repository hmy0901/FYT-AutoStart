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

        return new CleanupCapabilityEvaluator.DeviceEnvironment(
                Build.VERSION.SDK_INT,
                BackgroundCleanupPolicy.isLikelyCarHeadUnit(context),
                triggerSource,
                lockedOrOff,
                RecentsCleanupAccessibilityService.isEnabledInSettings(context),
                RecentsCleanupAccessibilityService.isConnected(),
                ShizukuCleanupBackend.isShizukuInstalled(context),
                ShizukuCleanupBackend.isBinderAlive(),
                ShizukuCleanupBackend.isPermissionGranted(),
                PrefsManager.isShizukuForceStopEnabled(context));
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

        CleanupCapabilityEvaluator.DeviceEnvironment env =
                inspectEnvironment(context, request.triggerSource);
        CleanupCapabilityEvaluator.ResolutionResult resolution =
                CleanupCapabilityEvaluator.resolve(request.requestedMode, env);

        CleanupMode.CleanupResult result;
        if (!resolution.hasRunnableBackend()) {
            CleanupMode.CleanupItemStatus itemStatus =
                    resolution.status == CleanupMode.BackendStatus.PERMISSION_REQUIRED
                            ? CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED
                            : CleanupMode.CleanupItemStatus.UNSUPPORTED;
            result = new CleanupMode.CleanupResult(
                    wallStart,
                    request.triggerSource,
                    request.requestedMode,
                    "",
                    resolution.actionKind,
                    request.scope,
                    resolution.status,
                    0, 0, 0, 0, 0, 0,
                    false, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    resolution.explanation,
                    "未執行清理動作；原始啟動序列仍會正常繼續。",
                    Collections.singletonList(new CleanupMode.CleanupItemResult(
                            "<capability>", itemStatus, resolution.status.name())));
        } else {
            CleanupMode.CleanupBackend backend = BACKENDS.get(resolution.resolvedBackendId);
            if (backend == null) {
                result = new CleanupMode.CleanupResult(
                        wallStart, request.triggerSource, request.requestedMode,
                        resolution.resolvedBackendId, CleanupMode.ACTION_KIND_NONE,
                        request.scope, CleanupMode.BackendStatus.UNSUPPORTED,
                        0, 0, 0, 0, 0, 1, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "找不到對應清理後端：" + resolution.resolvedBackendId,
                        "", Collections.emptyList());
            } else {
                result = backend.execute(context, request);
            }
        }

        PrefsManager.saveLastCleanupResult(context, result);
        return result;
    }
}
