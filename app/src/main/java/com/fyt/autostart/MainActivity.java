package com.fyt.autostart;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.navigationrail.NavigationRailView;

import java.util.List;

public class MainActivity extends AppCompatActivity implements SequentialLaunchService.ServiceStateListener {

    public static final int DEST_LAUNCH = 0;
    public static final int DEST_NETWORK_VOICE = 1;
    public static final int DEST_SETTINGS = 2;

    private static final String TAG_LAUNCH = "dest_launch";
    private static final String TAG_NETWORK = "dest_network";
    private static final String TAG_SETTINGS = "dest_settings";
    private static final String STATE_SELECTED_DEST = "selected_dest";

    private static boolean hasAutoTriggeredThisSession = false;

    private LinearLayout rootMainContainer;
    private NavigationRailView navigationRail;
    private View railDivider;
    private BottomNavigationView bottomNavigation;
    private View bottomNavDivider;
    private TextView tvTopBarTitle;
    private TextView tvTopStatusPill;
    private MaterialButton btnTopRunTest;
    private MaterialButton btnTopQuickSettings;
    private MaterialCardView layoutCountdownBanner;
    private TextView tvCountdownText;

    private LaunchManagerFragment launchFragment;
    private NetworkVoiceFragment networkVoiceFragment;
    private SettingsFragment settingsFragment;

