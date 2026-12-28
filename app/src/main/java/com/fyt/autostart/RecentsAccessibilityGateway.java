package com.fyt.autostart;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Replaceable abstraction for managing {@link RecentsCleanupAccessibilityService} authorization,
 * live binding connection, orthogonal cleanup session state, bounded readiness waiting, and
 * bounded privacy-safe lifecycle event logging.
 *
 * <p>Strictly separates:
 * <ul>
 *   <li>{@link AuthorizationState}: Android Settings enablement for this exact service component.</li>
 *   <li>{@link ConnectionState}: Live OS binding ({@code onServiceConnected} vs {@code onUnbind}/{@code onDestroy}).</li>
 *   <li>{@link SessionState}: Orthogonal per-session execution phase.</li>
 * </ul>
 * Never assumes "enabled in settings" == "service connected" == "last scan succeeded".</p>
 */
public interface RecentsAccessibilityGateway {

    enum AuthorizationState {
        GRANTED,
        DISABLED,
        UNKNOWN
    }

    enum ConnectionState {
        CONNECTED,
        DISCONNECTED,
        CONNECTING,
        UNKNOWN
    }

    enum SessionState {
        IDLE,
        SCANNING,
        ACTION_IN_FLIGHT,
        CANCELLING,
        ENDED
    }

    enum CancelReason {
        USER_CANCELLED,
        TIMEOUT,
        HOST_CHANGED,
        CAMERA_OR_SAFETY_OVERLAY,
        SERVICE_DISCONNECTED,
        SERVICE_INTERRUPTED,
        AUTHORIZATION_REVOKED,
        UNEXPECTED_WINDOW,
        SESSION_SUPERSEDED,
        INTERNAL_ERROR
    }

    final class AccessibilityHealth {
        public final AuthorizationState authorization;
        public final ConnectionState connection;
        public final SessionState session;
        public final long serviceGeneration;
        public final long lastConnectedWallMs;
        public final long lastDisconnectedWallMs;
        public final long lastStateChangeWallMs;
        public final long lastStateChangeElapsedMs;
        public final String lastEventSource;
        public final String lastReason;
        public final int ownPid;
        public final boolean queryError;

        public AccessibilityHealth(AuthorizationState authorization,
                                   ConnectionState connection,
                                   SessionState session,
                                   long serviceGeneration,
                                   long lastConnectedWallMs,
                                   long lastDisconnectedWallMs,
                                   long lastStateChangeWallMs,
                                   long lastStateChangeElapsedMs,
                                   String lastEventSource,
                                   String lastReason,
                                   int ownPid,
                                   boolean queryError) {
            this.authorization = authorization == null ? AuthorizationState.UNKNOWN : authorization;
            this.connection = connection == null ? ConnectionState.UNKNOWN : connection;
            this.session = session == null ? SessionState.IDLE : session;
            this.serviceGeneration = Math.max(0L, serviceGeneration);
            this.lastConnectedWallMs = Math.max(0L, lastConnectedWallMs);
            this.lastDisconnectedWallMs = Math.max(0L, lastDisconnectedWallMs);
            this.lastStateChangeWallMs = Math.max(0L, lastStateChangeWallMs);
            this.lastStateChangeElapsedMs = Math.max(0L, lastStateChangeElapsedMs);
            this.lastEventSource = lastEventSource == null ? "" : lastEventSource;
            this.lastReason = lastReason == null ? "" : lastReason;
            this.ownPid = ownPid;
            this.queryError = queryError;
        }

        /**
         * Detects contradictory or indeterminate states (e.g. settings disabled while still bound,
         * or settings query failed). Any contradiction must fail closed.
         */
        public boolean hasContradictionOrUnknown() {
            if (queryError) return true;
            if (authorization == AuthorizationState.UNKNOWN || connection == ConnectionState.UNKNOWN) {
                return true;
            }
            return authorization == AuthorizationState.DISABLED && connection == ConnectionState.CONNECTED;
        }

        /**
         * True ONLY when authorization is explicitly GRANTED, service is live CONNECTED, there is
         * no state contradiction, and no conflicting session is active.
         */
        public boolean isReadyToDispatch() {
            return !hasContradictionOrUnknown()
                    && authorization == AuthorizationState.GRANTED
                    && connection == ConnectionState.CONNECTED
                    && (session == SessionState.IDLE || session == SessionState.ENDED);
        }

        /**
         * True ONLY when authorization is explicitly GRANTED, live service is CONNECTED, and
         * no contradiction exists (used during an already-authorized active session).
         */
        public boolean isAuthorizedAndConnected() {
            return !hasContradictionOrUnknown()
                    && authorization == AuthorizationState.GRANTED
                    && connection == ConnectionState.CONNECTED;
        }

        public String getAuthorizationLabel() {
            switch (authorization) {
                case GRANTED:
                    return "已授權";
                case DISABLED:
                    return "未授權";
                case UNKNOWN:
                default:
                    return "未知";
            }
        }

