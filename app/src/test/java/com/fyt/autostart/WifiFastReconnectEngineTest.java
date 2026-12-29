package com.fyt.autostart;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Deterministic unit tests for {@link WifiFastReconnectEngine} using FakeClock & FakeBackend,
 * covering T11-T23, T26, and T28 from the v1.3.0 Stable specification.
 */
public class WifiFastReconnectEngineTest {

    private static final class FakeClock implements WifiFastReconnectEngine.Clock {
        long elapsedMs = 10_000L;
        long wallMs = 1_700_000_000_000L;

        @Override
        public long elapsedRealtimeMs() {
            return elapsedMs;
        }

        @Override
        public long wallTimeMs() {
            return wallMs;
        }

        void advance(long deltaMs) {
            elapsedMs += deltaMs;
            wallMs += deltaMs;
        }
    }

    private static final class ScheduledTask {
        final long token;
        final long runAtElapsedMs;
        final Runnable runnable;

        ScheduledTask(long token, long runAtElapsedMs, Runnable runnable) {
            this.token = token;
            this.runAtElapsedMs = runAtElapsedMs;
            this.runnable = runnable;
        }
    }

    private static final class FakePlatformBackend implements WifiFastReconnectEngine.PlatformBackend {
        final FakeClock clock;
        boolean wifiEnabled = true;
        boolean locationPermission = true;
        WifiFastReconnectEngine.WifiLinkSnapshot linkSnapshot =
                WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();
        List<WifiFastReconnectEngine.ScannedAp> cachedScans = new ArrayList<>();
        boolean savedPlatformSupported = true;
        List<WifiFastReconnectEngine.SavedNetwork> savedNetworks = new ArrayList<>();
        Map<String, WifiFastReconnectEngine.ConnectDispatchStatus> connectOverrides = new HashMap<>();
        boolean scanAllowed = true;

        final List<String> connectRequestHistory = new ArrayList<>();
        int scanRequestCount = 0;
        final Map<Long, ScheduledTask> scheduled = new HashMap<>();

        FakePlatformBackend(FakeClock clock) {
            this.clock = clock;
        }

        @Override
        public boolean isWifiEnabled() {
            return wifiEnabled;
        }

        @Override
        public boolean hasLocationPermission() {
            return locationPermission;
        }

        @Override
        public WifiFastReconnectEngine.WifiLinkSnapshot inspectCurrentWifiLink() {
            return linkSnapshot;
        }

        @Override
        public List<WifiFastReconnectEngine.ScannedAp> getCachedScanResults() {
            return new ArrayList<>(cachedScans);
        }

        @Override
        public WifiFastReconnectEngine.SavedNetworksResult getSavedNetworks() {
            return new WifiFastReconnectEngine.SavedNetworksResult(
                    savedPlatformSupported, new ArrayList<>(savedNetworks),
                    savedPlatformSupported ? "ok" : "android10_restricted");
        }

        @Override
        public WifiFastReconnectEngine.ConnectDispatchStatus requestConnect(
                WifiFastReconnectEngine.SavedNetwork target, long generation) {
            connectRequestHistory.add(target.ssid);
            WifiFastReconnectEngine.ConnectDispatchStatus override = connectOverrides.get(target.ssid);
            return override != null ? override : WifiFastReconnectEngine.ConnectDispatchStatus.DISPATCHED;
        }

        @Override
        public boolean requestPassiveScan() {
            scanRequestCount++;
            return scanAllowed;
        }

        @Override
        public void scheduleDelayed(long token, long delayMs, Runnable task) {
            scheduled.put(token, new ScheduledTask(token, clock.elapsedMs + delayMs, task));
        }

        @Override
        public void cancelScheduled(long token) {
            scheduled.remove(token);
        }

        void advanceTimeAndRunDueTasks(long deltaMs) {
            long targetTime = clock.elapsedMs + deltaMs;
            while (true) {
                ScheduledTask next = null;
                for (ScheduledTask t : scheduled.values()) {
                    if (t.runAtElapsedMs <= targetTime) {
                        if (next == null || t.runAtElapsedMs < next.runAtElapsedMs) {
                            next = t;
                        }
                    }
                }
                if (next == null) {
                    clock.advance(targetTime - clock.elapsedMs);
                    return;
                }
                long step = Math.max(0L, next.runAtElapsedMs - clock.elapsedMs);
                clock.advance(step);
                scheduled.remove(next.token);
                next.runnable.run();
            }
        }
    }

