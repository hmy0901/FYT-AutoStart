package com.fyt.autostart;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-Java before/after evidence verifier for single-card Recents dismissal.
 *
 * <p>Strictly enforces:
 * <ul>
 *   <li>{@code performAction == true} alone NEVER proves removal or process termination.</li>
 *   <li>Same verified Recents host + complete stable observation is required for
 *       {@link CleanupMode.CleanupItemStatus#TASK_REMOVED_CONFIRMED}.</li>
 *   <li>{@code ApplicationInfo.FLAG_STOPPED} transition is tracked separately
 *       ({@code FALSE_TO_TRUE} only -> {@link CleanupMode.CleanupItemStatus#STOPPED_FLAG_TRANSITION_CONFIRMED};
 *       {@code TRUE_TO_TRUE} never counts as newly stopped!).</li>
 *   <li>External process termination ({@code PROCESS_GONE_CONFIRMED}) is NEVER claimed from
 *       Recents card removal or {@code FLAG_STOPPED} alone.</li>
 *   <li>Task-only removal (card gone, {@code FLAG_STOPPED == FALSE_TO_FALSE}) is reported honestly
 *       as {@code RECENTS_ONLY} without escalating to force-stop or claiming OEM equivalence.</li>
 * </ul>
 * </p>
 */
public final class RecentsEvidenceVerifier {

    public enum StoppedFlagTransition {
        FALSE_TO_TRUE,
        FALSE_TO_FALSE,
        TRUE_TO_TRUE,
        TRUE_TO_FALSE,
        UNKNOWN
    }

    public static final class OverviewObservation {
        public final String hostPackage;
        public final FytLauncher3RecentsProfile.ProfileId profileId;
        public final boolean scrollable;
        public final boolean observationComplete;
        public final int totalVisibleCards;
        public final int targetPackageCardCount;

        public OverviewObservation(String hostPackage,
                                   FytLauncher3RecentsProfile.ProfileId profileId,
                                   boolean scrollable,
                                   boolean observationComplete,
                                   int totalVisibleCards,
                                   int targetPackageCardCount) {
            this.hostPackage = hostPackage == null ? "" : hostPackage;
            this.profileId = profileId == null ? FytLauncher3RecentsProfile.ProfileId.UNSUPPORTED_HOST : profileId;
            this.scrollable = scrollable;
            this.observationComplete = observationComplete;
            this.totalVisibleCards = Math.max(0, totalVisibleCards);
            this.targetPackageCardCount = Math.max(0, targetPackageCardCount);
        }
    }

    public static final class PerCardVerificationResult {
        public final String packageName;
        public final CleanupMode.CleanupItemStatus cardOutcomeStatus;
        public final String reasonCode;
        public final boolean actionReturnedTrue;
        public final int actionIdUsed;
        public final String actionCategory;
        public final StoppedFlagTransition stoppedFlagTransition;
        public final boolean stoppedFlagConfirmed;
        public final boolean taskOnlyEffect;
        public final boolean inFlightUncertain;
        public final int ownPidBefore;
        public final int ownPidAfter;

        public PerCardVerificationResult(String packageName,
                                         CleanupMode.CleanupItemStatus cardOutcomeStatus,
                                         String reasonCode,
                                         boolean actionReturnedTrue,
                                         int actionIdUsed,
                                         String actionCategory,
                                         StoppedFlagTransition stoppedFlagTransition,
                                         boolean stoppedFlagConfirmed,
                                         boolean taskOnlyEffect,
                                         boolean inFlightUncertain,
                                         int ownPidBefore,
                                         int ownPidAfter) {
            this.packageName = packageName == null ? "" : packageName;
            this.cardOutcomeStatus = cardOutcomeStatus == null
                    ? CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED : cardOutcomeStatus;
            this.reasonCode = reasonCode == null ? "" : reasonCode;
            this.actionReturnedTrue = actionReturnedTrue;
            this.actionIdUsed = actionIdUsed;
            this.actionCategory = actionCategory == null ? "" : actionCategory;
            this.stoppedFlagTransition = stoppedFlagTransition == null
                    ? StoppedFlagTransition.UNKNOWN : stoppedFlagTransition;
            this.stoppedFlagConfirmed = stoppedFlagConfirmed;
            this.taskOnlyEffect = taskOnlyEffect;
            this.inFlightUncertain = inFlightUncertain;
            this.ownPidBefore = ownPidBefore;
            this.ownPidAfter = ownPidAfter;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("pkg", packageName);
                o.put("cardOutcomeStatus", cardOutcomeStatus.name());
                o.put("reasonCode", reasonCode);
                o.put("actionReturnedTrue", actionReturnedTrue);
                o.put("actionIdUsed", actionIdUsed);
                o.put("actionCategory", actionCategory);
                o.put("stoppedFlagTransition", stoppedFlagTransition.name());
                o.put("stoppedFlagConfirmed", stoppedFlagConfirmed);
                o.put("taskOnlyEffect", taskOnlyEffect);
                o.put("inFlightUncertain", inFlightUncertain);
                o.put("ownPidBefore", ownPidBefore);
                o.put("ownPidAfter", ownPidAfter);
            } catch (JSONException ignored) {
            }
            return o;
        }
    }

    private RecentsEvidenceVerifier() {}

    public static StoppedFlagTransition classifyStoppedFlagTransition(Boolean before, Boolean after) {
        if (before == null || after == null) {
            return StoppedFlagTransition.UNKNOWN;
        }
        if (!before && after) return StoppedFlagTransition.FALSE_TO_TRUE;
        if (!before && !after) return StoppedFlagTransition.FALSE_TO_FALSE;
        if (before && after) return StoppedFlagTransition.TRUE_TO_TRUE;
        return StoppedFlagTransition.TRUE_TO_FALSE;
    }

    public static PerCardVerificationResult verify(
            String targetPackage,
            int actionIdUsed,
            String actionCategory,
            OverviewObservation before,
            boolean actionReturnedTrue,
            boolean actionThrewException,
            boolean timedOut,
            boolean serviceDisconnectedDuringAction,
            OverviewObservation after,
            Boolean flagStoppedBefore,
            Boolean flagStoppedAfter,
            int ownPidBefore,
            int ownPidAfter) {

        StoppedFlagTransition flagTransition = classifyStoppedFlagTransition(flagStoppedBefore, flagStoppedAfter);
        boolean flagConfirmed = (flagTransition == StoppedFlagTransition.FALSE_TO_TRUE);

        if (serviceDisconnectedDuringAction) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.CANCELLED,
                    "SERVICE_DISCONNECTED_DURING_ACTION",
                    actionReturnedTrue, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, true, ownPidBefore, ownPidAfter);
        }
        if (actionThrewException) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.FAILED,
                    "ACTION_EXCEPTION",
                    false, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }
        if (timedOut) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.TIMEOUT,
                    "ACTION_VERIFICATION_TIMEOUT",
                    actionReturnedTrue, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, actionReturnedTrue, ownPidBefore, ownPidAfter);
        }
        if (!actionReturnedTrue) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.FAILED,
                    "ACTION_RETURNED_FALSE",
                    false, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }

        // Action returned true — MUST still independently verify after-snapshot on same verified host!
        if (before == null || before.targetPackageCardCount <= 0) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "BEFORE_OBSERVATION_MISSING",
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }
        if (after == null) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "OBSERVATION_INCOMPLETE_AFTER_NULL",
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }
        if (!before.hostPackage.equals(after.hostPackage)
                || !after.profileId.equals(before.profileId)) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "HOST_CHANGED:" + before.hostPackage + "->" + after.hostPackage,
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }
        if (!after.observationComplete) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "OBSERVATION_INCOMPLETE",
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }
        if (after.targetPackageCardCount >= before.targetPackageCardCount) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "CARD_STILL_VISIBLE",
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }

        // Guard against scrollable overview sliding new cards into view while target merely scrolled off-screen
        if (before.scrollable && after.totalVisibleCards > before.totalVisibleCards) {
            return new PerCardVerificationResult(
                    targetPackage, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                    "OBSERVATION_INCOMPLETE_SCROLLABLE_SHIFT",
                    true, actionIdUsed, actionCategory,
                    flagTransition, flagConfirmed, false, false, ownPidBefore, ownPidAfter);
        }

        boolean taskOnly = !flagConfirmed;
        String detail = flagConfirmed
                ? "card_verified_removed_and_flag_stopped_false_to_true"
                : "card_verified_removed_task_only_flag_stopped_" + flagTransition.name().toLowerCase(java.util.Locale.US);

        return new PerCardVerificationResult(
                targetPackage,
                CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED,
                detail,
                true, actionIdUsed, actionCategory,
                flagTransition, flagConfirmed, taskOnly, false, ownPidBefore, ownPidAfter);
    }
}
