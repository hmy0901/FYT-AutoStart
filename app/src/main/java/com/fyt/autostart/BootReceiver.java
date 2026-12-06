package com.fyt.autostart;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {

            if (!PrefsManager.isAutoStartEnabled(context)) {
                Log.i(TAG, "Auto-start is disabled in preferences.");
                return;
            }

            List<LaunchItem> queue = PrefsManager.getLaunchQueue(context);
            if (queue.isEmpty()) {
                Log.i(TAG, "Launch queue is empty; skipping service start.");
                return;
            }

            Intent serviceIntent = new Intent(context, SequentialLaunchService.class);
            serviceIntent.setAction(SequentialLaunchService.ACTION_START_SEQUENCE);
            serviceIntent.putExtra(SequentialLaunchService.EXTRA_TRIGGER_SOURCE, "boot");
            ContextCompat.startForegroundService(context, serviceIntent);
        }
    }
}
