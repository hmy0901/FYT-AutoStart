package com.fyt.autostart;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

public class GeminiVoiceBridgeActivity extends Activity {
    private static final String TAG = "GeminiVoiceBridge";
    private static final String PKG_GEMINI = "com.google.android.apps.bard";
    private static final String CLS_GEMINI_ASSISTANT = "com.google.android.apps.bard.shellapp.AssistantEntryPointActivity";
    private static final String PKG_GOOGLE_APP = "com.google.android.googlequicksearchbox";
    private static final String CLS_GOOGLE_VOICE_SEARCH = "com.google.android.googlequicksearchbox.VoiceSearchActivity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        launchAssistantWithFallbackChain();
        finish();
    }

    private void launchAssistantWithFallbackChain() {
        // Tier 1: Direct Gemini Assistant EntryPoint
        if (tryStartComponent(PKG_GEMINI, CLS_GEMINI_ASSISTANT)) {
            return;
        }

        // Tier 2: Google App official VoiceSearchActivity (triggers Gemini voice overlay if set as assistant)
        if (tryStartComponent(PKG_GOOGLE_APP, CLS_GOOGLE_VOICE_SEARCH)) {
            return;
        }

        // Tier 3: Open Gemini main app UI
        PackageManager pm = getPackageManager();
        try {
            Intent geminiLaunch = pm.getLaunchIntentForPackage(PKG_GEMINI);
            if (geminiLaunch != null) {
                geminiLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(geminiLaunch);
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "Tier 3 Gemini launch failed", e);
        }

        // Tier 4: Implicit ACTION_ASSIST only if this app is NOT the system default assistant
        if (!isSelfDefaultAssistant(pm)) {
            try {
                Intent assistIntent = new Intent(Intent.ACTION_ASSIST);
                assistIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(assistIntent);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Tier 4 ACTION_ASSIST failed", e);
            }
        } else {
            Log.w(TAG, "Skipped Tier 4 ACTION_ASSIST to prevent self-interception loop");
        }

        Toast.makeText(this,
                "未偵測到 Google 或 Gemini 語音元件，請確認已安裝 Google App",
                Toast.LENGTH_LONG).show();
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

    private boolean isSelfDefaultAssistant(PackageManager pm) {
        try {
            String voiceService = Settings.Secure.getString(
                    getContentResolver(), "voice_interaction_service");
            if (voiceService != null && voiceService.startsWith(getPackageName())) {
                return true;
            }
        } catch (Exception ignored) {
        }

        try {
            ResolveInfo ri = pm.resolveActivity(
                    new Intent(Intent.ACTION_ASSIST), PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null
                    && getPackageName().equals(ri.activityInfo.packageName)) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
