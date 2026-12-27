package com.fyt.autostart;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Mode D: Optional Shizuku cleanup backend using officially authorized shell capabilities.
 *
 * <p>Safety guarantees:
 * <ul>
 *   <li>Strictly validates every package name before invocation; never runs arbitrary shell strings.</li>
 *   <li>Default operation is non-force-stop {@code am kill --user current <pkg>}.</li>
 *   <li>{@code am force-stop <pkg>} is strictly opt-in via a separate toggle AND per-app consent set.</li>
 *   <li>Independently checks {@code pidof <pkg>} before and after to distinguish
 *       {@code PROCESS_GONE_CONFIRMED} from {@code REQUEST_SENT_UNVERIFIED}.</li>
 * </ul>
 * </p>
 */
public final class ShizukuCleanupBackend implements CleanupMode.CleanupBackend {
    private static final String TAG = "ShizukuCleanup";
    private static final String SHIZUKU_MANAGER_PKG = "moe.shizuku.privileged.api";
    public static final int SHIZUKU_PERMISSION_REQUEST_CODE = 1302;

    @Override
    public String getBackendId() {
        return CleanupMode.SHIZUKU;
    }

    public static boolean isShizukuInstalled(Context context) {
        if (context == null) return false;
        try {
            context.getPackageManager().getPackageInfo(SHIZUKU_MANAGER_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isBinderAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isPermissionGranted() {
        try {
            if (!Shizuku.pingBinder()) return false;
            if (Shizuku.isPreV11()) return false;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to request Shizuku permission", t);
        }
    }

    @Override
    public CleanupMode.CleanupResult execute(Context context, CleanupMode.CleanupRequest request) {
        long wallStart = System.currentTimeMillis();
        long monoStart = SystemClock.elapsedRealtime();
        String limitation = "Shizuku 預設採安全背景回收（am kill）並以 pidof 驗證程序是否消失；"
                + "強制停止（am force-stop）僅套用於您明確開啟且逐項同意的 App，可能中止該 App 推播與排程。";

        if (!isShizukuInstalled(context)) {
            return buildStatusResult(wallStart, monoStart, request, CleanupMode.BackendStatus.UNSUPPORTED,
                    "未安裝 Shizuku App", limitation, CleanupMode.CleanupItemStatus.UNSUPPORTED);
        }
        if (!isBinderAlive()) {
            return buildStatusResult(wallStart, monoStart, request, CleanupMode.BackendStatus.BACKEND_OFFLINE,
                    "Shizuku 服務目前未啟動或已離線", limitation, CleanupMode.CleanupItemStatus.FAILED);
        }
        if (!isPermissionGranted()) {
            return buildStatusResult(wallStart, monoStart, request, CleanupMode.BackendStatus.PERMISSION_REQUIRED,
                    "尚未授予本 App Shizuku 權限", limitation, CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED);
        }

        List<BackgroundCleanupPolicy.CleanupDecision> decisions =
                BackgroundCleanupPolicy.planCleanupForDevice(
                        context, request.scope, request.launchQueue, request.userExcludedPackages);

        List<CleanupMode.CleanupItemResult> itemResults = new ArrayList<>();
        int candidates = 0;
        int excluded = 0;
        int attempted = 0;
        int confirmed = 0;
        int unverified = 0;
        int failed = 0;
        boolean cancelled = false;
        boolean timedOut = false;

        for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
            if (request.cancelFlag.get()) {
                cancelled = true;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.CANCELLED, "cancelled_before_shell"));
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

            if (!CleanupCapabilityEvaluator.isValidPackageName(d.packageName)) {
                excluded++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN, "invalid_package_syntax"));
                continue;
            }

            candidates++;
            boolean useForceStop = request.shizukuForceStopEnabled
                    && request.shizukuForceStopConsentedPackages.contains(d.packageName);

            try {
                String pidsBefore = queryPidof(d.packageName);
                String[] cmd = useForceStop
                        ? new String[]{"am", "force-stop", d.packageName}
                        : new String[]{"am", "kill", "--user", "current", d.packageName};

                ShellExecResult execRes = runShizukuCommand(cmd);
                attempted++;
                if (execRes.exitCode != 0) {
                    failed++;
                    itemResults.add(new CleanupMode.CleanupItemResult(
                            d.packageName, CleanupMode.CleanupItemStatus.FAILED,
                            (useForceStop ? "force_stop" : "am_kill") + "_exit_" + execRes.exitCode));
                } else {
                    String pidsAfter = queryPidof(d.packageName);
                    if (pidsAfter != null && pidsAfter.isEmpty()) {
                        confirmed++;
                        String detail = (pidsBefore != null && pidsBefore.isEmpty())
                                ? "no_running_process_before"
                                : (useForceStop ? "force_stop_pid_gone_confirmed" : "am_kill_pid_gone_confirmed");
                        itemResults.add(new CleanupMode.CleanupItemResult(
                                d.packageName, CleanupMode.CleanupItemStatus.PROCESS_GONE_CONFIRMED, detail));
                    } else if (pidsAfter != null) {
                        unverified++;
                        itemResults.add(new CleanupMode.CleanupItemResult(
                                d.packageName, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                                (useForceStop ? "force_stop" : "am_kill") + "_process_still_alive"));
                    } else {
                        unverified++;
                        itemResults.add(new CleanupMode.CleanupItemResult(
                                d.packageName, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                                "pidof_check_unavailable"));
                    }
                }
            } catch (Exception e) {
                failed++;
                itemResults.add(new CleanupMode.CleanupItemResult(
                        d.packageName, CleanupMode.CleanupItemStatus.FAILED, e.getClass().getSimpleName()));
                Log.w(TAG, "Shizuku cleanup failed for " + d.packageName, e);
            }
        }

