package com.fyt.autostart;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Default production implementation of {@link RecentsAccessibilityGateway} plus a clean replaceable
 * registry so tests or future FYT-specific adapters can swap the gateway or recovery policy without
 * modifying cleanup execution, UI, or launch-sequence orchestration.
 *
 * <p>Key design invariants:
 * <ul>
 *   <li>Holds only a {@link WeakReference} to the bound {@link RecentsCleanupAccessibilityService}
 *       so no Activity or destroyed Service instance can leak indefinitely.</li>
 *   <li>Probes {@code Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} independently from live
 *       service binding so revoked authorization is NEVER hidden by a stale instance reference.</li>
 *   <li>Maintains a bounded ring buffer (max 80 entries) of privacy-safe lifecycle transitions
 *       persisted synchronously across process restarts, recording PID changes cleanly.</li>
 * </ul>
 * </p>
 */
public final class AndroidRecentsAccessibilityGateway implements RecentsAccessibilityGateway {
    private static final String PREFS_NAME = "fyt_auto_start_prefs";
    private static final String KEY_LIFECYCLE_EVENTS = "recents_a11y_lifecycle_events_json";
    private static final String KEY_LAST_OBSERVED_PID = "recents_a11y_last_pid";
    public static final int MAX_LIFECYCLE_EVENTS = 80;

    private static volatile RecentsAccessibilityGateway activeGateway;
    private static volatile AccessibilityRecoveryPolicy activeRecoveryPolicy =
            new AccessibilityRecoveryPolicy.DefaultRecoveryPolicy();

    private final Context appContext;
    private final Object stateLock = new Object();
    private final CopyOnWriteArrayList<HealthListener> listeners = new CopyOnWriteArrayList<>();

    private WeakReference<RecentsCleanupAccessibilityService> serviceRef = new WeakReference<>(null);
    private ConnectionState connectionState = ConnectionState.DISCONNECTED;
    private SessionState sessionState = SessionState.IDLE;
    private long serviceGeneration = 0L;
    private long activeSessionToken = 0L;
    private long lastConnectedWallMs = 0L;
    private long lastDisconnectedWallMs = 0L;
    private long lastStateChangeWallMs = 0L;
    private long lastStateChangeElapsedMs = 0L;
    private String lastEventSource = "init";
    private String lastReason = "not_yet_connected";
    private AuthorizationState lastObservedAuth = AuthorizationState.UNKNOWN;
    private ConnectionState lastObservedConn = ConnectionState.DISCONNECTED;
    private final List<LifecycleEvent> ringBuffer = new ArrayList<>();

    public AndroidRecentsAccessibilityGateway(Context context) {
        this.appContext = context != null ? context.getApplicationContext() : null;
        loadPersistedEventsAndCheckPidChange();
    }

    public static synchronized RecentsAccessibilityGateway getGateway(Context context) {
        if (activeGateway != null) {
            return activeGateway;
        }
        if (context == null) {
            return null;
        }
        AndroidRecentsAccessibilityGateway gw = new AndroidRecentsAccessibilityGateway(context);
        activeGateway = gw;
        return gw;
    }

    public static synchronized void setGatewayForTestingOrAdapter(RecentsAccessibilityGateway customGateway) {
        activeGateway = customGateway;
    }

    public static AccessibilityRecoveryPolicy getRecoveryPolicy() {
        return activeRecoveryPolicy;
    }

    public static void setRecoveryPolicy(AccessibilityRecoveryPolicy policy) {
        activeRecoveryPolicy = policy != null
                ? policy
                : new AccessibilityRecoveryPolicy.DefaultRecoveryPolicy();
    }