    private static WifiFastReconnectEngine.WifiLinkSnapshot connectedLink(
            String ssid, String handle, boolean internetValidated, boolean captivePortal) {
        return new WifiFastReconnectEngine.WifiLinkSnapshot(
                true, true, internetValidated, captivePortal, false, ssid, handle);
    }

    @Test
    public void t11_connectedToListedOrUnlistedWifiHasStrictlyZeroIntervention() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.cachedScans = Arrays.asList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -45, true, clock.elapsedMs),
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -55, true, clock.elapsedMs));
        // Connected to unlisted third Wi-Fi
        backend.linkSnapshot = connectedLink("CafeGuestWiFi", "net-99", true, false);

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);
        engine.onScanResultsUpdated();
        engine.onBootOrWake();
        backend.advanceTimeAndRunDueTasks(60_000L);

        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());
        assertEquals(0, backend.connectRequestHistory.size());
        assertEquals(0, backend.scanRequestCount);
        assertEquals(0L, engine.getStatusSnapshot().activeConnectRequestCount);
        assertEquals(0L, engine.getStatusSnapshot().activeScanRequestCount);
    }

    @Test
    public void t12_connectedWithoutInternetOrCaptivePortalNeverSwitches() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.linkSnapshot = connectedLink("SSID_A", "net-1", false, true);

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);
        engine.onWifiCapabilitiesOrLinkChanged(connectedLink("SSID_A", "net-1", false, false));
        engine.onWifiCapabilitiesOrLinkChanged(connectedLink("SSID_A", "net-1", false, true));
        backend.advanceTimeAndRunDueTasks(30_000L);

        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());
        assertEquals(0, backend.connectRequestHistory.size());
        assertEquals(0, backend.scanRequestCount);
    }

    @Test
    public void t13_disconnectFromAImmediatelySelectsAvailableBWithinSingleEvent() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.linkSnapshot = connectedLink("SSID_A", "net-1", true, false);

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());

        // A drops while fresh scan knows B is available
        clock.advance(5_000L);
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -52, true, clock.elapsedMs - 2_000L));
        backend.linkSnapshot = WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();

        engine.onWifiNetworkLost("net-1");

        // Selected B immediately (0ms logical delay, zero retries wasted on A!)
        assertEquals(WifiFastReconnectEngine.State.CONNECTING_SINGLE_FLIGHT, engine.getState());
        assertEquals(Collections.singletonList("SSID_B"), backend.connectRequestHistory);
        assertEquals(0L, engine.getStatusSnapshot().lastLinkLossToRequestMs);
        assertEquals(0, backend.scanRequestCount);

        // B completes connection 1.8s later
        clock.advance(1_800L);
        backend.linkSnapshot = connectedLink("SSID_B", "net-2", true, false);
        engine.onWifiNetworkAvailable("net-2", backend.linkSnapshot);
        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());
        assertEquals(1_800L, engine.getStatusSnapshot().lastLinkLossToConnectMs);
    }

    @Test
    public void t14_priorityOrderAndTemporaryCooldownWithoutPermanentExclusion() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.cachedScans = Arrays.asList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -50, true, clock.elapsedMs),
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -45, true, clock.elapsedMs));
        backend.linkSnapshot = WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();

        // Both A and B available while disconnected -> picks higher priority A first
        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(Collections.singletonList("SSID_A"), backend.connectRequestHistory);

        // A explicitly fails -> immediately selects B without waiting timeout
        engine.onConnectExplicitFailed("SSID_A", "auth_rejected");
        assertEquals(Arrays.asList("SSID_A", "SSID_B"), backend.connectRequestHistory);

        // If B also fails and cooldown expires later, A is NOT permanently excluded
        engine.onConnectExplicitFailed("SSID_B", "assoc_failed");
        assertEquals(WifiFastReconnectEngine.State.NO_CANDIDATE_WAIT, engine.getState());

        // Advance past initial 5s cooldown -> A becomes eligible again!
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -48, true, clock.elapsedMs + 5_000L));
        backend.advanceTimeAndRunDueTasks(6_000L);
        assertEquals("SSID_A", backend.connectRequestHistory.get(backend.connectRequestHistory.size() - 1));
    }

    @Test
    public void t15_onceConnectedToBHigherPriorityAReappearingNeverPreempts() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.linkSnapshot = connectedLink("SSID_B", "net-2", true, false);

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);

        // Higher-priority A reappears with much stronger RSSI
        clock.advance(2_000L);
        backend.cachedScans = Arrays.asList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -30, true, clock.elapsedMs),
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -75, true, clock.elapsedMs));
        engine.onScanResultsUpdated();
        backend.advanceTimeAndRunDueTasks(60_000L);

        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());
        assertEquals(0, backend.connectRequestHistory.size());
        assertEquals(0, backend.scanRequestCount);
    }

    @Test
    public void t16_noCandidateRespectsConfiguredIntervalAndScanThrottlingWithoutSpam() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Collections.singletonList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true));
        // Scan is stale (> 30s old) and system throttles startScan
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("OTHER_AP", -60, true, clock.elapsedMs));
        backend.scanAllowed = false;

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Collections.singletonList("SSID_A"), WifiReconnectConfig.MODE_CUSTOM, 3);
        assertEquals(WifiFastReconnectEngine.State.NO_CANDIDATE_WAIT, engine.getState());
        assertEquals(3, engine.getEffectiveCheckIntervalSec());

        // Over 45 seconds of waiting, scan throttling backoff prevents per-second startScan spam
        backend.advanceTimeAndRunDueTasks(45_000L);
        assertTrue("Expected throttled scan requests <= 2 over 45s, got " + backend.scanRequestCount,
                backend.scanRequestCount <= 2);

        // Missing location permission -> stops cleanly in PERMISSION_MISSING
        backend.locationPermission = false;
        engine.evaluateNow("perm_revoked");
        assertEquals(WifiFastReconnectEngine.State.PERMISSION_MISSING, engine.getState());
    }

    @Test
    public void t17_associationProtectionSingleFlightAndTimeoutAdvancement() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.cachedScans = Arrays.asList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -50, true, clock.elapsedMs),
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -55, true, clock.elapsedMs));

        // 1. Ongoing system association/DHCP -> do NOT interrupt or fire connect
        backend.linkSnapshot = new WifiFastReconnectEngine.WifiLinkSnapshot(
                false, false, false, false, true, "SSID_A", "");
        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(0, backend.connectRequestHistory.size());

        // 2. Association stops disconnected -> single-flight connect to A; repeated events do not duplicate
        backend.linkSnapshot = WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();
        engine.evaluateNow("assoc_ended");
        engine.evaluateNow("duplicate_tick");
        engine.onScanResultsUpdated();
        assertEquals(Collections.singletonList("SSID_A"), backend.connectRequestHistory);

        // 3. Flight times out after 10s -> automatically advances to B
        backend.cachedScans = Arrays.asList(
                new WifiFastReconnectEngine.ScannedAp("SSID_A", -50, true, clock.elapsedMs + 10_000L),
                new WifiFastReconnectEngine.ScannedAp("SSID_B", -55, true, clock.elapsedMs + 10_000L));
        backend.advanceTimeAndRunDueTasks(WifiFastReconnectEngine.CONNECT_FLIGHT_TIMEOUT_MS);
        assertEquals(Arrays.asList("SSID_A", "SSID_B"), backend.connectRequestHistory);
    }

    @Test
    public void t18_staleOnLostAfterNewNetworkAvailableDoesNotDisturbActiveConnection() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Arrays.asList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true),
                new WifiFastReconnectEngine.SavedNetwork("SSID_B", 2, true));
        backend.linkSnapshot = connectedLink("SSID_B", "net-new", true, false);

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Arrays.asList("SSID_A", "SSID_B"), WifiReconnectConfig.MODE_TURBO, 1);

        // Late onLost from an older network handle arrives while net-new is connected
        engine.onWifiNetworkLost("net-old");

        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());
        assertEquals(0, backend.connectRequestHistory.size());
    }

    @Test
    public void t19_t28_userDisablesWifiOrGuardOrShutdownCancelsTimersAndNeverReenables() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Collections.singletonList(
                new WifiFastReconnectEngine.SavedNetwork("SSID_A", 1, true));
        backend.linkSnapshot = WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Collections.singletonList("SSID_A"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(1, backend.connectRequestHistory.size());

        // User turns Wi-Fi OFF -> engine halts & clears all scheduled timers
        backend.wifiEnabled = false;
        engine.onWifiHardwareStateChanged(false);
        assertEquals(WifiFastReconnectEngine.State.WIFI_DISABLED, engine.getState());
        assertTrue(backend.scheduled.isEmpty());

        backend.advanceTimeAndRunDueTasks(60_000L);
        assertEquals(1, backend.connectRequestHistory.size());

        // User disables guard -> GUARD_DISABLED, zero scheduled timers
        backend.wifiEnabled = true;
        engine.configure(false, Collections.singletonList("SSID_A"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(WifiFastReconnectEngine.State.GUARD_DISABLED, engine.getState());
        assertTrue(backend.scheduled.isEmpty());

        // Shutdown invalidates pending callbacks cleanly
        engine.shutdown();
        assertTrue(backend.scheduled.isEmpty());
    }

    @Test
    public void t21_t22_t23_platformRestrictionUnicodeSsidSecurityGuardAndPrivacySafeTelemetry() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        // API 29 standard restriction: getConfiguredNetworks returns unsupported
        backend.savedPlatformSupported = false;

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Collections.singletonList("車機熱點-5G"), WifiReconnectConfig.MODE_TURBO, 1);
        assertEquals(WifiFastReconnectEngine.State.PLATFORM_RESTRICTED_WAIT, engine.getState());
        assertEquals(0, backend.connectRequestHistory.size());

        // Security mismatch test: saved secure network MUST NOT connect to spoofed open AP of same Unicode SSID
        backend.savedPlatformSupported = true;
        backend.savedNetworks = Collections.singletonList(
                new WifiFastReconnectEngine.SavedNetwork("車機熱點-5G", 7, true));
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("車機熱點-5G", -40, false, clock.elapsedMs));
        engine.evaluateNow("security_check");
        assertEquals(0, backend.connectRequestHistory.size());
        assertEquals(WifiFastReconnectEngine.State.NO_CANDIDATE_WAIT, engine.getState());

        // Genuine secure AP matches Unicode SSID -> connects & privacy-safe telemetry masks real SSID
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("車機熱點-5G", -40, true, clock.elapsedMs));
        engine.onScanResultsUpdated();
        assertEquals(Collections.singletonList("車機熱點-5G"), backend.connectRequestHistory);

        String diag = engine.formatPrivacySafeDiagnosticSummary();
        assertFalse("Privacy-safe diagnostics must redact raw SSID", diag.contains("車機熱點-5G"));
        assertTrue(diag.contains("SSID#A"));
    }

    @Test
    public void t20_t26_bootOrWakeEvaluatesImmediatelyAndSingleCandidateRecoversAfterCooldown() {
        FakeClock clock = new FakeClock();
        FakePlatformBackend backend = new FakePlatformBackend(clock);
        backend.savedNetworks = Collections.singletonList(
                new WifiFastReconnectEngine.SavedNetwork("OnlyHotspot", 5, true));
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("OnlyHotspot", -55, true, clock.elapsedMs));
        backend.linkSnapshot = WifiFastReconnectEngine.WifiLinkSnapshot.disconnected();

        WifiFastReconnectEngine engine = new WifiFastReconnectEngine(clock, backend);
        engine.configure(true, Collections.singletonList("OnlyHotspot"), WifiReconnectConfig.MODE_TURBO, 1);
        // Immediate attempt at t=0 without waiting any fixed polling cycle
        assertEquals(Collections.singletonList("OnlyHotspot"), backend.connectRequestHistory);

        // First attempt fails -> waits out short 5s cooldown, then retries (never stuck permanently)
        engine.onConnectExplicitFailed("OnlyHotspot", "transient_error");
        assertEquals(WifiFastReconnectEngine.State.NO_CANDIDATE_WAIT, engine.getState());
        backend.cachedScans = Collections.singletonList(
                new WifiFastReconnectEngine.ScannedAp("OnlyHotspot", -50, true, clock.elapsedMs + 5_000L));
        backend.advanceTimeAndRunDueTasks(6_000L);
        assertEquals(2, backend.connectRequestHistory.size());

        // Succeeds on second attempt
        backend.linkSnapshot = connectedLink("OnlyHotspot", "net-5", true, false);
        engine.onWifiNetworkAvailable("net-5", backend.linkSnapshot);
        assertEquals(WifiFastReconnectEngine.State.CONNECTED_IDLE, engine.getState());

        // Boot/wake while already connected -> zero extra requests
        engine.onBootOrWake();
        assertEquals(2, backend.connectRequestHistory.size());
    }
}
