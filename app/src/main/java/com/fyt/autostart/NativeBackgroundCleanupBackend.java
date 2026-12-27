package com.fyt.autostart;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mode B: Native non-root background process cleanup via ActivityManager.killBackgroundProcesses().
 *
 * <p>On Android 14+ (API 34+), Android restricts killBackgroundProcesses() to the caller's own
 * package for all apps regardless of targetSdk; this backend immediately reports UNSUPPORTED
 * instead of making useless no-op calls.</p>
 */
public final class NativeBackgroundCleanupBackend implements CleanupMode.CleanupBackend {
    private static final String TAG = "NativeBgCleanup";

    @Override
    public String getBackendId() {
        return CleanupMode.NATIVE_BG;
    }

    @Override
    public CleanupMode.CleanupResult execute(Context context, CleanupMode.CleanupRequest request) {
        long wallStart = System.currentTimeMillis();
        long monoStart = SystemClock.elapsedRealtime();
        String sessionId = CleanupMode.formatSessionId(request.sessionToken, wallStart);

        if (!CleanupCapabilityEvaluator.isNativeBackgroundKillSupported(Build.VERSION.SDK_INT)) {
            return new CleanupMode.CleanupResult(
                    sessionId,
                    wallStart,
                    request.triggerSource,
                    request.requestedMode,
                    CleanupMode.NATIVE_BG,
                    CleanupMode.ACTION_KIND_NONE,
                    CleanupMode.EFFECT_NONE,
                    request.scope,
                    CleanupMode.BackendStatus.UNSUPPORTED,
                    0, 0, 0, 0, 0, 0, 0, 0,
                    false, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    "API " + Build.VERSION.SDK_INT + " 系統限制，未呼叫 killBackgroundProcesses()",
                    "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                            + ") 禁止第三方 App 回收其他 App 背景程序，未呼叫無效 API。",
                    "依據 Android 14+ 官方行為變更，ActivityManager.killBackgroundProcesses() 僅能作用於自身套件。",
                    Collections.singletonList(new CleanupMode.CleanupItemResult(
                            "<platform>", CleanupMode.CleanupItemStatus.UNSUPPORTED,
                            "api_" + Build.VERSION.SDK_INT + "_restricted_to_own_app")));
        }

        String limitation = "Android " + Build.VERSION.RELEASE + " 一般權限僅能呼叫 killBackgroundProcesses() "
                + "請求回收快取背景程序：不會移除最近任務卡片、不會停止前景或綁定服務，且無法驗證他廠程序是否已終止。";

        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            return new CleanupMode.CleanupResult(
                    sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.NATIVE_BG,
                    CleanupMode.ACTION_KIND_BG_RECLAIM, CleanupMode.EFFECT_PROCESS_RECLAIM,
                    request.scope, CleanupMode.BackendStatus.BACKEND_OFFLINE,
                    0, 0, 0, 0, 0, 0, 0, 1, false, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    "ActivityManager 為 null",
                    "無法取得系統 ActivityManager 服務",
                    limitation,
                    Collections.singletonList(new CleanupMode.CleanupItemResult(
                            "<system>", CleanupMode.CleanupItemStatus.FAILED, "ActivityManager_null")));
        }

        List<BackgroundCleanupPolicy.CleanupDecision> decisions =
                BackgroundCleanupPolicy.planCleanupForDevice(
                        context, request.scope, request.launchQueue, request.userExcludedPackages);

        List<CleanupMode.CleanupItemResult> itemResults = new ArrayList<>();
        int candidates = 0;
        int excluded = 0;
        int attempted = 0;
        int unverified = 0;
        int failed = 0;
        boolean cancelled = false;
        boolean timedOut = false;

        for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
            if (request.cancelFlag.get()) {
                cancelled = true;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.CANCELLED, "cancelled_before_call"));
                break;
            }
            if (request.deadlineElapsedMs > 0L && SystemClock.elapsedRealtime() >= request.deadlineElapsedMs) {
                timedOut = true;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.TIMEOUT, "deadline_reached"));
                break;
            }

            if (d.disposition == BackgroundCleanupPolicy.Disposition.SKIPPED_NOT_IN_QUEUE) {
                continue;
            }
            if (d.disposition == BackgroundCleanupPolicy.Disposition.SKIPPED_NOT_INSTALLED) {
                excluded++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.SKIPPED_NOT_INSTALLED, d.reason));
                continue;
            }
            if (d.disposition == BackgroundCleanupPolicy.Disposition.SKIPPED_USER_EXCLUDED) {
                excluded++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.SKIPPED_USER_EXCLUDED, d.reason));
                continue;
            }
            if (d.disposition == BackgroundCleanupPolicy.Disposition.SKIPPED_ACTIVE_OR_FOREGROUND) {
                excluded++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.SKIPPED_ACTIVE_OR_FOREGROUND, d.reason));
                continue;
            }
            if (!d.isEligible()) {
                excluded++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.SKIPPED_PROTECTED, d.reason));
                continue;
            }

            candidates++;
            try {
                am.killBackgroundProcesses(d.packageName);
                attempted++;
                unverified++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName,
                        CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                        "killBackgroundProcesses_called_unverifiable"));
            } catch (SecurityException se) {
                failed++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.FAILED, "SecurityException"));
                Log.w(TAG, "SecurityException calling killBackgroundProcesses for " + d.packageName, se);
            } catch (Exception e) {
                failed++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.FAILED, e.getClass().getSimpleName()));
                Log.w(TAG, "Failed calling killBackgroundProcesses for " + d.packageName, e);
            }
        }

        long durationMs = Math.max(0L, SystemClock.elapsedRealtime() - monoStart);
        String reason;
        if (cancelled) {
            reason = "原生清理已取消";
        } else if (timedOut) {
            reason = "原生清理已達逾時上限，已停止後續動作";
        } else if (candidates == 0) {
            reason = "無符合條件的可清理一般背景 App";
        } else {
            reason = "已對 " + attempted + " 個背景 App 送出快取回收請求（卡片不會移除、程序結果未驗證）";
        }

        return new CleanupMode.CleanupResult(
                sessionId,
                wallStart,
                request.triggerSource,
                request.requestedMode,
                CleanupMode.NATIVE_BG,
                CleanupMode.ACTION_KIND_BG_RECLAIM,
                CleanupMode.EFFECT_PROCESS_RECLAIM,
                request.scope,
                CleanupMode.BackendStatus.AVAILABLE,
                candidates,
                excluded,
                attempted,
                0,
                0,
                0,
                unverified,
                failed,
                cancelled,
                timedOut,
                durationMs,
                "一般權限無法取得他廠 PID 或任務清單（RECENTS=0 未操作, PROCESS=" + attempted + " 筆已送出未驗證）",
                reason,
                limitation,
                itemResults);
    }
}