    /**
     * Pure-Java helper parsing Android's colon-separated {@code enabled_accessibility_services}
     * value strictly for the exact {@link RecentsCleanupAccessibilityService} component.
     */
    public static AuthorizationState parseAuthorizationSetting(
            String enabledServicesSetting, String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return AuthorizationState.UNKNOWN;
        }
        if (enabledServicesSetting == null || enabledServicesSetting.trim().isEmpty()) {
            return AuthorizationState.DISABLED;
        }
        String fullComp = packageName + "/" + RecentsCleanupAccessibilityService.class.getName();
        String shortComp = packageName + "/." + RecentsCleanupAccessibilityService.class.getSimpleName();
        String[] entries = enabledServicesSetting.split(":");
        for (String entry : entries) {
            String trimmed = entry.trim();
            if (trimmed.equals(fullComp) || trimmed.equals(shortComp)) {
                return AuthorizationState.GRANTED;
            }
        }
        return AuthorizationState.DISABLED;
    }

    private AuthProbe probeAuthorization() {
        if (appContext == null) {
            return new AuthProbe(AuthorizationState.UNKNOWN, true);
        }
        try {
            String enabled = Settings.Secure.getString(
                    appContext.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return new AuthProbe(parseAuthorizationSetting(enabled, appContext.getPackageName()), false);
        } catch (Throwable t) {
            return new AuthProbe(AuthorizationState.UNKNOWN, true);
        }
    }

    private static final class AuthProbe {
        final AuthorizationState state;
        final boolean queryError;

        AuthProbe(AuthorizationState state, boolean queryError) {
            this.state = state;
            this.queryError = queryError;
        }
    }

    public RecentsCleanupAccessibilityService getBoundServiceOrNull() {
        synchronized (stateLock) {
            if (connectionState != ConnectionState.CONNECTED) {
                return null;
            }
            return serviceRef.get();
        }
    }

    public void onServiceBound(RecentsCleanupAccessibilityService service) {
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AuthProbe probe = probeAuthorization();
        AccessibilityHealth updated;
        synchronized (stateLock) {
            AuthorizationState prevAuth = lastObservedAuth;
            ConnectionState prevConn = connectionState;
            serviceRef = new WeakReference<>(service);
            serviceGeneration++;
            connectionState = ConnectionState.CONNECTED;
            lastConnectedWallMs = nowWall;
            lastStateChangeWallMs = nowWall;
            lastStateChangeElapsedMs = nowElapsed;
            lastEventSource = "onServiceConnected";
            lastReason = "service_bound_gen_" + serviceGeneration;
            lastObservedAuth = probe.state;
            lastObservedConn = connectionState;
            appendEventLocked(new LifecycleEvent(
                    nowWall, nowElapsed, "ON_CONNECTED",
                    prevAuth, probe.state, prevConn, connectionState,
                    serviceGeneration, pid, pid, "system", "", lastReason));
            updated = buildHealthLocked(probe);
        }
        notifyListeners(updated);
    }

    public void onServiceInterrupted(RecentsCleanupAccessibilityService service) {
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AuthProbe probe = probeAuthorization();
        AccessibilityHealth updated;
        synchronized (stateLock) {
            AuthorizationState prevAuth = lastObservedAuth;
            ConnectionState prevConn = connectionState;
            // Record interrupt and cancel current session, WITHOUT falsely claiming authorization was revoked
            // unless Settings.Secure actually shows DISABLED.
            if (sessionState == SessionState.SCANNING || sessionState == SessionState.ACTION_IN_FLIGHT) {
                sessionState = SessionState.CANCELLING;
            }
            lastStateChangeWallMs = nowWall;
            lastStateChangeElapsedMs = nowElapsed;
            lastEventSource = "onInterrupt";
            lastReason = "accessibility_interrupted";
            lastObservedAuth = probe.state;
            appendEventLocked(new LifecycleEvent(
                    nowWall, nowElapsed, "ON_INTERRUPT",
                    prevAuth, probe.state, prevConn, connectionState,
                    serviceGeneration, pid, pid, "system",
                    activeSessionToken > 0L ? "tok-" + activeSessionToken : "", lastReason));
            updated = buildHealthLocked(probe);
        }
        if (service != null) {
            service.onGatewayCancelRequested(0L, CancelReason.SERVICE_INTERRUPTED);
        }
        notifyListeners(updated);
    }

    public void onServiceDisconnected(RecentsCleanupAccessibilityService service, String eventType) {
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AuthProbe probe = probeAuthorization();
        AccessibilityHealth updated;
        synchronized (stateLock) {
            RecentsCleanupAccessibilityService current = serviceRef.get();
            if (current != null && service != null && current != service) {
                // Stale unbind/destroy from an earlier service instance; do not clobber newer binding
                return;
            }
            AuthorizationState prevAuth = lastObservedAuth;
            ConnectionState prevConn = connectionState;
            serviceRef = new WeakReference<>(null);
            connectionState = ConnectionState.DISCONNECTED;
            if (sessionState == SessionState.SCANNING || sessionState == SessionState.ACTION_IN_FLIGHT) {
                sessionState = SessionState.CANCELLING;
            }
            lastDisconnectedWallMs = nowWall;
            lastStateChangeWallMs = nowWall;
            lastStateChangeElapsedMs = nowElapsed;
            lastEventSource = eventType;
            lastReason = "service_" + eventType.toLowerCase(java.util.Locale.US);
            lastObservedAuth = probe.state;
            lastObservedConn = connectionState;
            appendEventLocked(new LifecycleEvent(
                    nowWall, nowElapsed, eventType,
                    prevAuth, probe.state, prevConn, connectionState,
                    serviceGeneration, pid, pid, "system",
                    activeSessionToken > 0L ? "tok-" + activeSessionToken : "", lastReason));
            updated = buildHealthLocked(probe);
        }
        if (service != null) {
            service.onGatewayCancelRequested(0L, CancelReason.SERVICE_DISCONNECTED);
        }
        notifyListeners(updated);
    }

    public void onSessionStateChanged(long sessionToken,
                                      SessionState newState,
                                      String triggerSource,
                                      String sessionId,
                                      String reason) {
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AuthProbe probe = probeAuthorization();
        AccessibilityHealth updated;
        synchronized (stateLock) {
            AuthorizationState prevAuth = lastObservedAuth;
            ConnectionState prevConn = connectionState;
            if (newState == SessionState.SCANNING || newState == SessionState.ACTION_IN_FLIGHT) {
                activeSessionToken = sessionToken;
            } else if (newState == SessionState.IDLE || newState == SessionState.ENDED) {
                if (sessionToken == 0L || activeSessionToken == sessionToken) {
                    activeSessionToken = 0L;
                }
            }
            sessionState = newState == null ? SessionState.IDLE : newState;
            lastStateChangeWallMs = nowWall;
            lastStateChangeElapsedMs = nowElapsed;
            lastEventSource = "session:" + sessionState.name();
            lastReason = reason == null ? "" : reason;
            lastObservedAuth = probe.state;
            appendEventLocked(new LifecycleEvent(
                    nowWall, nowElapsed, "SESSION_" + sessionState.name(),
                    prevAuth, probe.state, prevConn, connectionState,
                    serviceGeneration, pid, pid, triggerSource, sessionId, lastReason));
            updated = buildHealthLocked(probe);
        }
        notifyListeners(updated);
    }

    @Override
    public AccessibilityHealth snapshot() {
        AuthProbe probe = probeAuthorization();
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AccessibilityHealth health;
        boolean changed = false;
        synchronized (stateLock) {
            RecentsCleanupAccessibilityService live = serviceRef.get();
            if (live == null && connectionState == ConnectionState.CONNECTED) {
                connectionState = ConnectionState.DISCONNECTED;
                lastDisconnectedWallMs = nowWall;
                lastEventSource = "weakref_cleared";
                lastReason = "service_reference_gc_or_unbound";
                changed = true;
            }
            if (probe.state != lastObservedAuth) {
                AuthorizationState prevAuth = lastObservedAuth;
                lastObservedAuth = probe.state;
                lastStateChangeWallMs = nowWall;
                lastStateChangeElapsedMs = nowElapsed;
                lastEventSource = "auth_probe";
                lastReason = "auth_changed_" + prevAuth.name() + "_to_" + probe.state.name();
                appendEventLocked(new LifecycleEvent(
                        nowWall, nowElapsed, "AUTH_CHECK",
                        prevAuth, probe.state, lastObservedConn, connectionState,
                        serviceGeneration, pid, pid, "probe", "", lastReason));
                changed = true;
            }
            lastObservedConn = connectionState;
            health = buildHealthLocked(probe);
        }
        if (changed) {
            notifyListeners(health);
        }
        return health;
    }

    @Override
    public Subscription observe(HealthListener listener) {
        if (listener == null) {
            return () -> {};
        }
        listeners.addIfAbsent(listener);
        return () -> listeners.remove(listener);
    }

    @Override
    public void awaitReady(long deadlineElapsedMs, AtomicBoolean cancelFlag, ReadyCallback callback) {
        if (callback == null) return;
        AccessibilityHealth initial = snapshot();
        if (initial.isAuthorizedAndConnected()) {
            callback.onReady(initial);
            return;
        }
        if (initial.hasContradictionOrUnknown()) {
            callback.onUnavailable(initial, "A11Y_STATE_CONTRADICTION_OR_UNKNOWN");
            return;
        }
        if (initial.authorization == AuthorizationState.DISABLED) {
            callback.onUnavailable(initial, "A11Y_NOT_AUTHORIZED");
            return;
        }

        // Bounded polling wait strictly within deadline while authorization == GRANTED and waiting for OS bind
        long stepMs = 150L;
        while (safeElapsedRealtime() < deadlineElapsedMs) {
            if (cancelFlag != null && cancelFlag.get()) {
                callback.onUnavailable(snapshot(), "CANCELLED_DURING_AWAIT_READY");
                return;
            }
            try {
                Thread.sleep(stepMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                callback.onUnavailable(snapshot(), "INTERRUPTED_DURING_AWAIT_READY");
                return;
            }
            AccessibilityHealth current = snapshot();
            if (current.isAuthorizedAndConnected()) {
                callback.onReady(current);
                return;
            }
            if (current.authorization == AuthorizationState.DISABLED || current.hasContradictionOrUnknown()) {
                callback.onUnavailable(current, "A11Y_REVOKED_OR_CONTRADICTION");
                return;
            }
        }
        callback.onUnavailable(snapshot(), "AWAIT_READY_TIMEOUT");
    }

    @Override
    public void cancelSession(long sessionToken, CancelReason reason) {
        RecentsCleanupAccessibilityService live;
        AccessibilityHealth updated;
        long nowWall = System.currentTimeMillis();
        long nowElapsed = safeElapsedRealtime();
        int pid = safeMyPid();
        AuthProbe probe = probeAuthorization();
        synchronized (stateLock) {
            live = serviceRef.get();
            if (sessionToken == 0L || activeSessionToken == sessionToken) {
                if (sessionState == SessionState.SCANNING || sessionState == SessionState.ACTION_IN_FLIGHT) {
                    sessionState = SessionState.CANCELLING;
                }
            }
            lastStateChangeWallMs = nowWall;
            lastStateChangeElapsedMs = nowElapsed;
            lastEventSource = "cancelSession";
            lastReason = reason == null ? "CANCELLED" : reason.name();
            appendEventLocked(new LifecycleEvent(
                    nowWall, nowElapsed, "SESSION_CANCEL",
                    lastObservedAuth, probe.state, connectionState, connectionState,
                    serviceGeneration, pid, pid, "gateway",
                    sessionToken > 0L ? "tok-" + sessionToken : "", lastReason));
            updated = buildHealthLocked(probe);
        }
        if (live != null) {
            live.onGatewayCancelRequested(sessionToken, reason);
        }
        notifyListeners(updated);
    }

    @Override
    public List<LifecycleEvent> getRecentLifecycleEvents() {
        synchronized (stateLock) {
            return Collections.unmodifiableList(new ArrayList<>(ringBuffer));
        }
    }

    @Override
    public JSONArray exportLifecycleEventsJson() {
        JSONArray arr = new JSONArray();
        synchronized (stateLock) {
            for (LifecycleEvent ev : ringBuffer) {
                arr.put(ev.toJson());
            }
        }
        return arr;
    }

    private AccessibilityHealth buildHealthLocked(AuthProbe probe) {
        return new AccessibilityHealth(
                probe.state,
                connectionState,
                sessionState,
                serviceGeneration,
                lastConnectedWallMs,
                lastDisconnectedWallMs,
                lastStateChangeWallMs,
                lastStateChangeElapsedMs,
                lastEventSource,
                lastReason,
                safeMyPid(),
                probe.queryError);
    }

    private void appendEventLocked(LifecycleEvent event) {
        ringBuffer.add(event);
        while (ringBuffer.size() > MAX_LIFECYCLE_EVENTS) {
            ringBuffer.remove(0);
        }
        persistEventsLocked();
    }

    private void loadPersistedEventsAndCheckPidChange() {
        if (appContext == null) return;
        try {
            SharedPreferences sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_LIFECYCLE_EVENTS, "[]");
            JSONArray arr = new JSONArray(raw);
            synchronized (stateLock) {
                ringBuffer.clear();
                for (int i = 0; i < arr.length(); i++) {
                    LifecycleEvent ev = LifecycleEvent.fromJson(arr.optJSONObject(i));
                    if (ev != null) ringBuffer.add(ev);
                }
                int lastPid = sp.getInt(KEY_LAST_OBSERVED_PID, -1);
                int nowPid = safeMyPid();
                if (lastPid > 0 && nowPid > 0 && lastPid != nowPid) {
                    AuthProbe probe = probeAuthorization();
                    lastObservedAuth = probe.state;
                    appendEventLocked(new LifecycleEvent(
                            System.currentTimeMillis(), safeElapsedRealtime(), "PROCESS_PID_CHANGE",
                            AuthorizationState.UNKNOWN, probe.state,
                            ConnectionState.UNKNOWN, ConnectionState.DISCONNECTED,
                            0L, lastPid, nowPid, "process_init", "",
                            "new_process_reprobing_fresh_never_trusting_stale_connected"));
                }
                sp.edit().putInt(KEY_LAST_OBSERVED_PID, nowPid).apply();
            }
        } catch (Exception ignored) {
        }
    }

    private void persistEventsLocked() {
        if (appContext == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (LifecycleEvent ev : ringBuffer) {
                arr.put(ev.toJson());
            }
            SharedPreferences sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_LIFECYCLE_EVENTS, arr.toString()).commit();
        } catch (Exception ignored) {
        }
    }

    private void notifyListeners(AccessibilityHealth health) {
        for (HealthListener l : listeners) {
            try {
                l.onHealthChanged(health);
            } catch (Exception ignored) {
            }
        }
    }

    private static int safeMyPid() {
        try {
            return Process.myPid();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static long safeElapsedRealtime() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (Throwable t) {
            return System.currentTimeMillis();
        }
    }
}