    private int currentDestination = DEST_LAUNCH;
    private boolean syncingNavSelection = false;
    private CountDownTimer autoLaunchTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        FytAutoStartApp.applySavedThemeMode(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rootMainContainer = findViewById(R.id.rootMainContainer);
        navigationRail = findViewById(R.id.navigationRail);
        railDivider = findViewById(R.id.railDivider);
        bottomNavigation = findViewById(R.id.bottomNavigation);
        bottomNavDivider = findViewById(R.id.bottomNavDivider);
        tvTopBarTitle = findViewById(R.id.tvTopBarTitle);
        tvTopStatusPill = findViewById(R.id.tvTopStatusPill);
        btnTopRunTest = findViewById(R.id.btnTopRunTest);
        btnTopQuickSettings = findViewById(R.id.btnTopQuickSettings);
        layoutCountdownBanner = findViewById(R.id.layoutCountdownBanner);
        tvCountdownText = findViewById(R.id.tvCountdownText);

        setupWindowInsets();
        applyResponsiveChrome(getResources().getConfiguration());
        setupFragments(savedInstanceState);
        setupNavigation();
        setupHeaderActions();
        setupBackNavigation();
        refreshTopBarState();

        // Handle debug-only navigation shortcut for automated visual QA screenshots
        if (BuildConfig.DEBUG && getIntent() != null) {
            handleDebugQaIntent(getIntent());
        }

        // Only auto-trigger on fresh launch (savedInstanceState == null) and once per process session
        boolean skipAutoForDebugQa = BuildConfig.DEBUG
                && getIntent() != null
                && getIntent().getBooleanExtra("debug_skip_auto_countdown", false);
        if (savedInstanceState == null && !hasAutoTriggeredThisSession && !skipAutoForDebugQa) {
            maybeStartAutoLaunchCountdown();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (BuildConfig.DEBUG && intent != null) {
            handleDebugQaIntent(intent);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        SequentialLaunchService.addStateListener(this);
        refreshTopBarState();
    }

    @Override
    protected void onStop() {
        SequentialLaunchService.removeStateListener(this);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_DEST, currentDestination);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // Re-sync nav highlight after Android restores NavigationRail/BottomNav view state
        int menuId = currentDestination == DEST_NETWORK_VOICE ? R.id.nav_network_voice
                : (currentDestination == DEST_SETTINGS ? R.id.nav_settings : R.id.nav_launch);
        syncingNavSelection = true;
        bottomNavigation.setSelectedItemId(menuId);
        navigationRail.setSelectedItemId(menuId);
        syncingNavSelection = false;
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyResponsiveChrome(newConfig);
        if (launchFragment != null) {
            launchFragment.applyResponsiveLayout(newConfig);
        }
        if (networkVoiceFragment != null) {
            networkVoiceFragment.applyResponsiveLayout(newConfig);
        }
        if (settingsFragment != null) {
            settingsFragment.applyResponsiveLayout(newConfig);
        }
    }

    @Override
    protected void onDestroy() {
        cancelAutoLaunchCountdown();
        super.onDestroy();
    }

    @Override
    public void onServiceStateChanged() {
        refreshTopBarState();
        if (launchFragment != null) {
            launchFragment.refreshDynamicState();
        }
    }

    private void setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootMainContainer, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });
    }

    private void setupFragments(Bundle savedInstanceState) {
        FragmentManager fm = getSupportFragmentManager();
        launchFragment = (LaunchManagerFragment) fm.findFragmentByTag(TAG_LAUNCH);
        networkVoiceFragment = (NetworkVoiceFragment) fm.findFragmentByTag(TAG_NETWORK);
        settingsFragment = (SettingsFragment) fm.findFragmentByTag(TAG_SETTINGS);

        if (savedInstanceState != null) {
            currentDestination = savedInstanceState.getInt(STATE_SELECTED_DEST, DEST_LAUNCH);
        }

        FragmentTransaction tx = fm.beginTransaction();
        if (launchFragment == null) {
            launchFragment = new LaunchManagerFragment();
            tx.add(R.id.fragmentContainer, launchFragment, TAG_LAUNCH);
        }
        if (networkVoiceFragment == null) {
            networkVoiceFragment = new NetworkVoiceFragment();
            tx.add(R.id.fragmentContainer, networkVoiceFragment, TAG_NETWORK);
        }
        if (settingsFragment == null) {
            settingsFragment = new SettingsFragment();
            tx.add(R.id.fragmentContainer, settingsFragment, TAG_SETTINGS);
        }
        tx.commitNow();
        selectDestination(currentDestination);
    }

    private void setupNavigation() {
        bottomNavigation.setOnItemSelectedListener(item -> {
            if (syncingNavSelection) return true;
            cancelAutoLaunchCountdown();
            return selectDestinationByMenuId(item.getItemId());
        });

        navigationRail.setOnItemSelectedListener(item -> {
            if (syncingNavSelection) return true;
            cancelAutoLaunchCountdown();
            return selectDestinationByMenuId(item.getItemId());
        });
    }

    private boolean selectDestinationByMenuId(int menuId) {
        if (menuId == R.id.nav_launch) {
            selectDestination(DEST_LAUNCH);
            return true;
        }
        if (menuId == R.id.nav_network_voice) {
            selectDestination(DEST_NETWORK_VOICE);
            return true;
        }
        if (menuId == R.id.nav_settings) {
            selectDestination(DEST_SETTINGS);
            return true;
        }
        return false;
    }

    public void selectDestination(int dest) {
        currentDestination = dest;
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();
        if (launchFragment != null) {
            if (dest == DEST_LAUNCH) tx.show(launchFragment); else tx.hide(launchFragment);
        }
        if (networkVoiceFragment != null) {
            if (dest == DEST_NETWORK_VOICE) tx.show(networkVoiceFragment); else tx.hide(networkVoiceFragment);
        }
        if (settingsFragment != null) {
            if (dest == DEST_SETTINGS) tx.show(settingsFragment); else tx.hide(settingsFragment);
        }
        tx.commit();

        int menuId = dest == DEST_NETWORK_VOICE ? R.id.nav_network_voice
                : (dest == DEST_SETTINGS ? R.id.nav_settings : R.id.nav_launch);
        syncingNavSelection = true;
        bottomNavigation.setSelectedItemId(menuId);
        navigationRail.setSelectedItemId(menuId);
        syncingNavSelection = false;

        if (dest == DEST_LAUNCH) {
            tvTopBarTitle.setText(R.string.app_name);
        } else if (dest == DEST_NETWORK_VOICE) {
            tvTopBarTitle.setText(R.string.nav_network_voice);
        } else {
            tvTopBarTitle.setText(R.string.nav_settings);
        }
        refreshTopBarState();
    }

    private void setupHeaderActions() {
        btnTopRunTest.setOnClickListener(v -> {
            if (SequentialLaunchService.isSequenceRunning() || SequentialLaunchService.isCleanupRunning()) {
                cancelRunningServiceWork();
            } else {
                triggerManualLaunchTest();
            }
        });

        btnTopQuickSettings.setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            selectDestination(DEST_SETTINGS);
        });

        findViewById(R.id.btnCancelCountdown).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            Toast.makeText(this, "已取消自動啟動", Toast.LENGTH_SHORT).show();
        });
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentDestination != DEST_LAUNCH) {
                    selectDestination(DEST_LAUNCH);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    /**
     * Switches between BottomNavigationView (compact < 600dp) and NavigationRailView (>= 600dp).
     * Uses real available screenWidthDp (not orientation alone) so 800x480 / 1024x600 / 1280x720
     * car head units and tablets get a cohesive wide Automotive navigation rail without duplicate nav.
     */
    private void applyResponsiveChrome(Configuration config) {
        boolean useRail = config.screenWidthDp >= 600;
        navigationRail.setVisibility(useRail ? View.VISIBLE : View.GONE);
        railDivider.setVisibility(useRail ? View.VISIBLE : View.GONE);
        bottomNavigation.setVisibility(useRail ? View.GONE : View.VISIBLE);
        bottomNavDivider.setVisibility(useRail ? View.GONE : View.VISIBLE);

        tvTopStatusPill.setVisibility(useRail ? View.VISIBLE : View.GONE);
        btnTopRunTest.setVisibility(useRail ? View.VISIBLE : View.GONE);
        btnTopQuickSettings.setVisibility(useRail || currentDestination == DEST_SETTINGS
                ? View.GONE : View.VISIBLE);

        // Keep active indicator pill synced when chrome transitions between compact and wide
        int menuId = currentDestination == DEST_NETWORK_VOICE ? R.id.nav_network_voice
                : (currentDestination == DEST_SETTINGS ? R.id.nav_settings : R.id.nav_launch);
        syncingNavSelection = true;
        bottomNavigation.setSelectedItemId(menuId);
        navigationRail.setSelectedItemId(menuId);
        syncingNavSelection = false;
    }

    public void refreshTopBarState() {
        if (tvTopStatusPill == null || btnTopRunTest == null) return;
        boolean useRail = getResources().getConfiguration().screenWidthDp >= 600;
        btnTopQuickSettings.setVisibility(useRail || currentDestination == DEST_SETTINGS
                ? View.GONE : View.VISIBLE);

        boolean running = SequentialLaunchService.isSequenceRunning()
                || SequentialLaunchService.isCleanupRunning();
        boolean autoEnabled = PrefsManager.isAutoStartEnabled(this);

        if (running) {
            tvTopStatusPill.setText("序列／清理執行中");
            tvTopStatusPill.setTextColor(ContextCompat.getColor(this, R.color.md_primary));
            btnTopRunTest.setText(R.string.btn_cancel_sequence);
            btnTopRunTest.setIconResource(R.drawable.ic_stop);
        } else if (autoEnabled) {
            tvTopStatusPill.setText("自動啟動已就緒");
            tvTopStatusPill.setTextColor(ContextCompat.getColor(this, R.color.status_success));
            btnTopRunTest.setText(R.string.btn_test_launch);
            btnTopRunTest.setIconResource(R.drawable.ic_play_arrow);
        } else {
            tvTopStatusPill.setText("自動啟動已停用");
            tvTopStatusPill.setTextColor(ContextCompat.getColor(this, R.color.md_on_surface_variant));
            btnTopRunTest.setText(R.string.btn_test_launch);
            btnTopRunTest.setIconResource(R.drawable.ic_play_arrow);
        }
    }

    public void triggerManualLaunchTest() {
        cancelAutoLaunchCountdown();
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        if (queue.isEmpty()) {
            Toast.makeText(this, "請先加入至少一個啟動項目", Toast.LENGTH_SHORT).show();
            return;
        }
        triggerSequentialService(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST);
        Toast.makeText(this, "已開始執行序列啟動測試", Toast.LENGTH_SHORT).show();
    }

    public void triggerManualCleanupTest() {
        triggerManualCleanupTest(false);
    }

    public void triggerManualCleanupTest(boolean parkedSafetyConfirmed) {
        cancelAutoLaunchCountdown();
        Intent serviceIntent = new Intent(this, SequentialLaunchService.class);
        serviceIntent.setAction(SequentialLaunchService.ACTION_TEST_CLEANUP);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_PARKED_CONFIRMED, parkedSafetyConfirmed);
        ContextCompat.startForegroundService(this, serviceIntent);
        Toast.makeText(this, "已啟動背景清理測試", Toast.LENGTH_SHORT).show();
    }

    public void triggerTargetedSingleCardTest(java.util.ArrayList<String> targetPackages, boolean parkedConfirmed) {
        cancelAutoLaunchCountdown();
        Intent serviceIntent = new Intent(this, SequentialLaunchService.class);
        serviceIntent.setAction(SequentialLaunchService.ACTION_TEST_SINGLE_CARD_CLEANUP);
        serviceIntent.putStringArrayListExtra(SequentialLaunchService.EXTRA_TARGET_PACKAGES, targetPackages);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_PARKED_CONFIRMED, parkedConfirmed);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_MAX_CARDS,
                targetPackages == null || targetPackages.isEmpty() ? 1 : Math.min(2, targetPackages.size()));
        ContextCompat.startForegroundService(this, serviceIntent);
        Toast.makeText(this, "已啟動停車逐卡無障礙試驗（絕不點擊全部清除）", Toast.LENGTH_SHORT).show();
    }

    public void openFytDiagnosticsSheet() {
        cancelAutoLaunchCountdown();
        if (launchFragment != null && launchFragment.isAdded()) {
            launchFragment.showFytOemDiagnosticsSheet();
        }
    }

    public void cancelRunningServiceWork() {
        Intent cancelIntent = new Intent(this, SequentialLaunchService.class);
        cancelIntent.setAction(SequentialLaunchService.ACTION_CANCEL_SEQUENCE);
        ContextCompat.startForegroundService(this, cancelIntent);
        Toast.makeText(this, "已送出取消指令", Toast.LENGTH_SHORT).show();
    }

    public void resumeInterruptedCheckpoint() {
        cancelAutoLaunchCountdown();
        Intent resumeIntent = new Intent(this, SequentialLaunchService.class);
        resumeIntent.setAction(SequentialLaunchService.ACTION_RESUME_CHECKPOINT);
        ContextCompat.startForegroundService(this, resumeIntent);
        Toast.makeText(this, "已略過清理，繼續執行剩餘啟動項目", Toast.LENGTH_SHORT).show();
    }

    public void dismissInterruptedCheckpoint() {
        cancelAutoLaunchCountdown();
        LaunchSequenceCheckpoint.clearSync(this);
        Intent dismissIntent = new Intent(this, SequentialLaunchService.class);
        dismissIntent.setAction(SequentialLaunchService.ACTION_DISMISS_CHECKPOINT);
        ContextCompat.startForegroundService(this, dismissIntent);
        if (launchFragment != null) {
            launchFragment.refreshDynamicState();
        }
        Toast.makeText(this, "已清除中斷的序列檢查點", Toast.LENGTH_SHORT).show();
    }

    private void maybeStartAutoLaunchCountdown() {
        List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
        if (!PrefsManager.isAutoStartEnabled(this) || queue.isEmpty()) {
            return;
        }
        if (SequentialLaunchService.isSequenceRunning()
                || SequentialLaunchService.shouldSuppressActivityAutoCountdown()) {
            hasAutoTriggeredThisSession = true;
            return;
        }

        hasAutoTriggeredThisSession = true;
        layoutCountdownBanner.setVisibility(View.VISIBLE);
        autoLaunchTimer = new CountDownTimer(3000, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                int sec = (int) Math.ceil(millisUntilFinished / 1000.0);
                tvCountdownText.setText(sec + " 秒後自動執行啟動序列...");
            }

            @Override
            public void onFinish() {
                layoutCountdownBanner.setVisibility(View.GONE);
                triggerSequentialService(LaunchSequenceCoordinator.SOURCE_ACTIVITY_AUTO);
            }
        }.start();
    }

    public void cancelAutoLaunchCountdown() {
        if (autoLaunchTimer != null) {
            autoLaunchTimer.cancel();
            autoLaunchTimer = null;
        }
        if (layoutCountdownBanner != null) {
            layoutCountdownBanner.setVisibility(View.GONE);
        }
    }

    public void reloadAllTabs() {
        if (launchFragment != null) {
            launchFragment.reloadFromPrefs();
        }
        if (networkVoiceFragment != null) {
            networkVoiceFragment.reloadFromPrefs();
        }
        if (settingsFragment != null) {
            settingsFragment.reloadFromPrefs();
        }
        refreshTopBarState();
    }

    private void triggerSequentialService(String source) {
        Intent serviceIntent = new Intent(this, SequentialLaunchService.class);
        serviceIntent.setAction(SequentialLaunchService.ACTION_START_SEQUENCE);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_TRIGGER_SOURCE, source);
        ContextCompat.startForegroundService(this, serviceIntent);
    }

    private void handleDebugQaIntent(Intent intent) {
        int dest = intent.getIntExtra("debug_nav_tab", -1);
        intent.removeExtra("debug_nav_tab");

        String theme = intent.getStringExtra("debug_theme");
        intent.removeExtra("debug_theme");
        String sheet = intent.getStringExtra("debug_open_sheet");
        boolean seedCheckpoint = intent.getBooleanExtra("debug_seed_interrupted_checkpoint", false);
        intent.removeExtra("debug_seed_interrupted_checkpoint");
        boolean clearCheckpoint = intent.getBooleanExtra("debug_clear_checkpoint", false);
        intent.removeExtra("debug_clear_checkpoint");

        if (clearCheckpoint) {
            LaunchSequenceCheckpoint.clearSync(this);
            if (launchFragment != null) launchFragment.refreshDynamicState();
        } else if (seedCheckpoint) {
            List<LaunchItem> q = PrefsManager.getLaunchQueue(this);
            if (!q.isEmpty()) {
                long now = System.currentTimeMillis();
                LaunchSequenceCheckpoint.Checkpoint sample = new LaunchSequenceCheckpoint.Checkpoint(
                        "debug-cp-qa",
                        LaunchSequenceCoordinator.SOURCE_COLD_BOOT,
                        LaunchSequenceCheckpoint.readDeviceBootCount(this),
                        LaunchSequenceCheckpoint.computeQueueFingerprint(q),
                        q.size(),
                        LaunchSequenceCheckpoint.State.CLEANUP_IN_PROGRESS,
                        0,
                        0,
                        true,
                        CleanupMode.RECENTS_A11Y,
                        "IN_PROGRESS",
                        999999,
                        now - 5000L,
                        now - 3000L,
                        now + 600_000L,
                        false,
                        false,
                        "debug_qa_seeded_interruption");
                LaunchSequenceCheckpoint.saveSync(this, sample);
                if (launchFragment != null) launchFragment.refreshDynamicState();
            }
        }

        if (theme != null && !theme.isEmpty()) {
            String normalized = PrefsManager.normalizeThemeMode(theme);
            if (dest >= DEST_LAUNCH && dest <= DEST_SETTINGS) {
                currentDestination = dest;
            }
            if (!normalized.equals(PrefsManager.getThemeMode(this))) {
                PrefsManager.setThemeMode(this, normalized);
                FytAutoStartApp.applySavedThemeMode(this);
                return;
            }
        }
        intent.removeExtra("debug_open_sheet");
        if (dest >= DEST_LAUNCH && dest <= DEST_SETTINGS) {
            selectDestination(dest);
        }
        if (sheet != null && launchFragment != null) {
            rootMainContainer.postDelayed(() -> {
                if (isFinishing() || isDestroyed() || launchFragment == null || !launchFragment.isAdded()) {
                    return;
                }
                if ("cleanup".equals(sheet)) {
                    launchFragment.showCleanupDetailSheet();
                } else if ("edit".equals(sheet)) {
                    launchFragment.openEditSheetForFirstItem();
                } else if ("picker".equals(sheet)) {
                    launchFragment.openAppPickerForAdd();
                } else if ("diagnostics".equals(sheet)) {
                    launchFragment.showDiagnosticLogsDialog();
                } else if ("fyt_diag".equals(sheet)) {
                    launchFragment.showFytOemDiagnosticsSheet();
                }
            }, 350L);
        }
    }
}
