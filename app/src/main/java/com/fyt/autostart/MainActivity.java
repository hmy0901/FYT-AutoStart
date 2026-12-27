package com.fyt.autostart;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static boolean hasAutoTriggeredThisSession = false;

    private LinearLayout layoutCountdownBanner;
    private TextView tvCountdownText;
    private TabLayout tabLayout;
    private ViewPager2 viewPager;

    private LauncherTabFragment launcherTabFragment;
    private NetworkToolsTabFragment networkToolsTabFragment;
    private CountDownTimer autoLaunchTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        layoutCountdownBanner = findViewById(R.id.layoutCountdownBanner);
        tvCountdownText = findViewById(R.id.tvCountdownText);
        tabLayout = findViewById(R.id.tabLayout);
        viewPager = findViewById(R.id.viewPager);

        setupViewPager();
        setupHeaderListeners();

        // Only auto-trigger on fresh launch (savedInstanceState == null) and once per process session
        if (savedInstanceState == null && !hasAutoTriggeredThisSession) {
            maybeStartAutoLaunchCountdown();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (launcherTabFragment != null) {
            launcherTabFragment.rebindOrientationLayout();
        }
    }

    @Override
    protected void onDestroy() {
        cancelAutoLaunchCountdown();
        super.onDestroy();
    }

    private void setupViewPager() {
        launcherTabFragment = new LauncherTabFragment();
        networkToolsTabFragment = new NetworkToolsTabFragment();

        viewPager.setOffscreenPageLimit(2);
        viewPager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                return position == 0 ? launcherTabFragment : networkToolsTabFragment;
            }

            @Override
            public int getItemCount() {
                return 2;
            }
        });

        new TabLayoutMediator(tabLayout, viewPager, (tab, position) -> {
            if (position == 0) {
                tab.setText(R.string.tab_launcher);
            } else {
                tab.setText(R.string.tab_network_tools);
            }
        }).attach();
    }

    private void setupHeaderListeners() {
        findViewById(R.id.btnTestLaunch).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            List<LaunchItem> queue = PrefsManager.getLaunchQueue(this);
            if (queue.isEmpty()) {
                Toast.makeText(this, "請先加入至少一個項目", Toast.LENGTH_SHORT).show();
                return;
            }
            triggerSequentialService(LaunchSequenceCoordinator.SOURCE_MANUAL_TEST);
            Toast.makeText(this, "已開始執行序列啟動測試", Toast.LENGTH_SHORT).show();
        });

        Button btnCancelCountdown = findViewById(R.id.btnCancelCountdown);
        btnCancelCountdown.setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            Toast.makeText(this, "已取消自動啟動", Toast.LENGTH_SHORT).show();
        });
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
        if (launcherTabFragment != null) {
            launcherTabFragment.reloadFromPrefs();
        }
        if (networkToolsTabFragment != null) {
            networkToolsTabFragment.reloadFromPrefs();
        }
    }

    private void triggerSequentialService(String source) {
        Intent serviceIntent = new Intent(this, SequentialLaunchService.class);
        serviceIntent.setAction(SequentialLaunchService.ACTION_START_SEQUENCE);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_TRIGGER_SOURCE, source);
        ContextCompat.startForegroundService(this, serviceIntent);
    }
}
