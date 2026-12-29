package com.fyt.autostart;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java event-driven fast Wi-Fi reconnect state machine.
 *
 * <p>Core behavioral invariants:
 * <ol>
 *   <li><strong>Zero intervention when connected:</strong> whenever ANY Wi-Fi transport is connected
 *       (in or out of target list, lower priority, no validated Internet, or captive portal), state stays
 *       {@link State#CONNECTED_IDLE} with strictly ZERO active scan or connect/switch requests.</li>
 *   <li><strong>Immediate failover on confirmed disconnect:</strong> when Wi-Fi A drops and B is known
 *       available, immediately selects B with single-flight protection and no fixed multi-second debounce.</li>
 *   <li><strong>Never preempt back:</strong> once connected to B, even if higher-priority A reappears,
 *       never switches away until another genuine disconnect occurs.</li>
 *   <li><strong>Respects user intent & platform limits:</strong> never re-enables user-disabled Wi-Fi,
 *       never floods startScan(), never assumes Android 10+ allows direct saved-network switching.</li>
 * </ol>
 * </p>
 */
public final class WifiFastReconnectEngine {

    public static final long SCAN_FRESHNESS_MS = 30_000L;
    public static final long CONNECT_FLIGHT_TIMEOUT_MS = 10_000L;
    public static final long ASSOC_WAIT_RECHECK_MS = 2_000L;
    public static final long INITIAL_SSID_COOLDOWN_MS = 5_000L;
    public static final long MAX_SSID_COOLDOWN_MS = 30_000L;
    public static final long MIN_ACTIVE_SCAN_INTERVAL_MS = 30_000L;
    public static final long MAX_SCAN_BACKOFF_MS = 120_000L;
    private static final int MAX_TELEMETRY_EVENTS = 80;

    public enum State {
        GUARD_DISABLED,
        WIFI_DISABLED,
        NO_TARGETS,
        PERMISSION_MISSING,
        SUSPENDED,
        OBSERVING,
        CONNECTED_IDLE,
        DISCONNECTED_SELECTING,
        CONNECTING_SINGLE_FLIGHT,
        NO_CANDIDATE_WAIT,
        PLATFORM_RESTRICTED_WAIT
    }

    public enum ConnectDispatchStatus {
        DISPATCHED,
        PLATFORM_RESTRICTED,
        FAILED,
        NOT_FOUND
    }

    public interface Clock {
        long elapsedRealtimeMs();
        long wallTimeMs();
    }

    public static final class WifiLinkSnapshot {
        public final boolean wifiTransportConnected;
        public final boolean hasIpAddress;
        public final boolean internetValidated;
        public final boolean captivePortal;
        public final boolean associatingOrHandshaking;
        public final String connectedSsid;
        public final String activeNetworkHandleId;

        public WifiLinkSnapshot(boolean wifiTransportConnected,
                                boolean hasIpAddress,
                                boolean internetValidated,
                                boolean captivePortal,
                                boolean associatingOrHandshaking,
                                String connectedSsid,
                                String activeNetworkHandleId) {
            this.wifiTransportConnected = wifiTransportConnected;
            this.hasIpAddress = hasIpAddress;
            this.internetValidated = internetValidated;
            this.captivePortal = captivePortal;
            this.associatingOrHandshaking = associatingOrHandshaking;
            this.connectedSsid = WifiReconnectConfig.normalizeSsid(connectedSsid);
            this.activeNetworkHandleId = activeNetworkHandleId == null ? "" : activeNetworkHandleId;
        }

        public static WifiLinkSnapshot disconnected() {
            return new WifiLinkSnapshot(false, false, false, false, false, "", "");
        }
    }

    public static final class ScannedAp {
        public final String ssid;
        public final int rssi;
        public final boolean secure;
        public final long observedElapsedMs;

        public ScannedAp(String ssid, int rssi, boolean secure, long observedElapsedMs) {
            this.ssid = WifiReconnectConfig.normalizeSsid(ssid);
            this.rssi = rssi;
            this.secure = secure;
            this.observedElapsedMs = observedElapsedMs;
        }
    }

    public static final class SavedNetwork {
        public final String ssid;
        public final int networkId;
        public final boolean secure;

        public SavedNetwork(String ssid, int networkId, boolean secure) {
            this.ssid = WifiReconnectConfig.normalizeSsid(ssid);
            this.networkId = networkId;
            this.secure = secure;
        }
    }

    public static final class SavedNetworksResult {
        public final boolean platformSupported;
        public final List<SavedNetwork> networks;
        public final String detail;

        public SavedNetworksResult(boolean platformSupported, List<SavedNetwork> networks, String detail) {
            this.platformSupported = platformSupported;
            this.networks = networks == null ? Collections.emptyList() : networks;
            this.detail = detail == null ? "" : detail;
        }
    }

    public interface PlatformBackend {
        boolean isWifiEnabled();
        boolean hasLocationPermission();
        WifiLinkSnapshot inspectCurrentWifiLink();
        List<ScannedAp> getCachedScanResults();
        SavedNetworksResult getSavedNetworks();
        ConnectDispatchStatus requestConnect(SavedNetwork target, long generation);
        boolean requestPassiveScan();
        void scheduleDelayed(long token, long delayMs, Runnable task);
        void cancelScheduled(long token);
    }

    public static final class TelemetryEvent {
        public final long elapsedMs;
        public final long deltaFromLinkLossMs;
        public final String eventType;
        public final String ssidAlias;
        public final String detail;

        public TelemetryEvent(long elapsedMs, long deltaFromLinkLossMs,
                              String eventType, String ssidAlias, String detail) {
            this.elapsedMs = elapsedMs;
            this.deltaFromLinkLossMs = deltaFromLinkLossMs;
            this.eventType = eventType;
            this.ssidAlias = ssidAlias == null ? "" : ssidAlias;
            this.detail = detail == null ? "" : detail;
        }

        public String formatLine() {
            StringBuilder sb = new StringBuilder();
            sb.append("t=").append(elapsedMs).append("ms");
            if (deltaFromLinkLossMs >= 0L) {
                sb.append(" (+").append(deltaFromLinkLossMs).append("ms)");
            }
            sb.append(" ").append(eventType);
            if (!ssidAlias.isEmpty()) {
                sb.append(" ").append(ssidAlias);
            }
            if (!detail.isEmpty()) {
                sb.append(" [").append(detail).append("]");
            }
            return sb.toString();
        }
    }

    public static final class EngineStatusSnapshot {
        public final State state;
        public final boolean wifiConnected;
        public final boolean hasIpAddress;
        public final boolean internetValidated;
        public final boolean captivePortal;
        public final String connectedSsid;
        public final String activeAttemptSsid;
        public final String statusDetail;
        public final long lastLinkLossToRequestMs;
        public final long lastLinkLossToConnectMs;
        public final long activeScanRequestCount;
        public final long activeConnectRequestCount;

        public EngineStatusSnapshot(State state, boolean wifiConnected, boolean hasIpAddress,
                                    boolean internetValidated, boolean captivePortal,
                                    String connectedSsid, String activeAttemptSsid, String statusDetail,
                                    long lastLinkLossToRequestMs, long lastLinkLossToConnectMs,
                                    long activeScanRequestCount, long activeConnectRequestCount) {
            this.state = state;
            this.wifiConnected = wifiConnected;
            this.hasIpAddress = hasIpAddress;
            this.internetValidated = internetValidated;
            this.captivePortal = captivePortal;
            this.connectedSsid = connectedSsid == null ? "" : connectedSsid;
            this.activeAttemptSsid = activeAttemptSsid == null ? "" : activeAttemptSsid;
            this.statusDetail = statusDetail == null ? "" : statusDetail;
            this.lastLinkLossToRequestMs = lastLinkLossToRequestMs;
            this.lastLinkLossToConnectMs = lastLinkLossToConnectMs;
            this.activeScanRequestCount = activeScanRequestCount;
            this.activeConnectRequestCount = activeConnectRequestCount;
        }
    }

    private static final class SsidCooldown {
        long untilElapsedMs;
        int consecutiveFailures;
        boolean explicitFailure;
    }

    private final Clock clock;
    private final PlatformBackend backend;

    private boolean guardEnabled = false;
    private List<String> targetSsids = Collections.emptyList();
    private String speedMode = WifiReconnectConfig.MODE_TURBO;
    private int customIntervalSec = WifiReconnectConfig.DEFAULT_TURBO_INTERVAL_SEC;

    private State state = State.GUARD_DISABLED;
    private long generation = 0L;
    private long retryScheduleToken = 0L;
    private long flightTimeoutToken = 0L;

    private String lastConnectedSsid = "";
    private String lastConnectedHandleId = "";
    private WifiLinkSnapshot lastObservedLink = WifiLinkSnapshot.disconnected();

    private String inFlightSsid = "";
    private long inFlightGeneration = 0L;
    private long inFlightStartedElapsedMs = -1L;

    private long lastLinkLossElapsedMs = -1L;
    private long lastLinkLossToRequestMs = -1L;
    private long lastLinkLossToConnectMs = -1L;
    private long lastScanRequestedElapsedMs = -1L;
    private long currentScanBackoffMs = MIN_ACTIVE_SCAN_INTERVAL_MS;
    private long activeScanRequestCount = 0L;
    private long activeConnectRequestCount = 0L;
    private String statusDetail = "Wi-Fi 守護未啟用";

    private final Map<String, SsidCooldown> cooldownMap = new HashMap<>();
    private final Map<String, String> sessionSsidAliases = new LinkedHashMap<>();
    private final Deque<TelemetryEvent> telemetryEvents = new ArrayDeque<>();

    public WifiFastReconnectEngine(Clock clock, PlatformBackend backend) {
        this.clock = clock;
        this.backend = backend;
    }

    public synchronized void configure(boolean enabled, List<String> ssids,
                                       String mode, int intervalSec) {
        this.guardEnabled = enabled;
        List<String> clean = new ArrayList<>();
        if (ssids != null) {
            for (String s : ssids) {
                String norm = WifiReconnectConfig.normalizeSsid(s);
                if (!norm.isEmpty() && !clean.contains(norm)) {
                    clean.add(norm);
                }
            }
        }
        this.targetSsids = Collections.unmodifiableList(clean);
        this.speedMode = WifiReconnectConfig.normalizeSpeedMode(mode);
        this.customIntervalSec = WifiReconnectConfig.normalizeCheckIntervalSec(intervalSec);

        if (!guardEnabled) {
            stopInternal(State.GUARD_DISABLED, "Wi-Fi 守護已關閉");
            return;
        }
        if (targetSsids.isEmpty()) {
            stopInternal(State.NO_TARGETS, "尚未設定指定 Wi-Fi SSID");
            return;
        }

        // If already connected to any Wi-Fi, updating config/priority list must NEVER disturb connection
        WifiLinkSnapshot link = backend.inspectCurrentWifiLink();
        updateLastObservedLink(link);
        if (link.wifiTransportConnected) {
            enterConnectedIdle(link, "config_updated_while_connected", false);
            return;
        }

        evaluateNow("config_updated");
    }

    public synchronized void onBootOrWake() {
        if (!guardEnabled) return;
        evaluateNow("boot_or_wake");
    }

    public synchronized void onManualTestRequested() {
        if (targetSsids.isEmpty()) {
            statusDetail = "尚未設定指定 Wi-Fi SSID";
            return;
        }
        WifiLinkSnapshot link = backend.inspectCurrentWifiLink();
        updateLastObservedLink(link);
        if (link.wifiTransportConnected) {
            recordTelemetry("ignored_connected", link.connectedSsid, "manual_test_already_connected");
            enterConnectedIdle(link, "manual_test_ignored_connected", false);
            return;
        }
        // Clear stale cooldowns on explicit user test when disconnected
        cooldownMap.clear();
        lastLinkLossElapsedMs = clock.elapsedRealtimeMs();
        evaluateNow("manual_test");
    }

    public synchronized void suspend(String reason) {
        stopInternal(State.SUSPENDED, reason == null ? "已暫停" : reason);
    }

    public synchronized void shutdown() {
        stopInternal(State.GUARD_DISABLED, "服務已停止");
    }

    public synchronized void onWifiHardwareStateChanged(boolean wifiEnabled) {
        if (!guardEnabled) return;
        if (!wifiEnabled) {
            stopInternal(State.WIFI_DISABLED, "Wi-Fi 已關閉（尊重使用者設定，不自動重開）");
            return;
        }
        evaluateNow("wifi_enabled");
    }

    public synchronized void onWifiNetworkAvailable(String networkHandleId, WifiLinkSnapshot link) {
        if (link != null) {
            updateLastObservedLink(link);
        }
        if (!guardEnabled) return;
        WifiLinkSnapshot effective = link != null ? link : backend.inspectCurrentWifiLink();
        if (effective.wifiTransportConnected) {
            boolean wasDisconnected = (state != State.CONNECTED_IDLE);
            enterConnectedIdle(effective, "network_available:" + safe(networkHandleId), wasDisconnected);
        }
    }

    public synchronized void onWifiCapabilitiesOrLinkChanged(WifiLinkSnapshot link) {
        if (link == null) return;
        WifiLinkSnapshot prev = lastObservedLink;
        updateLastObservedLink(link);
        if (!guardEnabled) return;

        if (link.wifiTransportConnected) {
            if (!prev.hasIpAddress && link.hasIpAddress) {
                recordTelemetry("ip_ready", link.connectedSsid, "link_ip_assigned");
            }
            if (!prev.internetValidated && link.internetValidated) {
                recordTelemetry("internet_validated", link.connectedSsid, "validated_independent_of_guard");
            }
            // Never switch on Internet validation failure or Captive Portal while Wi-Fi link stays up
            enterConnectedIdle(link, "capabilities_changed_no_switch", false);
        }
    }

    public synchronized void onWifiNetworkLost(String lostHandleId) {
        if (!guardEnabled) return;
        long now = clock.elapsedRealtimeMs();

        // Always re-verify current ground truth to defeat stale onLost callbacks
        WifiLinkSnapshot current = backend.inspectCurrentWifiLink();
        updateLastObservedLink(current);
        if (current.wifiTransportConnected) {
            recordTelemetry("ignored_connected", current.connectedSsid,
                    "stale_onLost:" + safe(lostHandleId));
            enterConnectedIdle(current, "stale_onLost_still_connected", false);
            return;
        }

        // Ignore duplicate onLost while a single-flight reconnect to another SSID is already in progress
        if (state == State.CONNECTING_SINGLE_FLIGHT && !inFlightSsid.isEmpty()) {
            recordTelemetry("ignored_in_flight", inFlightSsid, "onLost_during_single_flight");
            return;
        }

        String droppedSsid = lastConnectedSsid;
        lastLinkLossElapsedMs = now;
        lastLinkLossToRequestMs = -1L;
        lastLinkLossToConnectMs = -1L;
        recordTelemetry("link_loss_observed", droppedSsid, "handle=" + safe(lostHandleId));

        // If we know which SSID just dropped and other target SSIDs exist, put the dropped SSID
        // on short cooldown so we immediately move to the next available target (A -> B).
        if (!droppedSsid.isEmpty() && targetSsids.size() > 1) {
            applyCooldown(droppedSsid, now, false);
        }
        lastConnectedSsid = "";
        lastConnectedHandleId = "";

        evaluateNow("link_lost");
    }

    public synchronized void onScanResultsUpdated() {
        if (!guardEnabled) return;
        WifiLinkSnapshot current = backend.inspectCurrentWifiLink();
        updateLastObservedLink(current);
        if (current.wifiTransportConnected) {
            // Connected idle: zero scan/connect/switch intervention even if higher-priority A appears!
            recordTelemetry("ignored_connected", current.connectedSsid, "scan_updated_connected_idle");
            enterConnectedIdle(current, "scan_updated_connected", false);
            return;
        }
        if (state == State.CONNECTING_SINGLE_FLIGHT) {
            return;
        }

        // Fresh scan arrived: clear soft link-loss cooldowns for APs freshly seen, keep explicit-failure cooldowns
        long now = clock.elapsedRealtimeMs();
        List<ScannedAp> scans = backend.getCachedScanResults();
        if (scans != null) {
            for (ScannedAp ap : scans) {
                if (ap == null || ap.ssid.isEmpty()) continue;
                SsidCooldown cd = cooldownMap.get(ap.ssid);
                if (cd != null && !cd.explicitFailure && (now - ap.observedElapsedMs) <= SCAN_FRESHNESS_MS
                        && now >= cd.untilElapsedMs) {
                    cooldownMap.remove(ap.ssid);
                }
            }
        }
        evaluateNow("scan_results_updated");
    }

    public synchronized void onSupplicantStateChanged(boolean associatingOrHandshaking,
                                                      boolean authError,
                                                      String ssid) {
        if (!guardEnabled) return;
        String normSsid = WifiReconnectConfig.normalizeSsid(ssid);
        if (authError) {
            String failedTarget = !normSsid.isEmpty() ? normSsid : inFlightSsid;
            onConnectExplicitFailed(failedTarget, "supplicant_auth_error");
            return;
        }
        if (associatingOrHandshaking) {
            recordTelemetry("association_observed", normSsid, "supplicant_in_progress");
        }
    }

    public synchronized void onConnectExplicitFailed(String ssid, String reason) {
        if (!guardEnabled) return;
        long now = clock.elapsedRealtimeMs();
        String failed = WifiReconnectConfig.normalizeSsid(ssid);
        if (failed.isEmpty()) {
            failed = inFlightSsid;
        }
        if (!failed.isEmpty()) {
            applyCooldown(failed, now, true);
        }
        recordTelemetry("connect_failed", failed, safe(reason));

        if (state == State.CONNECTING_SINGLE_FLIGHT
                && (failed.isEmpty() || failed.equals(inFlightSsid))) {
            cancelFlightTimeout();
            inFlightSsid = "";
            inFlightGeneration = 0L;
            state = State.DISCONNECTED_SELECTING;
            recordTelemetry("next_candidate", failed, "after_explicit_failure");
            evaluateNow("explicit_failure_next");
        }
    }

    public synchronized void evaluateNow(String triggerReason) {
        if (!guardEnabled) {
            stopInternal(State.GUARD_DISABLED, "Wi-Fi 守護已關閉");
            return;
        }
        if (targetSsids.isEmpty()) {
            stopInternal(State.NO_TARGETS, "尚未設定指定 Wi-Fi SSID");
            return;
        }
        if (!backend.isWifiEnabled()) {
            stopInternal(State.WIFI_DISABLED, "Wi-Fi 已關閉（不自動重開）");
            return;
        }

        long now = clock.elapsedRealtimeMs();
        WifiLinkSnapshot link = backend.inspectCurrentWifiLink();
        updateLastObservedLink(link);

        // Invariant 1: Already connected to ANY Wi-Fi -> strictly zero intervention
        if (link.wifiTransportConnected) {
            if (!"start_or_refresh".equals(triggerReason)) {
                recordTelemetry("ignored_connected", link.connectedSsid, triggerReason);
            }
            enterConnectedIdle(link, triggerReason, false);
            return;
        }

        // Protect ongoing association / handshake / DHCP negotiation
        if (link.associatingOrHandshaking) {
            recordTelemetry("association_observed", link.connectedSsid, "protecting_in_progress_link");
            statusDetail = "系統正在協商 Wi-Fi 連線，暫不干預";
            if (state != State.CONNECTING_SINGLE_FLIGHT) {
                state = State.OBSERVING;
            }
            scheduleRetryCheck(Math.max(ASSOC_WAIT_RECHECK_MS, getCheckIntervalMs()));
            return;
        }

        // Single-flight guard: never send duplicate connect while an active attempt is within timeout
        if (state == State.CONNECTING_SINGLE_FLIGHT && !inFlightSsid.isEmpty()) {
            if (inFlightStartedElapsedMs >= 0L && (now - inFlightStartedElapsedMs) < CONNECT_FLIGHT_TIMEOUT_MS) {
                return;
            }
            // Flight exceeded timeout -> mark cooldown and advance
            applyCooldown(inFlightSsid, now, true);
            recordTelemetry("connect_timeout", inFlightSsid, "timeout_expired");
            inFlightSsid = "";
            cancelFlightTimeout();
        }

        if (!backend.hasLocationPermission()) {
            cancelAllTimers();
            state = State.PERMISSION_MISSING;
            statusDetail = "缺少精確定位權限，無法讀取 Wi-Fi 清單與掃描結果";
            return;
        }

        state = State.DISCONNECTED_SELECTING;
        cancelRetryTimer();

        SavedNetworksResult savedResult = backend.getSavedNetworks();
        if (savedResult == null || !savedResult.platformSupported) {
            state = State.PLATFORM_RESTRICTED_WAIT;
            statusDetail = "系統管理選網（Android 10+ 限制第三方直接切換已儲存 Wi-Fi）";
            recordTelemetry("platform_restricted", "", savedResult == null ? "null_result" : savedResult.detail);
            return;
        }

        List<ScannedAp> allScans = backend.getCachedScanResults();
        Map<String, ScannedAp> freshScanBySsid = filterFreshScans(allScans, now);
        Map<String, SavedNetwork> savedBySsid = indexSavedNetworks(savedResult.networks);

        // Try eligible candidates in priority order (bounded by targetSsids.size() to avoid loops)
        int maxAttempts = targetSsids.size();
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            SavedNetwork chosen = selectBestCandidate(savedBySsid, freshScanBySsid, now);
            if (chosen == null) {
                break;
            }

            recordTelemetry("candidate_selected", chosen.ssid,
                    freshScanBySsid.containsKey(chosen.ssid) ? "fresh_scan_hit" : "saved_fallback");

            long flightGen = ++generation;
            inFlightSsid = chosen.ssid;
            inFlightGeneration = flightGen;
            inFlightStartedElapsedMs = now;
            state = State.CONNECTING_SINGLE_FLIGHT;
            activeConnectRequestCount++;

            if (lastLinkLossElapsedMs >= 0L && lastLinkLossToRequestMs < 0L) {
                lastLinkLossToRequestMs = Math.max(0L, now - lastLinkLossElapsedMs);
            }
            recordTelemetry("connect_requested", chosen.ssid, "gen=" + flightGen);

            ConnectDispatchStatus dispatchStatus = backend.requestConnect(chosen, flightGen);
            if (dispatchStatus == ConnectDispatchStatus.DISPATCHED) {
                statusDetail = "已送出連線請求，等待系統完成連線";
                scheduleFlightTimeout(flightGen, chosen.ssid);
                return;
            }
            if (dispatchStatus == ConnectDispatchStatus.PLATFORM_RESTRICTED) {
                inFlightSsid = "";
                inFlightGeneration = 0L;
                state = State.PLATFORM_RESTRICTED_WAIT;
                statusDetail = "系統限制直接切換已儲存 Wi-Fi（由系統選網接管）";
                recordTelemetry("platform_restricted", chosen.ssid, "connect_api_denied");
                return;
            }

            // Immediate failure -> cooldown and evaluate next candidate right away
            inFlightSsid = "";
            inFlightGeneration = 0L;
            applyCooldown(chosen.ssid, now, true);
            recordTelemetry("next_candidate", chosen.ssid, "dispatch_" + dispatchStatus.name());
        }

        // No candidate currently eligible -> wait at user-configured check cadence (without scan spam)
        state = State.NO_CANDIDATE_WAIT;
        statusDetail = "目前無可用指定網路，依設定每 " + getEffectiveCheckIntervalSec() + " 秒檢查重試條件";
        recordTelemetry("no_candidate_wait", "",
                "freshScans=" + freshScanBySsid.size() + ",saved=" + savedBySsid.size());

        maybeTriggerThrottledScan(now, freshScanBySsid.isEmpty());
        scheduleRetryCheck(getCheckIntervalMs());
    }

    private SavedNetwork selectBestCandidate(
            Map<String, SavedNetwork> savedBySsid,
            Map<String, ScannedAp> freshScanBySsid,
            long now) {
        if (savedBySsid.isEmpty()) return null;

        boolean haveFreshScan = !freshScanBySsid.isEmpty();
        List<SavedNetwork> eligibleInOrder = new ArrayList<>();

        for (String target : targetSsids) {
            SavedNetwork saved = savedBySsid.get(target);
            if (saved == null) continue;
            if (haveFreshScan) {
                ScannedAp ap = freshScanBySsid.get(target);
                if (ap == null) continue;
                // Security guard: never connect a saved secure network to an untrusted open AP of same SSID
                if (saved.secure && !ap.secure) {
                    continue;
                }
            }
            eligibleInOrder.add(saved);
        }

        if (eligibleInOrder.isEmpty()) {
            return null;
        }

        // Pass 1: highest-priority eligible candidate not currently in cooldown
        for (SavedNetwork cand : eligibleInOrder) {
            if (!isInCooldown(cand.ssid, now)) {
                return cand;
            }
        }

        // Pass 2: if ONLY one candidate exists and its cooldown was just a soft disconnect (not auth failure)
        // and cooldown has nearly expired, wait for cooldown via timer rather than hammering immediately.
        return null;
    }

    private void maybeTriggerThrottledScan(long now, boolean noFreshScans) {
        if (!noFreshScans) return;
        if (lastScanRequestedElapsedMs >= 0L && (now - lastScanRequestedElapsedMs) < currentScanBackoffMs) {
            return;
        }
        lastScanRequestedElapsedMs = now;
        activeScanRequestCount++;
        boolean accepted = backend.requestPassiveScan();
        if (accepted) {
            currentScanBackoffMs = MIN_ACTIVE_SCAN_INTERVAL_MS;
        } else {
            currentScanBackoffMs = Math.min(MAX_SCAN_BACKOFF_MS, currentScanBackoffMs * 2L);
            recordTelemetry("throttled", "", "scan_denied_backoff=" + currentScanBackoffMs + "ms");
        }
    }

    private void enterConnectedIdle(WifiLinkSnapshot link, String reason, boolean emitConnectedEvent) {
        cancelAllTimers();
        inFlightSsid = "";
        inFlightGeneration = 0L;
        inFlightStartedElapsedMs = -1L;
        state = State.CONNECTED_IDLE;

        if (!link.connectedSsid.isEmpty()) {
            lastConnectedSsid = link.connectedSsid;
            cooldownMap.remove(link.connectedSsid);
        }
        if (!link.activeNetworkHandleId.isEmpty()) {
            lastConnectedHandleId = link.activeNetworkHandleId;
        }

        if (emitConnectedEvent) {
            long now = clock.elapsedRealtimeMs();
            if (lastLinkLossElapsedMs >= 0L) {
                lastLinkLossToConnectMs = Math.max(0L, now - lastLinkLossElapsedMs);
            }
            recordTelemetry("wifi_connected", link.connectedSsid, reason);
            if (link.hasIpAddress) {
                recordTelemetry("ip_ready", link.connectedSsid, "connected_with_ip");
            }
            if (link.internetValidated) {
                recordTelemetry("internet_validated", link.connectedSsid, "validated");
            }
        }

        if (link.captivePortal) {
            statusDetail = "已連上 Wi-Fi（需登入驗證，守護不干預）";
        } else if (!link.internetValidated) {
            statusDetail = "已連上 Wi-Fi（網際網路未驗證，守護保持連線不切換）";
        } else {
            statusDetail = "已連上 Wi-Fi（守護靜默待命，不干預）";
        }
    }

    private void stopInternal(State targetState, String detail) {
        generation++;
        cancelAllTimers();
        inFlightSsid = "";
        inFlightGeneration = 0L;
        inFlightStartedElapsedMs = -1L;
        state = targetState;
        statusDetail = detail;
    }

    private void scheduleRetryCheck(long delayMs) {
        cancelRetryTimer();
        final long gen = generation;
        final long token = ++retryScheduleToken;
        backend.scheduleDelayed(token, Math.max(1000L, delayMs), () -> {
            synchronized (WifiFastReconnectEngine.this) {
                if (gen != generation || token != retryScheduleToken || !guardEnabled) {
                    return;
                }
                evaluateNow("retry_interval_tick");
            }
        });
    }

    private void scheduleFlightTimeout(long flightGen, String targetSsid) {
        cancelFlightTimeout();
        final long token = ++flightTimeoutToken;
        backend.scheduleDelayed(token, CONNECT_FLIGHT_TIMEOUT_MS, () -> {
            synchronized (WifiFastReconnectEngine.this) {
                if (flightGen != inFlightGeneration || token != flightTimeoutToken || !guardEnabled) {
                    return;
                }
                WifiLinkSnapshot link = backend.inspectCurrentWifiLink();
                updateLastObservedLink(link);
                if (link.wifiTransportConnected) {
                    enterConnectedIdle(link, "connected_at_timeout_check", true);
                    return;
                }
                long now = clock.elapsedRealtimeMs();
                applyCooldown(targetSsid, now, true);
                recordTelemetry("connect_timeout", targetSsid, "gen=" + flightGen);
                inFlightSsid = "";
                inFlightGeneration = 0L;
                state = State.DISCONNECTED_SELECTING;
                recordTelemetry("next_candidate", targetSsid, "after_timeout");
                evaluateNow("flight_timeout_next");
            }
        });
    }

    private void cancelRetryTimer() {
        if (retryScheduleToken != 0L) {
            backend.cancelScheduled(retryScheduleToken);
            retryScheduleToken = 0L;
        }
    }

    private void cancelFlightTimeout() {
        if (flightTimeoutToken != 0L) {
            backend.cancelScheduled(flightTimeoutToken);
            flightTimeoutToken = 0L;
        }
    }

    private void cancelAllTimers() {
        cancelRetryTimer();
        cancelFlightTimeout();
    }

    private void applyCooldown(String ssid, long now, boolean explicitFailure) {
        if (ssid == null || ssid.isEmpty()) return;
        SsidCooldown cd = cooldownMap.get(ssid);
        if (cd == null) {
            cd = new SsidCooldown();
            cooldownMap.put(ssid, cd);
        }
        cd.consecutiveFailures = explicitFailure ? Math.min(5, cd.consecutiveFailures + 1) : 1;
        cd.explicitFailure = explicitFailure;
        long duration = INITIAL_SSID_COOLDOWN_MS;
        if (explicitFailure && cd.consecutiveFailures > 1) {
            duration = Math.min(MAX_SSID_COOLDOWN_MS,
                    INITIAL_SSID_COOLDOWN_MS << Math.min(3, cd.consecutiveFailures - 1));
        }
        cd.untilElapsedMs = now + duration;
    }

    private boolean isInCooldown(String ssid, long now) {
        SsidCooldown cd = cooldownMap.get(ssid);
        if (cd == null) return false;
        if (now >= cd.untilElapsedMs) {
            cooldownMap.remove(ssid);
            return false;
        }
        return true;
    }

    private Map<String, ScannedAp> filterFreshScans(List<ScannedAp> scans, long now) {
        Map<String, ScannedAp> map = new HashMap<>();
        if (scans == null) return map;
        for (ScannedAp ap : scans) {
            if (ap == null || ap.ssid.isEmpty()) continue;
            long age = now - ap.observedElapsedMs;
            if (age < 0L || age > SCAN_FRESHNESS_MS) continue;
            ScannedAp existing = map.get(ap.ssid);
            // Prefer secure or stronger RSSI AP for same SSID
            if (existing == null || ap.rssi > existing.rssi) {
                map.put(ap.ssid, ap);
            }
        }
        return map;
    }

    private Map<String, SavedNetwork> indexSavedNetworks(List<SavedNetwork> saved) {
        Map<String, SavedNetwork> map = new HashMap<>();
        if (saved == null) return map;
        for (SavedNetwork net : saved) {
            if (net == null || net.ssid.isEmpty()) continue;
            if (!map.containsKey(net.ssid)) {
                map.put(net.ssid, net);
            }
        }
        return map;
    }

    private void updateLastObservedLink(WifiLinkSnapshot link) {
        if (link != null) {
            lastObservedLink = link;
        }
    }

    private void recordTelemetry(String eventType, String rawSsid, String detail) {
        long now = clock.elapsedRealtimeMs();
        long delta = lastLinkLossElapsedMs >= 0L ? Math.max(0L, now - lastLinkLossElapsedMs) : -1L;
        String alias = (rawSsid == null || rawSsid.isEmpty())
                ? "" : WifiReconnectConfig.aliasSsid(rawSsid, sessionSsidAliases);
        if (telemetryEvents.size() >= MAX_TELEMETRY_EVENTS) {
            telemetryEvents.removeFirst();
        }
        telemetryEvents.addLast(new TelemetryEvent(now, delta, eventType, alias, detail));
    }

    public synchronized int getEffectiveCheckIntervalSec() {
        return WifiReconnectConfig.effectiveCheckIntervalSec(speedMode, customIntervalSec);
    }

    public synchronized long getCheckIntervalMs() {
        return getEffectiveCheckIntervalSec() * 1000L;
    }

    public synchronized State getState() {
        return state;
    }

    public synchronized EngineStatusSnapshot getStatusSnapshot() {
        return new EngineStatusSnapshot(
                state,
                lastObservedLink.wifiTransportConnected,
                lastObservedLink.hasIpAddress,
                lastObservedLink.internetValidated,
                lastObservedLink.captivePortal,
                lastObservedLink.connectedSsid,
                inFlightSsid,
                statusDetail,
                lastLinkLossToRequestMs,
                lastLinkLossToConnectMs,
                activeScanRequestCount,
                activeConnectRequestCount);
    }

    public synchronized List<TelemetryEvent> getRecentTelemetryEvents() {
        return new ArrayList<>(telemetryEvents);
    }

    public synchronized String formatPrivacySafeDiagnosticSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("狀態: ").append(state.name()).append(" (").append(statusDetail).append(")\n");
        sb.append("已連線Wi-Fi: ").append(lastObservedLink.wifiTransportConnected)
                .append("｜IP就緒: ").append(lastObservedLink.hasIpAddress)
                .append("｜Internet驗證: ").append(lastObservedLink.internetValidated)
                .append("｜CaptivePortal: ").append(lastObservedLink.captivePortal).append('\n');
        sb.append("主動連線請求次數: ").append(activeConnectRequestCount)
                .append("｜主動掃描請求次數: ").append(activeScanRequestCount).append('\n');
        if (lastLinkLossToRequestMs >= 0L) {
            sb.append("最近斷線→送出請求耗時: ").append(lastLinkLossToRequestMs).append(" ms");
            if (lastLinkLossToConnectMs >= 0L) {
                sb.append("｜斷線→連上耗時: ").append(lastLinkLossToConnectMs).append(" ms");
            }
            sb.append('\n');
        }
        int count = 0;
        List<TelemetryEvent> list = new ArrayList<>(telemetryEvents);
        for (int i = list.size() - 1; i >= 0 && count < 15; i--, count++) {
            sb.append("  * ").append(list.get(i).formatLine()).append('\n');
        }
        return sb.toString().trim();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
