package com.fyt.autostart;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

public class GeminiVoiceBridgeActivity extends Activity {
    private static final String TAG = "GeminiVoiceBridge";
    private static final String PKG_GEMINI = "com.google.android.apps.bard";
    private static final String PKG_GOOGLE_APP = "com.google.android.googlequicksearchbox";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        launchGeminiOrFallback();
        finish();
    }

    private void launchGeminiOrFallback() {
        boolean directVoice = PrefsManager.isGeminiDirectVoiceMode(this);
        PackageManager pm = getPackageManager();

        // 1. Try standalone Gemini App (com.google.android.apps.bard)
        if (directVoice) {
            if (tryStartAction(PKG_GEMINI, Intent.ACTION_VOICE_COMMAND)) return;
            if (tryStartAction(PKG_GEMINI, Intent.ACTION_ASSIST)) return;
        }
        Intent geminiLaunch = pm.getLaunchIntentForPackage(PKG_GEMINI);
        if (geminiLaunch != null) {
            geminiLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                startActivity(geminiLaunch);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch Gemini package", e);
            }
        }

        // 2. Fallback to Google App voice assistant
        if (tryStartAction(PKG_GOOGLE_APP, Intent.ACTION_VOICE_COMMAND)) return;
        if (tryStartAction(PKG_GOOGLE_APP, Intent.ACTION_ASSIST)) return;

        Intent googleLaunch = pm.getLaunchIntentForPackage(PKG_GOOGLE_APP);
        if (googleLaunch != null) {
            googleLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(googleLaunch);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch Google App", e);
            }
        }

        Toast.makeText(this, "找不到 Gemini 或 Google 語音助理應用程式", Toast.LENGTH_SHORT).show();
    }

    private boolean tryStartAction(String pkg, String action) {
        try {
            Intent intent = new Intent(action);
            intent.setPackage(pkg);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
                return true;
            }
        } catch (Exception e) {
            Log.w(TAG, "tryStartAction failed for " + pkg + " / " + action, e);
        }
        return false;
    }
}
