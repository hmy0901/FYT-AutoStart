package com.fyt.autostart;

/**
 * Replaceable recovery policy governing how FYT-AutoStart reacts to each
 * {@link RecentsAccessibilityGateway.AccessibilityHealth} state without coupling cleanup execution,
 * UI, or launch-sequence orchestration to ROM-specific workarounds.
 *
 * <p>Phase 3 provides {@link DefaultRecoveryPolicy} (strictly legal observation, manual settings
 * guidance, bounded natural reconnect wait, or safe cleanup skip). No automatic permission re-enabling
 * or privileged workaround is permitted.</p>
 */
public interface AccessibilityRecoveryPolicy {

    enum RecoveryAction {
        PROCEED_MANUAL_CLEANUP,
        AWAIT_NATURAL_RECONNECT,
        GUIDE_USER_TO_SETTINGS,
        SKIP_CLEANUP_CONTINUE_SEQUENCE,
        PAUSE_FOR_USER_CHECKPOINT
    }

    final class TriggerContext {
        public final String triggerSource;
        public final boolean manualUserInitiated;
        public final boolean isCarHeadUnit;
        public final boolean parkedSafetyConfirmed;
        public final boolean actionInFlight;

        public TriggerContext(String triggerSource,
                              boolean manualUserInitiated,
                              boolean isCarHeadUnit,
                              boolean parkedSafetyConfirmed,
                              boolean actionInFlight) {
            this.triggerSource = triggerSource == null ? "" : triggerSource;
            this.manualUserInitiated = manualUserInitiated;
            this.isCarHeadUnit = isCarHeadUnit;
            this.parkedSafetyConfirmed = parkedSafetyConfirmed;
            this.actionInFlight = actionInFlight;
        }
    }

    final class RecoveryDecision {
        public final RecoveryAction action;
        public final String reasonCode;
        public final String userMessage;
        public final long maxWaitMs;

        public RecoveryDecision(RecoveryAction action,
                                String reasonCode,
                                String userMessage,
                                long maxWaitMs) {
            this.action = action == null ? RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE : action;
            this.reasonCode = reasonCode == null ? "" : reasonCode;
            this.userMessage = userMessage == null ? "" : userMessage;
            this.maxWaitMs = Math.max(0L, maxWaitMs);
        }
    }

    RecoveryDecision evaluate(RecentsAccessibilityGateway.AccessibilityHealth health,
                              TriggerContext context);

    /**
     * Phase 3 default policy:
     * - Never auto-toggles settings or elevates privileges.
     * - If an action was already in-flight when service disconnected/revoked -> pause for user checkpoint.
     * - Contradictory or UNKNOWN state -> fail closed (skip cleanup, continue sequence).
     * - Car automatic trigger (boot/ACC) without verified parked safety -> skip UI cleanup safely.
     * - DISABLED -> manual guides user to Android Accessibility settings; automatic skips cleanly.
     * - GRANTED + DISCONNECTED/CONNECTING -> bounded wait (1500ms) for natural OS reconnect on manual trial;
     *   automatic skips cleanly.
     * - GRANTED + CONNECTED -> proceed ONLY when safety requirements hold.
     */
    final class DefaultRecoveryPolicy implements AccessibilityRecoveryPolicy {
        public static final long DEFAULT_RECONNECT_WAIT_MS = 1_500L;

        @Override
        public RecoveryDecision evaluate(RecentsAccessibilityGateway.AccessibilityHealth health,
                                         TriggerContext context) {
            if (health == null) {
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "HEALTH_NULL",
                        "無障礙狀態未確認，已安全略過清理。",
                        0L);
            }

            TriggerContext ctx = context == null
                    ? new TriggerContext("", false, false, false, false)
                    : context;

            // If an external action was already dispatched when service disconnected/revoked,
            // DO NOT re-dispatch and DO NOT silently pretend it finished cleanly.
            if (ctx.actionInFlight && !health.isAuthorizedAndConnected()) {
                return new RecoveryDecision(
                        RecoveryAction.PAUSE_FOR_USER_CHECKPOINT,
                        "ACTION_IN_FLIGHT_SERVICE_LOST",
                        "逐卡清理執行中途無障礙服務中斷，已停止後續動作並保留中斷狀態供您確認。",
                        0L);
            }

            // Contradictory or unknown health always fails closed.
            if (health.hasContradictionOrUnknown()) {
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "A11Y_STATE_CONTRADICTION_OR_UNKNOWN",
                        "無障礙授權與連線狀態不一致或未確認，已安全略過清理。",
                        0L);
            }

            // Car driving safety gate: automatic boot/ACC never opens Recents overview.
            if (ctx.isCarHeadUnit && !ctx.manualUserInitiated) {
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "CAR_AUTO_TRIGGER_BLOCKED_FOR_DRIVING_SAFETY",
                        "車機自動開機／喚醒階段不主動開啟最近任務介面，已安全略過並繼續啟動序列。",
                        0L);
            }

            if (health.authorization == RecentsAccessibilityGateway.AuthorizationState.DISABLED) {
                if (ctx.manualUserInitiated) {
                    return new RecoveryDecision(
                            RecoveryAction.GUIDE_USER_TO_SETTINGS,
                            "A11Y_NOT_AUTHORIZED",
                            "「FYT 最近任務清理輔助」尚未開啟無障礙授權，請手動至系統無障礙設定啟用。",
                            0L);
                }
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "A11Y_NOT_AUTHORIZED",
                        "無障礙未授權，已安全略過清理並繼續原啟動序列。",
                        0L);
            }

            if (health.connection == RecentsAccessibilityGateway.ConnectionState.DISCONNECTED
                    || health.connection == RecentsAccessibilityGateway.ConnectionState.CONNECTING) {
                if (ctx.manualUserInitiated) {
                    return new RecoveryDecision(
                            RecoveryAction.AWAIT_NATURAL_RECONNECT,
                            "A11Y_GRANTED_WAITING_CONNECTION",
                            "無障礙已授權但服務尚未連線，正短暫等待系統自然建立連線（逾時即略過）。",
                            DEFAULT_RECONNECT_WAIT_MS);
                }
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "A11Y_GRANTED_BUT_DISCONNECTED",
                        "無障礙已授權但服務未連線，已略過清理並繼續啟動序列。",
                        0L);
            }

            if (ctx.isCarHeadUnit && !ctx.parkedSafetyConfirmed) {
                return new RecoveryDecision(
                        RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                        "SAFETY_NOT_CONFIRMED",
                        "尚未確認車輛停妥且無倒車影像，已取消最近任務操作。",
                        0L);
            }

            if (health.isAuthorizedAndConnected()) {
                return new RecoveryDecision(
                        RecoveryAction.PROCEED_MANUAL_CLEANUP,
                        "READY",
                        "無障礙已授權且服務已連線，可執行安全停車逐卡清理。",
                        0L);
            }

            return new RecoveryDecision(
                    RecoveryAction.SKIP_CLEANUP_CONTINUE_SEQUENCE,
                    "NOT_READY",
                    "無障礙服務目前不可用，已安全略過清理。",
                    0L);
        }
    }
}
