package com.fyt.autostart;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Phase 3 pure-Java unit test suite covering T01–T08, T15, and T16 using synthetic fixtures
 * modeled after the real FYT Android 10 Launcher3 9-node overview structure.
 */
public class FytLauncher3PerCardEngineTest {

    private static final String OWN_PKG = "com.fyt.autostart";
    private static final Set<String> HOMES = new HashSet<>(Arrays.asList(
            "com.android.launcher3", "ginlemon.flowerfree"
    ));

    /**
     * Synthetic 9-node fixture reproducing the exact observed Launcher3 overview structure:
     * overview_panel -> [harmless calc card (+ split_screen), self card (+ split_screen)],
     * recents_memoryinfo, clear_all_item_view -> clear_all_button.
     */
    private static FytLauncher3RecentsProfile.NodeSnapshot buildObservedLauncher3OverviewFixture(
            int customDismissActionId, String customDismissLabel) {

        FytLauncher3RecentsProfile.ActionSnapshot clickAct =
                new FytLauncher3RecentsProfile.ActionSnapshot(
                        RecentsDismissActionResolver.STANDARD_ACTION_CLICK, "");
        FytLauncher3RecentsProfile.ActionSnapshot customDismiss =
                new FytLauncher3RecentsProfile.ActionSnapshot(customDismissActionId, customDismissLabel);
        FytLauncher3RecentsProfile.ActionSnapshot scrollBack =
                new FytLauncher3RecentsProfile.ActionSnapshot(
                        RecentsDismissActionResolver.STANDARD_ACTION_SCROLL_BACKWARD, "");

        FytLauncher3RecentsProfile.NodeSnapshot splitBtn1 = new FytLauncher3RecentsProfile.NodeSnapshot(
                3, "android.widget.ImageView", FytLauncher3RecentsProfile.TASK_SPLIT_SCREEN_VIEW_ID,
                "分割畫面", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot cardHarmless = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "",
                "計算機", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Arrays.asList(clickAct, customDismiss), Collections.singletonList(splitBtn1));

        FytLauncher3RecentsProfile.NodeSnapshot splitBtn2 = new FytLauncher3RecentsProfile.NodeSnapshot(
                3, "android.widget.ImageView", FytLauncher3RecentsProfile.TASK_SPLIT_SCREEN_VIEW_ID,
                "分割畫面", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot cardSelf = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "",
                "FYT AutoStart", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Arrays.asList(clickAct, customDismiss), Collections.singletonList(splitBtn2));

        FytLauncher3RecentsProfile.NodeSnapshot overviewPanel = new FytLauncher3RecentsProfile.NodeSnapshot(
                1, "android.widget.ListView", FytLauncher3RecentsProfile.OVERVIEW_PANEL_VIEW_ID,
                "", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                false, true, Collections.singletonList(scrollBack), Arrays.asList(cardHarmless, cardSelf));

        FytLauncher3RecentsProfile.NodeSnapshot memInfo = new FytLauncher3RecentsProfile.NodeSnapshot(
                1, "android.widget.TextView", FytLauncher3RecentsProfile.RECENTS_MEMORY_INFO_VIEW_ID,
                "", "可用記憶體 3.1GB / 6.0GB", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                false, false, Collections.emptyList(), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot clearAllBtn = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.Button", FytLauncher3RecentsProfile.CLEAR_ALL_BUTTON_VIEW_ID,
                "全部清除", "全部清除", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot clearAllItem = new FytLauncher3RecentsProfile.NodeSnapshot(
                1, "android.widget.FrameLayout", FytLauncher3RecentsProfile.CLEAR_ALL_ITEM_VIEW_ID,
                "全部清除", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.singletonList(clearAllBtn));

        return new FytLauncher3RecentsProfile.NodeSnapshot(
                0, "android.widget.FrameLayout", "",
                "", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                false, false, Collections.emptyList(),
                Arrays.asList(overviewPanel, memInfo, clearAllItem));
    }

    // T01: 9-node Launcher3 overview fixture matches profile, identifies harmless card & strictly protects self
    @Test
    public void t01_observedLauncher3NineNodeFixtureIdentifiesEligibleCardAndProtectsSelf() {
        FytLauncher3RecentsProfile.NodeSnapshot root =
                buildObservedLauncher3OverviewFixture(2131230801, "關閉");
        FytLauncher3RecentsProfile.HostProfileMatch match =
                FytLauncher3RecentsProfile.matchHostProfile(root, HOMES, OWN_PKG);

        assertEquals(FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, match.profileId);
        assertTrue(match.isSupportedForPerCardExecution());
        assertTrue(match.overviewScrollable);
        assertTrue(match.clearAllControlDetected);
        assertEquals(2, match.candidateCardNodes.size());

        Map<String, String> labels = new HashMap<>();
        labels.put("com.example.calculator", "計算機");
        labels.put(OWN_PKG, "FYT AutoStart");

        List<BackgroundCleanupPolicy.CleanupDecision> decisions = Arrays.asList(
                new BackgroundCleanupPolicy.CleanupDecision("com.example.calculator",
                        BackgroundCleanupPolicy.Disposition.ELIGIBLE, "eligible_user_background_app"),
                new BackgroundCleanupPolicy.CleanupDecision(OWN_PKG,
                        BackgroundCleanupPolicy.Disposition.SKIPPED_SELF, "self_package")
        );

        RecentsCardIdentityResolver.ResolutionContext ctx = new RecentsCardIdentityResolver.ResolutionContext(
                OWN_PKG, FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE, labels,
                RecentsCardIdentityResolver.indexDecisions(decisions),
                Collections.emptySet(), Collections.singleton("com.example.calculator"));

        List<RecentsCardIdentityResolver.CardIdentityResult> resolved =
                RecentsCardIdentityResolver.resolveCards(match.candidateCardNodes, ctx);
        assertEquals(2, resolved.size());

        // Card 1: Calculator -> eligible + verified custom dismiss
        assertEquals("com.example.calculator", resolved.get(0).resolvedPackage);
        assertEquals(RecentsCardIdentityResolver.Confidence.HIGH_UNIQUE_LABEL, resolved.get(0).confidence);
        assertTrue(resolved.get(0).eligibleForExecution);

        // Card 2: Self -> ALWAYS protected, NEVER eligible!
        assertEquals(OWN_PKG, resolved.get(1).resolvedPackage);
        assertEquals(RecentsCardIdentityResolver.Confidence.HOST_SELF_OR_OWN_APP, resolved.get(1).confidence);
        assertFalse(resolved.get(1).eligibleForExecution);
    }

    // T02: clear_all_item_view, clear_all_button (even spoofed), task_split_screen & ACTION_CLICK are hard-blocked
    @Test
    public void t02_clearAllParentChildSplitScreenAndActionClickAreHardBlockedEvenIfSpoofed() {
        FytLauncher3RecentsProfile.ActionSnapshot clickAct =
                new FytLauncher3RecentsProfile.ActionSnapshot(RecentsDismissActionResolver.STANDARD_ACTION_CLICK, "");
        FytLauncher3RecentsProfile.ActionSnapshot dismissAct =
                new FytLauncher3RecentsProfile.ActionSnapshot(RecentsDismissActionResolver.STANDARD_ACTION_DISMISS, "");

        // Even if Clear All is spoofed with a normal label or "<APP_CARD:...>"
        FytLauncher3RecentsProfile.NodeSnapshot spoofedClearAll = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.Button", FytLauncher3RecentsProfile.CLEAR_ALL_BUTTON_VIEW_ID,
                "<APP_CARD:com.example.calculator>", "計算機", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Arrays.asList(clickAct, dismissAct), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot clearAllParent = new FytLauncher3RecentsProfile.NodeSnapshot(
                1, "android.widget.FrameLayout", FytLauncher3RecentsProfile.CLEAR_ALL_ITEM_VIEW_ID,
                "計算機", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(dismissAct), Collections.singletonList(spoofedClearAll));

        FytLauncher3RecentsProfile.NodeSnapshot splitScreenNode = new FytLauncher3RecentsProfile.NodeSnapshot(
                3, "android.widget.ImageView", FytLauncher3RecentsProfile.TASK_SPLIT_SCREEN_VIEW_ID,
                "計算機", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.emptyList());

        FytLauncher3RecentsProfile.NodeSnapshot clickOnlyCard = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "",
                "計算機", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(clickAct), Collections.emptyList());

        assertFalse(RecentsDismissActionResolver.resolve(
                spoofedClearAll, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "計算機").allowed);
        assertFalse(RecentsDismissActionResolver.resolve(
                clearAllParent, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "計算機").allowed);
        assertFalse(RecentsDismissActionResolver.resolve(
                splitScreenNode, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "計算機").allowed);
        assertFalse(RecentsDismissActionResolver.resolve(
                clickOnlyCard, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "計算機").allowed);
    }

