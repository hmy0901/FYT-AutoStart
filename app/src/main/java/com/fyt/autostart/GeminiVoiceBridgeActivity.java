package com.fyt.autostart;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import java.util.List;

public class GeminiVoiceBridgeActivity extends Activity {
    private static final String TAG = "GeminiVoiceBridge";
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String PKG_GOOGLE_APP = "com.google.android.googlequicksearchbox";
    private static final String PKG_GEMINI = "com.google.android.apps.bard";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        launchSystemAssistOverlay();
        finish();
    }

    private void launchSystemAssistOverlay() {
        // Tier 1: Accessibility Service -> GLOBAL_ACTION_ASSIST (true OK Google / system assistant overlay)
        if (AssistTriggerAccessibilityService.triggerSystemAssist(this)) {
            return;
        }

        // Tier 2: Query external ACTION_VOICE_ASSIST / ACTION_ASSIST handlers, excluding self to prevent loop
        if (tryExternalAssistAction(ACTION_VOICE_ASSIST)) {
            return;
        }
        if (tryExternalAssistAction(Intent.ACTION_ASSIST)) {
            return;
        }

        // Known Google overlay components as direct fallback (never launch full Gemini chat app)
        if (tryStartComponent(PKG_GOOGLE_APP, "com.google.android.apps.gsa.staticplugins.opa.OpaActivity")) {
            return;
        }
        if (tryStartComponent(PKG_GOOGLE_APP, "com.google.android.googlequicksearchbox.VoiceSearchActivity")) {
            return;
        }
        if (tryStartComponent(PKG_GEMINI, "com.google.android.apps.bard.shellapp.AssistantEntryPointActivity")) {
            return;
        }

        Toast.makeText(this,
                "無法喚起語音浮層，請至分頁 2 開啟「無障礙助理觸發權限」或確認 Google App 已啟用 Gemini 助理",
                Toast.LENGTH_LONG).show();
    }

    private boolean tryExternalAssistAction(String action) {
        try {
            PackageManager pm = getPackageManager();
            Intent queryIntent = new Intent(action);
            List<ResolveInfo> handlers = pm.queryIntentActivities(queryIntent, 0);
            if (handlers == null || handlers.isEmpty()) {
                return false;
            }

            // Prefer Google App (OpaActivity / VoiceSearchActivity) first
            for (ResolveInfo ri : handlers) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (getPackageName().equals(pkg)) continue;
                if (PKG_GOOGLE_APP.equals(pkg)) {
                    if (tryStartComponent(pkg, ri.activityInfo.name)) {
                        return true;
                    }
                }
            }

            // Then try any other external non-self assistant handler
            for (ResolveInfo ri : handlers) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (getPackageName().equals(pkg)) continue;
                if (tryStartComponent(pkg, ri.activityInfo.name)) {
                    return true;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "tryExternalAssistAction failed for " + action, e);
        }
        return false;
    }

    private boolean tryStartComponent(String pkg, String cls) {
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(pkg, cls));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Component launch failed: " + pkg + "/" + cls, e);
            return false;
        }
    }
}
