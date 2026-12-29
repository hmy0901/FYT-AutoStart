package com.fyt.autostart;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Android lifecycle wrapper around {@link WifiFastReconnectEngine}.
 *
 * <p>Isolates all Wi-Fi network callbacks, broadcast receivers, and timers on a dedicated actor
 * Handler so launch sequence cancellations never interrupt Wi-Fi guarding and vice versa.
 * Strictly avoids hidden APIs, reflection, Root, ADB, Shizuku, accessibility clicking, or
 * repeated Wi-Fi OFF/ON toggling.</p>
 */
public final class AndroidWifiGuardController {
    private static final String TAG = "WifiGuardCtrl";

    public interface StatusListener {
        void onWifiGuardStatusChanged(WifiFastReconnectEngine.EngineStatusSnapshot snapshot);
    }

    private final Context appContext;
    private final Handler actorHandler;
    private final ConnectivityManager connectivityManager;
    private final WifiManager wifiManager;
    private final WifiFastReconnectEngine engine;
    private final StatusListener statusListener;

    private final Map<Long, Runnable> scheduledTasks = new HashMap<>();
    private ConnectivityManager.NetworkCallback wifiCallback;
    private BroadcastReceiver wifiBroadcastReceiver;
    private boolean receiversRegistered = false;
    private boolean destroyed = false;

    public AndroidWifiGuardController(Context context, Looper looper, StatusListener listener) {
        this.appContext = context.getApplicationContext();
        this.actorHandler = new Handler(looper);
        this.connectivityManager = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.wifiManager = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
        this.statusListener = listener;
        this.engine = new WifiFastReconnectEngine(
                new WifiFastReconnectEngine.Clock() {
                    @Override
                    public long elapsedRealtimeMs() {
                        return SystemClock.elapsedRealtime();
                    }

                    @Override
                    public long wallTimeMs() {
                        return System.currentTimeMillis();
                    }
                },
                new AndroidPlatformBackend());
    }

    public void reloadConfigFromPrefs(boolean triggerBootCheck) {
        actorHandler.post(() -> {
            if (destroyed) return;
            boolean enabled = PrefsManager.isWifiGuardEnabled(appContext);
            List<String> ssids = PrefsManager.getWifiSsidList(appContext);
            String mode = PrefsManager.getWifiSpeedMode(appContext);
            int interval = PrefsManager.getWifiCheckIntervalSeconds(appContext);

            if (enabled && !ssids.isEmpty()) {
                ensureReceiversRegistered();
            } else {
                unregisterReceiversIfRegistered();
            }

            engine.configure(enabled, ssids, mode, interval);
            if (triggerBootCheck && enabled && PrefsManager.isWifiBootConnectEnabled(appContext)) {
                maybeEnableWifiOnBootLegacyOnly();
                engine.onBootOrWake();
            }
            notifyStatusChanged();
        });
    }

    public void triggerManualTest() {
        actorHandler.post(() -> {
            if (destroyed) return;
            List<String> ssids = PrefsManager.getWifiSsidList(appContext);
            String mode = PrefsManager.getWifiSpeedMode(appContext);
            int interval = PrefsManager.getWifiCheckIntervalSeconds(appContext);
            boolean enabled = PrefsManager.isWifiGuardEnabled(appContext);

            // Configure with current list; if guard is OFF, run one safe disconnected evaluation
            // without leaving persistent guard running
            if (!enabled) {
                engine.configure(true, ssids, mode, interval);
                engine.onManualTestRequested();
                WifiFastReconnectEngine.EngineStatusSnapshot snap = engine.getStatusSnapshot();
                if (snap.state != WifiFastReconnectEngine.State.CONNECTING_SINGLE_FLIGHT) {
                    engine.configure(false, ssids, mode, interval);
                }
            } else {
                ensureReceiversRegistered();
                engine.configure(true, ssids, mode, interval);
                engine.onManualTestRequested();
            }
            notifyStatusChanged();
        });
    }

    public WifiFastReconnectEngine.EngineStatusSnapshot getStatusSnapshot() {
        return engine.getStatusSnapshot();
    }

    public String getPrivacySafeDiagnosticSummary() {
        return engine.formatPrivacySafeDiagnosticSummary();
    }

    public void destroy() {
        actorHandler.post(() -> {
            destroyed = true;
            engine.shutdown();
            unregisterReceiversIfRegistered();
            for (Runnable r : scheduledTasks.values()) {
                actorHandler.removeCallbacks(r);
            }
            scheduledTasks.clear();
        });
    }

