package com.fyt.autostart;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class LauncherTabFragment extends Fragment {

    private TextView tvOverlayStatus;
    private TextView tvBatteryStatus;
    private TextView tvUsageStatus;
    private TextView tvQueueTitle;
    private TextView tvEmptyHint;
    private SwitchCompat switchAutoStart;
    private CheckBox cbReturnHome;
    private SwitchCompat switchPreLaunchCleanup;
    private LinearLayout layoutCleanupOptions;
    private RadioGroup rgCleanupScope;
    private RadioGroup rgCleanupWait;
    private SwitchCompat switchAutoRetryLaunch;
    private RecyclerView rvLaunchQueue;

    private List<LaunchItem> launchQueue = new ArrayList<>();
    private LaunchQueueAdapter queueAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_launcher, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        tvOverlayStatus = view.findViewById(R.id.tvOverlayStatus);
        tvBatteryStatus = view.findViewById(R.id.tvBatteryStatus);
        tvUsageStatus = view.findViewById(R.id.tvUsageStatus);
        tvQueueTitle = view.findViewById(R.id.tvQueueTitle);
        tvEmptyHint = view.findViewById(R.id.tvEmptyHint);
        switchAutoStart = view.findViewById(R.id.switchAutoStart);
        cbReturnHome = view.findViewById(R.id.cbReturnHome);
        switchPreLaunchCleanup = view.findViewById(R.id.switchPreLaunchCleanup);
        layoutCleanupOptions = view.findViewById(R.id.layoutCleanupOptions);
        rgCleanupScope = view.findViewById(R.id.rgCleanupScope);
        rgCleanupWait = view.findViewById(R.id.rgCleanupWait);
        switchAutoRetryLaunch = view.findViewById(R.id.switchAutoRetryLaunch);
        rvLaunchQueue = view.findViewById(R.id.rvLaunchQueue);

        setupQueue(view.getContext());
        setupListeners(view);
        reloadFromPrefs();
    }

    @Override
    public void onResume() {
        super.onResume();
        updatePermissionStatus();
    }

    public void reloadFromPrefs() {
        Context ctx = getContext();
        if (ctx == null || switchAutoStart == null) return;
        switchAutoStart.setOnCheckedChangeListener(null);
        cbReturnHome.setOnCheckedChangeListener(null);
        switchPreLaunchCleanup.setOnCheckedChangeListener(null);
        rgCleanupScope.setOnCheckedChangeListener(null);
        rgCleanupWait.setOnCheckedChangeListener(null);
        switchAutoRetryLaunch.setOnCheckedChangeListener(null);

        switchAutoStart.setChecked(PrefsManager.isAutoStartEnabled(ctx));
        cbReturnHome.setChecked(PrefsManager.isReturnHomeEnabled(ctx));

        boolean cleanupEnabled = PrefsManager.isPreLaunchCleanupEnabled(ctx);
        switchPreLaunchCleanup.setChecked(cleanupEnabled);
        layoutCleanupOptions.setVisibility(cleanupEnabled ? View.VISIBLE : View.GONE);

        String scope = PrefsManager.getPreLaunchCleanupScope(ctx);
        rgCleanupScope.check(BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY.equals(scope)
                ? R.id.rbCleanupQueueOnly : R.id.rbCleanupAllUser);

        int waitSec = PrefsManager.getPreLaunchCleanupWaitSeconds(ctx);
        rgCleanupWait.check(waitSecondsToRadioId(waitSec));

        switchAutoRetryLaunch.setChecked(PrefsManager.isAutoRetryFailedLaunchEnabled(ctx));

        switchAutoStart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            notifyUserInteracted();
            PrefsManager.setAutoStartEnabled(ctx, isChecked);
        });
        cbReturnHome.setOnCheckedChangeListener((buttonView, isChecked) -> {
            notifyUserInteracted();
            PrefsManager.setReturnHomeEnabled(ctx, isChecked);
        });
        switchPreLaunchCleanup.setOnCheckedChangeListener((buttonView, isChecked) -> {
            notifyUserInteracted();
            PrefsManager.setPreLaunchCleanupEnabled(ctx, isChecked);
            layoutCleanupOptions.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });
        rgCleanupScope.setOnCheckedChangeListener((group, checkedId) -> {
            notifyUserInteracted();
            String selected = (checkedId == R.id.rbCleanupQueueOnly)
                    ? BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY
                    : BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS;
            PrefsManager.setPreLaunchCleanupScope(ctx, selected);
        });
        rgCleanupWait.setOnCheckedChangeListener((group, checkedId) -> {
            notifyUserInteracted();
            PrefsManager.setPreLaunchCleanupWaitSeconds(ctx, radioIdToWaitSeconds(checkedId));
        });
        switchAutoRetryLaunch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            notifyUserInteracted();
            PrefsManager.setAutoRetryFailedLaunchEnabled(ctx, isChecked);
            if (isChecked && !AppLaunchReliabilityHelper.hasUsageStatsPermission(ctx)) {
                Toast.makeText(ctx,
                        "提示：建議開啟上方「使用情況存取權限」，以便確認 App 是否成功進入前景並判定重試",
                        Toast.LENGTH_LONG).show();
            }
        });

        launchQueue.clear();
        launchQueue.addAll(PrefsManager.getLaunchQueue(ctx));
        if (queueAdapter != null) {
            queueAdapter.notifyDataSetChanged();
        }
        updateQueueHeaderAndEmptyState();
    }

    public void rebindOrientationLayout() {
        if (rvLaunchQueue != null && queueAdapter != null) {
            rvLaunchQueue.getRecycledViewPool().clear();
            rvLaunchQueue.setAdapter(queueAdapter);
        }
    }

    private void notifyUserInteracted() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).cancelAutoLaunchCountdown();
        }
    }

    private void setupQueue(Context ctx) {
        queueAdapter = new LaunchQueueAdapter(ctx, launchQueue, new LaunchQueueAdapter.QueueChangeListener() {
            @Override
            public void onQueueChanged() {
                notifyUserInteracted();
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                updateQueueHeaderAndEmptyState();
            }

            @Override
            public void onEditItem(int position) {
                notifyUserInteracted();
                showEditItemDialog(position);
            }
        });

        rvLaunchQueue.setLayoutManager(new LinearLayoutManager(ctx));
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
            public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder, int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    notifyUserInteracted();
                    if (rvLaunchQueue.getParent() != null) {
                        rvLaunchQueue.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    triggerHapticFeedback();
                    if (viewHolder != null) {
                        viewHolder.itemView.setAlpha(0.85f);
                    }
                }
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                viewHolder.itemView.setAlpha(1.0f);
                if (rvLaunchQueue.getParent() != null) {
                    rvLaunchQueue.getParent().requestDisallowInterceptTouchEvent(false);
                }
                queueAdapter.refreshOrderBadges();
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }
        });
        touchHelper.attachToRecyclerView(rvLaunchQueue);
    }

    private void triggerHapticFeedback() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            Vibrator vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    vibrator.vibrate(35);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void setupListeners(View view) {
        view.findViewById(R.id.cardOverlayPerm).setOnClickListener(v -> {
            notifyUserInteracted();
            requestOverlayPermission();
        });

        view.findViewById(R.id.cardBatteryPerm).setOnClickListener(v -> {
            notifyUserInteracted();
            requestIgnoreBatteryOptimizations();
        });

        view.findViewById(R.id.cardUsagePerm).setOnClickListener(v -> {
            notifyUserInteracted();
            requestUsageAccessPermission();
        });

        view.findViewById(R.id.btnViewDiagnostics).setOnClickListener(v -> {
            notifyUserInteracted();
            showDiagnosticLogsDialog();
        });

        view.findViewById(R.id.btnAddApp).setOnClickListener(v -> {
            notifyUserInteracted();
            showAppPickerDialog(-1);
        });

        view.findViewById(R.id.btnAddControl).setOnClickListener(v -> {
            notifyUserInteracted();
            showControlActionPickerDialog();
        });
    }

    private void appendQueueItem(LaunchItem item) {
        Context ctx = getContext();
        if (ctx == null) return;
        launchQueue.add(item);
        PrefsManager.saveLaunchQueue(ctx, launchQueue);
        queueAdapter.notifyItemInserted(launchQueue.size() - 1);
        updateQueueHeaderAndEmptyState();
    }

    private void updateQueueHeaderAndEmptyState() {
        if (tvQueueTitle == null) return;
        tvQueueTitle.setText("啟動序列清單 (" + launchQueue.size() + ")（可長按拖曳排序）");
        if (launchQueue.isEmpty()) {
            tvEmptyHint.setVisibility(View.VISIBLE);
            rvLaunchQueue.setVisibility(View.GONE);
        } else {
            tvEmptyHint.setVisibility(View.GONE);
            rvLaunchQueue.setVisibility(View.VISIBLE);
        }
    }

    private void updatePermissionStatus() {
        Context ctx = getContext();
        if (ctx == null || tvOverlayStatus == null) return;

        boolean overlayGranted = Settings.canDrawOverlays(ctx);
        if (overlayGranted) {
            tvOverlayStatus.setText(R.string.perm_granted);
            tvOverlayStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green));
        } else {
            tvOverlayStatus.setText(R.string.perm_missing);
            tvOverlayStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber));
        }

        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean batteryIgnored = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        if (batteryIgnored) {
            tvBatteryStatus.setText(R.string.perm_granted);
            tvBatteryStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green));
        } else {
            tvBatteryStatus.setText(R.string.perm_missing);
            tvBatteryStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber));
        }

        if (tvUsageStatus != null) {
            boolean usageGranted = AppLaunchReliabilityHelper.hasUsageStatsPermission(ctx);
            if (usageGranted) {
                tvUsageStatus.setText("✓ 已授權（可確認 App 是否成功顯示前景）");
                tvUsageStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green));
            } else {
                tvUsageStatus.setText(R.string.perm_optional_missing);
                tvUsageStatus.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            }
        }
    }

    private void requestUsageAccessPermission() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            Toast.makeText(ctx, "請於清單中找到本 App 並開啟「允許使用情況存取權」", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "無法開啟使用情況存取設定頁面", Toast.LENGTH_SHORT).show();
        }
    }

    private void showDiagnosticLogsDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        List<String> logs = PrefsManager.getDiagnosticLogs(ctx);
        String message;
        if (logs.isEmpty()) {
            message = "目前尚無啟動診斷紀錄。執行開機啟動或「立即測試序列啟動」後將記錄於此。";
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = logs.size() - 1; i >= 0; i--) {
                sb.append(logs.get(i)).append('\n');
            }
            message = sb.toString().trim();
        }

        new AlertDialog.Builder(ctx)
                .setTitle("最近啟動診斷紀錄（最新在最上）")
                .setMessage(message)
                .setPositiveButton("關閉", null)
                .setNeutralButton("清除紀錄", (d, w) -> {
                    PrefsManager.clearDiagnosticLogs(ctx);
                    Toast.makeText(ctx, "已清除啟動診斷紀錄", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static int waitSecondsToRadioId(int seconds) {
        switch (seconds) {
            case 1:
                return R.id.rbWait1;
            case 3:
                return R.id.rbWait3;
            case 5:
                return R.id.rbWait5;
            case 10:
                return R.id.rbWait10;
            case 2:
            default:
                return R.id.rbWait2;
        }
    }

    private static int radioIdToWaitSeconds(int radioId) {
        if (radioId == R.id.rbWait1) return 1;
        if (radioId == R.id.rbWait3) return 3;
        if (radioId == R.id.rbWait5) return 5;
        if (radioId == R.id.rbWait10) return 10;
        return 2;
    }

    private void requestOverlayPermission() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + ctx.getPackageName())));
        } catch (Exception e) {
            Toast.makeText(ctx, "無法開啟懸浮窗權限設定頁面", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestIgnoreBatteryOptimizations() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + ctx.getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ex) {
                Toast.makeText(ctx, "無法開啟電池最佳化設定頁面", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showEditItemDialog(int position) {
        if (position < 0 || position >= launchQueue.size()) return;
        LaunchItem item = launchQueue.get(position);
        switch (item.getType()) {
            case LaunchItem.TYPE_VOLUME:
                showVolumeConfigDialog(position, item.getVolumePercent());
                break;
            case LaunchItem.TYPE_MEDIA_KEY:
                showMediaKeyConfigDialog(position, item);
                break;
            case LaunchItem.TYPE_PLAYLIST_SEARCH:
                showPlaylistSearchConfigDialog(position, item);
                break;
            case LaunchItem.TYPE_APP:
            default:
                showAppOptionsDialog(position, item);
                break;
        }
    }

    private void showAppOptionsDialog(int editPosition, LaunchItem item) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvInfo = new TextView(ctx);
        tvInfo.setText(item.getAppName() + "\n" + item.getPackageName());
        tvInfo.setPadding(0, 0, 0, pad / 2);
        container.addView(tvInfo);

        CheckBox cbRecreateTask = new CheckBox(ctx);
        cbRecreateTask.setText("以重建任務模式啟動 (NEW_TASK + CLEAR_TASK)");
        cbRecreateTask.setChecked(item.isRecreateTask());
        container.addView(cbRecreateTask);

        TextView tvHint = new TextView(ctx);
        tvHint.setTextSize(12f);
        tvHint.setPadding(0, 4, 0, pad / 2);
        tvHint.setText("僅套用至此 App（例如休眠喚醒後偶發無法顯示的 Google 相簿）；不等於強制停止。");
        container.addView(tvHint);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("應用程式啟動選項")
                .setView(container)
                .setPositiveButton("儲存", (d, w) -> {
                    item.setRecreateTask(cbRecreateTask.isChecked());
                    PrefsManager.saveLaunchQueue(ctx, launchQueue);
                    queueAdapter.notifyItemChanged(editPosition);
                })
                .setNeutralButton("更換應用程式", (d, w) -> showAppPickerDialog(editPosition))
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
    }

    private void showAppPickerDialog(int editPosition) {
        Context ctx = getContext();
        if (ctx == null) return;
        View dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_app_picker, null);
        EditText etSearch = dialogView.findViewById(R.id.etSearchApp);
        CheckBox cbShowSystem = dialogView.findViewById(R.id.cbShowSystemApps);
        RecyclerView rvPicker = dialogView.findViewById(R.id.rvAppPicker);

        List<AppPickerAdapter.AppEntry> installedApps = loadLaunchableApps();
        Set<String> addedPackages = new HashSet<>();
        if (editPosition < 0) {
            for (LaunchItem item : launchQueue) {
                if (LaunchItem.TYPE_APP.equals(item.getType())) {
                    addedPackages.add(item.getPackageName());
                }
            }
        }

        final AlertDialog[] dialogHolder = new AlertDialog[1];
        AppPickerAdapter pickerAdapter = new AppPickerAdapter(ctx, installedApps, addedPackages, entry -> {
            if (editPosition >= 0 && editPosition < launchQueue.size()) {
                LaunchItem existing = launchQueue.get(editPosition);
                existing.setPackageName(entry.packageName);
                existing.setAppName(entry.appName);
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                queueAdapter.notifyItemChanged(editPosition);
                if (dialogHolder[0] != null) dialogHolder[0].dismiss();
            } else {
                appendQueueItem(LaunchItem.createApp(entry.packageName, entry.appName, 5));
            }
        });

        rvPicker.setLayoutManager(new LinearLayoutManager(ctx));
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

        dialogHolder[0] = new AlertDialog.Builder(ctx)
                .setTitle(editPosition >= 0 ? "替換啟動應用程式" : "選擇要加入的應用程式")
                .setView(dialogView)
                .setPositiveButton(editPosition >= 0 ? "取消" : "完成", null)
                .show();
    }

    private void showControlActionPickerDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        String[] options = new String[]{
                "設定媒體音量 (0% ~ 100%)",
                "媒體播放控制 (播放 / 暫停 / 下一首 / 上一首)",
                "播放指定歌單 / 關鍵字"
        };
        new AlertDialog.Builder(ctx)
                .setTitle("選擇要加入的控制動作")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showVolumeConfigDialog(-1, 50);
                    } else if (which == 1) {
                        showMediaKeyConfigDialog(-1, null);
                    } else if (which == 2) {
                        showPlaylistSearchConfigDialog(-1, null);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showVolumeConfigDialog(int editPosition, int initialPercent) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvPercent = new TextView(ctx);
        tvPercent.setTextSize(16f);
        tvPercent.setText("媒體音量：" + initialPercent + "%");

        SeekBar seekBar = new SeekBar(ctx);
        seekBar.setMax(100);
        seekBar.setProgress(initialPercent);
        seekBar.setPadding(0, pad / 2, 0, pad / 2);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvPercent.setText("媒體音量：" + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        container.addView(tvPercent);
        container.addView(seekBar);

        new AlertDialog.Builder(ctx)
                .setTitle(editPosition >= 0 ? "編輯媒體音量" : "設定媒體音量")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (d, w) -> {
                    if (editPosition >= 0 && editPosition < launchQueue.size()) {
                        launchQueue.get(editPosition).setVolumePercent(seekBar.getProgress());
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createVolume(seekBar.getProgress(), 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showMediaKeyConfigDialog(int editPosition, @Nullable LaunchItem existing) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvActionLabel = new TextView(ctx);
        tvActionLabel.setText("控制動作：");
        container.addView(tvActionLabel);

        final String[] labels = new String[]{
                "播放 (Play)",
                "暫停 (Pause)",
                "下一首 (Next)",
                "上一首 (Previous)"
        };
        final String[] actions = new String[]{
                LaunchItem.MEDIA_PLAY,
                LaunchItem.MEDIA_PAUSE,
                LaunchItem.MEDIA_NEXT,
                LaunchItem.MEDIA_PREVIOUS
        };

        RadioGroup radioGroup = new RadioGroup(ctx);
        String currentAction = existing != null ? existing.getMediaAction() : LaunchItem.MEDIA_PLAY;
        int checkedId = 0;
        for (int i = 0; i < labels.length; i++) {
            RadioButton rb = new RadioButton(ctx);
            rb.setId(View.generateViewId());
            rb.setText(labels[i]);
            rb.setTag(actions[i]);
            radioGroup.addView(rb);
            if (actions[i].equals(currentAction) || (i == 0 && checkedId == 0)) {
                checkedId = rb.getId();
            }
        }
        radioGroup.check(checkedId);
        container.addView(radioGroup);

        TextView tvTargetLabel = new TextView(ctx);
        tvTargetLabel.setText("目標播放器：");
        tvTargetLabel.setPadding(0, pad / 2, 0, 4);
        container.addView(tvTargetLabel);

        final String[] selectedPkg = new String[]{
                existing != null ? existing.getTargetPackage() : LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS
        };
        final String[] selectedName = new String[]{
                existing != null ? existing.getTargetAppName() : ""
        };

        Button btnPickTarget = new Button(ctx);
        updateMediaTargetButtonText(btnPickTarget, selectedPkg[0], selectedName[0]);
        btnPickTarget.setOnClickListener(v -> showMediaTargetPickerDialog((pkg, name) -> {
            selectedPkg[0] = pkg;
            selectedName[0] = name;
            updateMediaTargetButtonText(btnPickTarget, pkg, name);
        }));
        container.addView(btnPickTarget);

        new AlertDialog.Builder(ctx)
                .setTitle(editPosition >= 0 ? "修改媒體播放控制動作" : "新增媒體播放控制動作")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (dialog, which) -> {
                    int checked = radioGroup.getCheckedRadioButtonId();
                    View rb = radioGroup.findViewById(checked);
                    String chosenAction = rb != null && rb.getTag() != null
                            ? rb.getTag().toString() : LaunchItem.MEDIA_PLAY;

                    if (editPosition >= 0 && editPosition < launchQueue.size() && existing != null) {
                        existing.setMediaAction(chosenAction);
                        existing.setTargetPackage(selectedPkg[0]);
                        existing.setTargetAppName(selectedName[0]);
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createMediaKey(
                                chosenAction, selectedPkg[0], selectedName[0], 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateMediaTargetButtonText(Button btn, String pkg, String name) {
        if (LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS.equals(pkg)) {
            btn.setText("自動鎖定前一個啟動的 App（點擊變更）");
        } else if (pkg == null || pkg.isEmpty()) {
            btn.setText("不指定（全域媒體按鍵）");
        } else {
            String label = (name == null || name.isEmpty()) ? pkg : name;
            btn.setText(label + " (" + pkg + ")");
        }
    }

    private void showMediaTargetPickerDialog(PlayerSelectedCallback callback) {
        Context ctx = getContext();
        if (ctx == null) return;
        List<AppPickerAdapter.AppEntry> apps = loadLaunchableApps();
        String[] labels = new String[apps.size() + 2];
        labels[0] = "自動鎖定前一個啟動的 App（推薦）";
        labels[1] = "不指定（發送全域媒體按鍵）";
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 2] = apps.get(i).appName + " (" + apps.get(i).packageName + ")";
        }

        new AlertDialog.Builder(ctx)
                .setTitle("選擇接收媒體按鍵的目標播放器")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        callback.onSelected(LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS, "");
                    } else if (which == 1) {
                        callback.onSelected("", "");
                    } else {
                        AppPickerAdapter.AppEntry entry = apps.get(which - 2);
                        callback.onSelected(entry.packageName, entry.appName);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPlaylistSearchConfigDialog(int editPosition, @Nullable LaunchItem existing) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvQueryLabel = new TextView(ctx);
        tvQueryLabel.setText("歌單名稱或搜尋關鍵字：");
        EditText etQuery = new EditText(ctx);
        etQuery.setHint("例如：我喜歡的音樂、周杰倫");
        etQuery.setSingleLine(true);
        if (existing != null) {
            etQuery.setText(existing.getSearchQuery());
        }

        TextView tvPlayerLabel = new TextView(ctx);
        tvPlayerLabel.setText("目標播放器：");
        tvPlayerLabel.setPadding(0, pad, 0, 4);

        final String[] selectedPkg = new String[]{existing != null ? existing.getTargetPackage() : ""};
        final String[] selectedName = new String[]{existing != null ? existing.getTargetAppName() : ""};

        Button btnPickPlayer = new Button(ctx);
        if (selectedPkg[0].isEmpty()) {
            btnPickPlayer.setText("系統預設（點擊指定 App）");
        } else {
            String label = selectedName[0].isEmpty() ? selectedPkg[0] : selectedName[0];
            btnPickPlayer.setText(label + " (" + selectedPkg[0] + ")");
        }
        btnPickPlayer.setOnClickListener(v -> showSinglePlayerPickerDialog((pkg, name) -> {
            selectedPkg[0] = pkg;
            selectedName[0] = name;
            if (pkg.isEmpty()) {
                btnPickPlayer.setText("系統預設（點擊指定 App）");
            } else {
                btnPickPlayer.setText(name + " (" + pkg + ")");
            }
        }));

        container.addView(tvQueryLabel);
        container.addView(etQuery);
        container.addView(tvPlayerLabel);
        container.addView(btnPickPlayer);

        new AlertDialog.Builder(ctx)
                .setTitle(editPosition >= 0 ? "編輯播放指定歌單 / 關鍵字" : "播放指定歌單 / 關鍵字")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (d, w) -> {
                    String query = etQuery.getText().toString().trim();
                    if (query.isEmpty()) {
                        Toast.makeText(ctx, "請輸入歌單名稱或關鍵字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (editPosition >= 0 && editPosition < launchQueue.size() && existing != null) {
                        existing.setSearchQuery(query);
                        existing.setTargetPackage(selectedPkg[0]);
                        existing.setTargetAppName(selectedName[0]);
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createPlaylistSearch(
                                query, selectedPkg[0], selectedName[0], 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private interface PlayerSelectedCallback {
        void onSelected(String pkg, String name);
    }

    private void showSinglePlayerPickerDialog(PlayerSelectedCallback callback) {
        Context ctx = getContext();
        if (ctx == null) return;
        List<AppPickerAdapter.AppEntry> apps = loadLaunchableApps();
        String[] labels = new String[apps.size() + 1];
        labels[0] = "系統預設（不指定播放器）";
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 1] = apps.get(i).appName + " (" + apps.get(i).packageName + ")";
        }

        new AlertDialog.Builder(ctx)
                .setTitle("選擇目標播放器")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        callback.onSelected("", "");
                    } else {
                        AppPickerAdapter.AppEntry entry = apps.get(which - 1);
                        callback.onSelected(entry.packageName, entry.appName);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private List<AppPickerAdapter.AppEntry> loadLaunchableApps() {
        Context ctx = getContext();
        if (ctx == null) return Collections.emptyList();
        PackageManager pm = ctx.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
        List<AppPickerAdapter.AppEntry> entries = new ArrayList<>();
        Set<String> seenPackages = new HashSet<>();

        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || seenPackages.contains(pkg)) continue;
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
