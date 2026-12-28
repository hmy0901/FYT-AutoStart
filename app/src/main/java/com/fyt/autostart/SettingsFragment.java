package com.fyt.autostart;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import rikka.shizuku.Shizuku;

public class SettingsFragment extends Fragment {

    private LinearLayout rootColumns;
    private LinearLayout colPrimary;
    private LinearLayout colSecondary;

    private ChipGroup chipGroupTheme;
    private MaterialSwitch switchReturnHome;
    private MaterialSwitch switchAutoRetry;
    private LinearLayout permissionsListContainer;

    private TextView tvCurrentVersion;
    private MaterialSwitch switchAutoCheckUpdate;
    private MaterialSwitch switchAutoDownloadInstall;
    private MaterialSwitch switchIncludeBeta;
    private TextView tvUpdateChannelStatus;
    private TextView tvUpdateCheckFeedback;
    private MaterialButton btnCheckUpdateNow;
    private TextView tvAboutDetails;

    private ActivityResultLauncher<String[]> locationPermLauncher;
    private ActivityResultLauncher<String> exportBackupLauncher;
    private ActivityResultLauncher<String[]> importBackupLauncher;
    private ActivityResultLauncher<String> exportDiagLauncher;
    private RecentsAccessibilityGateway.Subscription a11yHealthSubscription;

    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener =
            (requestCode, grantResult) -> {
                if (isAdded()) {
                    rebuildPermissionsCenter();
                }
            };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        locationPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> rebuildPermissionsCenter());

        exportBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri != null) writeBackupToUri(uri);
                });

        importBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) readAndImportBackupFromUri(uri);
                });

        exportDiagLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/plain"),
                uri -> {
                    if (uri != null) writeDiagnosticsToUri(uri);
                });

        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        rootColumns = view.findViewById(R.id.settingsRootColumns);
        colPrimary = view.findViewById(R.id.settingsColPrimary);
        colSecondary = view.findViewById(R.id.settingsColSecondary);

        chipGroupTheme = view.findViewById(R.id.chipGroupTheme);
        switchReturnHome = view.findViewById(R.id.switchReturnHome);
        switchAutoRetry = view.findViewById(R.id.switchAutoRetry);
        permissionsListContainer = view.findViewById(R.id.permissionsListContainer);

        tvCurrentVersion = view.findViewById(R.id.tvCurrentVersion);
        switchAutoCheckUpdate = view.findViewById(R.id.switchAutoCheckUpdate);
        switchAutoDownloadInstall = view.findViewById(R.id.switchAutoDownloadInstall);
        switchIncludeBeta = view.findViewById(R.id.switchIncludeBeta);
        tvUpdateChannelStatus = view.findViewById(R.id.tvUpdateChannelStatus);
        tvUpdateCheckFeedback = view.findViewById(R.id.tvUpdateCheckFeedback);
        btnCheckUpdateNow = view.findViewById(R.id.btnCheckUpdateNow);
        tvAboutDetails = view.findViewById(R.id.tvAboutDetails);

        tvCurrentVersion.setText("v" + BuildConfig.VERSION_NAME);
        tvAboutDetails.setText("版本：v" + BuildConfig.VERSION_NAME
                + "（versionCode " + BuildConfig.VERSION_CODE + "）\n"
                + "套件：" + view.getContext().getPackageName() + "\n"
                + "目標平台：Android 10 (API 29) 車機優先，相容 Android 8.0–17 裝置");

        applyResponsiveLayout(getResources().getConfiguration());
        setupListeners(view);
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        // Bind persisted prefs AFTER Android restores saved View state so restored Chip/Switch
        // states from a previous Activity instance can never overwrite updated theme/prefs.
        reloadFromPrefs();
    }

    @Override
    public void onStart() {
        super.onStart();
        Context ctx = getContext();
        if (ctx != null) {
            RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
            if (gw != null) {
                a11yHealthSubscription = gw.observe(health -> {
                    if (getActivity() != null && isAdded()) {
                        getActivity().runOnUiThread(this::rebuildPermissionsCenter);
                    }
                });
            }
        }
    }

    @Override
    public void onStop() {
        if (a11yHealthSubscription != null) {
            a11yHealthSubscription.unsubscribe();
            a11yHealthSubscription = null;
        }
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        rebuildPermissionsCenter();
    }

    public void applyResponsiveLayout(Configuration config) {
        if (rootColumns == null || colPrimary == null || colSecondary == null) return;
        boolean twoCol = config.screenWidthDp >= 840;
        int gapPx = (int) (14 * getResources().getDisplayMetrics().density);

        if (twoCol) {
            rootColumns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lpA.setMarginEnd(gapPx / 2);
            LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lpB.setMarginStart(gapPx / 2);
            colPrimary.setLayoutParams(lpA);
            colSecondary.setLayoutParams(lpB);
        } else {
            rootColumns.setOrientation(LinearLayout.VERTICAL);
            colPrimary.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            colSecondary.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
    }

    public void reloadFromPrefs() {
        Context ctx = getContext();
        if (ctx == null || switchReturnHome == null) return;

        chipGroupTheme.setOnCheckedStateChangeListener(null);
        switchReturnHome.setOnCheckedChangeListener(null);
        switchAutoRetry.setOnCheckedChangeListener(null);
        switchAutoCheckUpdate.setOnCheckedChangeListener(null);
        switchAutoDownloadInstall.setOnCheckedChangeListener(null);
        switchIncludeBeta.setOnCheckedChangeListener(null);

        String theme = PrefsManager.getThemeMode(ctx);
        if (PrefsManager.THEME_LIGHT.equals(theme)) {
            chipGroupTheme.check(R.id.chipThemeLight);
        } else if (PrefsManager.THEME_DARK.equals(theme)) {
            chipGroupTheme.check(R.id.chipThemeDark);
        } else {
            chipGroupTheme.check(R.id.chipThemeSystem);
        }

        switchReturnHome.setChecked(PrefsManager.isReturnHomeEnabled(ctx));
        switchAutoRetry.setChecked(PrefsManager.isAutoRetryFailedLaunchEnabled(ctx));
        switchAutoCheckUpdate.setChecked(PrefsManager.isAutoCheckUpdateEnabled(ctx));
        switchAutoDownloadInstall.setChecked(PrefsManager.isAutoDownloadInstallEnabled(ctx));
        boolean includeBeta = PrefsManager.isIncludeBetaUpdatesEnabled(ctx);
        switchIncludeBeta.setChecked(includeBeta);
        updateChannelStatusLabel(includeBeta);

        chipGroupTheme.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            String chosen = PrefsManager.THEME_SYSTEM;
            if (id == R.id.chipThemeLight) chosen = PrefsManager.THEME_LIGHT;
            else if (id == R.id.chipThemeDark) chosen = PrefsManager.THEME_DARK;
            if (!chosen.equals(PrefsManager.getThemeMode(ctx))) {
                PrefsManager.setThemeMode(ctx, chosen);
                FytAutoStartApp.applySavedThemeMode(ctx);
            }
        });

        switchReturnHome.setOnCheckedChangeListener((b, c) -> PrefsManager.setReturnHomeEnabled(ctx, c));
        switchAutoRetry.setOnCheckedChangeListener((b, c) -> {
            PrefsManager.setAutoRetryFailedLaunchEnabled(ctx, c);
            if (c && !AppLaunchReliabilityHelper.hasUsageStatsPermission(ctx)) {
                Toast.makeText(ctx,
                        "建議於下方「權限中心」開啟使用情況存取權限，才能判定 App 是否成功進入前景",
                        Toast.LENGTH_LONG).show();
            }
        });
        switchAutoCheckUpdate.setOnCheckedChangeListener((b, c) -> PrefsManager.setAutoCheckUpdateEnabled(ctx, c));
        switchAutoDownloadInstall.setOnCheckedChangeListener((b, c) -> PrefsManager.setAutoDownloadInstallEnabled(ctx, c));
        switchIncludeBeta.setOnCheckedChangeListener((b, c) -> {
            PrefsManager.setIncludeBetaUpdatesEnabled(ctx, c);
            updateChannelStatusLabel(c);
        });

        rebuildPermissionsCenter();
    }

    private void updateChannelStatusLabel(boolean includeBeta) {
        if (tvUpdateChannelStatus == null) return;
        if (includeBeta) {
            tvUpdateChannelStatus.setText("目前頻道：正式版 + Beta 測試版（優先安裝較新版本）");
        } else {
            tvUpdateChannelStatus.setText("目前頻道：僅正式版（關閉 Beta 不會強制降級）");
        }
    }

    private void setupListeners(View view) {
        view.findViewById(R.id.btnExportBackup).setOnClickListener(v -> {
            String dateStr = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
            exportBackupLauncher.launch("FYT-AutoStart-Backup-" + dateStr + ".json");
        });

        view.findViewById(R.id.btnImportBackup).setOnClickListener(v ->
                importBackupLauncher.launch(new String[]{"application/json", "text/plain", "*/*"}));

        btnCheckUpdateNow.setOnClickListener(v -> checkUpdatesManually());

        view.findViewById(R.id.btnExportDiagnostics).setOnClickListener(v -> {
            String dateStr = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
            exportDiagLauncher.launch("FYT-AutoStart-Diagnostics-" + dateStr + ".txt");
        });

        View btnRefreshPerms = view.findViewById(R.id.btnRefreshPermissions);
        if (btnRefreshPerms != null) {
            btnRefreshPerms.setOnClickListener(v -> {
                Context ctx = getContext();
                if (ctx == null) return;
                FytDiagnosticManager.refreshAccessibilityLifecycleSnapshot(ctx);
                rebuildPermissionsCenter();
                RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
                if (gw != null) {
                    RecentsAccessibilityGateway.AccessibilityHealth h = gw.snapshot();
                    Toast.makeText(ctx,
                            "已重新檢查：無障礙授權=" + h.getAuthorizationLabel()
                                    + "｜服務連線=" + h.getConnectionLabel(),
                            Toast.LENGTH_SHORT).show();
                }
            });
        }

        view.findViewById(R.id.btnOpenFytDiagnosticsFromSettings).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).openFytDiagnosticsSheet();
            }
        });

        view.findViewById(R.id.btnOpenGithub).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/hmy0901/FYT-AutoStart")));
            } catch (Exception e) {
                Toast.makeText(getContext(), "無法開啟瀏覽器", Toast.LENGTH_SHORT).show();
            }
        });
    }

    // region Permissions Center

    private void rebuildPermissionsCenter() {
        Context ctx = getContext();
        if (ctx == null || permissionsListContainer == null) return;
        permissionsListContainer.removeAllViews();

        // 1. Overlay
        boolean overlayOk = Settings.canDrawOverlays(ctx);
        addPermissionRow(
                "懸浮窗權限（必要）",
                overlayOk ? "已授權・允許背景啟動目標 App" : "未授權・Android 10 背景拉起 App 必備",
                overlayOk ? R.drawable.ic_check_circle : R.drawable.ic_warning,
                overlayOk ? R.color.status_success : R.color.status_warning,
                overlayOk ? "檢視" : "授權",
                () -> openSafeIntent(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.getPackageName())), "無法開啟懸浮窗權限設定"));

        // 2. Battery Optimization
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        addPermissionRow(
                "忽略電池最佳化（建議）",
                batteryOk ? "已授權・降低保活服務遭系統誤殺風險" : "未授權・建議加入防殺白名單",
                batteryOk ? R.drawable.ic_check_circle : R.drawable.ic_warning,
                batteryOk ? R.color.status_success : R.color.status_warning,
                batteryOk ? "檢視" : "授權",
                () -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + ctx.getPackageName())));
                    } catch (Exception e) {
                        openSafeIntent(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                                "無法開啟電池最佳化設定");
                    }
                });

        // 3. Fine Location (Wi-Fi Guard)
        boolean locOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        addPermissionRow(
                "精確定位權限（Wi-Fi 守護選用）",
                locOk ? "已授權・可讀取與切換 Android 10 Wi-Fi SSID" : "未授權・僅使用 Wi-Fi 守護時需要",
                locOk ? R.drawable.ic_check_circle : R.drawable.ic_warning,
                locOk ? R.color.status_success : R.color.md_on_surface_variant,
                locOk ? "已開啟" : "授權",
                this::requestLocationPermissions);

        // 4. Unknown Sources (OTA)
        boolean unknownOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || ctx.getPackageManager().canRequestPackageInstalls();
        addPermissionRow(
                "安裝未知應用程式（OTA 更新選用）",
                unknownOk ? "已授權・下載驗證通過後可喚起系統安裝" : "未授權・使用線上 OTA 更新時需要",
                unknownOk ? R.drawable.ic_check_circle : R.drawable.ic_warning,
                unknownOk ? R.color.status_success : R.color.md_on_surface_variant,
                "設定",
                () -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        openSafeIntent(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + ctx.getPackageName())), "無法開啟未知來源安裝設定");
                    } else {
                        Toast.makeText(ctx, "此 Android 版本無需額外授權", Toast.LENGTH_SHORT).show();
                    }
                });

        // 5. Usage Access (Optional Foreground Verification)
        boolean usageOk = AppLaunchReliabilityHelper.hasUsageStatsPermission(ctx);
        addPermissionRow(
                "使用情況存取權限（選用）",
                usageOk ? "已授權・可驗證 App 是否成功進入前景並判定自動重試"
                        : "未授權（選用）・未授權時不影響啟動，僅不進行前景驗證",
                usageOk ? R.drawable.ic_check_circle : R.drawable.ic_diagnostics,
                usageOk ? R.color.status_success : R.color.md_on_surface_variant,
                "設定",
                () -> openSafeIntent(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                        "無法開啟使用情況存取設定"));

        // 6. Recents Cleanup Accessibility (Dedicated & Isolated — strictly separates Authorization vs Connection)
        RecentsAccessibilityGateway recentsGw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
        RecentsAccessibilityGateway.AccessibilityHealth recentsHealth =
                recentsGw != null ? recentsGw.snapshot() : null;
        String recentsStatus;
        int recentsIcon;
        int recentsTint;
        if (recentsHealth != null) {
            String timeNote = recentsHealth.lastStateChangeWallMs > 0L
                    ? new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(recentsHealth.lastStateChangeWallMs))
                    : "尚未連線";
            String readinessNote;
            if (recentsHealth.hasContradictionOrUnknown()) {
                readinessNote = "狀態未確認（已安全暫停逐卡操作）";
                recentsIcon = R.drawable.ic_warning;
                recentsTint = R.color.status_warning;
            } else if (recentsHealth.isAuthorizedAndConnected()) {
                readinessNote = "可執行停妥手動逐卡測試（更新 " + timeNote + "）";
                recentsIcon = R.drawable.ic_check_circle;
                recentsTint = R.color.status_success;
            } else if (recentsHealth.authorization == RecentsAccessibilityGateway.AuthorizationState.GRANTED) {
                readinessNote = "已授權但未連線，將略過清理不影響啟動（更新 " + timeNote + "）";
                recentsIcon = R.drawable.ic_warning;
                recentsTint = R.color.status_warning;
            } else {
                readinessNote = "未開啟（選用）・不影響 Gemini 語音或基礎啟動";
                recentsIcon = R.drawable.ic_cleaning;
                recentsTint = R.color.md_on_surface_variant;
            }
            recentsStatus = "無障礙授權：" + recentsHealth.getAuthorizationLabel()
                    + "｜服務連線：" + recentsHealth.getConnectionLabel()
                    + "\n" + readinessNote;
        } else {
            recentsStatus = "無障礙授權：未知｜服務連線：未知\n請點「重新檢查狀態」確認";
            recentsIcon = R.drawable.ic_warning;
            recentsTint = R.color.status_warning;
        }
        addPermissionRow(
                "獨立最近任務清理無障礙（選用）",
                recentsStatus,
                recentsIcon,
                recentsTint,
                "設定",
                () -> openSafeIntent(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                        "無法開啟無障礙設定"));

        // 7. Gemini Voice Assist Accessibility (Untouched Minimalist Service)
        boolean assistOk = AssistTriggerAccessibilityService.isServiceEnabled(ctx);
        addPermissionRow(
                "Gemini 語音浮層無障礙（選用）",
                assistOk ? "已開啟・不讀取螢幕內容，專供方控喚起語音浮層"
                        : "未開啟（選用）・零螢幕讀取權限，不影響清理服務",
                assistOk ? R.drawable.ic_check_circle : R.drawable.ic_mic,
                assistOk ? R.color.status_success : R.color.md_on_surface_variant,
                "設定",
                () -> openSafeIntent(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                        "無法開啟無障礙設定"));

        // 8. Shizuku Optional Shell Backend
        boolean shizukuInstalled = ShizukuCleanupBackend.isShizukuInstalled(ctx);
        boolean shizukuAlive = ShizukuCleanupBackend.isBinderAlive();
        boolean shizukuGranted = ShizukuCleanupBackend.isPermissionGranted();
        String shizukuStatus;
        int shizukuColor;
        String shizukuBtn;
        if (!shizukuInstalled) {
            shizukuStatus = "未安裝（選用・車機免裝；手機進階清理可選）";
            shizukuColor = R.color.md_on_surface_variant;
            shizukuBtn = "說明";
        } else if (!shizukuAlive) {
            shizukuStatus = "已安裝但服務未啟動（Android 10 重開機後需重新啟動）";
            shizukuColor = R.color.status_warning;
            shizukuBtn = "說明";
        } else if (!shizukuGranted) {
            shizukuStatus = "服務運行中・尚未授予本 App 權限";
            shizukuColor = R.color.status_warning;
            shizukuBtn = "授權";
        } else {
            shizukuStatus = "已授權且連線中・可用於背景回收與程序驗證";
            shizukuColor = R.color.status_success;
            shizukuBtn = "已就緒";
        }
        addPermissionRow(
                "Shizuku 進階清理（選用）",
                shizukuStatus,
                shizukuGranted ? R.drawable.ic_check_circle : R.drawable.ic_tune,
                shizukuColor,
                shizukuBtn,
                () -> {
                    if (shizukuAlive && !shizukuGranted) {
                        ShizukuCleanupBackend.requestPermission();
                    } else {
                        new MaterialAlertDialogBuilder(ctx)
                                .setTitle("Shizuku 選用進階說明")
                                .setMessage("Shizuku 為完全選用的第三方開源工具：\n"
                                        + "• 手機（Android 11–17）：可透過系統無線偵錯啟動 Shizuku，授權後可執行背景回收並以 pidof 驗證程序狀態。\n"
                                        + "• 車機（Android 10）：不強制安裝；若透過 ADB 啟動，車機重開機後會失效。\n"
                                        + "• 不安裝或不授權 Shizuku 完全不影響其他功能。")
                                .setPositiveButton("了解", null)
                                .show();
                    }
                });
    }

    private void addPermissionRow(String title, String statusText, int iconRes, int tintColorRes,
                                  String actionLabel, Runnable action) {
        Context ctx = getContext();
        if (ctx == null) return;
        View row = LayoutInflater.from(ctx).inflate(R.layout.item_permission_row, permissionsListContainer, false);
        ImageView ivIcon = row.findViewById(R.id.ivPermIcon);
        TextView tvTitle = row.findViewById(R.id.tvPermTitle);
        TextView tvStatus = row.findViewById(R.id.tvPermStatus);
        MaterialButton btnAction = row.findViewById(R.id.btnPermAction);

        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(ContextCompat.getColor(ctx, tintColorRes));
        tvTitle.setText(title);
        tvStatus.setText(statusText);
        btnAction.setText(actionLabel);
        btnAction.setOnClickListener(v -> action.run());

        permissionsListContainer.addView(row);
    }

    private void openSafeIntent(Intent intent, String errorMsg) {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(ctx, errorMsg, Toast.LENGTH_SHORT).show();
        }
    }

    private void requestLocationPermissions() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        perms.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            perms.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        }
        locationPermLauncher.launch(perms.toArray(new String[0]));
    }

    // endregion

    // region Backup & Diagnostics I/O

    private void writeBackupToUri(Uri uri) {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            String json = PrefsManager.exportBackupJson(ctx);
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
            Toast.makeText(ctx, "設定檔匯出成功", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "匯出失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void readAndImportBackupFromUri(Uri uri) {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            StringBuilder sb = new StringBuilder();
            try (InputStream is = ctx.getContentResolver().openInputStream(uri);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            PrefsManager.BackupImportResult result = PrefsManager.importBackupJson(ctx, sb.toString());
            if (result.success) {
                FytAutoStartApp.applySavedThemeMode(ctx);
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).reloadAllTabs();
                } else {
                    reloadFromPrefs();
                }
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("設定檔匯入成功")
                        .setMessage("已原子套用設定：\n• 啟動序列項目：" + result.queueCount
                                + " 筆\n• Wi-Fi SSID 清單：" + result.wifiCount
                                + " 組\n\n（為維護安全，Shizuku 強制停止偏好已重設為關閉，需於本機重新確認）")
                        .setPositiveButton("確定", null)
                        .show();
            } else {
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("設定檔匯入失敗（未更動現有設定）")
                        .setMessage(result.errorMessage)
                        .setPositiveButton("確定", null)
                        .show();
            }
        } catch (Exception e) {
            Toast.makeText(ctx, "讀取檔案失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void writeDiagnosticsToUri(Uri uri) {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            String text = PrefsManager.exportPrivacySafeDiagnosticsText(ctx);
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
            Toast.makeText(ctx, "診斷報告匯出成功（不含敏感資料）", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "匯出診斷報告失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // endregion

    // region OTA Updates

    private void checkUpdatesManually() {
        Context ctx = getContext();
        if (ctx == null) return;
        btnCheckUpdateNow.setEnabled(false);
        btnCheckUpdateNow.setText("正在檢查 GitHub 更新...");
        tvUpdateCheckFeedback.setText("連線 GitHub Releases 檢查中...");

        boolean includeBeta = PrefsManager.isIncludeBetaUpdatesEnabled(ctx);
        GitHubUpdateManager.checkForUpdates(ctx, includeBeta, new GitHubUpdateManager.UpdateCheckCallback() {
            @Override
            public void onUpdateAvailable(GitHubUpdateManager.ReleaseInfo release) {
                if (!isAdded()) return;
                btnCheckUpdateNow.setEnabled(true);
                btnCheckUpdateNow.setText("立即檢查更新");
                String badge = release.isPrerelease ? " [Beta 測試版]" : " [正式版]";
                tvUpdateCheckFeedback.setText("發現新版本：" + release.tagName + badge);
                if (PrefsManager.isAutoDownloadInstallEnabled(ctx)) {
                    GitHubUpdateManager.downloadAndInstall(ctx, release);
                } else {
                    new MaterialAlertDialogBuilder(ctx)
                            .setTitle("發現新版本 " + release.tagName + badge)
                            .setMessage(release.releaseNotes.isEmpty()
                                    ? "是否立即下載並驗證後安裝更新？"
                                    : release.releaseNotes)
                            .setPositiveButton("立即下載安裝", (d, w) ->
                                    GitHubUpdateManager.downloadAndInstall(ctx, release))
                            .setNegativeButton("稍後再說", null)
                            .show();
                }
            }

            @Override
            public void onUpToDate(String currentVersion) {
                if (!isAdded()) return;
                btnCheckUpdateNow.setEnabled(true);
                btnCheckUpdateNow.setText("立即檢查更新");
                tvUpdateCheckFeedback.setText("目前已是最新版本（v" + currentVersion + "，關閉 Beta 不會強制降級）。");
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                btnCheckUpdateNow.setEnabled(true);
                btnCheckUpdateNow.setText("重試檢查更新");
                tvUpdateCheckFeedback.setText(message);
            }
        });
    }

    // endregion
}