    /**
     * Respects Android 10 (API 29+) restriction against third-party setWifiEnabled() calls and
     * NEVER toggles Wi-Fi OFF/ON as a reconnect trick. Only attempts legacy enable on API <= 28
     * when explicit boot-connect is enabled and Wi-Fi was off at cold boot.
     */
    @SuppressWarnings("deprecation")
    private void maybeEnableWifiOnBootLegacyOnly() {
        if (wifiManager == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            try {
                if (!wifiManager.isWifiEnabled()) {
                    wifiManager.setWifiEnabled(true);
                }
            } catch (Exception e) {
                Log.w(TAG, "Legacy boot setWifiEnabled skipped", e);
            }
        }
    }

    private void ensureReceiversRegistered() {
        if (receiversRegistered || destroyed) return;

        if (connectivityManager != null) {
            // Observe TRANSPORT_WIFI ONLY (no NET_CAPABILITY_INTERNET / VALIDATED) so Wi-Fi links
            // without Internet or behind Captive Portals are accurately detected as connected.
            NetworkRequest wifiRequest = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            wifiCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    final String handle = network.toString();
                    actorHandler.post(() -> {
                        if (destroyed) return;
                        WifiFastReconnectEngine.WifiLinkSnapshot snap = inspectCurrentWifiLinkInternal();
                        engine.onWifiNetworkAvailable(handle, snap);
                        notifyStatusChanged();
                    });
                }

                @Override
                public void onCapabilitiesChanged(@NonNull Network network,
                                                  @NonNull NetworkCapabilities caps) {
                    actorHandler.post(() -> {
                        if (destroyed) return;
                        WifiFastReconnectEngine.WifiLinkSnapshot snap = inspectCurrentWifiLinkInternal();
                        engine.onWifiCapabilitiesOrLinkChanged(snap);
                        notifyStatusChanged();
                    });
                }

                @Override
                public void onLinkPropertiesChanged(@NonNull Network network,
                                                    @NonNull LinkProperties linkProperties) {
                    actorHandler.post(() -> {
                        if (destroyed) return;
                        WifiFastReconnectEngine.WifiLinkSnapshot snap = inspectCurrentWifiLinkInternal();
                        engine.onWifiCapabilitiesOrLinkChanged(snap);
                        notifyStatusChanged();
                    });
                }

                @Override
                public void onLost(@NonNull Network network) {
                    final String handle = network.toString();
                    actorHandler.post(() -> {
                        if (destroyed) return;
                        engine.onWifiNetworkLost(handle);
                        notifyStatusChanged();
                    });
                }
            };
            try {
                connectivityManager.registerNetworkCallback(wifiRequest, wifiCallback);
            } catch (Exception e) {
                Log.w(TAG, "Failed to register Wi-Fi NetworkCallback", e);
                wifiCallback = null;
            }
        }

        wifiBroadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                final String action = intent.getAction();
                actorHandler.post(() -> {
                    if (destroyed) return;
                    if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)) {
                        int st = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE,
                                WifiManager.WIFI_STATE_UNKNOWN);
                        if (st == WifiManager.WIFI_STATE_DISABLED || st == WifiManager.WIFI_STATE_DISABLING) {
                            engine.onWifiHardwareStateChanged(false);
                            notifyStatusChanged();
                        } else if (st == WifiManager.WIFI_STATE_ENABLED) {
                            engine.onWifiHardwareStateChanged(true);
                            notifyStatusChanged();
                        }
                    } else if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(action)) {
                        engine.onScanResultsUpdated();
                        notifyStatusChanged();
                    } else if (WifiManager.SUPPLICANT_STATE_CHANGED_ACTION.equals(action)) {
                        SupplicantState supState = intent.getParcelableExtra(WifiManager.EXTRA_NEW_STATE);
                        int supError = intent.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, -1);
                        boolean authError = (supError == WifiManager.ERROR_AUTHENTICATING);
                        boolean associating = supState == SupplicantState.ASSOCIATING
                                || supState == SupplicantState.ASSOCIATED
                                || supState == SupplicantState.FOUR_WAY_HANDSHAKE
                                || supState == SupplicantState.GROUP_HANDSHAKE;
                        String currentSsid = readCurrentWifiInfoSsid();
                        engine.onSupplicantStateChanged(associating, authError, currentSsid);
                        notifyStatusChanged();
                    }
                });
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        filter.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        filter.addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(wifiBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                appContext.registerReceiver(wifiBroadcastReceiver, filter);
            }
            receiversRegistered = true;
        } catch (Exception e) {
            Log.w(TAG, "Failed to register Wi-Fi BroadcastReceiver", e);
            wifiBroadcastReceiver = null;
        }
    }

    private void unregisterReceiversIfRegistered() {
        if (connectivityManager != null && wifiCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiCallback);
            } catch (Exception ignored) {
            }
            wifiCallback = null;
        }
        if (wifiBroadcastReceiver != null) {
            try {
                appContext.unregisterReceiver(wifiBroadcastReceiver);
            } catch (Exception ignored) {
            }
            wifiBroadcastReceiver = null;
        }
        receiversRegistered = false;
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private WifiFastReconnectEngine.WifiLinkSnapshot inspectCurrentWifiLinkInternal() {
        boolean wifiConnected = false;
        boolean hasIp = false;
        boolean validated = false;
        boolean captivePortal = false;
        String handleId = "";

        if (connectivityManager != null) {
            try {
                Network[] networks = connectivityManager.getAllNetworks();
                if (networks != null) {
                    for (Network net : networks) {
                        if (net == null) continue;
                        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(net);
                        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            wifiConnected = true;
                            handleId = net.toString();
                            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                                validated = true;
                            }
                            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) {
                                captivePortal = true;
                            }
                            LinkProperties lp = connectivityManager.getLinkProperties(net);
                            if (lp != null && lp.getLinkAddresses() != null && !lp.getLinkAddresses().isEmpty()) {
                                hasIp = true;
                            }
                            break;
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "inspectCurrentWifiLink ConnectivityManager query error", e);
            }
        }

        boolean associating = false;
        String connectedSsid = "";
        if (wifiManager != null) {
            try {
                WifiInfo info = wifiManager.getConnectionInfo();
                if (info != null) {
                    SupplicantState st = info.getSupplicantState();
                    associating = (st == SupplicantState.ASSOCIATING
                            || st == SupplicantState.ASSOCIATED
                            || st == SupplicantState.FOUR_WAY_HANDSHAKE
                            || st == SupplicantState.GROUP_HANDSHAKE);
                    if (st == SupplicantState.COMPLETED && info.getNetworkId() != -1) {
                        connectedSsid = WifiReconnectConfig.normalizeSsid(info.getSSID());
                        // Fallback if ConnectivityManager has not yet published Network handle
                        if (!wifiConnected && info.getIpAddress() != 0) {
                            wifiConnected = true;
                            hasIp = true;
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "inspectCurrentWifiLink WifiInfo query error", e);
            }
        }

        return new WifiFastReconnectEngine.WifiLinkSnapshot(
                wifiConnected, hasIp, validated, captivePortal, associating, connectedSsid, handleId);
    }

    @SuppressLint("MissingPermission")
    private String readCurrentWifiInfoSsid() {
        if (wifiManager == null) return "";
        try {
            WifiInfo info = wifiManager.getConnectionInfo();
            return info == null ? "" : WifiReconnectConfig.normalizeSsid(info.getSSID());
        } catch (Exception e) {
            return "";
        }
    }

    private void notifyStatusChanged() {
        if (statusListener != null) {
            statusListener.onWifiGuardStatusChanged(engine.getStatusSnapshot());
        }
    }

    private final class AndroidPlatformBackend implements WifiFastReconnectEngine.PlatformBackend {
        @Override
        public boolean isWifiEnabled() {
            return wifiManager != null && wifiManager.isWifiEnabled();
        }

        @Override
        public boolean hasLocationPermission() {
            return ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        }

        @Override
        public WifiFastReconnectEngine.WifiLinkSnapshot inspectCurrentWifiLink() {
            return inspectCurrentWifiLinkInternal();
        }

        @SuppressLint("MissingPermission")
        @Override
        public List<WifiFastReconnectEngine.ScannedAp> getCachedScanResults() {
            if (wifiManager == null || !hasLocationPermission()) {
                return Collections.emptyList();
            }
            try {
                List<ScanResult> raw = wifiManager.getScanResults();
                if (raw == null || raw.isEmpty()) return Collections.emptyList();
                List<WifiFastReconnectEngine.ScannedAp> out = new ArrayList<>(raw.size());
                for (ScanResult sr : raw) {
                    if (sr == null) continue;
                    String ssid = WifiReconnectConfig.normalizeSsid(sr.SSID);
                    if (ssid.isEmpty()) continue;
                    String caps = sr.capabilities == null ? "" : sr.capabilities.toUpperCase(Locale.US);
                    boolean secure = caps.contains("WPA") || caps.contains("WEP")
                            || caps.contains("EAP") || caps.contains("SAE");
                    long observedMs = sr.timestamp > 0L ? (sr.timestamp / 1000L) : SystemClock.elapsedRealtime();
                    out.add(new WifiFastReconnectEngine.ScannedAp(ssid, sr.level, secure, observedMs));
                }
                return out;
            } catch (SecurityException se) {
                Log.w(TAG, "getScanResults denied", se);
                return Collections.emptyList();
            } catch (Exception e) {
                Log.w(TAG, "getScanResults failed", e);
                return Collections.emptyList();
            }
        }

        @SuppressLint("MissingPermission")
        @SuppressWarnings("deprecation")
        @Override
        public WifiFastReconnectEngine.SavedNetworksResult getSavedNetworks() {
            if (wifiManager == null || !hasLocationPermission()) {
                return new WifiFastReconnectEngine.SavedNetworksResult(
                        false, Collections.emptyList(), "missing_wifi_or_permission");
            }
            try {
                List<WifiConfiguration> configured = wifiManager.getConfiguredNetworks();
                if (configured == null || configured.isEmpty()) {
                    // On stock Android 10+ (targetSdk 29+), getConfiguredNetworks() returns empty
                    // for third-party apps; report this honestly rather than assuming switching works.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        return new WifiFastReconnectEngine.SavedNetworksResult(
                                false, Collections.emptyList(), "android10_configured_networks_empty");
                    }
                    return new WifiFastReconnectEngine.SavedNetworksResult(
                            true, Collections.emptyList(), "no_saved_networks");
                }
                List<WifiFastReconnectEngine.SavedNetwork> out = new ArrayList<>(configured.size());
                for (WifiConfiguration cfg : configured) {
                    if (cfg == null || cfg.SSID == null) continue;
                    String ssid = WifiReconnectConfig.normalizeSsid(cfg.SSID);
                    if (ssid.isEmpty()) continue;
                    boolean secure = cfg.allowedKeyManagement != null
                            && !cfg.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.NONE);
                    out.add(new WifiFastReconnectEngine.SavedNetwork(ssid, cfg.networkId, secure));
                }
                return new WifiFastReconnectEngine.SavedNetworksResult(true, out, "legacy_saved_list");
            } catch (SecurityException se) {
                return new WifiFastReconnectEngine.SavedNetworksResult(
                        false, Collections.emptyList(), "security_exception");
            } catch (Exception e) {
                return new WifiFastReconnectEngine.SavedNetworksResult(
                        false, Collections.emptyList(), e.getClass().getSimpleName());
            }
        }

        @SuppressLint("MissingPermission")
        @SuppressWarnings("deprecation")
        @Override
        public WifiFastReconnectEngine.ConnectDispatchStatus requestConnect(
                WifiFastReconnectEngine.SavedNetwork target, long generation) {
            if (wifiManager == null || target == null) {
                return WifiFastReconnectEngine.ConnectDispatchStatus.NOT_FOUND;
            }
            try {
                boolean enabled = wifiManager.enableNetwork(target.networkId, true);
                if (!enabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        return WifiFastReconnectEngine.ConnectDispatchStatus.PLATFORM_RESTRICTED;
                    }
                    return WifiFastReconnectEngine.ConnectDispatchStatus.FAILED;
                }
                boolean reconnected = wifiManager.reconnect();
                if (!reconnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    return WifiFastReconnectEngine.ConnectDispatchStatus.PLATFORM_RESTRICTED;
                }
                return reconnected
                        ? WifiFastReconnectEngine.ConnectDispatchStatus.DISPATCHED
                        : WifiFastReconnectEngine.ConnectDispatchStatus.FAILED;
            } catch (SecurityException se) {
                return WifiFastReconnectEngine.ConnectDispatchStatus.PLATFORM_RESTRICTED;
            } catch (Exception e) {
                Log.w(TAG, "requestConnect exception", e);
                return WifiFastReconnectEngine.ConnectDispatchStatus.FAILED;
            }
        }

        @SuppressLint("MissingPermission")
        @SuppressWarnings("deprecation")
        @Override
        public boolean requestPassiveScan() {
            if (wifiManager == null || !hasLocationPermission()) return false;
            try {
                return wifiManager.startScan();
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void scheduleDelayed(long token, long delayMs, Runnable task) {
            if (destroyed) return;
            Runnable existing = scheduledTasks.remove(token);
            if (existing != null) {
                actorHandler.removeCallbacks(existing);
            }
            Runnable wrapped = () -> {
                scheduledTasks.remove(token);
                if (!destroyed) {
                    task.run();
                }
            };
            scheduledTasks.put(token, wrapped);
            actorHandler.postDelayed(wrapped, delayMs);
        }

        @Override
        public void cancelScheduled(long token) {
            Runnable existing = scheduledTasks.remove(token);
            if (existing != null) {
                actorHandler.removeCallbacks(existing);
            }
        }
    }
}
