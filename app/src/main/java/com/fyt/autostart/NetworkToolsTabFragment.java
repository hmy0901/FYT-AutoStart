package com.fyt.autostart;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class NetworkToolsTabFragment extends Fragment {

    private TextView tvLocationStatus;
    private SwitchCompat switchWifiGuard;
    private SwitchCompat switchWifiBootConnect;
    private RecyclerView rvWifiSsids;
    private TextView tvWifiEmptyHint;

    private SwitchCompat switchBtAutoReconnect;
    private TextView tvBtTargetDevice;

    private SwitchCompat switchGeminiDirectMode;
    private TextView tvA11yAssistStatus;

    private TextView tvCurrentVersion;
    private TextView tvUpdateChannelStatus;
    private SwitchCompat switchAutoCheckUpdate;
    private SwitchCompat switchAutoDownloadInstall;
    private SwitchCompat switchIncludeBeta;

    private final List<String> wifiSsids = new ArrayList<>();
    private WifiSsidAdapter wifiAdapter;

    private ActivityResultLauncher<String[]> locationPermLauncher;
    private ActivityResultLauncher<String> exportBackupLauncher;
    private ActivityResultLauncher<String[]> importBackupLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        locationPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> updateLocationStatus());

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
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_network_tools, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        tvLocationStatus = view.findViewById(R.id.tvLocationStatus);
        switchWifiGuard = view.findViewById(R.id.switchWifiGuard);
        switchWifiBootConnect = view.findViewById(R.id.switchWifiBootConnect);
        rvWifiSsids = view.findViewById(R.id.rvWifiSsids);
        tvWifiEmptyHint = view.findViewById(R.id.tvWifiEmptyHint);

        switchBtAutoReconnect = view.findViewById(R.id.switchBtAutoReconnect);
        tvBtTargetDevice = view.findViewById(R.id.tvBtTargetDevice);

        switchGeminiDirectMode = view.findViewById(R.id.switchGeminiDirectMode);
        tvA11yAssistStatus = view.findViewById(R.id.tvA11yAssistStatus);

        tvCurrentVersion = view.findViewById(R.id.tvCurrentVersion);
        tvUpdateChannelStatus = view.findViewById(R.id.tvUpdateChannelStatus);
        switchAutoCheckUpdate = view.findViewById(R.id.switchAutoCheckUpdate);
        switchAutoDownloadInstall = view.findViewById(R.id.switchAutoDownloadInstall);
        switchIncludeBeta = view.findViewById(R.id.switchIncludeBeta);

        tvCurrentVersion.setText("目前版本：v" + BuildConfig.VERSION_NAME);

        wifiAdapter = new WifiSsidAdapter(view.getContext(), wifiSsids, () -> {
            PrefsManager.saveWifiSsidList(view.getContext(), wifiSsids);
            updateWifiEmptyState();
        });
        rvWifiSsids.setLayoutManager(new LinearLayoutManager(view.getContext()));
        rvWifiSsids.setAdapter(wifiAdapter);

        setupListeners(view);
        reloadFromPrefs();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateLocationStatus();
        updateA11yAssistStatus();
    }

    public void reloadFromPrefs() {
        Context ctx = getContext();
        if (ctx == null || switchWifiGuard == null) return;

        detachSwitchListeners();

        switchWifiGuard.setChecked(PrefsManager.isWifiGuardEnabled(ctx));
        switchWifiBootConnect.setChecked(PrefsManager.isWifiBootConnectEnabled(ctx));

        wifiSsids.clear();
        wifiSsids.addAll(PrefsManager.getWifiSsidList(ctx));
        if (wifiAdapter != null) wifiAdapter.notifyDataSetChanged();
        updateWifiEmptyState();

        switchBtAutoReconnect.setChecked(PrefsManager.isBluetoothAutoReconnectEnabled(ctx));
        updateBtTargetLabel();

        switchGeminiDirectMode.setChecked(PrefsManager.isGeminiDirectVoiceMode(ctx));

        switchAutoCheckUpdate.setChecked(PrefsManager.isAutoCheckUpdateEnabled(ctx));
        switchAutoDownloadInstall.setChecked(PrefsManager.isAutoDownloadInstallEnabled(ctx));
        boolean includeBeta = PrefsManager.isIncludeBetaUpdatesEnabled(ctx);
        switchIncludeBeta.setChecked(includeBeta);
        updateChannelStatusLabel(includeBeta);

        attachSwitchListeners();
    }

    private void updateChannelStatusLabel(boolean includeBeta) {
        if (tvUpdateChannelStatus == null) return;
        if (includeBeta) {
            tvUpdateChannelStatus.setText("目前頻道：正式版 + Beta 測試版（優先安裝較新版本）");
        } else {
            tvUpdateChannelStatus.setText("目前頻道：僅正式版（關閉 Beta 不會強制降級）");
        }
    }

    private void detachSwitchListeners() {
        switchWifiGuard.setOnCheckedChangeListener(null);
        switchWifiBootConnect.setOnCheckedChangeListener(null);
        switchBtAutoReconnect.setOnCheckedChangeListener(null);
        switchGeminiDirectMode.setOnCheckedChangeListener(null);
        switchAutoCheckUpdate.setOnCheckedChangeListener(null);
        switchAutoDownloadInstall.setOnCheckedChangeListener(null);
        switchIncludeBeta.setOnCheckedChangeListener(null);
    }

    private void attachSwitchListeners() {
        Context ctx = getContext();
        if (ctx == null) return;
        switchWifiGuard.setOnCheckedChangeListener((b, c) -> PrefsManager.setWifiGuardEnabled(ctx, c));
        switchWifiBootConnect.setOnCheckedChangeListener((b, c) -> PrefsManager.setWifiBootConnectEnabled(ctx, c));
        switchBtAutoReconnect.setOnCheckedChangeListener((b, c) -> PrefsManager.setBluetoothAutoReconnectEnabled(ctx, c));
        switchGeminiDirectMode.setOnCheckedChangeListener((b, c) -> PrefsManager.setGeminiDirectVoiceMode(ctx, c));
        switchAutoCheckUpdate.setOnCheckedChangeListener((b, c) -> PrefsManager.setAutoCheckUpdateEnabled(ctx, c));
        switchAutoDownloadInstall.setOnCheckedChangeListener((b, c) -> PrefsManager.setAutoDownloadInstallEnabled(ctx, c));
        switchIncludeBeta.setOnCheckedChangeListener((b, c) -> {
            PrefsManager.setIncludeBetaUpdatesEnabled(ctx, c);
            updateChannelStatusLabel(c);
        });
    }

    private void setupListeners(View view) {
        view.findViewById(R.id.cardLocationPerm).setOnClickListener(v -> requestLocationPermissions());
        view.findViewById(R.id.btnGrantLocation).setOnClickListener(v -> requestLocationPermissions());

        view.findViewById(R.id.btnAddWifiManual).setOnClickListener(v -> showManualWifiDialog());
        view.findViewById(R.id.btnScanWifi).setOnClickListener(v -> showScanWifiDialog());
        view.findViewById(R.id.btnTestWifi).setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx == null) return;
            if (wifiSsids.isEmpty()) {
                Toast.makeText(ctx, "請先加入至少一組 Wi-Fi SSID", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(ctx, SequentialLaunchService.class);
            intent.setAction(SequentialLaunchService.ACTION_TEST_WIFI);
            ContextCompat.startForegroundService(ctx, intent);
            Toast.makeText(ctx, "已觸發 Wi-Fi 優先級連線測試", Toast.LENGTH_SHORT).show();
        });

        view.findViewById(R.id.btnPickBtDevice).setOnClickListener(v -> showPairedBluetoothPicker());

        view.findViewById(R.id.cardA11yAssistPerm).setOnClickListener(v -> openAccessibilitySettings());
        view.findViewById(R.id.btnGrantA11yAssist).setOnClickListener(v -> openAccessibilitySettings());

        view.findViewById(R.id.btnOpenAssistSettings).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                } catch (Exception ex) {
                    Toast.makeText(getContext(), "無法開啟系統數位助理設定", Toast.LENGTH_SHORT).show();
                }
            }
        });

        view.findViewById(R.id.btnTestGemini).setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx != null) {
                startActivity(new Intent(ctx, GeminiVoiceBridgeActivity.class));
            }
        });

        view.findViewById(R.id.btnExportBackup).setOnClickListener(v -> {
            String dateStr = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
            exportBackupLauncher.launch("FYT-AutoStart-Backup-" + dateStr + ".json");
        });

        view.findViewById(R.id.btnImportBackup).setOnClickListener(v ->
                importBackupLauncher.launch(new String[]{"application/json", "text/plain", "*/*"}));

        view.findViewById(R.id.btnCheckUpdateNow).setOnClickListener(v -> checkUpdatesManually());
        view.findViewById(R.id.btnUnknownSourcePerm).setOnClickListener(v -> openUnknownSourcesSettings());
    }

    private void updateLocationStatus() {
        Context ctx = getContext();
        if (ctx == null || tvLocationStatus == null) return;
        boolean fineGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (fineGranted) {
            tvLocationStatus.setText("✓ 已授權精確定位");
            tvLocationStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green));
        } else {
            tvLocationStatus.setText("✗ 未授權（點擊一鍵授權）");
            tvLocationStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber));
        }
    }

    private void updateA11yAssistStatus() {
        Context ctx = getContext();
        if (ctx == null || tvA11yAssistStatus == null) return;
        boolean enabled = AssistTriggerAccessibilityService.isServiceEnabled(ctx);
        if (enabled) {
            tvA11yAssistStatus.setText("✓ 已開啟（可模擬 OK Google 語音浮層）");
            tvA11yAssistStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_green));
        } else {
            tvA11yAssistStatus.setText("✗ 未開啟（點擊前往授權）");
            tvA11yAssistStatus.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber));
        }
    }

    private void openAccessibilitySettings() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(ctx, "請於已安裝服務中開啟「FYT 語音助理浮層觸發」", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "無法開啟無障礙設定頁面", Toast.LENGTH_SHORT).show();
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

    private void showManualWifiDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        EditText et = new EditText(ctx);
        et.setHint("輸入 Wi-Fi 名稱 (SSID)");
        et.setSingleLine(true);

        new AlertDialog.Builder(ctx)
                .setTitle("手動新增 Wi-Fi SSID")
                .setView(et)
                .setPositiveButton("新增", (d, w) -> addWifiSsid(et.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void showScanWifiDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(ctx, "請先授權「精確定位權限」才能掃描附近 Wi-Fi", Toast.LENGTH_SHORT).show();
            requestLocationPermissions();
            return;
        }

        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return;
        wm.startScan();
        List<ScanResult> results = wm.getScanResults();
        Set<String> uniqueSsids = new LinkedHashSet<>();
        if (results != null) {
            for (ScanResult sr : results) {
                if (sr.SSID != null && !sr.SSID.trim().isEmpty()) {
                    uniqueSsids.add(sr.SSID.trim());
                }
            }
        }

        if (uniqueSsids.isEmpty()) {
            Toast.makeText(ctx, "尚未掃描到可用 Wi-Fi，請稍後再試或手動輸入", Toast.LENGTH_SHORT).show();
            return;
        }

        String[] items = uniqueSsids.toArray(new String[0]);
        new AlertDialog.Builder(ctx)
                .setTitle("選擇附近的 Wi-Fi SSID")
                .setItems(items, (d, which) -> addWifiSsid(items[which]))
                .setNegativeButton("取消", null)
                .show();
    }

    private void addWifiSsid(String ssid) {
        Context ctx = getContext();
        if (ctx == null || ssid.isEmpty()) return;
        if (wifiSsids.contains(ssid)) {
            Toast.makeText(ctx, "此 SSID 已在優先級清單中", Toast.LENGTH_SHORT).show();
            return;
        }
        wifiSsids.add(ssid);
        PrefsManager.saveWifiSsidList(ctx, wifiSsids);
        wifiAdapter.notifyItemInserted(wifiSsids.size() - 1);
        updateWifiEmptyState();
    }

    private void updateWifiEmptyState() {
        if (tvWifiEmptyHint == null) return;
        if (wifiSsids.isEmpty()) {
            tvWifiEmptyHint.setVisibility(View.VISIBLE);
            rvWifiSsids.setVisibility(View.GONE);
        } else {
            tvWifiEmptyHint.setVisibility(View.GONE);
            rvWifiSsids.setVisibility(View.VISIBLE);
        }
    }

    @SuppressLint("MissingPermission")
    private void showPairedBluetoothPicker() {
        Context ctx = getContext();
        if (ctx == null) return;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            Toast.makeText(ctx, "此裝置不支援藍牙", Toast.LENGTH_SHORT).show();
            return;
        }
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null || bonded.isEmpty()) {
            Toast.makeText(ctx, "找不到已配對的藍牙裝置，請先於系統設定配對手機", Toast.LENGTH_SHORT).show();
            return;
        }

        List<BluetoothDevice> deviceList = new ArrayList<>(bonded);
        String[] labels = new String[deviceList.size()];
        for (int i = 0; i < deviceList.size(); i++) {
            BluetoothDevice d = deviceList.get(i);
            String name = d.getName() == null ? "未知裝置" : d.getName();
            labels[i] = name + " (" + d.getAddress() + ")";
        }

        new AlertDialog.Builder(ctx)
                .setTitle("選擇要自動重連的藍牙裝置")
                .setItems(labels, (dialog, which) -> {
                    BluetoothDevice chosen = deviceList.get(which);
                    String name = chosen.getName() == null ? chosen.getAddress() : chosen.getName();
                    PrefsManager.setBluetoothTargetAddress(ctx, chosen.getAddress());
                    PrefsManager.setBluetoothTargetName(ctx, name);
                    updateBtTargetLabel();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateBtTargetLabel() {
        Context ctx = getContext();
        if (ctx == null || tvBtTargetDevice == null) return;
        String addr = PrefsManager.getBluetoothTargetAddress(ctx);
        String name = PrefsManager.getBluetoothTargetName(ctx);
        if (addr.isEmpty()) {
            tvBtTargetDevice.setText("目標裝置：尚未指定");
        } else {
            tvBtTargetDevice.setText("目標裝置：" + name + " (" + addr + ")");
        }
    }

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
            Toast.makeText(ctx, "設定檔匯出成功！", Toast.LENGTH_SHORT).show();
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
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).reloadAllTabs();
                } else {
                    reloadFromPrefs();
                }
                new AlertDialog.Builder(ctx)
                        .setTitle("設定檔匯入成功")
                        .setMessage("已成功載入：\n• 啟動序列項目：" + result.queueCount
                                + " 筆\n• Wi-Fi SSID 清單：" + result.wifiCount + " 組")
                        .setPositiveButton("確定", null)
                        .show();
            } else {
                new AlertDialog.Builder(ctx)
                        .setTitle("設定檔匯入失敗")
                        .setMessage(result.errorMessage)
                        .setPositiveButton("確定", null)
                        .show();
            }
        } catch (Exception e) {
            Toast.makeText(ctx, "讀取檔案失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void checkUpdatesManually() {
        Context ctx = getContext();
        if (ctx == null) return;
        Toast.makeText(ctx, "正在檢查 GitHub 更新...", Toast.LENGTH_SHORT).show();
        boolean includeBeta = PrefsManager.isIncludeBetaUpdatesEnabled(ctx);

        GitHubUpdateManager.checkForUpdates(ctx, includeBeta, new GitHubUpdateManager.UpdateCheckCallback() {
            @Override
            public void onUpdateAvailable(GitHubUpdateManager.ReleaseInfo release) {
                if (!isAdded()) return;
                if (PrefsManager.isAutoDownloadInstallEnabled(ctx)) {
                    GitHubUpdateManager.downloadAndInstall(ctx, release);
                } else {
                    String badge = release.isPrerelease ? " [Beta 測試版]" : " [正式版]";
                    new AlertDialog.Builder(ctx)
                            .setTitle("發現新版本 " + release.tagName + badge)
                            .setMessage(release.releaseNotes.isEmpty()
                                    ? "是否立即下載並安裝更新？"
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
                Toast.makeText(ctx, "目前已是最新版本 (v" + currentVersion + ")", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openUnknownSourcesSettings() {
        Context ctx = getContext();
        if (ctx == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName())));
            } catch (Exception e) {
                Toast.makeText(ctx, "無法開啟安裝未知應用程式設定", Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(ctx, "此 Android 版本無需額外授權", Toast.LENGTH_SHORT).show();
        }
    }
}
