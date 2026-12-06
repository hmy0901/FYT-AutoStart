package com.fyt.autostart;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.util.List;

public class AssistTriggerAccessibilityService extends AccessibilityService {
    private static final String TAG = "AssistTriggerA11y";
    private static final int GLOBAL_ACTION_ASSIST = 16;
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";

    private static volatile AssistTriggerAccessibilityService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "AssistTriggerAccessibilityService connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Minimalist service: does not inspect window content or keyboard events
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    public static boolean isServiceEnabled(Context context) {
        if (instance != null) return true;
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null) {
                String expected = context.getPackageName() + "/" + AssistTriggerAccessibilityService.class.getName();
                String shortExpected = context.getPackageName() + "/." + AssistTriggerAccessibilityService.class.getSimpleName();
                return enabled.contains(expected) || enabled.contains(shortExpected);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static boolean triggerSystemAssist(Context context) {
        AssistTriggerAccessibilityService svc = instance;
        if (svc == null) {
            return false;
        }

        // Android 9+ (API 28+) GLOBAL_ACTION_ASSIST = 16
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                boolean triggered = svc.performGlobalAction(GLOBAL_ACTION_ASSIST);
                Log.i(TAG, "performGlobalAction(GLOBAL_ACTION_ASSIST) => " + triggered);
                if (triggered) {
                    return true;
                }
            } catch (Exception e) {
                Log.w(TAG, "performGlobalAction(GLOBAL_ACTION_ASSIST) failed", e);
            }
        }

        // Fallback inside service: dispatch ACTION_VOICE_ASSIST to an external handler
        try {
            PackageManager pm = svc.getPackageManager();
            Intent voiceAssist = new Intent(ACTION_VOICE_ASSIST);
            List<ResolveInfo> handlers = pm.queryIntentActivities(voiceAssist, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo ri : handlers) {
                if (ri.activityInfo != null && !svc.getPackageName().equals(ri.activityInfo.packageName)) {
                    Intent target = new Intent(ACTION_VOICE_ASSIST);
                    target.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                    target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    svc.startActivity(target);
                    return true;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Fallback ACTION_VOICE_ASSIST in accessibility service failed", e);
        }

        return false;
    }
}
