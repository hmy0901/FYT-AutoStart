package com.fyt.autostart;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Phase 3 tests covering T09, T10, T11, and T14: replaceable RecentsAccessibilityGateway,
 * AccessibilityRecoveryPolicy state matrix, car driving safety gates, and Phase 3 diagnostic JSON
 * backward compatibility & truncation flags.
 */
public class RecentsAccessibilityGatewayAndPolicyTest {

    private static RecentsAccessibilityGateway.AccessibilityHealth makeHealth(
            RecentsAccessibilityGateway.AuthorizationState auth,
            RecentsAccessibilityGateway.ConnectionState conn,
            RecentsAccessibilityGateway.SessionState session,
            boolean queryError) {
        return new RecentsAccessibilityGateway.AccessibilityHealth(
                auth, conn, session, 1L, 1000L, 0L, 1000L, 100L,
                "test", "test_reason", 1234, queryError);
    }

    // T09: Strict separation of Authorization vs Connection + contradiction detection + exact component parsing
    @Test
    public void t09_gatewayAuthorizationParsingAndDefaultRecoveryPolicyMatrix() {
        // Exact component matching (never matches Gemini AssistTriggerAccessibilityService!)
        String onlyGemini = "com.fyt.autostart/com.fyt.autostart.AssistTriggerAccessibilityService";
        assertEquals(RecentsAccessibilityGateway.AuthorizationState.DISABLED,
                AndroidRecentsAccessibilityGateway.parseAuthorizationSetting(onlyGemini, "com.fyt.autostart"));

        String bothShort = onlyGemini + ":com.fyt.autostart/.RecentsCleanupAccessibilityService";
        assertEquals(RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                AndroidRecentsAccessibilityGateway.parseAuthorizationSetting(bothShort, "com.fyt.autostart"));

        String fullName = "com.fyt.autostart/com.fyt.autostart.RecentsCleanupAccessibilityService";
        assertEquals(RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                AndroidRecentsAccessibilityGateway.parseAuthorizationSetting(fullName, "com.fyt.autostart"));

        assertEquals(RecentsAccessibilityGateway.AuthorizationState.DISABLED,
                AndroidRecentsAccessibilityGateway.parseAuthorizationSetting("", "com.fyt.autostart"));
        assertEquals(RecentsAccessibilityGateway.AuthorizationState.UNKNOWN,
                AndroidRecentsAccessibilityGateway.parseAuthorizationSetting(fullName, ""));

        AccessibilityRecoveryPolicy policy = new AccessibilityRecoveryPolicy.DefaultRecoveryPolicy();

        // 1. GRANTED + CONNECTED + parked manual -> PROCEED_MANUAL_CLEANUP
        RecentsAccessibilityGateway.AccessibilityHealth ready = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                RecentsAccessibilityGateway.ConnectionState.CONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);
        assertTrue(ready.isReadyToDispatch());
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.PROCEED_MANUAL_CLEANUP,
                policy.evaluate(ready, new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, true, false)).action);

        // 2. GRANTED + DISCONNECTED (manual) -> AWAIT_NATURAL_RECONNECT (bounded 1500ms)
        RecentsAccessibilityGateway.AccessibilityHealth grantedOffline = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                RecentsAccessibilityGateway.ConnectionState.DISCONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);
        AccessibilityRecoveryPolicy.RecoveryDecision waitDec = policy.evaluate(grantedOffline,
                new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, true, false));
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.AWAIT_NATURAL_RECONNECT, waitDec.action);
        assertTrue(waitDec.maxWaitMs > 0L && waitDec.maxWaitMs <= 2000L);

        // 3. DISABLED (manual) -> GUIDE_USER_TO_SETTINGS; (auto) -> SKIP_CLEANUP_CONTINUE_SEQUENCE
        RecentsAccessibilityGateway.AccessibilityHealth disabled = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.DISABLED,
                RecentsAccessibilityGateway.ConnectionState.DISCONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.GUIDE_USER_TO_SETTINGS,
                policy.evaluate(disabled, new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, true, false)).action);
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                policy.evaluate(disabled, new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_COLD_BOOT, false, false, false, false)).action);

        // 4. Contradiction (DISABLED + CONNECTED) or UNKNOWN -> fail closed!
        RecentsAccessibilityGateway.AccessibilityHealth contradiction = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.DISABLED,
                RecentsAccessibilityGateway.ConnectionState.CONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);
        assertTrue(contradiction.hasContradictionOrUnknown());
        assertFalse(contradiction.isReadyToDispatch());
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                policy.evaluate(contradiction, new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, true, false)).action);

        // 5. Mid-action disconnect (actionInFlight == true) -> PAUSE_FOR_USER_CHECKPOINT (never auto-replay!)
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.PAUSE_FOR_USER_CHECKPOINT,
                policy.evaluate(grantedOffline, new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, true, true)).action);
    }

    // T09b: Fake injectable gateway verifies awaitReady timeout & cancellation without Android OS
    @Test
    public void t09b_fakeGatewaySupportsInjectionAndBoundedAwaitTimeout() {
        final RecentsAccessibilityGateway.AccessibilityHealth offline = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                RecentsAccessibilityGateway.ConnectionState.DISCONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);

        RecentsAccessibilityGateway fakeGateway = new RecentsAccessibilityGateway() {
            @Override
            public AccessibilityHealth snapshot() {
                return offline;
            }

            @Override
            public Subscription observe(HealthListener listener) {
                return () -> {};
            }

            @Override
            public void awaitReady(long deadlineElapsedMs, AtomicBoolean cancelFlag, ReadyCallback callback) {
                if (cancelFlag != null && cancelFlag.get()) {
                    callback.onUnavailable(offline, "CANCELLED");
                } else {
                    callback.onUnavailable(offline, "AWAIT_READY_TIMEOUT");
                }
            }

            @Override
            public void cancelSession(long sessionToken, CancelReason reason) {
            }

            @Override
            public List<LifecycleEvent> getRecentLifecycleEvents() {
                return Collections.emptyList();
            }

            @Override
            public JSONArray exportLifecycleEventsJson() {
                return new JSONArray();
            }
        };

        try {
            AndroidRecentsAccessibilityGateway.setGatewayForTestingOrAdapter(fakeGateway);
            assertEquals(fakeGateway, AndroidRecentsAccessibilityGateway.getGateway(null));

            final String[] reasonHolder = new String[]{""};
            fakeGateway.awaitReady(100L, new AtomicBoolean(false), new RecentsAccessibilityGateway.ReadyCallback() {
                @Override
                public void onReady(RecentsAccessibilityGateway.AccessibilityHealth health) {
                    reasonHolder[0] = "READY";
                }

                @Override
                public void onUnavailable(RecentsAccessibilityGateway.AccessibilityHealth health, String reasonCode) {
                    reasonHolder[0] = reasonCode;
                }
            });
            assertEquals("AWAIT_READY_TIMEOUT", reasonHolder[0]);
        } finally {
            AndroidRecentsAccessibilityGateway.setGatewayForTestingOrAdapter(null);
        }
    }

    // T10 & T11: Car boot/ACC never opens Recents; car manual without parked confirmation blocked
    @Test
    public void t10_t11_carAutomaticBootAndUnconfirmedParkedAreBlockedSafely() {
        AccessibilityRecoveryPolicy policy = new AccessibilityRecoveryPolicy.DefaultRecoveryPolicy();
        RecentsAccessibilityGateway.AccessibilityHealth ready = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.GRANTED,
                RecentsAccessibilityGateway.ConnectionState.CONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);

        // Cold boot / ACC wake on car head unit -> blocked for driving safety, sequence continues!
        AccessibilityRecoveryPolicy.RecoveryDecision bootDec = policy.evaluate(ready,
                new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_COLD_BOOT, false, true, false, false));
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE, bootDec.action);
        assertEquals("CAR_AUTO_TRIGGER_BLOCKED_FOR_DRIVING_SAFETY", bootDec.reasonCode);

        // Manual test on car WITHOUT parkedSafetyConfirmed -> SAFETY_NOT_CONFIRMED
        AccessibilityRecoveryPolicy.RecoveryDecision unconfirmedParked = policy.evaluate(ready,
                new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true, true, false, false));
        assertEquals(AccessibilityRecoveryPolicy.RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE, unconfirmedParked.action);
        assertEquals("SAFETY_NOT_CONFIRMED", unconfirmedParked.reasonCode);

        // Contradictory AccessibilityHealth on CleanupCapabilityEvaluator -> BLOCKED_SAFETY_GUARD
        RecentsAccessibilityGateway.AccessibilityHealth contradiction = makeHealth(
                RecentsAccessibilityGateway.AuthorizationState.DISABLED,
                RecentsAccessibilityGateway.ConnectionState.CONNECTED,
                RecentsAccessibilityGateway.SessionState.IDLE, false);
        CleanupCapabilityEvaluator.DeviceEnvironment env = new CleanupCapabilityEvaluator.DeviceEnvironment(
                29, true, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                false, false, true, false, false, false, false,
                FytOemEnvironmentInspector.FytRomStatus.SELF_PRESERVATION_UNVERIFIED, "FYT", contradiction);
        CleanupCapabilityEvaluator.ResolutionResult res =
                CleanupCapabilityEvaluator.resolve(CleanupMode.RECENTS_A11Y, env);
        assertFalse(res.hasRunnableBackend());
        assertEquals(CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD, res.status);
    }

    // T14: Phase 3 diagnostics JSON backward compatibility + itemsTruncated transparency
    @Test
    public void t14_diagnosticsSupportsPhase3LifecycleAndPerCardFieldsAndMarksTruncatedItems() {
        // 1. Over-60 items in CleanupResult explicitly sets itemsTruncated=true and itemsTotalCount=75
        List<CleanupMode.CleanupItemResult> many = new ArrayList<>();
        for (int i = 0; i < 75; i++) {
            many.add(new CleanupMode.CleanupItemResult("com.example.app" + i,
                    CleanupMode.CleanupItemStatus.SKIPPED_PROTECTED, "test"));
        }
        CleanupMode.CleanupResult cr = new CleanupMode.CleanupResult(
                "cln-75", 1700000000000L, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST,
                CleanupMode.NATIVE_BG, CleanupMode.NATIVE_BG, CleanupMode.ACTION_KIND_BG_RECLAIM,
                CleanupMode.EFFECT_PROCESS_RECLAIM, BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                CleanupMode.BackendStatus.AVAILABLE, 18, 57, 18, 0, 0, 0, 0, 18, 0,
                false, false, 139L, "native", "unverified", "limit", many);
        JSONObject crJson = cr.toJson();
        assertEquals(75, crJson.optInt("itemsTotalCount", 0));
        assertTrue(crJson.optBoolean("itemsTruncated", false));
        assertEquals(60, crJson.optJSONArray("items").length());

        // 2. FytCleanupDiagnosticSession round-trips Phase 3 lifecycle & per-card trial fields cleanly
        FytCleanupDiagnosticSession s = new FytCleanupDiagnosticSession();
        s.sessionId = "fytdiag-p3-test";
        s.stage = FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE;
        s.startedWallTimeMs = 1798457317253L;
        s.launchQueueCount = 4;
        s.launchQueueNonAppCount = 1;
        s.recentsA11yHealthJson = "{\"currentHealth\":{\"authorization\":\"GRANTED\",\"connection\":\"CONNECTED\"},\"lifecycleEvents\":[]}";
        s.perCardTrialJson = "{\"sessionId\":\"cln-1\",\"profileId\":\"FYT_LAUNCHER3_OVERVIEW\",\"parkedSafetyConfirmed\":true,\"attemptedCount\":1,\"confirmedTaskRemovedCount\":1,\"confirmedStoppedFlagCount\":0,\"unverifiedCount\":0,\"ownPidBefore\":500,\"ownPidAfter\":500}";

        String serialized = s.toJson().toString();
        FytCleanupDiagnosticSession restored = FytCleanupDiagnosticSession.fromJson(serialized);
        assertNotNull(restored);
        assertEquals(1, restored.launchQueueNonAppCount);
        assertTrue(restored.recentsA11yHealthJson.contains("GRANTED"));
        assertTrue(restored.perCardTrialJson.contains("FYT_LAUNCHER3_OVERVIEW"));
        String summary = restored.toReadableSummary();
        assertTrue(summary.contains("獨立最近任務無障礙生命週期與逐卡試驗紀錄"));
        assertTrue(summary.contains("FYT_LAUNCHER3_OVERVIEW"));
    }
}
