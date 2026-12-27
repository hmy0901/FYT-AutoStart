package com.fyt.autostart;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mode C: Dedicated, opt-in AccessibilityService for removing eligible Recent Tasks cards.
 *
 * <p>Strictly isolated from {@link AssistTriggerAccessibilityService} (Gemini voice remains
 * {@code canRetrieveWindowContent="false"}). Outside an explicit, short-lived cleanup session
 * (hard cap 10 seconds), this service ignores all accessibility events and never reads private
 * screen content, keyboards, notifications, or passwords.</p>
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Zero fixed-coordinate blind taps or blind swipes.</li>
 *   <li>Never clicks "Close all" / "全部關閉" unconditionally.</li>
 *   <li>Only operates when the foreground window is verified as a known Recents/SystemUI/Launcher package.</li>
 *   <li>Matches cards strictly by unambiguous resolved app label against eligible policy-approved candidates.</li>
 *   <li>Confirms card disappearance on re-scan before reporting {@code TASK_REMOVED_CONFIRMED}.</li>
 * </ul>
 * </p>
 */
public class RecentsCleanupAccessibilityService extends AccessibilityService {
    private static final String TAG = "RecentsCleanupA11y";

    private static final int MAX_ACTIONS_PER_SESSION = 18;
    private static final int MAX_SCROLL_STEPS = 2;
    private static final long MAX_SESSION_DURATION_MS = 9_500L;