    // T03: Custom dismiss action works dynamically across IDs, rejects unlabeled/forbidden/ambiguous actions
    @Test
    public void t03_customDismissResolverWorksAcrossDynamicIdsAndRejectsAmbiguousOrUnknown() {
        FytLauncher3RecentsProfile.NodeSnapshot cardIdA = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "", "計算機", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Arrays.asList(
                new FytLauncher3RecentsProfile.ActionSnapshot(16, ""),
                new FytLauncher3RecentsProfile.ActionSnapshot(2131230801, "關閉")
        ), Collections.emptyList());

        RecentsDismissActionResolver.ActionResolution resA = RecentsDismissActionResolver.resolve(
                cardIdA, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "計算機");
        assertTrue(resA.allowed);
        assertEquals(2131230801, resA.actionId);
        assertEquals(RecentsDismissActionResolver.ActionCategory.VERIFIED_CUSTOM_SINGLE_CARD_DISMISS, resA.category);

        // Different ROM build custom ID + English verb with app name -> still works without hardcoding ID!
        FytLauncher3RecentsProfile.NodeSnapshot cardIdB = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "", "Calculator", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(
                new FytLauncher3RecentsProfile.ActionSnapshot(99887766, "Dismiss Calculator")
        ), Collections.emptyList());
        RecentsDismissActionResolver.ActionResolution resB = RecentsDismissActionResolver.resolve(
                cardIdB, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "Calculator");
        assertTrue(resB.allowed);
        assertEquals(99887766, resB.actionId);

        // Unlabeled custom action -> REJECTED!
        FytLauncher3RecentsProfile.NodeSnapshot unlabeled = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "", "Calculator", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(
                new FytLauncher3RecentsProfile.ActionSnapshot(2131230801, "")
        ), Collections.emptyList());
        assertFalse(RecentsDismissActionResolver.resolve(
                unlabeled, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "Calculator").allowed);

        // Multiple ambiguous custom dismiss actions -> REJECTED!
        FytLauncher3RecentsProfile.NodeSnapshot ambiguous = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "", "Calculator", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Arrays.asList(
                new FytLauncher3RecentsProfile.ActionSnapshot(1001, "關閉"),
                new FytLauncher3RecentsProfile.ActionSnapshot(1002, "移除")
        ), Collections.emptyList());
        RecentsDismissActionResolver.ActionResolution resAmb = RecentsDismissActionResolver.resolve(
                ambiguous, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "Calculator");
        assertFalse(resAmb.allowed);
        assertEquals(RecentsDismissActionResolver.ActionCategory.DISMISS_ACTION_AMBIGUOUS, resAmb.category);

        // Forbidden custom label ("全部清除" / "分割畫面") -> REJECTED!
        FytLauncher3RecentsProfile.NodeSnapshot forbidden = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "android.widget.FrameLayout", "", "Calculator", "", FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE,
                true, false, Collections.singletonList(
                new FytLauncher3RecentsProfile.ActionSnapshot(1003, "全部清除")
        ), Collections.emptyList());
        assertFalse(RecentsDismissActionResolver.resolve(
                forbidden, FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW, "Calculator").allowed);
    }

    // T04: Multi-window safety blocks camera/reversing overlay, split screen, unexpected active window & non-overview Launcher3
    @Test
    public void t04_windowSafetyBlocksCameraOverlaySplitScreenAndUnsupportedHosts() {
        long displayArea = 1024L * 600L;

        // 1. Fullscreen/large com.syu.fourcamera2 overlay -> BLOCKED!
        List<FytLauncher3RecentsProfile.WindowSnapshot> reversingWindows = Arrays.asList(
                new FytLauncher3RecentsProfile.WindowSnapshot(151, 1, "com.android.launcher3", true, true, 0, 0, 1024, 600, 1, true),
                new FytLauncher3RecentsProfile.WindowSnapshot(144, 3, "com.syu.fourcamera2", false, false, 0, 0, 1024, 600, 5, true)
        );
        FytLauncher3RecentsProfile.WindowSafetyAssessment revAssess =
                FytLauncher3RecentsProfile.evaluateWindowSafety("com.android.launcher3", reversingWindows, displayArea, HOMES, OWN_PKG);
        assertFalse(revAssess.safeToProceed);
        assertEquals("CAMERA_OR_SAFETY_OVERLAY_ACTIVE", revAssess.blockReasonCode);

        // 2. Camera overlay with unknown bounds -> FAIL CLOSED!
        List<FytLauncher3RecentsProfile.WindowSnapshot> unknownBoundsCam = Arrays.asList(
                new FytLauncher3RecentsProfile.WindowSnapshot(151, 1, "com.android.launcher3", true, true, 0, 0, 1024, 600, 1, true),
                new FytLauncher3RecentsProfile.WindowSnapshot(144, 3, "com.syu.fourcamera2", false, false, 0, 0, 0, 0, 2, false)
        );
        assertFalse(FytLauncher3RecentsProfile.evaluateWindowSafety(
                "com.android.launcher3", unknownBoundsCam, displayArea, HOMES, OWN_PKG).safeToProceed);

        // 3. Verified tiny/0x0 backgrounded resident com.syu.fourcamera2 (not active/focused) -> allowed with warning
        List<FytLauncher3RecentsProfile.WindowSnapshot> residentTinyCam = Arrays.asList(
                new FytLauncher3RecentsProfile.WindowSnapshot(152, 3, "com.android.systemui", false, false, 0, 0, 1024, 48, 4, true),
                new FytLauncher3RecentsProfile.WindowSnapshot(144, 3, "com.syu.fourcamera2", false, false, 0, 0, 0, 0, 1, true),
                new FytLauncher3RecentsProfile.WindowSnapshot(151, 1, "com.android.launcher3", true, true, 0, 0, 1024, 600, 2, true)
        );
        FytLauncher3RecentsProfile.WindowSafetyAssessment tinyAssess =
                FytLauncher3RecentsProfile.evaluateWindowSafety("com.android.launcher3", residentTinyCam, displayArea, HOMES, OWN_PKG);
        assertTrue(tinyAssess.safeToProceed);
        assertFalse(tinyAssess.nonBlockingOverlayWarnings.isEmpty());

        // 4. Split-screen divider -> BLOCKED!
        List<FytLauncher3RecentsProfile.WindowSnapshot> splitWindows = Collections.singletonList(
                new FytLauncher3RecentsProfile.WindowSnapshot(200, FytLauncher3RecentsProfile.WINDOW_TYPE_SPLIT_SCREEN_DIVIDER,
                        "com.android.systemui", false, false, 500, 0, 524, 600, 3, true));
        assertFalse(FytLauncher3RecentsProfile.evaluateWindowSafety(
                "com.android.launcher3", splitWindows, displayArea, HOMES, OWN_PKG).safeToProceed);

        // 5. Launcher3 Home screen WITHOUT overview_panel -> fail closed!
        FytLauncher3RecentsProfile.NodeSnapshot homeRoot = new FytLauncher3RecentsProfile.NodeSnapshot(
                0, "android.widget.FrameLayout", "", "", "", "com.android.launcher3",
                false, false, Collections.emptyList(), Collections.emptyList());
        assertFalse(FytLauncher3RecentsProfile.matchHostProfile(homeRoot, HOMES, OWN_PKG)
                .isSupportedForPerCardExecution());
    }

    // T05: Duplicate display names, same-package multi-cards, pre-overview foreground & unknown apps all fail safe
    @Test
    public void t05_identityResolverRejectsDuplicateLabelsMultiTaskSamePkgForegroundAndUnknown() {
        FytLauncher3RecentsProfile.ActionSnapshot dismissAct =
                new FytLauncher3RecentsProfile.ActionSnapshot(RecentsDismissActionResolver.STANDARD_ACTION_DISMISS, "");

        FytLauncher3RecentsProfile.NodeSnapshot dupLabelCard = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "FrameLayout", "", "Music", "", "com.android.launcher3", true, false,
                Collections.singletonList(dismissAct), Collections.emptyList());
        FytLauncher3RecentsProfile.NodeSnapshot fgCard = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "FrameLayout", "", "MyNav", "", "com.android.launcher3", true, false,
                Collections.singletonList(dismissAct), Collections.emptyList());
        FytLauncher3RecentsProfile.NodeSnapshot multiTask1 = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "FrameLayout", "", "Browser", "", "com.android.launcher3", true, false,
                Collections.singletonList(dismissAct), Collections.emptyList());
        FytLauncher3RecentsProfile.NodeSnapshot multiTask2 = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "FrameLayout", "", "Browser", "", "com.android.launcher3", true, false,
                Collections.singletonList(dismissAct), Collections.emptyList());
        FytLauncher3RecentsProfile.NodeSnapshot unknownCard = new FytLauncher3RecentsProfile.NodeSnapshot(
                2, "FrameLayout", "", "Mystery App", "", "com.android.launcher3", true, false,
                Collections.singletonList(dismissAct), Collections.emptyList());

        Map<String, String> labels = new HashMap<>();
        labels.put("com.example.music1", "Music");
        labels.put("com.example.music2", "Music");
        labels.put("com.example.nav", "MyNav");
        labels.put("com.example.browser", "Browser");

        List<BackgroundCleanupPolicy.CleanupDecision> decisions = Arrays.asList(
                new BackgroundCleanupPolicy.CleanupDecision("com.example.music1", BackgroundCleanupPolicy.Disposition.ELIGIBLE, "ok"),
                new BackgroundCleanupPolicy.CleanupDecision("com.example.music2", BackgroundCleanupPolicy.Disposition.ELIGIBLE, "ok"),
                new BackgroundCleanupPolicy.CleanupDecision("com.example.nav", BackgroundCleanupPolicy.Disposition.ELIGIBLE, "ok"),
                new BackgroundCleanupPolicy.CleanupDecision("com.example.browser", BackgroundCleanupPolicy.Disposition.ELIGIBLE, "ok")
        );

        RecentsCardIdentityResolver.ResolutionContext ctx = new RecentsCardIdentityResolver.ResolutionContext(
                OWN_PKG, "com.android.launcher3", labels,
                RecentsCardIdentityResolver.indexDecisions(decisions),
                Collections.singleton("com.example.nav"), // Pre-overview foreground!
                Collections.emptySet());

        List<RecentsCardIdentityResolver.CardIdentityResult> res = RecentsCardIdentityResolver.resolveCards(
                Arrays.asList(dupLabelCard, fgCard, multiTask1, multiTask2, unknownCard), ctx);

        assertFalse(res.get(0).eligibleForExecution);
        assertEquals(RecentsCardIdentityResolver.Confidence.AMBIGUOUS_DUPLICATE_LABEL, res.get(0).confidence);

        assertFalse(res.get(1).eligibleForExecution);
        assertEquals(RecentsCardIdentityResolver.Confidence.FOREGROUND_PROTECTED, res.get(1).confidence);

        // Multi-task same package conservatively skipped!
        assertFalse(res.get(2).eligibleForExecution);
        assertEquals(2, res.get(2).duplicateCardCountForPackage);
        assertFalse(res.get(3).eligibleForExecution);

        // Unknown app skipped!
        assertFalse(res.get(4).eligibleForExecution);
        assertEquals(RecentsCardIdentityResolver.Confidence.UNKNOWN_UNMATCHED, res.get(4).confidence);
    }

    // T06, T07, T08, T15, T16: Strict verification of card removal, host change, scroll shift, FLAG_STOPPED & disconnect
    @Test
    public void t06_t07_t08_t15_t16_evidenceVerifierSeparatesAllOutcomesAndNeverFalselyConfirms() {
        RecentsEvidenceVerifier.OverviewObservation before = new RecentsEvidenceVerifier.OverviewObservation(
                "com.android.launcher3", FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW,
                true, true, 2, 1);

        // T06: performAction=true with null after-observation MUST NOT confirm removal
        RecentsEvidenceVerifier.PerCardVerificationResult nullAfter = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, false, null, false, false, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, nullAfter.cardOutcomeStatus);
        assertFalse(nullAfter.stoppedFlagConfirmed);

        // T06: actionReturnedTrue=false -> FAILED
        RecentsEvidenceVerifier.PerCardVerificationResult actFalse = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, false, false, false, false, null, false, false, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.FAILED, actFalse.cardOutcomeStatus);

        // T07: Host changed away from Launcher3 -> HOST_CHANGED (NOT confirmed!)
        RecentsEvidenceVerifier.OverviewObservation homeAfter = new RecentsEvidenceVerifier.OverviewObservation(
                "ginlemon.flowerfree", FytLauncher3RecentsProfile.ProfileId.GENERIC_AOSP_RECENTS,
                false, true, 0, 0);
        RecentsEvidenceVerifier.PerCardVerificationResult hostChanged = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, false, homeAfter, false, false, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, hostChanged.cardOutcomeStatus);
        assertTrue(hostChanged.reasonCode.startsWith("HOST_CHANGED"));

        // T07: Scrollable overview shifted more cards in -> OBSERVATION_INCOMPLETE_SCROLLABLE_SHIFT (NOT confirmed!)
        RecentsEvidenceVerifier.OverviewObservation scrolledAfter = new RecentsEvidenceVerifier.OverviewObservation(
                "com.android.launcher3", FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW,
                true, true, 3, 0);
        RecentsEvidenceVerifier.PerCardVerificationResult scrollShift = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, false, scrolledAfter, false, false, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, scrollShift.cardOutcomeStatus);
        assertEquals("OBSERVATION_INCOMPLETE_SCROLLABLE_SHIFT", scrollShift.reasonCode);

        // T07 + T15: Genuine card removal (2->1 cards, target 1->0) with FLAG_STOPPED false->false => TASK_REMOVED_CONFIRMED + taskOnlyEffect=true!
        RecentsEvidenceVerifier.OverviewObservation cleanAfter = new RecentsEvidenceVerifier.OverviewObservation(
                "com.android.launcher3", FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW,
                true, true, 1, 0);
        RecentsEvidenceVerifier.PerCardVerificationResult taskOnly = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, false, cleanAfter, false, false, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED, taskOnly.cardOutcomeStatus);
        assertFalse(taskOnly.stoppedFlagConfirmed);
        assertTrue(taskOnly.taskOnlyEffect);
        assertEquals(RecentsEvidenceVerifier.StoppedFlagTransition.FALSE_TO_FALSE, taskOnly.stoppedFlagTransition);

        // T08: All 5 FLAG_STOPPED transitions
        assertEquals(RecentsEvidenceVerifier.StoppedFlagTransition.FALSE_TO_TRUE,
                RecentsEvidenceVerifier.classifyStoppedFlagTransition(false, true));
        assertEquals(RecentsEvidenceVerifier.StoppedFlagTransition.TRUE_TO_TRUE,
                RecentsEvidenceVerifier.classifyStoppedFlagTransition(true, true));
        assertEquals(RecentsEvidenceVerifier.StoppedFlagTransition.TRUE_TO_FALSE,
                RecentsEvidenceVerifier.classifyStoppedFlagTransition(true, false));
        assertEquals(RecentsEvidenceVerifier.StoppedFlagTransition.UNKNOWN,
                RecentsEvidenceVerifier.classifyStoppedFlagTransition(null, true));

        // T08: TRUE->TRUE must NOT count as newly stopped!
        RecentsEvidenceVerifier.PerCardVerificationResult alreadyStopped = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, false, cleanAfter, true, true, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED, alreadyStopped.cardOutcomeStatus);
        assertFalse(alreadyStopped.stoppedFlagConfirmed);

        // T16: Service disconnected mid-action -> CANCELLED + inFlightUncertain=true!
        RecentsEvidenceVerifier.PerCardVerificationResult midDisconnect = RecentsEvidenceVerifier.verify(
                "com.example.calc", 2131230801, "VERIFIED_CUSTOM_SINGLE_CARD_DISMISS",
                before, true, false, false, true, null, false, null, 100, 100);
        assertEquals(CleanupMode.CleanupItemStatus.CANCELLED, midDisconnect.cardOutcomeStatus);
        assertTrue(midDisconnect.inFlightUncertain);
    }
}
