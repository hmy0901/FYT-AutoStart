package com.fyt.autostart;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class SequentialLaunchService extends Service {
    private static final String TAG = "SequentialLaunchSvc";
    private static final String CHANNEL_ID = "fyt_autostart_channel";
    private static final int NOTIFICATION_ID = 1001;

    public static final String ACTION_START_SEQUENCE = "com.fyt.autostart.ACTION_START_SEQUENCE";
    public static final String ACTION_STOP_SERVICE = "com.fyt.autostart.ACTION_STOP_SERVICE";
    public static final String EXTRA_TRIGGER_SOURCE = "trigger_source";

    private static final AtomicBoolean isSequenceRunning = new AtomicBoolean(false);

    private Handler mainHandler;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager notificationManager;

    public static boolean isSequenceRunning() {
        return isSequenceRunning.get();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務運行中"));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Ensure foreground notification is always active even on START_STICKY restart
        startForeground(NOTIFICATION_ID, buildNotification("FYT 開機保活服務待命中"));

        if (intent != null && ACTION_STOP_SERVICE.equals(intent.getAction())) {
            cancelPendingSequence();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && ACTION_START_SEQUENCE.equals(intent.getAction())) {
            String source = intent.getStringExtra(EXTRA_TRIGGER_SOURCE);
            Log.i(TAG, "Starting sequential launch from source: " + source);
            startLaunchSequence();
        } else {
            // Restarted by system via START_STICKY (null intent) -> keep alive cleanly
            updateNotification("FYT 開機保活服務已自動重建並維持運行");
        }

        return START_STICKY;
    }

    private void startLaunchSequence() {
        cancelPendingSequence();

        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        if (queue.isEmpty()) {
            updateNotification("啟動清單為空，保活服務待命中");
            return;
        }

        isSequenceRunning.set(true);
        long totalDelaySeconds = 0;
        for (LaunchItem item : queue) {
            totalDelaySeconds += Math.max(0, item.getDelaySeconds());
        }
        acquireWakeLock((totalDelaySeconds + 30L) * 1000L);

        scheduleNext(queue, 0);
    }

    private void scheduleNext(final List<LaunchItem> queue, final int index) {
        if (index >= queue.size()) {
            // All apps launched; optionally return to car head-unit HOME
            if (PrefsManager.isReturnHomeEnabled(this)) {
                updateNotification("序列啟動完畢，即將返回車機桌面...");
                mainHandler.postDelayed(() -> {
                    returnToHome();
                    finishSequence();
                }, 1500L);
            } else {
                finishSequence();
            }
            return;
        }

        final LaunchItem item = queue.get(index);
        long delayMs = Math.max(0, item.getDelaySeconds()) * 1000L;
        String waitMsg = String.format("等待 %d 秒後啟動：%s (%d/%d)",
                item.getDelaySeconds(), item.getAppName(), index + 1, queue.size());
        updateNotification(waitMsg);

        mainHandler.postDelayed(() -> {
            updateNotification(String.format("正在啟動：%s (%d/%d)",
                    item.getAppName(), index + 1, queue.size()));
            launchTargetApp(item.getPackageName());
            scheduleNext(queue, index + 1);
        }, delayMs);
    }

    private void launchTargetApp(String packageName) {
        try {
            PackageManager pm = getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(packageName);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(launchIntent);
                Log.i(TAG, "Launched package: " + packageName);
            } else {
                Log.w(TAG, "No launch intent found for: " + packageName);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch package: " + packageName, e);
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

    private void finishSequence() {
        isSequenceRunning.set(false);
        releaseWakeLock();
        updateNotification("序列啟動完成（FYT 防殺保活運行中）");
    }

    private void cancelPendingSequence() {
        if (mainHandler != null) {
            mainHandler.removeCallbacksAndMessages(null);
        }
        isSequenceRunning.set(false);
        releaseWakeLock();
    }

    private void acquireWakeLock(long timeoutMs) {
        releaseWakeLock();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FytAutoStart:LaunchWakeLock");
            wakeLock.acquire(Math.max(10_000L, timeoutMs));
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
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(contentText));
        }
    }

    @Override
    public void onDestroy() {
        cancelPendingSequence();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
