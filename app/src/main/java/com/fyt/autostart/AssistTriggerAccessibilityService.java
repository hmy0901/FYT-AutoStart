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

/**
 * Minimalist AccessibilityService dedicated exclusively to triggering system voice overlay
 * via GLOBAL_ACTION_ASSIST (canRetrieveWindowContent="false", zero screen reading).
 */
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

    public static boolean isServiceConnected() {
        return instance != null;
    }

    public static boolean isAuthorizationEnabledInSettings(Context context) {
        if (context == null) return false;
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null && !enabled.isEmpty()) {
                String expected = context.getPackageName() + "/" + AssistTriggerAccessibilityService.class.getName();
                String shortExpected = context.getPackageName() + "/." + AssistTriggerAccessibilityService.class.getSimpleName();
                for (String token : enabled.split(":")) {
                    if (expected.equals(token) || shortExpected.equals(token)) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static boolean isServiceEnabled(Context context) {
        return isServiceConnected() || isAuthorizationEnabledInSettings(context);
    }

    public static String getHonestStatusSummary(Context context) {
        boolean authorized = isAuthorizationEnabledInSettings(context);
        boolean connected = isServiceConnected();
        if (authorized && connected) {
            return "授權：已授權｜服務：已連線・不讀取螢幕內容";
        }
        if (connected) {
            return "授權：檢查中｜服務：已連線・不讀取螢幕內容";
        }
        if (authorized) {
            return "授權：已授權｜服務：未連線（若車機重啟後失效請於系統無障礙重新開啟）";
        }
        return "授權：未開啟｜服務：未連線（選用，零螢幕讀取權限）";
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
