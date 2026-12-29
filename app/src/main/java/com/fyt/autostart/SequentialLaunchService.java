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
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SequentialLaunchService extends Service {
    private static final String TAG = "SequentialLaunchSvc";
    private static final String CHANNEL_ID = "fyt_autostart_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int UPDATE_NOTIFICATION_ID = 1002;
    private static final long OTA_RETRY_COOLDOWN_MS = 10L * 60L * 1000L;

    public static final String ACTION_START_SEQUENCE = "com.fyt.autostart.ACTION_START_SEQUENCE";
    public static final String ACTION_START_GUARDS_ONLY = "com.fyt.autostart.ACTION_START_GUARDS_ONLY";
    public static final String ACTION_RESUME_CHECKPOINT = "com.fyt.autostart.ACTION_RESUME_CHECKPOINT";
    public static final String ACTION_DISMISS_CHECKPOINT = "com.fyt.autostart.ACTION_DISMISS_CHECKPOINT";
    public static final String ACTION_STOP_SERVICE = "com.fyt.autostart.ACTION_STOP_SERVICE";
    public static final String ACTION_CANCEL_SEQUENCE = "com.fyt.autostart.ACTION_CANCEL_SEQUENCE";
    public static final String ACTION_WIFI_CONFIG_CHANGED = "com.fyt.autostart.ACTION_WIFI_CONFIG_CHANGED";
    public static final String ACTION_TEST_WIFI = "com.fyt.autostart.ACTION_TEST_WIFI";
    public static final String ACTION_TEST_BT = "com.fyt.autostart.ACTION_TEST_BT";
    public static final String EXTRA_TRIGGER_SOURCE = "trigger_source";

    public interface ServiceStateListener {
        void onServiceStateChanged();
    }

    private static final LaunchSequenceCoordinator sequenceCoordinator = new LaunchSequenceCoordinator();
    private static final CopyOnWriteArrayList<ServiceStateListener> stateListeners = new CopyOnWriteArrayList<>();
    private static volatile String currentStatusText = "";
    private static volatile SequentialLaunchService activeInstance;
    private static volatile WifiFastReconnectEngine.EngineStatusSnapshot latestWifiStatus;
    private static volatile String latestWifiDiagSummary = "";

    // Strictly isolated handlers:
    // - sequenceHandler ONLY manages launch sequence delays & retries
    // - wifiGuardThread/Controller runs event-driven Wi-Fi guard independently
    // - guardHandler handles Bluetooth & OTA network callbacks
    private Handler sequenceHandler;
    private Handler guardHandler;
    private HandlerThread wifiGuardThread;
    private AndroidWifiGuardController wifiGuardController;
    private ExecutorService workerExecutor;

    private PowerManager.WakeLock wakeLock;
    private NotificationManager notificationManager;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback otaNetworkCallback;
    private BroadcastReceiver btEventReceiver;

    private boolean hasCompletedOtaCheckThisSession = false;
    private long lastOtaAttemptElapsedMs = -1L;
    private String lastLaunchedPackage = "";
    private volatile LaunchSequenceCheckpoint.Checkpoint activeCheckpoint;

    // Active waiting item runnable for zero-race live disable cancellation
    private Runnable activeWaitingRunnable;
    private long activeRunGen = 0L;
    private String activeRunSource = "";
    private List<LaunchItem> activeRunSnapshot;
    private boolean activeRunAutoRetry = false;
    private boolean activeRunReturnHome = false;

    public static boolean isSequenceRunning() {
        return sequenceCoordinator.isRunning();
    }

    public static String getCurrentStatusText() {
        return currentStatusText;
    }

    public static boolean shouldSuppressActivityAutoCountdown() {
        return sequenceCoordinator.shouldSuppressActivityAutoCountdown(SystemClock.elapsedRealtime());
    }

    @Nullable
    public static WifiFastReconnectEngine.EngineStatusSnapshot getWifiGuardStatusSnapshot() {
        SequentialLaunchService svc = activeInstance;
        if (svc != null && svc.wifiGuardController != null) {
            return svc.wifiGuardController.getStatusSnapshot();
        }
        return latestWifiStatus;
    }

    public static String getWifiGuardDiagnosticSummary() {
        SequentialLaunchService svc = activeInstance;
        if (svc != null && svc.wifiGuardController != null) {
            return svc.wifiGuardController.getPrivacySafeDiagnosticSummary();
        }
        return latestWifiDiagSummary == null ? "" : latestWifiDiagSummary;
    }

    /**
     * Live notification from UI when a user toggles a queue item's enabled switch.
     * Serialized onto sequenceHandler to avoid races with waiting/dispatching items.
     */
    public static void notifyItemEnabledToggled(String itemId, boolean enabled) {
        SequentialLaunchService svc = activeInstance;
        if (svc == null || svc.sequenceHandler == null) return;
        svc.sequenceHandler.post(() -> svc.handleLiveItemEnabledToggle(itemId, enabled));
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
        activeInstance = this;
        sequenceHandler = new Handler(Looper.getMainLooper());
        guardHandler = new Handler(Looper.getMainLooper());
        workerExecutor = Executors.newSingleThreadExecutor();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務運行中"));

        wifiGuardThread = new HandlerThread("FytWifiGuardThread");
        wifiGuardThread.start();
        wifiGuardController = new AndroidWifiGuardController(this, wifiGuardThread.getLooper(), snapshot -> {
            latestWifiStatus = snapshot;
            if (wifiGuardController != null) {
                latestWifiDiagSummary = wifiGuardController.getPrivacySafeDiagnosticSummary();
            }
            notifyStateChanged();
        });
        wifiGuardController.reloadConfigFromPrefs(false);

        registerBluetoothAndOtaMonitors();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務待命中"));

        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP_SERVICE.equals(action)) {
            cancelPendingSequence("user_stop_service");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_CANCEL_SEQUENCE.equals(action)) {
            cancelPendingSequence("user_cancel_sequence");
            updateNotification("已取消目前啟動序列（保活服務待命中）");
            notifyStateChanged();
            return START_STICKY;
        }

        if (ACTION_WIFI_CONFIG_CHANGED.equals(action)) {
            if (wifiGuardController != null) {
                wifiGuardController.reloadConfigFromPrefs(false);
            }
            return START_STICKY;
        }

        if (ACTION_TEST_WIFI.equals(action)) {
            if (wifiGuardController != null) {
                wifiGuardController.triggerManualTest();
            }
            return START_STICKY;
        }

        if (ACTION_TEST_BT.equals(action)) {
            attemptBluetoothReconnect();
            return START_STICKY;
        }

        if (ACTION_RESUME_CHECKPOINT.equals(action)) {
            handleExplicitCheckpointResume();
            return START_STICKY;
        }

        if (ACTION_DISMISS_CHECKPOINT.equals(action)) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
            recordDiagnostic("user", "CHECKPOINT_DISMISSED", "", 0, "CLEARED", "dismissed_by_user");
            notifyStateChanged();
            return START_STICKY;
        }

        if (ACTION_START_GUARDS_ONLY.equals(action)) {
            String source = LaunchSequenceCoordinator.normalizeSource(
                    intent.getStringExtra(EXTRA_TRIGGER_SOURCE));
            triggerBootOrWakeGuards(source);
            updateNotification("FYT 網路／藍牙守護待命中");
            return START_STICKY;
        }

        if (ACTION_START_SEQUENCE.equals(action)) {
            String source = LaunchSequenceCoordinator.normalizeSource(
                    intent.getStringExtra(EXTRA_TRIGGER_SOURCE));
            Log.i(TAG, "Received start sequence request from source: " + source);
            handleSequenceStartRequest(source);

            if (LaunchSequenceCoordinator.isBootLikeSource(source)) {
                triggerBootOrWakeGuards(source);
            }
            return START_STICKY;
        }

        if (action != null && !action.isEmpty()) {
            // Safely ignore any legacy removed intent actions (such as removed cleanup test actions)
            recordDiagnostic("system", "LEGACY_ACTION_IGNORED", "", 0, "IGNORED", action);
            return START_STICKY;
        }

        // START_STICKY recreation (intent == null): NEVER auto-replay ambiguous sequences.
        // Immediately restore Wi-Fi guard observation if enabled.
        inspectCheckpointOnStickyRestart();
        if (wifiGuardController != null) {
            wifiGuardController.reloadConfigFromPrefs(false);
        }
        recordDiagnostic(LaunchSequenceCoordinator.SOURCE_SERVICE_RESTART,
                "SERVICE_RESTART", "", 0, "RESTORED_GUARDS_ONLY", "start_sticky_recreated");
        updateNotification("FYT 開機保活服務已重建並維持待命");
        return START_STICKY;
    }

    private void triggerBootOrWakeGuards(String source) {
        if (wifiGuardController != null) {
            wifiGuardController.reloadConfigFromPrefs(true);
        }
        if (PrefsManager.isBluetoothAutoReconnectEnabled(this)) {
            guardHandler.postDelayed(this::attemptBluetoothReconnect, 3000L);
        }
        recordDiagnostic(source, "GUARDS_ACTIVE", "", 0, "STARTED",
                "wifiGuard=" + PrefsManager.isWifiGuardEnabled(this)
                        + ",btGuard=" + PrefsManager.isBluetoothAutoReconnectEnabled(this));
    }

    // region Sequential Launcher (No Background Cleanup in v1.3.0 Stable)

    private void handleSequenceStartRequest(String source) {
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        if (queue.isEmpty()) {
            recordDiagnostic(source, "SEQUENCE_SKIP", "", 0, "EMPTY_QUEUE", "no_items");
            updateNotification("啟動清單為空，保活服務待命中");
            notifyStateChanged();
            return;
        }
        if (!LaunchItem.hasAnyEnabledItem(queue)) {
            recordDiagnostic(source, "SEQUENCE_SKIP", "", 0, "NO_ENABLED_ITEMS",
                    "total=" + queue.size() + ",enabled=0");
            updateNotification("所有啟動項目皆已停用，略過啟動序列（守護待命中）");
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

        final List<LaunchItem> snapshot = sequenceCoordinator.attachImmutableSnapshot(gen, queue);
        final boolean autoRetryEnabled = PrefsManager.isAutoRetryFailedLaunchEnabled(this);
        final boolean returnHomeEnabled = PrefsManager.isReturnHomeEnabled(this);

        activeRunGen = gen;
        activeRunSource = source;
        activeRunSnapshot = snapshot;
        activeRunAutoRetry = autoRetryEnabled;
        activeRunReturnHome = returnHomeEnabled;

        long wakeLockMs = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                snapshot, autoRetryEnabled, returnHomeEnabled);
        acquireWakeLock(wakeLockMs);

        long nowWall = System.currentTimeMillis();
        String firstItemId = snapshot.isEmpty() ? "" : snapshot.get(0).getId();
        LaunchSequenceCheckpoint.Checkpoint cp = new LaunchSequenceCheckpoint.Checkpoint(
                "seq-" + gen + "-" + nowWall,
                source,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                LaunchSequenceCheckpoint.computeQueueFingerprint(snapshot),
                snapshot.size(),
                LaunchSequenceCheckpoint.State.PREPARED,
                0,
                firstItemId,
                0,
                LaunchSequenceCheckpoint.currentPid(),
                nowWall,
                nowWall,
                nowWall + Math.max(wakeLockMs + 120_000L, 300_000L),
                false,
                false,
                false,
                "sequence_prepared");
        persistCheckpoint(cp);

        int enabledCount = LaunchItem.countEnabledItems(snapshot);
        recordDiagnostic(source, "SEQUENCE_START", "", 0, "ACCEPTED",
                "gen=" + gen + ",items=" + snapshot.size()
                        + ",enabled=" + enabledCount
                        + ",retry=" + autoRetryEnabled
                        + ",wakelockMs=" + wakeLockMs);
        notifyStateChanged();

        scheduleNext(gen, source, snapshot, 0, autoRetryEnabled, returnHomeEnabled);
    }

    private void handleLiveItemEnabledToggle(String itemId, boolean enabled) {
        LaunchSequenceCoordinator.LiveToggleOutcome outcome =
                sequenceCoordinator.onItemEnabledToggled(itemId, enabled);
        if (outcome.cancelCurrentWaitAndAdvance
                && sequenceCoordinator.isActiveGeneration(activeRunGen)
                && activeRunSnapshot != null) {
            if (activeWaitingRunnable != null) {
                sequenceHandler.removeCallbacks(activeWaitingRunnable);
                activeWaitingRunnable = null;
            }
            int skippedIdx = outcome.advanceFromIndex;
            String pkg = (skippedIdx >= 0 && skippedIdx < activeRunSnapshot.size())
                    ? activeRunSnapshot.get(skippedIdx).getPackageName() : "";
            recordDiagnostic(activeRunSource, "ITEM_SKIPPED", pkg, 0, "SKIPPED_DISABLED",
                    "disabled_while_waiting,index=" + skippedIdx + ",id=" + itemId);
            scheduleNext(activeRunGen, activeRunSource, activeRunSnapshot,
                    skippedIdx + 1, activeRunAutoRetry, activeRunReturnHome);
        }
    }

    private void handleExplicitCheckpointResume() {
        if (sequenceCoordinator.isRunning()) {
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                    "CHECKPOINT_RESUME", "", 0, "BUSY", "sequence_already_running");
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

        if (rec.action != LaunchSequenceCheckpoint.RecoveryAction.SAFE_RESUME_REMAINING
                || queue.isEmpty()
                || !LaunchItem.hasAnyEnabledItem(queue)) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
            recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                    "CHECKPOINT_RESUME", "", 0, "DISCARDED", rec.reason);
            updateNotification("原中斷紀錄已過期或無可執行之剩餘項目");
            notifyStateChanged();
            return;
        }

        int resumeIdx = LaunchSequenceCheckpoint.resolveResumeIndexForQueue(queue, saved, rec.resumeFromIndex);
        if (resumeIdx >= queue.size()) {
            LaunchSequenceCheckpoint.clearSync(this);
            activeCheckpoint = null;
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

        final List<LaunchItem> snapshot = sequenceCoordinator.attachImmutableSnapshot(gen, queue);
        boolean autoRetryEnabled = PrefsManager.isAutoRetryFailedLaunchEnabled(this);
        boolean returnHomeEnabled = PrefsManager.isReturnHomeEnabled(this);

        activeRunGen = gen;
        activeRunSource = LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME;
        activeRunSnapshot = snapshot;
        activeRunAutoRetry = autoRetryEnabled;
        activeRunReturnHome = returnHomeEnabled;

        long wakeLockMs = LaunchSequenceCoordinator.computeWakeLockTimeoutMs(
                snapshot, autoRetryEnabled, returnHomeEnabled);
        acquireWakeLock(wakeLockMs);

        long nowWall = System.currentTimeMillis();
        LaunchSequenceCheckpoint.Checkpoint resumed = new LaunchSequenceCheckpoint.Checkpoint(
                saved.sessionId,
                LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                LaunchSequenceCheckpoint.readDeviceBootCount(this),
                LaunchSequenceCheckpoint.computeQueueFingerprint(snapshot),
                snapshot.size(),
                LaunchSequenceCheckpoint.State.WAITING,
                resumeIdx,
                snapshot.get(resumeIdx).getId(),
                resumeIdx,
                LaunchSequenceCheckpoint.currentPid(),
                saved.createdWallTimeMs,
                nowWall,
                nowWall + Math.max(wakeLockMs + 60_000L, 180_000L),
                false,
                false,
                false,
                rec.reason);
        persistCheckpoint(resumed);

        recordDiagnostic(LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                "CHECKPOINT_RESUME", "", 0, "ACCEPTED",
                "gen=" + gen + ",resumeFrom=" + resumeIdx);
        notifyStateChanged();
        scheduleNext(gen, LaunchSequenceCoordinator.SOURCE_CHECKPOINT_RESUME,
                snapshot, resumeIdx, autoRetryEnabled, returnHomeEnabled);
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
                && saved.state != LaunchSequenceCheckpoint.State.INTERRUPTED_UNKNOWN
                && saved.state != LaunchSequenceCheckpoint.State.LEGACY_CLEANUP_REMOVED) {
            LaunchSequenceCheckpoint.Checkpoint marked = saved.withTransition(
                    LaunchSequenceCheckpoint.State.INTERRUPTED_UNKNOWN,
                    saved.currentIndex, saved.currentItemId, saved.completedCount,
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

    private void scheduleNext(
            final long gen,
            final String source,
            final List<LaunchItem> queue,
            final int startIndex,
            final boolean autoRetryEnabled,
            final boolean returnHomeEnabled) {

        if (!sequenceCoordinator.isActiveGeneration(gen)) {
            return;
        }

        // Advance past any disabled items immediately (zero wait, zero side effect, zero retry)
        int index = startIndex;
        while (index < queue.size()) {
            LaunchItem candidate = queue.get(index);
            if (sequenceCoordinator.shouldSkipItem(gen, candidate)) {
                recordDiagnostic(source, "ITEM_SKIPPED",
                        candidate == null ? "" : candidate.getPackageName(), 0,
                        "SKIPPED_DISABLED",
                        "index=" + index
                                + ",id=" + (candidate == null ? "" : candidate.getId())
                                + ",type=" + (candidate == null ? "" : candidate.getType()));
                index++;
            } else {
                break;
            }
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

        final int currentIndex = index;
        final LaunchItem item = queue.get(currentIndex);
        sequenceCoordinator.markWaitingForItem(gen, currentIndex, item);

        if (activeCheckpoint != null) {
            persistCheckpoint(activeCheckpoint.withTransition(
                    LaunchSequenceCheckpoint.State.WAITING,
                    currentIndex, item.getId(), currentIndex,
                    false, false, "waiting_item_" + currentIndex, System.currentTimeMillis()));
        }

        long delayMs = Math.max(0, item.getDelaySeconds()) * 1000L;
        String waitMsg = String.format(Locale.TRADITIONAL_CHINESE, "%s：%s (%d/%d)",
                LaunchItem.formatWaitBeforeLaunch(item.getDelaySeconds()),
                item.getDisplayTitle(), currentIndex + 1, queue.size());
        updateNotification(waitMsg);

        Runnable dispatchTask = () -> {
            activeWaitingRunnable = null;
            if (!sequenceCoordinator.isActiveGeneration(gen)) {
                return;
            }
            if (sequenceCoordinator.shouldSkipItem(gen, item)) {
                recordDiagnostic(source, "ITEM_SKIPPED", item.getPackageName(), 0,
                        "SKIPPED_DISABLED", "skipped_before_dispatch,index=" + currentIndex);
                scheduleNext(gen, source, queue, currentIndex + 1, autoRetryEnabled, returnHomeEnabled);
                return;
            }
            try {
                sequenceCoordinator.markItemDispatched(gen, item);
                if (activeCheckpoint != null) {
                    persistCheckpoint(activeCheckpoint.withTransition(
                            LaunchSequenceCheckpoint.State.LAUNCH_ITEM,
                            currentIndex, item.getId(), currentIndex,
                            false, LaunchSequenceCheckpoint.isNonIdempotentItem(item),
                            "launching_item_" + currentIndex, System.currentTimeMillis()));
                }
                updateNotification(String.format(Locale.TRADITIONAL_CHINESE, "正在執行：%s (%d/%d)",
                        item.getDisplayTitle(), currentIndex + 1, queue.size()));
                executeItemAndAdvance(gen, source, queue, currentIndex, item, autoRetryEnabled, returnHomeEnabled);
            } catch (Exception e) {
                Log.e(TAG, "Unexpected exception executing queue item at index " + currentIndex, e);
                recordDiagnostic(source, "ITEM_EXCEPTION", item.getPackageName(), 1,
                        "FAILED", e.getClass().getSimpleName());
                scheduleNext(gen, source, queue, currentIndex + 1, autoRetryEnabled, returnHomeEnabled);
            }
        };
        activeWaitingRunnable = dispatchTask;
        sequenceHandler.postDelayed(dispatchTask, delayMs);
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
                recordDiagnostic(source, "ACTION_VOLUME", "", 1, "EXECUTED",
                        "percent=" + item.getVolumePercent());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                break;
            case LaunchItem.TYPE_MEDIA_KEY: {
                String targetPkg = item.getTargetPackage();
                if (LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS.equals(targetPkg)) {
                    targetPkg = lastLaunchedPackage;
                }
                sendMediaKey(item.getMediaAction(), targetPkg);
                recordDiagnostic(source, "ACTION_MEDIA_KEY", targetPkg, 1, "EXECUTED",
                        "action=" + item.getMediaAction());
                scheduleNext(gen, source, queue, index + 1, autoRetryEnabled, returnHomeEnabled);
                break;
            }
            case LaunchItem.TYPE_PLAYLIST_SEARCH:
                launchPlaylistSearch(item.getSearchQuery(), item.getTargetPackage());
                recordDiagnostic(source, "ACTION_PLAYLIST", item.getTargetPackage(), 1, "EXECUTED",
                        "queryLen=" + item.getSearchQuery().length());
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
        if (sequenceCoordinator.finishSequence(gen)) {
            activeWaitingRunnable = null;
            activeRunSnapshot = null;
            if (activeCheckpoint != null) {
                persistCheckpoint(activeCheckpoint.withTransition(
                        LaunchSequenceCheckpoint.State.COMPLETED,
                        activeCheckpoint.queueSize, "", activeCheckpoint.queueSize,
                        false, false, "completed", System.currentTimeMillis()));
                activeCheckpoint = null;
            }
            releaseWakeLock();
            recordDiagnostic(source, "SEQUENCE_FINISH", "", 0, "COMPLETED", "gen=" + gen);
            updateNotification("序列啟動完成（FYT 防殺保活運行中）");
            notifyStateChanged();
        }
    }

    private void clearSequenceCallbacksOnly() {
        activeWaitingRunnable = null;
        if (sequenceHandler != null) {
            sequenceHandler.removeCallbacksAndMessages(null);
        }
    }

    private void cancelPendingSequence(String reason) {
        boolean wasRunning = sequenceCoordinator.isRunning();
        sequenceCoordinator.cancelActiveSequence();
        clearSequenceCallbacksOnly();
        activeRunSnapshot = null;
        if (wasRunning && activeCheckpoint != null) {
            persistCheckpoint(activeCheckpoint.withTransition(
                    LaunchSequenceCheckpoint.State.CANCELLED,
                    activeCheckpoint.currentIndex, activeCheckpoint.currentItemId,
                    activeCheckpoint.completedCount,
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

    // region Bluetooth Auto-Reconnect & Background OTA Monitor (Isolated from Wi-Fi Guard)

    private void registerBluetoothAndOtaMonitors() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager != null) {
            NetworkRequest internetRequest = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            otaNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    maybeScheduleSilentOtaCheck();
                }
            };
            try {
                connectivityManager.registerNetworkCallback(internetRequest, otaNetworkCallback);
            } catch (Exception e) {
                Log.w(TAG, "Failed to register OTA NetworkCallback", e);
                otaNetworkCallback = null;
            }
        }

        btEventReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(intent.getAction())) {
                    if (!PrefsManager.isBluetoothAutoReconnectEnabled(context)) return;
                    BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    String targetAddr = PrefsManager.getBluetoothTargetAddress(context);
                    if (device != null && !targetAddr.isEmpty() && targetAddr.equalsIgnoreCase(device.getAddress())) {
                        guardHandler.postDelayed(() -> attemptBluetoothReconnect(), 2500L);
                    }
                }
            }
        };

        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btEventReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(btEventReceiver, filter);
        }
    }

    private void maybeScheduleSilentOtaCheck() {
        if (hasCompletedOtaCheckThisSession || !PrefsManager.isAutoCheckUpdateEnabled(this)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (lastOtaAttemptElapsedMs >= 0L && (now - lastOtaAttemptElapsedMs) < OTA_RETRY_COOLDOWN_MS) {
            return;
        }
        lastOtaAttemptElapsedMs = now;
        guardHandler.postDelayed(this::runSilentOtaCheck, 10_000L);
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
                hasCompletedOtaCheckThisSession = true;
                if (PrefsManager.isAutoDownloadInstallEnabled(SequentialLaunchService.this)) {
                    GitHubUpdateManager.downloadAndInstall(SequentialLaunchService.this, release);
                } else {
                    showUpdateAvailableNotification(release);
                }
            }

            @Override
            public void onUpToDate(String currentVersion) {
                hasCompletedOtaCheckThisSession = true;
            }

            @Override
            public void onError(String message) {
                // Do not lock hasCompletedOtaCheckThisSession on transient network errors;
                // OTA_RETRY_COOLDOWN_MS prevents tight retry loops while allowing later recovery.
                Log.w(TAG, "Silent OTA check failed: " + message);
            }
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
        if (activeInstance == this) {
            activeInstance = null;
        }
        cancelPendingSequence("service_destroyed");
        if (wifiGuardController != null) {
            latestWifiStatus = wifiGuardController.getStatusSnapshot();
            latestWifiDiagSummary = wifiGuardController.getPrivacySafeDiagnosticSummary();
            wifiGuardController.destroy();
            wifiGuardController = null;
        }
        if (wifiGuardThread != null) {
            wifiGuardThread.quitSafely();
            wifiGuardThread = null;
        }
        if (guardHandler != null) {
            guardHandler.removeCallbacksAndMessages(null);
        }
        if (workerExecutor != null) {
            workerExecutor.shutdownNow();
        }
        if (connectivityManager != null && otaNetworkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(otaNetworkCallback);
            } catch (Exception ignored) {
            }
            otaNetworkCallback = null;
        }
        if (btEventReceiver != null) {
            try {
                unregisterReceiver(btEventReceiver);
            } catch (Exception ignored) {
            }
            btEventReceiver = null;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
