package com.fyt.autostart;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class NetworkVoiceFragment extends Fragment {

    private LinearLayout rootColumns;
    private LinearLayout colPrimary;
    private LinearLayout colSecondary;

    private TextView tvLocationStatus;
    private MaterialSwitch switchWifiGuard;
    private MaterialSwitch switchWifiBootConnect;
    private RecyclerView rvWifiSsids;
    private TextView tvWifiEmptyHint;

    private MaterialSwitch switchBtAutoReconnect;
    private TextView tvBtTargetDevice;

    private MaterialSwitch switchGeminiDirectMode;
    private TextView tvA11yAssistStatus;

    private final List<String> wifiSsids = new ArrayList<>();
    private WifiSsidAdapter wifiAdapter;
    private ActivityResultLauncher<String[]> locationPermLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        locationPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> updateLocationStatus());
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_network_voice, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        rootColumns = view.findViewById(R.id.networkRootColumns);
        colPrimary = view.findViewById(R.id.networkColPrimary);
        colSecondary = view.findViewById(R.id.networkColSecondary);

        tvLocationStatus = view.findViewById(R.id.tvLocationStatus);
        switchWifiGuard = view.findViewById(R.id.switchWifiGuard);
        switchWifiBootConnect = view.findViewById(R.id.switchWifiBootConnect);
        rvWifiSsids = view.findViewById(R.id.rvWifiSsids);
        tvWifiEmptyHint = view.findViewById(R.id.tvWifiEmptyHint);

        switchBtAutoReconnect = view.findViewById(R.id.switchBtAutoReconnect);
        tvBtTargetDevice = view.findViewById(R.id.tvBtTargetDevice);

        switchGeminiDirectMode = view.findViewById(R.id.switchGeminiDirectMode);
        tvA11yAssistStatus = view.findViewById(R.id.tvA11yAssistStatus);

        wifiAdapter = new WifiSsidAdapter(view.getContext(), wifiSsids, () -> {
            PrefsManager.saveWifiSsidList(view.getContext(), wifiSsids);
            updateWifiEmptyState();
        });
        rvWifiSsids.setLayoutManager(new LinearLayoutManager(view.getContext()));
        rvWifiSsids.setAdapter(wifiAdapter);

        applyResponsiveLayout(getResources().getConfiguration());
        setupListeners(view);
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        reloadFromPrefs();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateLocationStatus();
        updateA11yAssistStatus();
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            colPrimary.setLayoutParams(lp);
            colSecondary.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
    }

    public void reloadFromPrefs() {
        Context ctx = getContext();
        if (ctx == null || switchWifiGuard == null) return;

        switchWifiGuard.setOnCheckedChangeListener(null);
        switchWifiBootConnect.setOnCheckedChangeListener(null);
        switchBtAutoReconnect.setOnCheckedChangeListener(null);
        switchGeminiDirectMode.setOnCheckedChangeListener(null);

        switchWifiGuard.setChecked(PrefsManager.isWifiGuardEnabled(ctx));
        switchWifiBootConnect.setChecked(PrefsManager.isWifiBootConnectEnabled(ctx));

        wifiSsids.clear();
        wifiSsids.addAll(PrefsManager.getWifiSsidList(ctx));
        if (wifiAdapter != null) wifiAdapter.notifyDataSetChanged();
        updateWifiEmptyState();

        switchBtAutoReconnect.setChecked(PrefsManager.isBluetoothAutoReconnectEnabled(ctx));
        updateBtTargetLabel();

        switchGeminiDirectMode.setChecked(PrefsManager.isGeminiDirectVoiceMode(ctx));

        switchWifiGuard.setOnCheckedChangeListener((b, c) -> PrefsManager.setWifiGuardEnabled(ctx, c));
        switchWifiBootConnect.setOnCheckedChangeListener((b, c) -> PrefsManager.setWifiBootConnectEnabled(ctx, c));
        switchBtAutoReconnect.setOnCheckedChangeListener((b, c) -> PrefsManager.setBluetoothAutoReconnectEnabled(ctx, c));
        switchGeminiDirectMode.setOnCheckedChangeListener((b, c) -> PrefsManager.setGeminiDirectVoiceMode(ctx, c));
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
        view.findViewById(R.id.btnTestBtReconnect).setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx == null) return;
            if (PrefsManager.getBluetoothTargetAddress(ctx).isEmpty()) {
                Toast.makeText(ctx, "請先指定已配對的目標藍牙裝置", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(ctx, SequentialLaunchService.class);
            intent.setAction(SequentialLaunchService.ACTION_TEST_BT);
            ContextCompat.startForegroundService(ctx, intent);
            Toast.makeText(ctx, "已觸發藍牙重連測試", Toast.LENGTH_SHORT).show();
        });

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
    }

    private void updateLocationStatus() {
        Context ctx = getContext();
        if (ctx == null || tvLocationStatus == null) return;
        boolean fineGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (fineGranted) {
            tvLocationStatus.setText("已授權精確定位");
            tvLocationStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_success));
        } else {
            tvLocationStatus.setText("未授權（點擊授予）");
            tvLocationStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning));
        }
    }

    private void updateA11yAssistStatus() {
        Context ctx = getContext();
        if (ctx == null || tvA11yAssistStatus == null) return;
        boolean enabled = AssistTriggerAccessibilityService.isServiceEnabled(ctx);
        if (enabled) {
            tvA11yAssistStatus.setText("已開啟（模擬系統級 OK Google 語音浮層）");
            tvA11yAssistStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_success));
        } else {
            tvA11yAssistStatus.setText("未開啟（點此設定，不讀取螢幕內容）");
            tvA11yAssistStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning));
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

        new MaterialAlertDialogBuilder(ctx)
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
        new MaterialAlertDialogBuilder(ctx)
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

        new MaterialAlertDialogBuilder(ctx)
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
}
