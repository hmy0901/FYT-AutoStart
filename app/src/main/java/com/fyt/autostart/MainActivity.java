package com.fyt.autostart;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private LinearLayout layoutCountdownBanner;
    private TextView tvCountdownText;
    private TextView tvOverlayStatus;
    private TextView tvBatteryStatus;
    private TextView tvQueueTitle;
    private TextView tvEmptyHint;
    private SwitchCompat switchAutoStart;
    private CheckBox cbReturnHome;
    private RecyclerView rvLaunchQueue;

    private List<LaunchItem> launchQueue;
    private LaunchQueueAdapter queueAdapter;
    private CountDownTimer autoLaunchTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initViews();
        loadDataAndSetupQueue();
        setupListeners();
        maybeStartAutoLaunchCountdown();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionStatus();
    }

    @Override
    protected void onDestroy() {
        cancelAutoLaunchCountdown();
        super.onDestroy();
    }

    private void initViews() {
        layoutCountdownBanner = findViewById(R.id.layoutCountdownBanner);
        tvCountdownText = findViewById(R.id.tvCountdownText);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus);
        tvQueueTitle = findViewById(R.id.tvQueueTitle);
        tvEmptyHint = findViewById(R.id.tvEmptyHint);
        switchAutoStart = findViewById(R.id.switchAutoStart);
        cbReturnHome = findViewById(R.id.cbReturnHome);
        rvLaunchQueue = findViewById(R.id.rvLaunchQueue);
    }

    private void loadDataAndSetupQueue() {
        switchAutoStart.setChecked(PrefsManager.isAutoStartEnabled(this));
        cbReturnHome.setChecked(PrefsManager.isReturnHomeEnabled(this));

        launchQueue = PrefsManager.getLaunchQueue(this);
        queueAdapter = new LaunchQueueAdapter(this, launchQueue, () -> {
            cancelAutoLaunchCountdown();
            PrefsManager.saveLaunchQueue(MainActivity.this, launchQueue);
            updateQueueHeaderAndEmptyState();
        });

        rvLaunchQueue.setLayoutManager(new LinearLayoutManager(this));
        rvLaunchQueue.setAdapter(queueAdapter);

        ItemTouchHelper touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION) {
                    queueAdapter.onItemMove(from, to);
                    return true;
                }
                return false;
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                queueAdapter.refreshOrderBadges();
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                // Swipe disabled; use remove button
            }
        });
        touchHelper.attachToRecyclerView(rvLaunchQueue);

        updateQueueHeaderAndEmptyState();
    }

    private void setupListeners() {
        findViewById(R.id.cardOverlayPerm).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            requestOverlayPermission();
        });

        findViewById(R.id.cardBatteryPerm).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            requestIgnoreBatteryOptimizations();
        });

        switchAutoStart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            cancelAutoLaunchCountdown();
            PrefsManager.setAutoStartEnabled(this, isChecked);
        });

        cbReturnHome.setOnCheckedChangeListener((buttonView, isChecked) -> {
            cancelAutoLaunchCountdown();
            PrefsManager.setReturnHomeEnabled(this, isChecked);
        });

        findViewById(R.id.btnAddApp).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            showAppPickerDialog();
        });

        findViewById(R.id.btnTestLaunch).setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            if (launchQueue.isEmpty()) {
                Toast.makeText(this, "請先加入至少一個應用程式", Toast.LENGTH_SHORT).show();
                return;
            }
            triggerSequentialService("manual_test");
            Toast.makeText(this, "已開始執行序列啟動測試", Toast.LENGTH_SHORT).show();
        });

        Button btnCancelCountdown = findViewById(R.id.btnCancelCountdown);
        btnCancelCountdown.setOnClickListener(v -> {
            cancelAutoLaunchCountdown();
            Toast.makeText(this, "已取消自動啟動", Toast.LENGTH_SHORT).show();
        });
    }

    private void maybeStartAutoLaunchCountdown() {
        if (!PrefsManager.isAutoStartEnabled(this) || launchQueue.isEmpty()) {
            return;
        }
        if (SequentialLaunchService.isSequenceRunning()) {
            return;
        }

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
                triggerSequentialService("activity_auto");
            }
        }.start();
    }

    private void cancelAutoLaunchCountdown() {
        if (autoLaunchTimer != null) {
            autoLaunchTimer.cancel();
            autoLaunchTimer = null;
        }
        if (layoutCountdownBanner != null) {
            layoutCountdownBanner.setVisibility(View.GONE);
        }
    }

    private void triggerSequentialService(String source) {
        Intent serviceIntent = new Intent(this, SequentialLaunchService.class);
        serviceIntent.setAction(SequentialLaunchService.ACTION_START_SEQUENCE);
        serviceIntent.putExtra(SequentialLaunchService.EXTRA_TRIGGER_SOURCE, source);
        ContextCompat.startForegroundService(this, serviceIntent);
    }

    private void updateQueueHeaderAndEmptyState() {
        tvQueueTitle.setText("啟動序列清單 (" + launchQueue.size() + ")");
        if (launchQueue.isEmpty()) {
            tvEmptyHint.setVisibility(View.VISIBLE);
            rvLaunchQueue.setVisibility(View.GONE);
        } else {
            tvEmptyHint.setVisibility(View.GONE);
            rvLaunchQueue.setVisibility(View.VISIBLE);
        }
    }

    private void updatePermissionStatus() {
        boolean overlayGranted = Settings.canDrawOverlays(this);
        if (overlayGranted) {
            tvOverlayStatus.setText(R.string.perm_granted);
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        } else {
            tvOverlayStatus.setText(R.string.perm_missing);
            tvOverlayStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
        }

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean batteryIgnored = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        if (batteryIgnored) {
            tvBatteryStatus.setText(R.string.perm_granted);
            tvBatteryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        } else {
            tvBatteryStatus.setText(R.string.perm_missing);
            tvBatteryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
        }
    }

    private void requestOverlayPermission() {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "無法開啟懸浮窗權限設定頁面", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestIgnoreBatteryOptimizations() {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())
            );
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ex) {
                Toast.makeText(this, "無法開啟電池最佳化設定頁面", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showAppPickerDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_app_picker, null);
        EditText etSearch = dialogView.findViewById(R.id.etSearchApp);
        CheckBox cbShowSystem = dialogView.findViewById(R.id.cbShowSystemApps);
        RecyclerView rvPicker = dialogView.findViewById(R.id.rvAppPicker);

        List<AppPickerAdapter.AppEntry> installedApps = loadLaunchableApps();
        Set<String> addedPackages = new HashSet<>();
        for (LaunchItem item : launchQueue) {
            addedPackages.add(item.getPackageName());
        }

        AppPickerAdapter pickerAdapter = new AppPickerAdapter(this, installedApps, addedPackages, entry -> {
            launchQueue.add(new LaunchItem(entry.packageName, entry.appName, 5));
            PrefsManager.saveLaunchQueue(MainActivity.this, launchQueue);
            queueAdapter.notifyItemInserted(launchQueue.size() - 1);
            updateQueueHeaderAndEmptyState();
        });

        rvPicker.setLayoutManager(new LinearLayoutManager(this));
        rvPicker.setAdapter(pickerAdapter);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                pickerAdapter.setFilter(s.toString(), cbShowSystem.isChecked());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        cbShowSystem.setOnCheckedChangeListener((buttonView, isChecked) ->
                pickerAdapter.setFilter(etSearch.getText().toString(), isChecked));

        new AlertDialog.Builder(this)
                .setTitle("選擇要加入的應用程式")
                .setView(dialogView)
                .setPositiveButton("完成", null)
                .show();
    }

    private List<AppPickerAdapter.AppEntry> loadLaunchableApps() {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
        List<AppPickerAdapter.AppEntry> entries = new ArrayList<>();
        Set<String> seenPackages = new HashSet<>();

        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) {
                continue;
            }
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || seenPackages.contains(pkg)) {
                continue;
            }
            seenPackages.add(pkg);

            ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
            boolean isSystem = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            String label = ri.loadLabel(pm).toString();
            entries.add(new AppPickerAdapter.AppEntry(pkg, label, ri.loadIcon(pm), isSystem));
        }

        Collections.sort(entries, (a, b) -> a.appName.compareToIgnoreCase(b.appName));
        return entries;
    }
}