    private static final Set<String> KNOWN_RECENTS_HOST_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.systemui",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.oneplus.launcher",
            "com.huawei.android.launcher"
    ));

    private static volatile RecentsCleanupAccessibilityService instance;
    private static final AtomicBoolean sessionActive = new AtomicBoolean(false);
    private static final AtomicLong activeSessionToken = new AtomicLong(0L);
    private static final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "RecentsCleanupAccessibilityService connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Complete no-op outside an explicit, short-lived cleanup session.
        if (!sessionActive.get()) {
            return;
        }
        // Only track unexpected foreground shifts away from Recents so we can abort safely.
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null) {
                String p = pkg.toString();
                if (!isAllowedRecentsHostPackage(p, getPackageManager(), getPackageName())) {
                    Log.w(TAG, "Unexpected window appeared during Recents cleanup session: " + p + "; aborting.");
                    cancelRequested.set(true);
                }
            }
        }
    }

    @Override
    public void onInterrupt() {
        cancelRequested.set(true);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cancelRequested.set(true);
        sessionActive.set(false);
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cancelRequested.set(true);
        sessionActive.set(false);
        instance = null;
        super.onDestroy();
    }

    public static boolean isConnected() {
        return instance != null;
    }

    public static boolean isEnabledInSettings(Context context) {
        if (instance != null) return true;
        if (context == null) return false;
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null) {
                String expected = context.getPackageName() + "/" + RecentsCleanupAccessibilityService.class.getName();
                String shortExpected = context.getPackageName() + "/." + RecentsCleanupAccessibilityService.class.getSimpleName();
                return enabled.contains(expected) || enabled.contains(shortExpected);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public static void cancelActiveSession(long sessionToken) {
        if (sessionToken == 0L || activeSessionToken.get() == sessionToken) {
            cancelRequested.set(true);
        }
    }

    public static boolean isAllowedRecentsHostPackage(String pkg, PackageManager pm, String ownPackage) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        if (pkg.equals(ownPackage)) return true; // briefly during transition out of our own Activity
        if (KNOWN_RECENTS_HOST_PACKAGES.contains(pkg)) return true;
        if (pm != null && BackgroundCleanupPolicy.queryHomeLauncherPackages(pm).contains(pkg)) {
            return true;
        }
        return false;
    }

    /**
     * Pure-Java helper matching a Recents card label against unambiguously mapped eligible app labels.
     * Returns null when the label is empty, matches multiple packages (ambiguous), or is not eligible.
     */
    public static String matchUnambiguousEligiblePackage(
            String rawCardText,
            Map<String, String> uniqueLabelLowerToPackage) {

        if (rawCardText == null || uniqueLabelLowerToPackage == null || uniqueLabelLowerToPackage.isEmpty()) {
            return null;
        }
        String normalized = rawCardText.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return null;

        // Direct exact match first
        String direct = uniqueLabelLowerToPackage.get(normalized);
        if (direct != null) {
            return direct;
        }

        // Common system contentDescription decorations: e.g., "Dismiss Photos", "Close Spotify", "移除 Google 相簿"
        String stripped = normalized;
        String[] prefixes = new String[]{"dismiss ", "close ", "remove ", "移除", "關閉", "清除"};
        for (String p : prefixes) {
            if (stripped.startsWith(p)) {
                stripped = stripped.substring(p.length()).trim();
                break;
            }
        }
        String[] suffixes = new String[]{", unlocked", " unlocked", " locked", "，已鎖定", "，未鎖定"};
        for (String s : suffixes) {
            if (stripped.endsWith(s)) {
                stripped = stripped.substring(0, stripped.length() - s.length()).trim();
                break;
            }
        }
        if (!stripped.isEmpty()) {
            return uniqueLabelLowerToPackage.get(stripped);
        }
        return null;
    }

    /**
     * Builds a label->package map containing ONLY labels that uniquely identify a single installed package.
     * Any duplicate label across multiple installed apps is dropped to prevent accidental mis-targeting.
     */
    public static Map<String, String> buildUniqueEligibleLabelMap(
            Map<String, String> allInstalledPackageToLabel,
            Set<String> eligiblePackages) {

        Map<String, Integer> labelFrequency = new HashMap<>();
        if (allInstalledPackageToLabel != null) {
            for (String label : allInstalledPackageToLabel.values()) {
                if (label == null) continue;
                String key = label.trim().toLowerCase(Locale.ROOT);
                if (!key.isEmpty()) {
                    Integer count = labelFrequency.get(key);
                    labelFrequency.put(key, count == null ? 1 : count + 1);
                }
            }
        }

        Map<String, String> uniqueEligible = new LinkedHashMap<>();
        if (allInstalledPackageToLabel != null && eligiblePackages != null) {
            for (Map.Entry<String, String> entry : allInstalledPackageToLabel.entrySet()) {
                String pkg = entry.getKey();
                String label = entry.getValue();
                if (pkg == null || label == null || !eligiblePackages.contains(pkg)) continue;
                String key = label.trim().toLowerCase(Locale.ROOT);
                if (!key.isEmpty() && Integer.valueOf(1).equals(labelFrequency.get(key))) {
                    uniqueEligible.put(key, pkg);
                }
            }
        }
        return uniqueEligible;
    }

    /**
     * Pure-Java verification resolver for Recents card dismissal.
     * ONLY returns TASK_REMOVED_CONFIRMED when the Recents window was still readable and verified
     * active AND the card label is confirmed absent. When {@code stillVisibleInVerifiedRecents} is
     * {@code null} (window unreadable or shifted away), returns REQUEST_SENT_UNVERIFIED instead of
     * falsely claiming confirmation.
     */
    public static CleanupMode.CleanupItemStatus resolveDismissVerification(
            Boolean stillVisibleInVerifiedRecents) {
        if (Boolean.FALSE.equals(stillVisibleInVerifiedRecents)) {
            return CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED;
        }
        return CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED;
    }

    public static final class Backend implements CleanupMode.CleanupBackend {
        @Override
        public String getBackendId() {
            return CleanupMode.RECENTS_A11Y;
        }

        @Override
        public CleanupMode.CleanupResult execute(Context context, CleanupMode.CleanupRequest request) {
            long wallStart = System.currentTimeMillis();
            long monoStart = SystemClock.elapsedRealtime();
            String limitation = "最近使用任務清理僅移除可辨識且未受保護的最近任務卡片，不等同強制停止或保證背景程序終止；"
                    + "未知卡片或受保護項目一律跳過，且絕不點擊「全部關閉」。";

            RecentsCleanupAccessibilityService svc = instance;
            if (svc == null) {
                CleanupMode.BackendStatus st = isEnabledInSettings(context)
                        ? CleanupMode.BackendStatus.BACKEND_OFFLINE
                        : CleanupMode.BackendStatus.PERMISSION_REQUIRED;
                return new CleanupMode.CleanupResult(
                        wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, request.scope, st,
                        0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        st == CleanupMode.BackendStatus.BACKEND_OFFLINE
                                ? "獨立無障礙清理服務尚未連線"
                                : "尚未開啟「FYT 最近任務清理輔助」無障礙權限",
                        limitation,
                        Collections.singletonList(new CleanupMode.CleanupItemResult(
                                "<accessibility>", CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED,
                                st.name())));
            }

            if (isScreenLockedOrOff(context)) {
                return new CleanupMode.CleanupResult(
                        wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, request.scope,
                        CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "螢幕鎖定或熄滅，安全取消最近任務操作",
                        limitation,
                        Collections.emptyList());
            }

            return svc.runRecentsCleanupSession(context, request, wallStart, monoStart, limitation);
        }
    }

    private CleanupMode.CleanupResult runRecentsCleanupSession(
            Context context,
            CleanupMode.CleanupRequest request,
            long wallStart,
            long monoStart,
            String limitation) {

        if (!sessionActive.compareAndSet(false, true)) {
            return new CleanupMode.CleanupResult(
                    wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                    CleanupMode.ACTION_KIND_RECENTS_REMOVE, request.scope,
                    CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                    0, 0, 0, 0, 0, 0, true, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    "已有進行中的最近任務清理工作，略過重複執行",
                    limitation,
                    Collections.emptyList());
        }

        activeSessionToken.set(request.sessionToken);
        cancelRequested.set(false);

        long sessionDeadline = monoStart + MAX_SESSION_DURATION_MS;
        if (request.deadlineElapsedMs > 0L && request.deadlineElapsedMs < sessionDeadline) {
            sessionDeadline = request.deadlineElapsedMs;
        }

        List<CleanupMode.CleanupItemResult> itemResults = new ArrayList<>();
        int candidatesCount = 0;
        int excludedCount = 0;
        int attemptedCount = 0;
        int confirmedCount = 0;
        int unverifiedCount = 0;
        int failedCount = 0;
        boolean cancelled = false;
        boolean timedOut = false;
        boolean openedRecents = false;
        CleanupMode.BackendStatus finalStatus = CleanupMode.BackendStatus.AVAILABLE;
        String summaryReason = "";

        try {
            List<BackgroundCleanupPolicy.CleanupDecision> decisions =
                    BackgroundCleanupPolicy.planCleanupForDevice(
                            context, request.scope, request.launchQueue, request.userExcludedPackages);

            Set<String> eligibleSet = new HashSet<>();
            for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
                if (d.isEligible()) {
                    eligibleSet.add(d.packageName);
                    candidatesCount++;
                } else if (d.disposition != BackgroundCleanupPolicy.Disposition.SKIPPED_NOT_IN_QUEUE) {
                    excludedCount++;
                    CleanupMode.CleanupItemStatus st = mapPolicyDisposition(d.disposition);
                    itemResults.add(new CleanupMode.CleanupItemResult(d.packageName, st, d.reason));
                }
            }

            if (eligibleSet.isEmpty()) {
                return new CleanupMode.CleanupResult(
                        wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, request.scope,
                        CleanupMode.BackendStatus.AVAILABLE,
                        0, excludedCount, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "無符合安全政策的候選清理 App",
                        limitation,
                        itemResults);
            }

            Map<String, String> allLabels = loadAllInstalledLabels(context.getPackageManager());
            Map<String, String> uniqueEligibleLabels = buildUniqueEligibleLabelMap(allLabels, eligibleSet);

            if (isSessionAborted(request, sessionDeadline)) {
                cancelled = request.cancelFlag.get() || cancelRequested.get();
                timedOut = !cancelled;
            } else {
                openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS);
                if (!openedRecents) {
                    return new CleanupMode.CleanupResult(
                            wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                            CleanupMode.ACTION_KIND_RECENTS_REMOVE, request.scope,
                            CleanupMode.BackendStatus.UNSUPPORTED,
                            candidatesCount, excludedCount, 0, 0, 0, 1, false, false,
                            SystemClock.elapsedRealtime() - monoStart,
                            "系統拒絕開啟最近使用任務介面（GLOBAL_ACTION_RECENTS 回傳 false）",
                            limitation,
                            itemResults);
                }

                // Wait briefly for Recents window to settle
                sleepQuietly(650L);

                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root == null) {
                    finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                    summaryReason = "無法讀取最近使用任務視窗節點（此 ROM 可能限制無障礙檢視最近任務）";
                    itemResults.add(new CleanupMode.CleanupItemResult(
                            "<recents_window>", CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                            "root_node_null"));
                } else {
                    String hostPkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
                    boolean isHostValid = isStrictlyRecentsHost(hostPkg, context.getPackageManager());
                    root.recycle();

                    if (!isHostValid) {
                        finalStatus = CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD;
                        summaryReason = "當前前景非預期的最近任務介面（" + hostPkg + "），為確保安全已中止";
                        itemResults.add(new CleanupMode.CleanupItemResult(
                                hostPkg, CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                                "unexpected_foreground_window"));
                    } else {
                        Set<String> processedPackages = new HashSet<>();
                        int actionCount = 0;
                        int unidentifiableCards = 0;
                        int scrollSteps = 0;

                        while (actionCount < MAX_ACTIONS_PER_SESSION
                                && !isSessionAborted(request, sessionDeadline)) {

                            AccessibilityNodeInfo scanRoot = getRootInActiveWindow();
                            if (scanRoot == null) break;
                            String currentHost = scanRoot.getPackageName() == null
                                    ? "" : scanRoot.getPackageName().toString();
                            if (!isStrictlyRecentsHost(currentHost, context.getPackageManager())) {
                                scanRoot.recycle();
                                cancelRequested.set(true);
                                break;
                            }

                            List<DismissibleCard> cards = findDismissibleCards(scanRoot);
                            DismissibleCard targetCard = null;
                            String targetPkg = null;

                            for (DismissibleCard card : cards) {
                                String matchedPkg = matchUnambiguousEligiblePackage(
                                        card.label, uniqueEligibleLabels);
                                if (matchedPkg != null && !processedPackages.contains(matchedPkg)) {
                                    targetCard = card;
                                    targetPkg = matchedPkg;
                                    break;
                                } else if (matchedPkg == null && !card.label.isEmpty()) {
                                    unidentifiableCards++;
                                }
                            }

                            if (targetCard != null && targetPkg != null) {
                                processedPackages.add(targetPkg);
                                attemptedCount++;
                                actionCount++;
                                boolean actionOk = performCardDismiss(targetCard);
                                recycleCards(cards);
                                scanRoot.recycle();

                                if (!actionOk) {
                                    failedCount++;
                                    itemResults.add(new CleanupMode.CleanupItemResult(
                                            targetPkg, CleanupMode.CleanupItemStatus.FAILED,
                                            "accessibility_dismiss_action_returned_false"));
                                } else {
                                    sleepQuietly(380L);
                                    Boolean stillPresent = verifyCardStillVisibleInRecents(
                                            targetCard.label, context.getPackageManager());
                                    CleanupMode.CleanupItemStatus verifyStatus =
                                            resolveDismissVerification(stillPresent);
                                    if (verifyStatus == CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED) {
                                        confirmedCount++;
                                        itemResults.add(new CleanupMode.CleanupItemResult(
                                                targetPkg,
                                                CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED,
                                                "card_verified_removed_processes_unverified"));
                                    } else {
                                        unverifiedCount++;
                                        String detail = Boolean.TRUE.equals(stillPresent)
                                                ? "dismiss_sent_but_card_still_visible"
                                                : "recents_window_unreadable_after_dismiss";
                                        itemResults.add(new CleanupMode.CleanupItemResult(
                                                targetPkg,
                                                CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                                                detail));
                                    }
                                }
                            } else {
                                // Try scrolling the Recents container once or twice if scrollable
                                boolean scrolled = false;
                                if (scrollSteps < MAX_SCROLL_STEPS) {
                                    scrolled = tryScrollRecentsForward(scanRoot);
                                    if (scrolled) {
                                        scrollSteps++;
                                        actionCount++;
                                    }
                                }
                                recycleCards(cards);
                                scanRoot.recycle();
                                if (scrolled) {
                                    sleepQuietly(400L);
                                } else {
                                    break;
                                }
                            }
                        }

                        cancelled = request.cancelFlag.get() || cancelRequested.get();
                        timedOut = !cancelled && SystemClock.elapsedRealtime() >= sessionDeadline;

                        if (cancelled) {
                            summaryReason = "最近任務清理已取消（已確認移除 " + confirmedCount + " 張卡片）";
                        } else if (timedOut) {
                            summaryReason = "最近任務清理逾時退出（已確認移除 " + confirmedCount + " 張卡片）";
                        } else if (confirmedCount > 0) {
                            summaryReason = "已確認移除 " + confirmedCount + " 張最近任務卡片（不等同終止背景程序）";
                        } else if (unidentifiableCards > 0) {
                            finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                            summaryReason = "偵測到最近任務卡片但未找到符合安全政策的可安全移除卡片（跳過未知或受保護項目）";
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    "<recents_cards>", CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                                    "no_eligible_dismissible_cards_matched"));
                        } else {
                            summaryReason = "最近任務畫面中目前無符合條件的可移除卡片";
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error during Recents cleanup session", e);
            failedCount++;
            summaryReason = "最近任務清理發生例外：" + e.getClass().getSimpleName();
            itemResults.add(new CleanupMode.CleanupItemResult(
                    "<recents_session>", CleanupMode.CleanupItemStatus.FAILED, e.getClass().getSimpleName()));
        } finally {
            // Safely leave Recents via BACK only if Recents host is still the active window
            if (openedRecents) {
                try {
                    AccessibilityNodeInfo endRoot = getRootInActiveWindow();
                    if (endRoot != null) {
                        String endPkg = endRoot.getPackageName() == null ? "" : endRoot.getPackageName().toString();
                        endRoot.recycle();
                        if (isStrictlyRecentsHost(endPkg, context.getPackageManager())) {
                            performGlobalAction(GLOBAL_ACTION_BACK);
                            sleepQuietly(250L);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            activeSessionToken.set(0L);
            cancelRequested.set(false);
            sessionActive.set(false);
        }

        String sessionId = CleanupMode.formatSessionId(request.sessionToken, wallStart);
        String evidence = "RECENTS 無障礙掃描：嘗試移除=" + attemptedCount
                + ", 確認卡片消失=" + confirmedCount
                + ", 未驗證=" + unverifiedCount
                + "（未驗證背景程序是否終止）";
        return new CleanupMode.CleanupResult(
                sessionId,
                wallStart,
                request.triggerSource,
                request.requestedMode,
                CleanupMode.RECENTS_A11Y,
                CleanupMode.ACTION_KIND_RECENTS_REMOVE,
                CleanupMode.EFFECT_RECENTS_ONLY,
                request.scope,
                finalStatus,
                candidatesCount,
                excludedCount,
                attemptedCount,
                confirmedCount,
                0,
                0,
                unverifiedCount,
                failedCount,
                cancelled,
                timedOut,
                SystemClock.elapsedRealtime() - monoStart,
                evidence,
                summaryReason,
                limitation,
                itemResults);
    }

    private boolean isStrictlyRecentsHost(String pkg, PackageManager pm) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (pkg.equals(getPackageName())) return false;
        return KNOWN_RECENTS_HOST_PACKAGES.contains(pkg)
                || (pm != null && BackgroundCleanupPolicy.queryHomeLauncherPackages(pm).contains(pkg));
    }

    private boolean isSessionAborted(CleanupMode.CleanupRequest request, long deadlineMs) {
        return request.cancelFlag.get()
                || cancelRequested.get()
                || SystemClock.elapsedRealtime() >= deadlineMs;
    }

    private static final class DismissibleCard {
        final AccessibilityNodeInfo targetNode;
        final String label;
        final int actionId; // ACTION_DISMISS or ACTION_CLICK on verified per-card close button

        DismissibleCard(AccessibilityNodeInfo targetNode, String label, int actionId) {
            this.targetNode = targetNode;
            this.label = label;
            this.actionId = actionId;
        }
    }

    private List<DismissibleCard> findDismissibleCards(AccessibilityNodeInfo root) {
        List<DismissibleCard> results = new ArrayList<>();
        collectDismissibleCards(root, results, 0);
        return results;
    }

    private void collectDismissibleCards(AccessibilityNodeInfo node, List<DismissibleCard> out, int depth) {
        if (node == null || depth > 14 || out.size() >= 30) return;

        boolean hasDismissAction = false;
        List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
        if (actions != null) {
            for (AccessibilityNodeInfo.AccessibilityAction act : actions) {
                if (act.getId() == AccessibilityNodeInfo.ACTION_DISMISS) {
                    hasDismissAction = true;
                    break;
                }
            }
        }

        String label = extractSemanticLabel(node);
        // Never treat a global "Clear all" / "全部關閉" button as a single app card!
        if (hasDismissAction && !label.isEmpty() && !isClearAllButtonText(label)) {
            out.add(new DismissibleCard(AccessibilityNodeInfo.obtain(node), label, AccessibilityNodeInfo.ACTION_DISMISS));
            return;
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectDismissibleCards(child, out, depth + 1);
                child.recycle();
            }
        }
    }

    private boolean performCardDismiss(DismissibleCard card) {
        try {
            return card.targetNode.performAction(card.actionId);
        } catch (Exception e) {
            Log.w(TAG, "performAction failed on Recents card", e);
            return false;
        }
    }

    /**
     * Tri-state verification:
     * - {@code Boolean.TRUE}: verified Recents window still active and card label is still visible.
     * - {@code Boolean.FALSE}: verified Recents window still active and card label is gone.
     * - {@code null}: active window is null or not a verified Recents host (cannot confirm removal).
     */
    private Boolean verifyCardStillVisibleInRecents(String label, PackageManager pm) {
        if (label == null || label.isEmpty()) return null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        try {
            String hostPkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
            if (!isStrictlyRecentsHost(hostPkg, pm)) {
                return null;
            }
            return containsCardLabel(root, label, 0);
        } finally {
            root.recycle();
        }
    }

    private boolean containsCardLabel(AccessibilityNodeInfo node, String targetLabel, int depth) {
        if (node == null || depth > 14) return false;
        String label = extractSemanticLabel(node);
        if (targetLabel.equalsIgnoreCase(label)) {
            return true;
        }
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = containsCardLabel(child, targetLabel, depth + 1);
                child.recycle();
                if (found) return true;
            }
        }
        return false;
    }

    private boolean tryScrollRecentsForward(AccessibilityNodeInfo node) {
        return tryScrollRecursive(node, 0);
    }

    private boolean tryScrollRecursive(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 8) return false;
        if (node.isScrollable()) {
            List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
            if (actions != null) {
                for (AccessibilityNodeInfo.AccessibilityAction a : actions) {
                    if (a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                        return node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                    }
                }
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c != null) {
                boolean ok = tryScrollRecursive(c, depth + 1);
                c.recycle();
                if (ok) return true;
            }
        }
        return false;
    }

    private static void recycleCards(List<DismissibleCard> cards) {
        for (DismissibleCard c : cards) {
            try {
                c.targetNode.recycle();
            } catch (Exception ignored) {
            }
        }
    }

    private static String extractSemanticLabel(AccessibilityNodeInfo node) {
        if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
            return node.getContentDescription().toString().trim();
        }
        if (node.getText() != null && node.getText().length() > 0) {
            return node.getText().toString().trim();
        }
        return "";
    }

    public static boolean isClearAllButtonText(String text) {
        if (text == null) return false;
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return lower.contains("clear all")
                || lower.contains("close all")
                || lower.contains("全部關閉")
                || lower.contains("全部清除")
                || lower.contains("清除全部")
                || lower.contains("關閉全部");
    }

    private static Map<String, String> loadAllInstalledLabels(PackageManager pm) {
        Map<String, String> map = new HashMap<>();
        if (pm == null) return map;
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            if (apps != null) {
                for (ApplicationInfo ai : apps) {
                    if (ai == null || ai.packageName == null) continue;
                    CharSequence label = pm.getApplicationLabel(ai);
                    if (label != null) {
                        String s = label.toString().trim();
                        if (!s.isEmpty()) {
                            map.put(ai.packageName, s);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to load installed app labels", e);
        }
        return map;
    }

    private static boolean isScreenLockedOrOff(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                return true;
            }
            KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static CleanupMode.CleanupItemStatus mapPolicyDisposition(BackgroundCleanupPolicy.Disposition d) {
        switch (d) {
            case SKIPPED_USER_EXCLUDED:
                return CleanupMode.CleanupItemStatus.SKIPPED_USER_EXCLUDED;
            case SKIPPED_ACTIVE_OR_FOREGROUND:
                return CleanupMode.CleanupItemStatus.SKIPPED_ACTIVE_OR_FOREGROUND;
            case SKIPPED_NOT_INSTALLED:
                return CleanupMode.CleanupItemStatus.SKIPPED_NOT_INSTALLED;
            default:
                return CleanupMode.CleanupItemStatus.SKIPPED_PROTECTED;
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
