package com.fyt.autostart;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

public class FytAutoStartApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        applySavedThemeMode(this);
    }

    public static void applySavedThemeMode(android.content.Context context) {
        String mode = PrefsManager.getThemeMode(context);
        int nightMode;
        if (PrefsManager.THEME_LIGHT.equals(mode)) {
            nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        } else if (PrefsManager.THEME_DARK.equals(mode)) {
            nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        } else {
            nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }
}