        String reason;
        if (cancelled) {
            reason = "Shizuku 清理已取消";
        } else if (timedOut) {
            reason = "Shizuku 清理已達逾時上限，已停止後續動作";
        } else if (candidates == 0) {
            reason = "無符合安全政策的候選清理 App";
        } else {
            reason = "Shizuku 嘗試 " + attempted + " 項：已確認無程序 " + confirmed
                    + " 項，仍存活／未驗證 " + unverified + " 項";
        }

        return new CleanupMode.CleanupResult(
                wallStart,
                request.triggerSource,
                request.requestedMode,
                CleanupMode.SHIZUKU,
                CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP,
                request.scope,
                CleanupMode.BackendStatus.AVAILABLE,
                candidates,
                excluded,
                attempted,
                confirmed,
                unverified,
                failed,
                cancelled,
                timedOut,
                SystemClock.elapsedRealtime() - monoStart,
                reason,
                limitation,
                itemResults);
    }

    private String queryPidof(String validatedPkg) {
        try {
            ShellExecResult res = runShizukuCommand(new String[]{"pidof", validatedPkg});
            if (res.exitCode == 0) {
                return res.stdout.trim();
            }
            if (res.exitCode == 1) {
                return ""; // pidof returns 1 when no process matches
            }
        } catch (Exception e) {
            Log.w(TAG, "pidof query failed", e);
        }
        return null;
    }

    private static final class ShellExecResult {
        final int exitCode;
        final String stdout;

        ShellExecResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }

    private ShellExecResult runShizukuCommand(String[] cmd) throws Exception {
        IBinder binder = Shizuku.getBinder();
        if (binder == null || !binder.isBinderAlive()) {
            throw new IllegalStateException("Shizuku binder offline");
        }
        IShizukuService service = IShizukuService.Stub.asInterface(binder);
        IRemoteProcess proc = service.newProcess(cmd, null, null);
        StringBuilder out = new StringBuilder();
        try (ParcelFileDescriptor pfd = proc.getInputStream();
             BufferedReader br = new BufferedReader(
                     new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pfd), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (out.length() < 512) {
                    out.append(line).append('\n');
                }
            }
        } finally {
            try {
                ParcelFileDescriptor err = proc.getErrorStream();
                if (err != null) err.close();
            } catch (Exception ignored) {
            }
            try {
                ParcelFileDescriptor in = proc.getOutputStream();
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
        }
        int exit = proc.waitFor();
        try {
            proc.destroy();
        } catch (Exception ignored) {
        }
        return new ShellExecResult(exit, out.toString());
    }

    private static CleanupMode.CleanupResult buildStatusResult(
            long wallStart, long monoStart, CleanupMode.CleanupRequest request,
            CleanupMode.BackendStatus status, String reason, String limitation,
            CleanupMode.CleanupItemStatus itemStatus) {
        return new CleanupMode.CleanupResult(
                wallStart, request.triggerSource, request.requestedMode, CleanupMode.SHIZUKU,
                CleanupMode.ACTION_KIND_SHELL_BG_OR_FORCE_STOP, request.scope, status,
                0, 0, 0, 0, 0, 0, false, false,
                SystemClock.elapsedRealtime() - monoStart,
                reason, limitation,
                Collections.singletonList(new CleanupMode.CleanupItemResult("<shizuku>", itemStatus, status.name())));
    }
}