        public String getConnectionLabel() {
            switch (connection) {
                case CONNECTED:
                    return "已連線";
                case CONNECTING:
                    return "連線中";
                case DISCONNECTED:
                    return "未連線";
                case UNKNOWN:
                default:
                    return "未知";
            }
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("authorization", authorization.name());
                o.put("connection", connection.name());
                o.put("session", session.name());
                o.put("serviceGeneration", serviceGeneration);
                o.put("lastConnectedWallMs", lastConnectedWallMs);
                o.put("lastDisconnectedWallMs", lastDisconnectedWallMs);
                o.put("lastStateChangeWallMs", lastStateChangeWallMs);
                o.put("lastStateChangeElapsedMs", lastStateChangeElapsedMs);
                o.put("lastEventSource", lastEventSource);
                o.put("lastReason", lastReason);
                o.put("ownPid", ownPid);
                o.put("queryError", queryError);
                o.put("contradictionOrUnknown", hasContradictionOrUnknown());
                o.put("readyToDispatch", isReadyToDispatch());
            } catch (JSONException ignored) {
            }
            return o;
        }
    }

    final class LifecycleEvent {
        public final long wallTimeMs;
        public final long elapsedMs;
        public final String eventType;
        public final AuthorizationState authBefore;
        public final AuthorizationState authAfter;
        public final ConnectionState connBefore;
        public final ConnectionState connAfter;
        public final long serviceGeneration;
        public final int pidBefore;
        public final int pidAfter;
        public final String triggerSource;
        public final String sessionId;
        public final String reason;

        public LifecycleEvent(long wallTimeMs,
                              long elapsedMs,
                              String eventType,
                              AuthorizationState authBefore,
                              AuthorizationState authAfter,
                              ConnectionState connBefore,
                              ConnectionState connAfter,
                              long serviceGeneration,
                              int pidBefore,
                              int pidAfter,
                              String triggerSource,
                              String sessionId,
                              String reason) {
            this.wallTimeMs = wallTimeMs;
            this.elapsedMs = elapsedMs;
            this.eventType = eventType == null ? "" : eventType;
            this.authBefore = authBefore == null ? AuthorizationState.UNKNOWN : authBefore;
            this.authAfter = authAfter == null ? AuthorizationState.UNKNOWN : authAfter;
            this.connBefore = connBefore == null ? ConnectionState.UNKNOWN : connBefore;
            this.connAfter = connAfter == null ? ConnectionState.UNKNOWN : connAfter;
            this.serviceGeneration = serviceGeneration;
            this.pidBefore = pidBefore;
            this.pidAfter = pidAfter;
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.sessionId = sessionId == null ? "" : sessionId;
            this.reason = reason == null ? "" : reason;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("wallTimeMs", wallTimeMs);
                o.put("elapsedMs", elapsedMs);
                o.put("eventType", eventType);
                o.put("authTransition", authBefore.name() + "->" + authAfter.name());
                o.put("connTransition", connBefore.name() + "->" + connAfter.name());
                o.put("serviceGeneration", serviceGeneration);
                o.put("pidBefore", pidBefore);
                o.put("pidAfter", pidAfter);
                if (!triggerSource.isEmpty()) o.put("triggerSource", triggerSource);
                if (!sessionId.isEmpty()) o.put("sessionId", sessionId);
                if (!reason.isEmpty()) o.put("reason", reason);
            } catch (JSONException ignored) {
            }
            return o;
        }

        public static LifecycleEvent fromJson(JSONObject o) {
            if (o == null) return null;
            String[] authParts = o.optString("authTransition", "UNKNOWN->UNKNOWN").split("->");
            String[] connParts = o.optString("connTransition", "UNKNOWN->UNKNOWN").split("->");
            return new LifecycleEvent(
                    o.optLong("wallTimeMs", 0L),
                    o.optLong("elapsedMs", 0L),
                    o.optString("eventType", ""),
                    parseAuth(authParts.length > 0 ? authParts[0] : "UNKNOWN"),
                    parseAuth(authParts.length > 1 ? authParts[1] : "UNKNOWN"),
                    parseConn(connParts.length > 0 ? connParts[0] : "UNKNOWN"),
                    parseConn(connParts.length > 1 ? connParts[1] : "UNKNOWN"),
                    o.optLong("serviceGeneration", 0L),
                    o.optInt("pidBefore", -1),
                    o.optInt("pidAfter", -1),
                    o.optString("triggerSource", ""),
                    o.optString("sessionId", ""),
                    o.optString("reason", ""));
        }

        private static AuthorizationState parseAuth(String s) {
            try {
                return AuthorizationState.valueOf(s);
            } catch (Exception e) {
                return AuthorizationState.UNKNOWN;
            }
        }

        private static ConnectionState parseConn(String s) {
            try {
                return ConnectionState.valueOf(s);
            } catch (Exception e) {
                return ConnectionState.UNKNOWN;
            }
        }
    }

    interface HealthListener {
        void onHealthChanged(AccessibilityHealth health);
    }

    interface Subscription {
        void unsubscribe();
    }

    interface ReadyCallback {
        void onReady(AccessibilityHealth health);
        void onUnavailable(AccessibilityHealth health, String reasonCode);
    }

    /**
     * Probes current authorization and live service connection state (never trusts cached stale connected=true).
     */
    AccessibilityHealth snapshot();

    /**
     * Subscribes to health transitions. Caller must call {@link Subscription#unsubscribe()} to prevent leaks.
     */
    Subscription observe(HealthListener listener);

    /**
     * Bounded, cancellable wait for natural OS binding when authorization is GRANTED but connection is not yet ready.
     * Never attempts privilege escalation or settings mutation.
     */
    void awaitReady(long deadlineElapsedMs, AtomicBoolean cancelFlag, ReadyCallback callback);

    /**
     * Cancels an active session (or all active sessions if {@code sessionToken == 0L}) and records the reason.
     */
    void cancelSession(long sessionToken, CancelReason reason);

    /**
     * Returns bounded recent lifecycle events (oldest to newest).
     */
    List<LifecycleEvent> getRecentLifecycleEvents();

    /**
     * Exports bounded lifecycle events as JSON without private screen content.
     */
    JSONArray exportLifecycleEventsJson();
}
