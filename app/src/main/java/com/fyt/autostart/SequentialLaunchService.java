package com.fyt.autostart;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.SearchManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.KeyEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class SequentialLaunchService extends Service {
    private static final String TAG = "SequentialLaunchSvc";
    private static final String CHANNEL_ID = "fyt_autostart_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int UPDATE_NOTIFICATION_ID = 1002;
    private static final long WIFI_DEBOUNCE_MS = 2500L;

    public static final String ACTION_START_SEQUENCE = "com.fyt.autostart.ACTION_START_SEQUENCE";
    public static final String ACTION_RESUME_CHECKPOINT = "com.fyt.autostart.ACTION_RESUME_CHECKPOINT";
    public static final String ACTION_DISMISS_CHECKPOINT = "com.fyt.autostart.ACTION_DISMISS_CHECKPOINT";
    public static final String ACTION_STOP_SERVICE = "com.fyt.autostart.ACTION_STOP_SERVICE";
    public static final String ACTION_CANCEL_SEQUENCE = "com.fyt.autostart.ACTION_CANCEL_SEQUENCE";
    public static final String ACTION_TEST_CLEANUP = "com.fyt.autostart.ACTION_TEST_CLEANUP";
    public static final String ACTION_TEST_SINGLE_CARD_CLEANUP = "com.fyt.autostart.ACTION_TEST_SINGLE_CARD_CLEANUP";
    public static final String ACTION_TEST_WIFI = "com.fyt.autostart.ACTION_TEST_WIFI";
    public static final String ACTION_TEST_BT = "com.fyt.autostart.ACTION_TEST_BT";
    public static final String EXTRA_TRIGGER_SOURCE = "trigger_source";
    public static final String EXTRA_TARGET_PACKAGES = "target_packages";
    public static final String EXTRA_PARKED_CONFIRMED = "parked_confirmed";
    public static final String EXTRA_MAX_CARDS = "max_cards";

    public interface ServiceStateListener {
        void onServiceStateChanged();
    }

    private static final LaunchSequenceCoordinator sequenceCoordinator = new LaunchSequenceCoordinator();
    private static final AtomicBoolean cleanupWorkerInFlight = new AtomicBoolean(false);
    private static final AtomicLong standaloneCleanupToken = new AtomicLong(100_000L);
    private static final CopyOnWriteArrayList<ServiceStateListener> stateListeners = new CopyOnWriteArrayList<>();
    private static volatile String currentStatusText = "";

    // Isolated handlers: sequenceHandler ONLY handles launch sequence / cleanup / retry callbacks,
    // while guardHandler handles Wi-Fi / Bluetooth / OTA callbacks so cancelling a sequence never
    // accidentally cancels network/Bluetooth/OTA work.
    private Handler sequenceHandler;
    private Handler guardHandler;
    private ExecutorService workerExecutor;

    private PowerManager.WakeLock wakeLock;
    private NotificationManager notificationManager;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback wifiNetworkCallback;
    private BroadcastReceiver systemEventReceiver;

    private final Runnable wifiReconnectRunnable = () -> attemptWifiPriorityConnect(false);
    private int wifiFailoverOffset = 0;
    private boolean hasCheckedOtaThisSession = false;
    private String lastLaunchedPackage = "";
    private volatile AtomicBoolean activeCleanupCancelFlag;
    private volatile long activeCleanupSessionToken = 0L;
    private volatile LaunchSequenceCheckpoint.Checkpoint activeCheckpoint;

    public static boolean isSequenceRunning() {
        return sequenceCoordinator.isRunning();
    }

    public static boolean isCleanupRunning() {
        return cleanupWorkerInFlight.get();
    }

    public static String getCurrentStatusText() {
        return currentStatusText;
    }

    public static boolean shouldSuppressActivityAutoCountdown() {
        return sequenceCoordinator.shouldSuppressActivityAutoCountdown(SystemClock.elapsedRealtime());
    }

    public static void addStateListener(ServiceStateListener listener) {
        if (listener != null && !stateListeners.contains(listener)) {
            stateListeners.add(listener);
        }
    }

    public static void removeStateListener(ServiceStateListener listener) {
        stateListeners.remove(listener);
    }

    private void notifyStateChanged() {
        if (sequenceHandler == null) return;
        sequenceHandler.post(() -> {
            for (ServiceStateListener l : stateListeners) {
                try {
                    l.onServiceStateChanged();
                } catch (Exception ignored) {
                }
            }
        });
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sequenceHandler = new Handler(Looper.getMainLooper());
        guardHandler = new Handler(Looper.getMainLooper());
        workerExecutor = Executors.newSingleThreadExecutor();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務運行中"));
        registerNetworkAndBluetoothMonitors();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務待命中"));

        if (intent != null && ACTION_STOP_SERVICE.equals(intent.getAction())) {
            cancelPendingSequence("user_stop_service");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && ACTION_CANCEL_SEQUENCE.equals(intent.getAction())) {
            cancelPendingSequence("user_cancel_sequence");
            updateNotification("已取消目前序列／清理作業（保活服務待命中）");
            notifyStateChanged();
            return START_STICKY;
        }

        if (intent != null && ACTION_TEST_CLEANUP.equals(intent.getAction())) {
            boolean parkedConfirmed = intent.getBooleanExtra(EXTRA_PARKED_CONFIRMED, false);
            runStandaloneCleanupTest(java.util.Collections.emptySet(), parkedConfirmed, 18, false);
            return START_STICKY;
        }

        if (intent != null && ACTION_TEST_SINGLE_CARD_CLEANUP.equals(intent.getAction())) {
            java.util.ArrayList<String> targetList = intent.getStringArrayListExtra(EXTRA_TARGET_PACKAGES);
            Set<String> targets = new java.util.LinkedHashSet<>();
            if (targetList != null) {
                for (String p : targetList) {
                    if (p != null && !p.trim().isEmpty()) targets.add(p.trim());
                }
            }
            boolean parkedConfirmed = intent.getBooleanExtra(EXTRA_PARKED_CONFIRMED, false);
            int maxCards = Math.max(1, Math.min(2, intent.getIntExtra(EXTRA_MAX_CARDS, 1)));
            runStandaloneCleanupTest(targets, parkedConfirmed, maxCards, true);
            return START_STICKY;
        }

        if (intent != null && ACTION_TEST_WIFI.equals(intent.getAction())) {
            wifiFailoverOffset = 0;
            attemptWifiPriorityConnect(true);
            return START_STICKY;
        }

        if (intent != null && ACTION_TEST_BT.equals(intent.getAction())) {
            attemptBluetoothReconnect();
            return START_STICKY;
        }

        if (intent != null && ACTION_RESUME_CHECKPOINT.equals(intent.getAction())) {
            handleExplicitCheckpointResume();
            return START_STICKY;
        }

        if (intent != null && ACTION_DISMISS_CHECKPOINT.equals(intent.getAction())) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
            recordDiagnostic("user", "CHECKPOINT_DISMISSED", "", 0, "CLEARED", "dismissed_by_user");
            notifyStateChanged();
            return START_STICKY;
        }

        if (intent != null && ACTION_START_SEQUENCE.equals(intent.getAction())) {
            String source = LaunchSequenceCoordinator.normalizeSource(
                    intent.getStringExtra(EXTRA_TRIGGER_SOURCE));
            Log.i(TAG, "Received start sequence request from source: " + source);
            handleSequenceStartRequest(source);

            if (LaunchSequenceCoordinator.isBootLikeSource(source)) {
                if (PrefsManager.isWifiGuardEnabled(this) && PrefsManager.isWifiBootConnectEnabled(this)) {
                    scheduleWifiReconnectDebounced();
                }
                if (PrefsManager.isBluetoothAutoReconnectEnabled(this)) {
                    guardHandler.postDelayed(this::attemptBluetoothReconnect, 3000L);
                }
            }
        } else {
            // START_STICKY recreation (intent == null): NEVER auto-clean or replay ambiguous side effects.
            // If an active checkpoint from an earlier PID exists, transition it safely to INTERRUPTED_UNKNOWN
            // so the user can decide whether to resume remaining items.
            inspectCheckpointOnStickyRestart();
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_SERVICE_RESTART,
                    "SERVICE_RESTART", "", 0, "IGNORED_NO_CLEANUP", "start_sticky_recreated");
            updateNotification("FYT 開機保活服務已自動重建並維持運行");
        }

        return START_STICKY;
    }

    // region Standalone Manual Cleanup Test

    private void runStandaloneCleanupTest(
            final Set<String> explicitTargets,
            final boolean parkedSafetyConfirmed,
            final int maxCardsPerSession,
            final boolean forceRecentsA11yMode) {
        if (sequenceCoordinator.isRunning() || cleanupWorkerInFlight.get()) {
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                    "CLEANUP_TEST_SKIP", "", 0, "BUSY", "sequence_or_cleanup_already_running");
            updateNotification("目前已有序列或清理作業執行中");
            notifyStateChanged();
            return;
        }

        final long token = standaloneCleanupToken.incrementAndGet();
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeCleanupCancelFlag = cancelFlag;
        activeCleanupSessionToken = token;
        cleanupWorkerInFlight.set(true);

        final List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        final String mode = forceRecentsA11yMode
                ? CleanupMode.RECENTS_A11Y
                : PrefsManager.getPreLaunchCleanupMode(this);
        final String scope = PrefsManager.getPreLaunchCleanupScope(this);
        final Set<String> excluded = PrefsManager.getCleanupExcludedPackages(this);
        final boolean forceStopEnabled = PrefsManager.isShizukuForceStopEnabled(this);
        final Set<String> forceStopConsented = PrefsManager.getShizukuForceStopConsentedPackages(this);
        final long deadline = SystemClock.elapsedRealtime() + LaunchSequenceCoordinator.CLEANUP_HARD_TIMEOUT_MS;

        acquireWakeLock(LaunchSequenceCoordinator.MIN_WAKELOCK_MS);
        updateNotification(forceRecentsA11yMode ? "正在執行停車逐卡無障礙試驗..." : "正在執行手動清理測試...");
        notifyStateChanged();

        final Runnable timeoutGuard = () -> {
            if (activeCleanupSessionToken == token && cleanupWorkerInFlight.get()) {
                cancelFlag.set(true);
                RecentsCleanupAccessibilityService.cancelActiveSession(
                        token, RecentsAccessibilityGateway.CancelReason.TIMEOUT);
                recordDiagnostic(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                        "CLEANUP_TEST", "", 0, "TIMEOUT", "hard_timeout_10s");
                notifyStateChanged();
            }
        };
        sequenceHandler.postDelayed(timeoutGuard, LaunchSequenceCoordinator.CLEANUP_HARD_TIMEOUT_MS);

        try {
            workerExecutor.execute(() -> {
                CleanupMode.CleanupResult result = null;
                try {
                    CleanupMode.CleanupRequest req = new CleanupMode.CleanupRequest(
                            token,
                            LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                            mode,
                            scope,
                            queue,
                            excluded,
                            forceStopEnabled,
                            forceStopConsented,
                            cancelFlag,
                            deadline,
                            explicitTargets,
                            parkedSafetyConfirmed,
                            maxCardsPerSession);
                    result = CleanupEngine.execute(getApplicationContext(), req);
                } finally {
                    cleanupWorkerInFlight.set(false);
                    final CleanupMode.CleanupResult finalRes = result;
                    sequenceHandler.post(() -> {
                        sequenceHandler.removeCallbacks(timeoutGuard);
                        if (!sequenceCoordinator.isRunning()) {
                            releaseWakeLock();
                        }
                        if (finalRes != null) {
                            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                                    "CLEANUP_TEST", "", 0, finalRes.backendStatus.name(),
                                    finalRes.toCompactSummary());
                            updateNotification("清理測試完成：" + finalRes.summaryReason);
                        } else {
                            updateNotification("清理測試已結束");
                        }
                        notifyStateChanged();
                    });
                }
            });
        } catch (Exception e) {
            cleanupWorkerInFlight.set(false);
            sequenceHandler.removeCallbacks(timeoutGuard);
            releaseWakeLock();
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                    "CLEANUP_TEST", "", 0, "FAILED", e.getClass().getSimpleName());
            notifyStateChanged();
        }
    }

    // endregion

    // region Sequential Launcher

    private void handleSequenceStartRequest(String source) {
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        if (queue.isEmpty()) {
            recordDiagnostic(source, "SEQUENCE_SKIP", "", 0, "EMPTY_QUEUE", "no_items");
            updateNotification("啟動清單為空，保活服務待命中");
            notifyStateChanged();
            return;
        }

        if (cleanupWorkerInFlight.get()) {
            // Do not start a conflicting sequence while an older cleanup worker has not yet exited
            recordDiagnostic(source, "SEQUENCE_BLOCKED", "", 0, "CLEANUP_STILL_IN_FLIGHT",
                    "refused_to_overlap_inflight_cleanup");
            updateNotification("前次清理尚未結束，為避免誤殺已略過本次觸發");
            notifyStateChanged();
            return;
        }

        LaunchSequenceCoordinator.TriggerDecision decision =
                sequenceCoordinator.requestStart(source, SystemClock.elapsedRealtime());

        if (!decision.shouldStart) {
            Log.i(TAG, "Sequence trigger deduplicated/ignored: src=" + source + ", reason=" + decision.reason);
            recordDiagnostic(source, "SEQUENCE_DEDUPED", "", 0, "SKIPPED", decision.reason);
            return;
        }

        final long gen = decision.generation;
        clearSequenceCallbacksOnly();
        lastLaunchedPackage = "";

        final boolean cleanupEnabled = PrefsManager.isPreLaunchCleanupEnabled(this);
        final String cleanupMode = PrefsManager.getPreLaunchCleanupMode(this);
        final String cleanupScope = PrefsManager.getPreLaunchCleanupScope(this);
        final int cleanupWaitSec = PrefsManager.getPreLaunchCleanupWaitSeconds(this);
        final boolean autoRetryEnabled = PrefsManager.isAutoRetryFailedLaunchEnabled(this);
        final boolean returnHomeEnabled = PrefsManager.isReturnHomeEnabled(this);

        long wakeLockMs = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                queue, cleanupEnabled, cleanupWaitSec, autoRetryEnabled, returnHomeEnabled);
        acquireWakeLock(wakeLockMs);

        long nowWall = System.currentTimeMillis();
        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-" + gen + "-" + nowWall,
                source,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                LaunchSequenceCheckpoint.computeQueueFingerprint(queue),
                queue.size(),
                LaunchSequenceCheckpoint.State.PREPARED,
                0, 0,
                false, "", "",
                LaunchSequenceCheckpoint.currentPid(),
                nowWall, nowWall,
                nowWall + Math.max(wakeLockMs + 120_000L, 300_000L),
                false, false,
                "sequence_prepared");
        persistCheckpoint(cp);

        recordDiagnostic(source, "SEQUENCE_START", "", 0, "ACCEPTED",
                "gen=" + gen + ",items=" + queue.size()
                        + ",cleanup=" + cleanupEnabled
                        + ",mode=" + cleanupMode
                        + ",retry=" + autoRetryEnabled
                        + ",wakelockMs=" + wakeLockMs);
        notifyStateChanged();

        if (cleanupEnabled) {
            runPreLaunchCleanupThenStart(gen, source, queue, cleanupMode, cleanupScope, cleanupWaitSec,
                    autoRetryEnabled, returnHomeEnabled);
        } else {
            scheduleNext(gen, source, queue, 0, autoRetryEnabled, returnHomeEnabled);
        }
    }

    private void handleExplicitCheckpointResume() {
        if (sequenceCoordinator.isRunning() || cleanupWorkerInFlight.get()) {
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                    "CHECKPOINT_RESUME", "", 0, "BUSY", "sequence_or_cleanup_running");
            return;
        }
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        LaunchSequenceCheckpoint.Checkpoint saved = LaunchSequenceCheckpoint.load(this);
        LaunchSequenceCheckpoint.RecoveryDecision rec = LaunchSequenceCheckpoint.evaluateRecovery(
                saved,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                LaunchSequenceCheckpoint.computeQueueFingerprint(queue),
                System.currentTimeMillis(),
                LaunchSequenceCheckpoint.currentPid(),
                false,
                true);

        if (rec.action != LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                    "CHECKPOINT_RESUME", "", 0, "DISCARDED", rec.reason);
            updateNotification("原中斷紀錄已過期或無剩餘項目");
            notifyStateChanged();
            return;
        }

        LaunchSequenceCoordinator.TriggerDecision decision =
                sequenceCoordinator.requestStart(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                        SystemClock.elapsedRealtime());
        if (!decision.shouldStart) {
            return;
        }
        final long gen = decision.generation;
        clearSequenceCallbacksOnly();
        lastLaunchedPackage = "";

        boolean autoRetryEnabled = PrefsManager.isAutoRetryFailedLaunchEnabled(this);
        boolean returnHomeEnabled = PrefsManager.isReturnHomeEnabled(this);
        long wakeLockMs = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                queue, false, 0, autoRetryEnabled, returnHomeEnabled);
        acquireWakeLock(wakeLockMs);

        long nowWall = System.currentTimeMillis();
        LaunchSequenceCheckpoint.Checkpoint resumed = new LaunchSequenceCheckpoint.Checkpoint(
                saved.sessionId,
                LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                saved.queueFingerprint,
                queue.size(),
                LaunchSequenceCheckpoint.State.WAITING,
                rec.resumeFromIndex,
                rec.resumeFromIndex,
                saved.cleanupAttempted,
                saved.cleanupBackend,
                saved.cleanupOutcome,
                LaunchSequenceCheckpoint.currentPid(),
                saved.createdWallTimeMs,
                nowWall,
                nowWall + Math.max(wakeLockMs + 60_000L, 180_000L),
                false, false,
                rec.reason);
        persistCheckpoint(resumed);

        recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                "CHECKPOINT_RESUME", "", 0, "ACCEPTED",
                "gen=" + gen + ",resumeFrom=" + rec.resumeFromIndex + ",skip_cleanup=true");
        notifyStateChanged();
        scheduleNext(gen, LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                queue, rec.resumeFromIndex, autoRetryEnabled, returnHomeEnabled);
    }

    private void inspectCheckpointOnStickyRestart() {
        LaunchSequenceCheckpoint.Checkpoint saved = LaunchSequenceCheckpoint.load(this);
        if (saved == null || saved.isTerminal()) return;
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        LaunchSequenceCheckpoint.RecoveryDecision rec = LaunchSequenceCheckpoint.evaluateRecovery(
                saved,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                LaunchSequenceCheckpoint.computeQueueFingerprint(queue),
                System.currentTimeMillis(),
                LaunchSequenceCheckpoint.currentPid(),
                sequenceCoordinator.isRunning(),
                false);
        if (rec.action == LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
        } else if (rec.action == LaunchSequenceCheckpoint.RecoveryAction.WAIT_USER_CONFIRMATION
                && saved.state != LaunchSequenceCheckpoint.State.INTERRUPTED_UNKNOWN) {
            LaunchSequenceCheckpoint.Checkpoint marked = saved.withTransition(
                    LaunchSequenceCheckpoint.State.INTERRUPTED_UNKNOWN,
                    saved.currentIndex, saved.completedCount,
                    saved.cleanupAttempted, saved.cleanupBackend, saved.cleanupOutcome,
                    false, saved.interruptedNonIdempotent,
                    "marked_interrupted_on_sticky_restart:" + rec.reason,
                    System.currentTimeMillis());
            persistCheckpoint(marked);
        }
    }

    private void persistCheckpoint(LaunchSequenceCheckpoint.Checkpoint cp) {
        activeCheckpoint = cp;
        LaunchSequenceCheckpoint.saveSync(this, cp);
    }

    private void runPreLaunchCleanupThenStart(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final String cleanupMode,
            final String cleanupScope,
            final int cleanupWaitSec,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        if (!sequenceCoordinator.isActiveGeneration(gen)) {
            return;
        }

        updateNotification("啟動前清除後台執行中...");
        if (activeCheckpoint != null) {
            persistCheckpoint(activeCheckpoint.withTransition(
                    LaunchSequenceCheckpoint.State.CLEANUP_IN_PROGRESS,
                    0, 0, true, cleanupMode, "IN_PROGRESS",
                    false, true, "cleanup_started", System.currentTimeMillis()));
        }
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeCleanupCancelFlag = cancelFlag;
        activeCleanupSessionToken = gen;
        cleanupWorkerInFlight.set(true);
        notifyStateChanged();

        final AtomicBoolean handedOff = new AtomicBoolean(false);
        final Set<String> userExcluded = PrefsManager.getCleanupExcludedPackages(this);
        final boolean forceStopEnabled = PrefsManager.isShizukuForceStopEnabled(this);
        final Set<String> forceStopConsented = PrefsManager.getShizukuForceStopConsentedPackages(this);
        final long deadline = SystemClock.elapsedRealtime() + LaunchSequenceCoordinator.CLEANUP_HARD_TIMEOUT_MS;

        final Runnable timeoutRunnable = () -> {
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            if (handedOff.compareAndSet(false, true)) {
                cancelFlag.set(true);
                RecentsCleanupAccessibilityService.cancelActiveSession(
                        gen, RecentsAccessibilityGateway.CancelReason.TIMEOUT);
                Log.w(TAG, "Pre-launch cleanup timed out; verifying worker stopped before launch.");
                recordDiagnostic(source, "CLEANUP_RESULT", "", 0, "TIMED_OUT",
                        "hard_timeout_" + LaunchSequenceCoordinator.CLEANUP_HARD_TIMEOUT_MS + "ms");

                // Grace check: wait briefly for worker to exit on cancelFlag so late cleanup can never kill newly launched apps
                sequenceHandler.postDelayed(() -> {
                    if (!sequenceCoordinator.isActiveGeneration(gen)) return;
                    if (cleanupWorkerInFlight.get()) {
                        recordDiagnostic(source, "CLEANUP_TIMEOUT_GUARD", "", 0, "ABORTED_UNSAFE_OVERLAP",
                                "cleanup_worker_still_active_after_timeout");
                        if (activeCheckpoint != null) {
                            persistCheckpoint(activeCheckpoint.withTransition(
                                    LaunchSequenceCheckpoint.State.CLEANUP_ABORTED,
                                    0, 0, true, cleanupMode, "TIMEOUT_IN_FLIGHT_UNCERTAIN",
                                    false, true, "cleanup_timeout_worker_still_in_flight",
                                    System.currentTimeMillis()));
                        }
                        finishSequenceWithStatus(gen, source, "清理逾時且背景工作未結束，已安全中止並保留檢查點供您決定");
                    } else {
                        schedulePostCleanupWait(gen, source, queue, cleanupWaitSec, autoRetryEnabled, returnHomeEnabled);
                    }
                }, 600L);
            }
        };
        sequenceHandler.postDelayed(timeoutRunnable, LaunchSequenceCoordinator.CLEANUP_HARD_TIMEOUT_MS);

        try {
            workerExecutor.execute(() -> {
                CleanupMode.CleanupResult result = null;
                try {
                    CleanupMode.CleanupRequest req = new CleanupMode.CleanupRequest(
                            gen,
                            source,
                            cleanupMode,
                            cleanupScope,
                            queue,
                            userExcluded,
                            forceStopEnabled,
                            forceStopConsented,
                            cancelFlag,
                            deadline);
                    result = CleanupEngine.execute(getApplicationContext(), req);
                } finally {
                    cleanupWorkerInFlight.set(false);
                    final CleanupMode.CleanupResult finalResult = result;
                    sequenceHandler.post(() -> {
                        sequenceHandler.removeCallbacks(timeoutRunnable);
                        notifyStateChanged();
                        if (!sequenceCoordinator.isActiveGeneration(gen)) {
                            return;
                        }
                        if (handedOff.compareAndSet(false, true)) {
                            if (finalResult != null) {
                                String outcome = finalResult.cancelled ? "CANCELLED"
                                        : finalResult.backendStatus.name();
                                recordDiagnostic(source, "CLEANUP_RESULT", "", 0, outcome,
                                        finalResult.toCompactSummary());
                                if (activeCheckpoint != null) {
                                    boolean inFlightDisconnect =
                                            finalResult.backendStatus == CleanupMode.BackendStatus.BACKEND_OFFLINE
                                                    && finalResult.attemptedCount > 0;
                                    LaunchSequenceCheckpoint.State cpState = (finalResult.cancelled || inFlightDisconnect)
                                            ? LaunchSequenceCheckpoint.State.CLEANUP_ABORTED
                                            : (finalResult.confirmedCount > 0
                                            ? LaunchSequenceCheckpoint.State.CLEANUP_VERIFIED
                                            : LaunchSequenceCheckpoint.State.CLEANUP_UNVERIFIED);
                                    persistCheckpoint(activeCheckpoint.withTransition(
                                            cpState, 0, 0, true,
                                            finalResult.actualBackend, outcome,
                                            false, inFlightDisconnect,
                                            finalResult.summaryReason, System.currentTimeMillis()));
                                    if (inFlightDisconnect) {
                                        // Action was already dispatched when A11y disconnected -> isolate & pause for user!
                                        finishSequenceWithStatus(gen, source,
                                                "清理中途服務斷線且外部動作結果未知，已安全暫停並保留恢復卡片供您決定");
                                        return;
                                    }
                                }
                                // If no backend could execute (e.g. disabled/disconnected before dispatch, or car boot safety guard),
                                // skip post-cleanup delay and continue launch sequence cleanly ONCE.
                                if (finalResult.actualBackend.isEmpty() || finalResult.attemptedCount == 0) {
                                    updateNotification(finalResult.summaryReason + "，繼續啟動序列...");
                                    scheduleNext(gen, source, queue, 0, autoRetryEnabled, returnHomeEnabled);
                                    return;
                                }
                            }
                            schedulePostCleanupWait(gen, source, queue, cleanupWaitSec,
                                    autoRetryEnabled, returnHomeEnabled);
                        }
                    });
                }
            });
        } catch (Exception e) {
            cleanupWorkerInFlight.set(false);
            sequenceHandler.removeCallbacks(timeoutRunnable);
            Log.e(TAG, "Failed to submit pre-launch cleanup task", e);
            recordDiagnostic(source, "CLEANUP_RESULT", "", 0, "FAILED", e.getClass().getSimpleName());
            if (handedOff.compareAndSet(false, true) && sequenceCoordinator.isActiveGeneration(gen)) {
                scheduleNext(gen, source, queue, 0, autoRetryEnabled, returnHomeEnabled);
            }
        }
    }

    private void schedulePostCleanupWait(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int cleanupWaitSec,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        if (!sequenceCoordinator.isActiveGeneration(gen)) {
            return;
        }
        int safeWaitSec = BackgroundCleanupPolicy.normalizeWaitSeconds(cleanupWaitSec);
        updateNotification("後台清理已完成階段作業，等待 " + safeWaitSec + " 秒後啟動序列...");
        sequenceHandler.postDelayed(() -> {
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            scheduleNext(gen, source, queue, 0, autoRetryEnabled, returnHomeEnabled);
        }, safeWaitSec * 1000L);
    }

    private void scheduleNext(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int index,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        if (!sequenceCoordinator.isActiveGeneration(gen)) {
            return;
        }

        if (index >= queue.size()) {
            if (returnHomeEnabled) {
                updateNotification("序列啟動完畢，即將返回車機桌面...");
                sequenceHandler.postDelayed(() -> {
                    if (!sequenceCoordinator.isActiveGeneration(gen)) {
                        return;
                    }
                    try {
                        returnToHome();
                    } finally {
                        finishSequence(gen, source);
                    }
                }, LaunchSequenceCoordinator.RETURN_HOME_DELAY_MS);
            } else {
                finishSequence(gen, source);
            }
            return;
        }

        final LaunchItem item = queue.get(index);
        if (activeCheckpoint != null) {
            persistCheckpoint(activeCheckpoint.withTransition(
                    LaunchSequenceCheckpoint.State.WAITING,
                    index, index,
                    activeCheckpoint.cleanupAttempted, activeCheckpoint.cleanupBackend,
                    activeCheckpoint.cleanupOutcome,
                    false, false, "waiting_item_" + index, System.currentTimeMillis()));
        }
        long delayMs = Math.max(0, item.getDelaySeconds()) * 1000L;
        String waitMsg = String.format(Locale.TRADITIONAL_CHINESE, "等待 %d 秒後執行：%s (%d/%d)",
                item.getDelaySeconds(), item.getDisplayTitle(), index + 1, queue.size());
        updateNotification(waitMsg);

        sequenceHandler.postDelayed(() -> {
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            try {
                if (activeCheckpoint != null) {
                    persistCheckpoint(activeCheckpoint.withTransition(
                            LaunchSequenceCheckpoint.State.LAUNCH_ITEM,
                            index, index,
                            activeCheckpoint.cleanupAttempted, activeCheckpoint.cleanupBackend,
                            activeCheckpoint.cleanupOutcome,
                            false, LaunchSequenceCheckpoint.isNonIdempotentItem(item),
                            "launching_item_" + index, System.currentTimeMillis()));
                }
                updateNotification(String.format(Locale.TRADITIONAL_CHINESE, "正在執行：%s (%d/%d)",
                        item.getDisplayTitle(), index + 1, queue.size()));
                executeItemAndAdvance(gen, source, queue, index, item, autoRetryEnabled, returnHomeEnabled);
            } catch (Exception e) {
                Log.e(TAG, "Unexpected exception executing queue item at index " + index, e);
                recordDiagnostic(source, "ITEM_EXCEPTION", item.getPackageName(), 1,
                        "FAILED", e.getClass().getSimpleName());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
            }
        }, delayMs);
    }

    private void executeItemAndAdvance(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int index,
            final LaunchItem item,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        switch (item.getType()) {
            case LaunchItem.TYPE_VOLUME:
                applyMediaVolume(item.getVolumePercent());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                break;
            case LaunchItem.TYPE_MEDIA_KEY: {
                String targetPkg = item.getTargetPackage();
                if (LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS.equals(targetPkg)) {
                    targetPkg = lastLaunchedPackage;
                }
                sendMediaKey(item.getMediaAction(), targetPkg);
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                break;
            }
            case LaunchItem.TYPE_PLAYLIST_SEARCH:
                launchPlaylistSearch(item.getSearchQuery(), item.getTargetPackage());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                break;
            case LaunchItem.TYPE_APP:
            default:
                lastLaunchedPackage = item.getPackageName();
                launchAppWithReliability(gen, source, queue, index, item, 1,
                        autoRetryEnabled, returnHomeEnabled);
                break;
        }
    }

    private void launchAppWithReliability(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int index,
            final LaunchItem item,
            final int attempt,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        if (!sequenceCoordinator.isActiveGeneration(gen)) {
            return;
        }

        final String pkg = item.getPackageName();
        final String modeTag = item.isRecreateTask() ? "recreate_task" : "normal";
        final AppLaunchReliabilityHelper.DispatchResult dispatch = dispatchTargetApp(item);

        if (!dispatch.intentSent) {
            AppLaunchReliabilityHelper.LaunchOutcome outcome =
                    AppLaunchReliabilityHelper.LaunchOutcome.LAUNCH_FAILED;
            recordDiagnostic(source, "APP_LAUNCH", pkg, attempt, outcome.name(),
                    "mode=" + modeTag + ",signal=" + dispatch.failureSignal + "," + dispatch.detail);

            if (AppLaunchReliabilityHelper.shouldAutoRetry(
                    autoRetryEnabled, attempt, outcome, dispatch.failureSignal)) {
                scheduleAppRetry(gen, source, queue, index, item, attempt + 1,
                        autoRetryEnabled, returnHomeEnabled);
            } else {
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
            }
            return;
        }

        if (!AppLaunchReliabilityHelper.hasUsageStatsPermission(this)) {
            recordDiagnostic(source, "APP_LAUNCH", pkg, attempt,
                    AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED.name(),
                    "mode=" + modeTag + ",usage_access=denied");
            scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
            return;
        }

        sequenceHandler.postDelayed(() -> {
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            try {
                workerExecutor.execute(() -> {
                    Boolean observed = AppLaunchReliabilityHelper.verifyForegroundViaUsageStats(
                            getApplicationContext(), pkg, dispatch.dispatchWallTimeMs);

                    sequenceHandler.post(() -> {
                        if (!sequenceCoordinator.isActiveGeneration(gen)) {
                            recordDiagnostic(source, "APP_LAUNCH", pkg, attempt,
                                    AppLaunchReliabilityHelper.LaunchOutcome.CANCELLED.name(),
                                    "cancelled_during_verify");
                            return;
                        }

                        if (observed == null) {
                            recordDiagnostic(source, "APP_LAUNCH", pkg, attempt,
                                    AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED.name(),
                                    "mode=" + modeTag + ",usage_stats=unavailable");
                            scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                            return;
                        }

                        AppLaunchReliabilityHelper.LaunchOutcome outcome =
                                AppLaunchReliabilityHelper.resolveVerificationOutcome(true, observed);
                        AppLaunchReliabilityHelper.FailureSignal signal = observed
                                ? AppLaunchReliabilityHelper.FailureSignal.NONE
                                : AppLaunchReliabilityHelper.FailureSignal.NOT_OBSERVED_IN_FOREGROUND;

                        recordDiagnostic(source, "APP_LAUNCH", pkg, attempt, outcome.name(),
                                "mode=" + modeTag + ",usage_access=granted");

                        if (AppLaunchReliabilityHelper.shouldAutoRetry(
                                autoRetryEnabled, attempt, outcome, signal)) {
                            scheduleAppRetry(gen, source, queue, index, item, attempt + 1,
                                    autoRetryEnabled, returnHomeEnabled);
                        } else {
                            scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                        }
                    });
                });
            } catch (Exception e) {
                Log.w(TAG, "Failed to run foreground verification worker", e);
                recordDiagnostic(source, "APP_LAUNCH", pkg, attempt,
                        AppLaunchReliabilityHelper.LaunchOutcome.INTENT_SENT_UNVERIFIED.name(),
                        "mode=" + modeTag + ",verify_worker_err=" + e.getClass().getSimpleName());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
            }
        }, LaunchSequenceCoordinator.VERIFY_WINDOW_MS);
    }

    private void scheduleAppRetry(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int index,
            final LaunchItem item,
            final int nextAttempt,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        updateNotification("偵測到啟動失敗，等待重試 (" + nextAttempt + "/"
                + AppLaunchReliabilityHelper.MAX_ATTEMPTS_WITH_RETRY + ")：" + item.getDisplayTitle());
        sequenceHandler.postDelayed(() -> {
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            launchAppWithReliability(gen, source, queue, index, item, nextAttempt,
                    autoRetryEnabled, returnHomeEnabled);
        }, LaunchSequenceCoordinator.RETRY_COOLDOWN_MS);
    }

    private AppLaunchReliabilityHelper.DispatchResult dispatchTargetApp(LaunchItem item) {
        String packageName = item.getPackageName();
        long wallNow = System.currentTimeMillis();
        try {
            PackageManager pm = getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(packageName);
            if (launchIntent == null) {
                Log.w(TAG, "No launch intent found for: " + packageName);
                return new AppLaunchReliabilityHelper.DispatchResult(
                        false,
                        AppLaunchReliabilityHelper.FailureSignal.NO_LAUNCH_INTENT,
                        "no_launch_intent",
                        wallNow);
            }
            launchIntent.addFlags(AppLaunchReliabilityHelper.buildLaunchIntentFlags(item.isRecreateTask()));
            startActivity(launchIntent);
            Log.i(TAG, "Dispatched launch intent for package: " + packageName
                    + " (recreateTask=" + item.isRecreateTask() + ")");
            return new AppLaunchReliabilityHelper.DispatchResult(
                    true,
                    AppLaunchReliabilityHelper.FailureSignal.NONE,
                    "intent_dispatched",
                    wallNow);
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch package: " + packageName, e);
            return new AppLaunchReliabilityHelper.DispatchResult(
                    false,
                    AppLaunchReliabilityHelper.FailureSignal.START_ACTIVITY_EXCEPTION,
                    e.getClass().getSimpleName(),
                    wallNow);
        }
    }

    private void applyMediaVolume(int percent) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int target = Math.round(max * (Math.max(0, Math.min(100, percent)) / 100.0f));
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                Log.i(TAG, "Set media volume to " + percent + "% (" + target + "/" + max + ")");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to set media volume", e);
        }
    }

    private void sendMediaKey(String mediaAction, String targetPackage) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int keyCode;
            switch (mediaAction) {
                case LaunchItem.MEDIA_PAUSE:
                    keyCode = KeyEvent.KEYCODE_MEDIA_PAUSE;
                    break;
                case LaunchItem.MEDIA_NEXT:
                    keyCode = KeyEvent.KEYCODE_MEDIA_NEXT;
                    break;
                case LaunchItem.MEDIA_PREVIOUS:
                    keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                    break;
                case LaunchItem.MEDIA_PLAY:
                default:
                    keyCode = KeyEvent.KEYCODE_MEDIA_PLAY;
                    break;
            }
            long now = SystemClock.uptimeMillis();
            KeyEvent downEvent = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            KeyEvent upEvent = new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0);

            if (targetPackage != null && !targetPackage.trim().isEmpty()) {
                String pkg = targetPackage.trim();
                Intent downIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
                downIntent.putExtra(Intent.EXTRA_KEY_EVENT, downEvent);
                downIntent.setPackage(pkg);
                sendBroadcast(downIntent);

                Intent upIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
                upIntent.putExtra(Intent.EXTRA_KEY_EVENT, upEvent);
                upIntent.setPackage(pkg);
                sendBroadcast(upIntent);
                Log.i(TAG, "Sent targeted ACTION_MEDIA_BUTTON (" + mediaAction + ") to " + pkg);
            }

            if (am != null) {
                am.dispatchMediaKeyEvent(downEvent);
                am.dispatchMediaKeyEvent(upEvent);
                Log.i(TAG, "Dispatched media key: " + mediaAction + " (keyCode=" + keyCode + ")");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to dispatch media key: " + mediaAction, e);
        }
    }

    private void launchPlaylistSearch(String query, String targetPackage) {
        try {
            Intent intent = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
            intent.putExtra(SearchManager.QUERY, query);
            intent.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (targetPackage != null && !targetPackage.trim().isEmpty()) {
                intent.setPackage(targetPackage.trim());
            }
            startActivity(intent);
            Log.i(TAG, "Launched playlist search for pkg=" + targetPackage);
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch playlist search", e);
        }
    }

    private void returnToHome() {
        try {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(homeIntent);
            Log.i(TAG, "Returned to HOME launcher.");
        } catch (Exception e) {
            Log.e(TAG, "Failed to return to HOME", e);
        }
    }

    private void finishSequence(long gen, String source) {
        finishSequenceWithStatus(gen, source, "序列啟動完成（FYT 防殺保活運行中）");
    }

    private void finishSequenceWithStatus(long gen, String source, String notifText) {
        if (sequenceCoordinator.finishSequence(gen)) {
            if (activeCheckpoint != null) {
                persistCheckpoint(activeCheckpoint.withTransition(
                        LaunchSequenceCheckpoint.State.COMPLETED,
                        activeCheckpoint.queueSize, activeCheckpoint.queueSize,
                        activeCheckpoint.cleanupAttempted, activeCheckpoint.cleanupBackend,
                        activeCheckpoint.cleanupOutcome,
                        false, false, "completed", System.currentTimeMillis()));
                activeCheckpoint = null;
            }
            releaseWakeLock();
            recordDiagnostic(source, "SEQUENCE_FINISH", "", 0, "COMPLETED", "gen=" + gen);
            updateNotification(notifText);
            notifyStateChanged();
        }
    }

    private void clearSequenceCallbacksOnly() {
        if (activeCleanupCancelFlag != null) {
            activeCleanupCancelFlag.set(true);
            activeCleanupCancelFlag = null;
        }
        if (activeCleanupSessionToken != 0L) {
            RecentsCleanupAccessibilityService.cancelActiveSession(activeCleanupSessionToken);
            activeCleanupSessionToken = 0L;
        }
        if (sequenceHandler != null) {
            sequenceHandler.removeCallbacksAndMessages(null);
        }
    }

    private void cancelPendingSequence(String reason) {
        boolean wasRunning = sequenceCoordinator.isRunning() || cleanupWorkerInFlight.get();
        sequenceCoordinator.cancelActiveSequence();
        clearSequenceCallbacksOnly();
        if (wasRunning && activeCheckpoint != null) {
            persistCheckpoint(activeCheckpoint.withTransition(
                    LaunchSequenceCheckpoint.State.CANCELLED,
                    activeCheckpoint.currentIndex, activeCheckpoint.completedCount,
                    activeCheckpoint.cleanupAttempted, activeCheckpoint.cleanupBackend,
                    activeCheckpoint.cleanupOutcome,
                    true, false, reason, System.currentTimeMillis()));
            activeCheckpoint = null;
        }
        releaseWakeLock();
        if (wasRunning) {
            recordDiagnostic("system", "SEQUENCE_CANCEL", "", 0, "CANCELLED", reason);
        }
        notifyStateChanged();
    }

    private void recordDiagnostic(String source, String eventType, String pkg,
                                  int attempt, String outcome, String detail) {
        String line = AppLaunchReliabilityHelper.formatDiagnosticLine(
                System.currentTimeMillis(), source, eventType, pkg, attempt, outcome, detail);
        Log.i(TAG, line);
        PrefsManager.appendDiagnosticLog(this, line);
    }

    // endregion

    // region Wi-Fi Priority Guard & Bluetooth Auto-Reconnect & OTA Check

    private void registerNetworkAndBluetoothMonitors() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager != null) {
            NetworkRequest wifiRequest = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            wifiNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    wifiFailoverOffset = 0;
                    if (!hasCheckedOtaThisSession && PrefsManager.isAutoCheckUpdateEnabled(SequentialLaunchService.this)) {
                        hasCheckedOtaThisSession = true;
                        guardHandler.postDelayed(() -> runSilentOtaCheck(), 10_000L);
                    }
                }

                @Override
                public void onLost(@NonNull Network network) {
                    if (PrefsManager.isWifiGuardEnabled(SequentialLaunchService.this)) {
                        wifiFailoverOffset++;
                        scheduleWifiReconnectDebounced();
                    }
                }
            };
            try {
                connectivityManager.registerNetworkCallback(wifiRequest, wifiNetworkCallback);
            } catch (Exception e) {
                Log.w(TAG, "Failed to register NetworkCallback", e);
            }
        }

        systemEventReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String action = intent.getAction();
                if (WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(action)) {
                    if (!PrefsManager.isWifiGuardEnabled(context)) return;
                    NetworkInfo info = intent.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO);
                    if (info != null && info.getDetailedState() == NetworkInfo.DetailedState.DISCONNECTED) {
                        scheduleWifiReconnectDebounced();
                    }
                } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                    if (!PrefsManager.isBluetoothAutoReconnectEnabled(context)) return;
                    BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    String targetAddr = PrefsManager.getBluetoothTargetAddress(context);
                    if (device != null && !targetAddr.isEmpty() && targetAddr.equalsIgnoreCase(device.getAddress())) {
                        guardHandler.postDelayed(() -> attemptBluetoothReconnect(), 2500L);
                    }
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        registerReceiver(systemEventReceiver, filter);
    }

    private void scheduleWifiReconnectDebounced() {
        if (guardHandler == null) return;
        guardHandler.removeCallbacks(wifiReconnectRunnable);
        guardHandler.postDelayed(wifiReconnectRunnable, WIFI_DEBOUNCE_MS);
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void attemptWifiPriorityConnect(boolean forceTest) {
        try {
            List<String> ssidList = PrefsManager.getWifiSsidList(this);
            if (ssidList.isEmpty()) return;

            WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifiManager == null) return;

            if (!wifiManager.isWifiEnabled()) {
                wifiManager.setWifiEnabled(true);
            }

            if (!forceTest) {
                WifiInfo current = wifiManager.getConnectionInfo();
                if (current != null && current.getNetworkId() != -1) {
                    String currentSsid = stripQuotes(current.getSSID());
                    if (ssidList.contains(currentSsid)) {
                        Log.d(TAG, "Already connected to priority Wi-Fi: " + currentSsid);
                        return;
                    }
                }
            }

            List<WifiConfiguration> configured = wifiManager.getConfiguredNetworks();
            if (configured == null || configured.isEmpty()) {
                Log.w(TAG, "No configured Wi-Fi networks available (check Location permission on Android 10)");
                return;
            }

            int count = ssidList.size();
            for (int i = 0; i < count; i++) {
                String targetSsid = ssidList.get((i + wifiFailoverOffset) % count);
                for (WifiConfiguration cfg : configured) {
                    if (cfg.SSID != null && stripQuotes(cfg.SSID).equals(targetSsid)) {
                        boolean enabled = wifiManager.enableNetwork(cfg.networkId, true);
                        boolean reconnected = wifiManager.reconnect();
                        Log.i(TAG, "Failover connecting to SSID: " + targetSsid
                                + " (netId=" + cfg.networkId + ", enabled=" + enabled + ", reconnect=" + reconnected + ")");
                        updateNotification("Wi-Fi 守護：嘗試連線至 " + targetSsid);
                        return;
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "attemptWifiPriorityConnect failed", e);
        }
    }

    private static String stripQuotes(String ssid) {
        if (ssid == null) return "";
        if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() >= 2) {
            return ssid.substring(1, ssid.length() - 1);
        }
        return ssid;
    }

    @SuppressLint("MissingPermission")
    private void attemptBluetoothReconnect() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) return;
            if (!adapter.isEnabled()) {
                adapter.enable();
                guardHandler.postDelayed(this::connectBluetoothProfiles, 2500L);
            } else {
                connectBluetoothProfiles();
            }
        } catch (Exception e) {
            Log.e(TAG, "attemptBluetoothReconnect failed", e);
        }
    }

    @SuppressLint("MissingPermission")
    private void connectBluetoothProfiles() {
        try {
            String targetAddress = PrefsManager.getBluetoothTargetAddress(this);
            if (targetAddress.isEmpty()) return;

            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) return;

            BluetoothDevice targetDevice = adapter.getRemoteDevice(targetAddress);
            if (targetDevice == null) return;

            connectProfile(adapter, targetDevice, BluetoothProfile.A2DP);
            connectProfile(adapter, targetDevice, BluetoothProfile.HEADSET);
        } catch (Exception e) {
            Log.e(TAG, "connectBluetoothProfiles failed", e);
        }
    }

    private void connectProfile(BluetoothAdapter adapter, BluetoothDevice device, int profileType) {
        adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                try {
                    Method connectMethod = proxy.getClass().getMethod("connect", BluetoothDevice.class);
                    connectMethod.setAccessible(true);
                    connectMethod.invoke(proxy, device);
                    Log.i(TAG, "Triggered Bluetooth profile " + profile + " connect for " + device.getAddress());
                } catch (Exception e) {
                    Log.w(TAG, "Bluetooth profile connect failed for profile " + profile, e);
                } finally {
                    adapter.closeProfileProxy(profile, proxy);
                }
            }

            @Override
            public void onServiceDisconnected(int profile) {}
        }, profileType);
    }

    private void runSilentOtaCheck() {
        boolean includeBeta = PrefsManager.isIncludeBetaUpdatesEnabled(this);
        GitHubUpdateManager.checkForUpdates(this, includeBeta, new GitHubUpdateManager.UpdateCheckCallback() {
            @Override
            public void onUpdateAvailable(GitHubUpdateManager.ReleaseInfo release) {
                if (PrefsManager.isAutoDownloadInstallEnabled(SequentialLaunchService.this)) {
                    GitHubUpdateManager.downloadAndInstall(SequentialLaunchService.this, release);
                } else {
                    showUpdateAvailableNotification(release);
                }
            }

            @Override
            public void onUpToDate(String currentVersion) {}

            @Override
            public void onError(String message) {}
        });
    }

    private void showUpdateAvailableNotification(GitHubUpdateManager.ReleaseInfo release) {
        if (notificationManager == null) return;
        Intent openAppIntent = new Intent(this, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, 2, openAppIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_launch)
                .setContentTitle("發現新版本 " + release.tagName)
                .setContentText("點擊開啟 App 進行更新")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        notificationManager.notify(UPDATE_NOTIFICATION_ID, notif);
    }

    // endregion

    // region WakeLock & Notification

    private void acquireWakeLock(long timeoutMs) {
        releaseWakeLock();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FytAutoStart:LaunchWakeLock");
            wakeLock.acquire(Math.max(LaunchSequenceCoordinator.MIN_WAKELOCK_MS, timeoutMs));
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
        }
        wakeLock = null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription(getString(R.string.notif_channel_desc));
            channel.setShowBadge(false);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String contentText) {
        currentStatusText = contentText == null ? "" : contentText;
        Intent openAppIntent = new Intent(this, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                this, 0, openAppIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, SequentialLaunchService.class);
        stopIntent.setAction(ACTION_STOP_SERVICE);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_launch)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(contentText)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(contentPendingIntent)
                .addAction(0, "停止服務", stopPendingIntent)
                .build();
    }

    private void updateNotification(String contentText) {
        currentStatusText = contentText == null ? "" : contentText;
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(contentText));
        }
        notifyStateChanged();
    }

    @Override
    public void onDestroy() {
        cancelPendingSequence("service_destroyed");
        if (guardHandler != null) {
            guardHandler.removeCallbacksAndMessages(null);
        }
        if (workerExecutor != null) {
            workerExecutor.shutdownNow();
        }
        if (connectivityManager != null && wifiNetworkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiNetworkCallback);
            } catch (Exception ignored) {
            }
        }
        if (systemEventReceiver != null) {
            try {
                unregisterReceiver(systemEventReceiver);
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
