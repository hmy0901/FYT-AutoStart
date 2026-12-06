package com.fyt.autostart;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

public class GeminiVoiceBridgeActivity extends Activity {
    private static final String TAG = "GeminiVoiceBridge";
    private static final String PKG_GOOGLE_APP = "com.google.android.googlequicksearchbox";
    private static final String PKG_GEMINI = "com.google.android.apps.bard";
    private static final String EXTRA_ASSIST_HINT_KEYBOARD = "android.intent.extra.ASSIST_INPUT_HINT_KEYBOARD";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        launchAssistantOverlayOrFallback();
        finish();
    }

    private void launchAssistantOverlayOrFallback() {
        boolean directVoice = PrefsManager.isGeminiDirectVoiceMode(this);

        // Priority 1: Directly invoke Google / Gemini Assistant listening overlay via Google App package.
        // IMPORTANT: Always call setPackage(PKG_GOOGLE_APP) to prevent self-interception infinite loop
        // when this app is configured as the system default digital assistant.
        if (directVoice) {
            if (tryStartGoogleVoiceOverlay(Intent.ACTION_VOICE_COMMAND)) return;
            if (tryStartGoogleVoiceOverlay(Intent.ACTION_ASSIST)) return;
        } else {
            if (tryStartGoogleVoiceOverlay(Intent.ACTION_ASSIST)) return;
            if (tryStartGoogleVoiceOverlay(Intent.ACTION_VOICE_COMMAND)) return;
        }

        // Fallback 3: Launch standalone Gemini App if Google App overlay is unavailable
        PackageManager pm = getPackageManager();
        Intent geminiLaunch = pm.getLaunchIntentForPackage(PKG_GEMINI);
        if (geminiLaunch != null) {
            geminiLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                startActivity(geminiLaunch);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch standalone Gemini app", e);
            }
        }

        Toast.makeText(this, "找不到 Google 數位助理或 Gemini 應用程式", Toast.LENGTH_SHORT).show();
    }

    private boolean tryStartGoogleVoiceOverlay(String action) {
        try {
            Intent intent = new Intent(action);
            intent.setPackage(PKG_GOOGLE_APP);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.putExtra(EXTRA_ASSIST_HINT_KEYBOARD, false);
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
                return true;
            }
        } catch (Exception e) {
            Log.w(TAG, "tryStartGoogleVoiceOverlay failed for action=" + action, e);
        }
        return false;
    }
}
