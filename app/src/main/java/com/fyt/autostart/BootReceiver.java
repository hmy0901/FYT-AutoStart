package com.fyt.autostart;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.List;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "FytBootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        Log.i(TAG, "Received broadcast: " + action);

        String source;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            source = LaunchSequenceCoordinator.SOURCE_COLD_BOOT;
        } else if ("android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {
            source = LaunchSequenceCoordinator.SOURCE_WAKE_QUICKBOOT;
        } else {
            return;
        }

        // Guard against Direct Boot locked storage on LOCKED_BOOT_COMPLETED
        try {
            UserManager um = (UserManager) context.getSystemService(Context.USER_SERVICE);
            if (um != null && !um.isUserUnlocked()) {
                Log.i(TAG, "User storage still locked on " + action + "; waiting for BOOT_COMPLETED.");
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to query user unlock state", e);
        }

        try {
            boolean autoStart = PrefsManager.isAutoStartEnabled(context);
            List<LaunchItem> queue = PrefsManager.getLaunchQueue(context);
            boolean hasEnabledQueueItems = autoStart && LaunchItem.hasAnyEnabledItem(queue);
            boolean needsGuards = PrefsManager.isWifiGuardEnabled(context)
                    || PrefsManager.isBluetoothAutoReconnectEnabled(context);

            if (!hasEnabledQueueItems && !needsGuards) {
                Log.i(TAG, "No enabled launch items and no active Wi-Fi/BT guard; skipping service start.");
                return;
            }

            Intent serviceIntent = new Intent(context, SequentialLaunchService.class);
            serviceIntent.setAction(hasEnabledQueueItems
                    ? SequentialLaunchService.ACTION_START_SEQUENCE
                    : SequentialLaunchService.ACTION_START_GUARDS_ONLY);
            serviceIntent.putExtra(SequentialLaunchService.EXTRA_TRIGGER_SOURCE, source);
            ContextCompat.startForegroundService(context, serviceIntent);
        } catch (IllegalStateException e) {
            Log.w(TAG, "Credential-encrypted preferences unavailable during boot broadcast: " + action, e);
        }
    }
}
