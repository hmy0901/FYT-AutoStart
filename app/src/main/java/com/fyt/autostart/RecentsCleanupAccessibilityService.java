package com.fyt.autostart;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mode C: Dedicated, opt-in AccessibilityService for safely removing eligible Recent Tasks cards
 * one by one, plus optional one-shot, read-only, privacy-redacted Recents UI structure diagnostics.
 *
 * <p>Strictly isolated from {@link AssistTriggerAccessibilityService} (Gemini voice remains
 * {@code canRetrieveWindowContent="false"}). Outside an explicit, short-lived session (hard cap
 * 10s for cleanup / 5s for structure scan), this service ignores all accessibility events and
 * never reads private screen content, keyboards, notifications, or passwords.</p>
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Zero fixed-coordinate blind taps or blind swipes.</li>
 *   <li>EXPLICITLY PROHIBITS clicking global "Clear all" / "全部清除" (real FYT evidence showed
 *       Clear All kills FYT-AutoStart itself and bypasses exclusion lists).</li>
 *   <li>Supports Android 10 Quickstep ({@code com.android.launcher3}) multi-window lookup via
 *       {@link #getWindows()} fallback and shallow descendant card-label matching.</li>
 *   <li>Measures {@code ApplicationInfo.FLAG_STOPPED} before and after each dismissed card
 *       separately from RECENTS card disappearance without conflating the two.</li>
 * </ul>
 * </p>
 */
public class RecentsCleanupAccessibilityService extends AccessibilityService {
    private static final String TAG = "RecentsCleanupA11y";

    private static final int MAX_ACTIONS_PER_SESSION = 18;
    private static final int MAX_SCROLL_STEPS = 2;
    private static final long MAX_SESSION_DURATION_MS = 9_500L;
    private static final int MAX_DIAG_NODES = 100;
    private static final int MAX_DIAG_DEPTH = 10;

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
        // Complete no-op outside an explicit, short-lived cleanup/diagnostic session.
        if (!sessionActive.get()) {
            return;
        }
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null) {
                String p = pkg.toString();
                if (!isAllowedRecentsHostPackage(p, getPackageManager(), getPackageName())) {
                    Log.w(TAG, "Unexpected window appeared during Recents session: " + p + "; aborting.");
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
        if (pkg.equals(ownPackage)) return true;
        if (KNOWN_RECENTS_HOST_PACKAGES.contains(pkg)) return true;
        if (pm != null && BackgroundCleanupPolicy.queryHomeLauncherPackages(pm).contains(pkg)) {
            return true;
        }
        return false;
    }

    /**
     * Pure-Java helper matching a Recents card label against unambiguously mapped eligible app labels.
     */
    public static String matchUnambiguousEligiblePackage(
            String rawCardText,
            Map<String, String> uniqueLabelLowerToPackage) {

        if (rawCardText == null || uniqueLabelLowerToPackage == null || uniqueLabelLowerToPackage.isEmpty()) {
            return null;
        }
        String normalized = rawCardText.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return null;

        String direct = uniqueLabelLowerToPackage.get(normalized);
        if (direct != null) {
            return direct;
        }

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
     */
    public static CleanupMode.CleanupItemStatus resolveDismissVerification(
            Boolean stillVisibleInVerifiedRecents) {
        if (Boolean.FALSE.equals(stillVisibleInVerifiedRecents)) {
            return CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED;
        }
        return CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED;
    }

    /**
     * Pure-Java guard blocking ANY global Clear All / 全部清除 control by text OR viewId.
     */
    public static boolean isGlobalClearAllControl(String text, String viewIdResourceName) {
        if (isClearAllButtonText(text)) return true;
        if (viewIdResourceName != null && !viewIdResourceName.isEmpty()) {
            String idLower = viewIdResourceName.toLowerCase(Locale.ROOT);
            return idLower.contains("clear_all")
                    || idLower.contains("clearall")
                    || idLower.contains("dismiss_all")
                    || idLower.contains("close_all")
                    || idLower.contains("clean_all")
                    || idLower.contains("clear_recents")
                    || idLower.contains("btn_clean");
        }
        return false;
    }

    /**
     * Pure-Java privacy-safe semantic tagger for read-only Recents structure diagnostics.
     * NEVER outputs arbitrary raw screen text from notifications, messages, or private app content.
     */
    public static String classifyDiagnosticSemanticRole(
            String rawText,
            String viewIdResourceName,
            Map<String, String> allUniqueAppLabels) {
        if (isGlobalClearAllControl(rawText, viewIdResourceName)) {
            return "<CLEAR_ALL_CONTROL_BLOCKED>";
        }
        if (rawText == null || rawText.trim().isEmpty()) {
            return "";
        }
        String matchedPkg = matchUnambiguousEligiblePackage(rawText, allUniqueAppLabels);
        if (matchedPkg != null) {
            return "<APP_CARD:" + matchedPkg + ">";
        }
        return "<TEXT_REDACTED:len=" + rawText.trim().length() + ">";
    }

    /**
     * One-shot, strictly read-only, privacy-redacted Recents UI structure snapshot (max 5s).
     * Never clicks, swipes, or reads non-Recents app windows.
     */
    public static JSONObject captureRecentsStructureDiagnostic(Context context) {
        JSONObject out = new JSONObject();
        try {
            out.put("capturedAtWallMs", System.currentTimeMillis());
            RecentsCleanupAccessibilityService svc = instance;
            if (svc == null) {
                out.put("status", "SERVICE_NOT_CONNECTED");
                out.put("note", "請先至系統無障礙開啟「FYT 最近任務清理輔助」再掃描最近任務結構。");
                return out;
            }
            if (isScreenLockedOrOff(context)) {
                out.put("status", "BLOCKED_SCREEN_LOCKED");
                return out;
            }
            return svc.runReadOnlyStructureScan(context);
        } catch (Exception e) {
            try {
                out.put("status", "ERROR:" + e.getClass().getSimpleName());
            } catch (JSONException ignored) {
            }
            return out;
        }
    }

    private JSONObject runReadOnlyStructureScan(Context context) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("capturedAtWallMs", System.currentTimeMillis());
        if (!sessionActive.compareAndSet(false, true)) {
            out.put("status", "BUSY");
            return out;
        }
        cancelRequested.set(false);
        boolean opened = false;
        try {
            PackageManager pm = context.getPackageManager();
            Map<String, String> allLabels = loadAllInstalledLabels(pm);
            Map<String, String> allUniqueLabels = buildUniqueEligibleLabelMap(allLabels, allLabels.keySet());

            opened = performGlobalAction(GLOBAL_ACTION_RECENTS);
            out.put("globalActionRecentsResult", opened);
            if (!opened) {
                out.put("status", "GLOBAL_ACTION_RECENTS_FAILED");
                return out;
            }
            sleepQuietly(750L);

            AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
            String activeRootPkg = (activeRoot != null && activeRoot.getPackageName() != null)
                    ? activeRoot.getPackageName().toString() : "";
            out.put("activeWindowPackage", activeRootPkg);
            if (activeRoot != null) activeRoot.recycle();

            // Enumerate interactive window packages (Recents host check only; zero third-party reading)
            JSONArray windowsArr = new JSONArray();
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    String wp = (r != null && r.getPackageName() != null) ? r.getPackageName().toString() : "";
                    JSONObject wo = new JSONObject();
                    wo.put("windowId", w.getId());
                    wo.put("type", w.getType());
                    wo.put("pkg", wp);
                    wo.put("isRecentsHost", isStrictlyRecentsHost(wp, pm));
                    windowsArr.put(wo);
                    if (r != null) r.recycle();
                }
            }
            out.put("windows", windowsArr);

            AccessibilityNodeInfo recentsRoot = findRecentsRootWindow(pm);
            if (recentsRoot == null) {
                out.put("status", "RECENTS_WINDOW_UNREADABLE");
                out.put("note", "getRootInActiveWindow 與 getWindows 均未取得受支援之最近任務宿主視窗。");
                return out;
            }

            try {
                String hostPkg = recentsRoot.getPackageName() == null ? "" : recentsRoot.getPackageName().toString();
                out.put("recentsHostPackage", hostPkg);
                JSONArray nodesArr = new JSONArray();
                collectRedactedStructureNodes(recentsRoot, 0, nodesArr, allUniqueLabels);
                out.put("nodeCount", nodesArr.length());
                out.put("nodes", nodesArr);
                out.put("status", "OK");
            } finally {
                recentsRoot.recycle();
            }
            return out;
        } finally {
            if (opened) {
                try {
                    AccessibilityNodeInfo endRoot = findRecentsRootWindow(context.getPackageManager());
                    if (endRoot != null) {
                        endRoot.recycle();
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        sleepQuietly(250L);
                    }
                } catch (Exception ignored) {
                }
            }
            cancelRequested.set(false);
            sessionActive.set(false);
        }
    }

    private void collectRedactedStructureNodes(
            AccessibilityNodeInfo node,
            int depth,
            JSONArray out,
            Map<String, String> allUniqueLabels) throws JSONException {
        if (node == null || depth > MAX_DIAG_DEPTH || out.length() >= MAX_DIAG_NODES) return;

        String viewId = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName();
        String rawLabel = extractSemanticLabel(node);
        String role = classifyDiagnosticSemanticRole(rawLabel, viewId, allUniqueLabels);

        List<String> actionNames = new ArrayList<>();
        List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
        if (actions != null) {
            for (AccessibilityNodeInfo.AccessibilityAction act : actions) {
                int id = act.getId();
                if (id == AccessibilityNodeInfo.ACTION_DISMISS) {
                    actionNames.add("ACTION_DISMISS");
                } else if (id == AccessibilityNodeInfo.ACTION_CLICK) {
                    actionNames.add("ACTION_CLICK");
                } else if (id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    actionNames.add("ACTION_SCROLL_FORWARD");
                } else if (id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    actionNames.add("ACTION_SCROLL_BACKWARD");
                } else if (act.getLabel() != null && act.getLabel().length() > 0) {
                    String al = act.getLabel().toString().trim().toLowerCase(Locale.ROOT);
                    if (al.contains("dismiss") || al.contains("close") || al.contains("remove")
                            || al.contains("關閉") || al.contains("移除") || al.contains("清除")) {
                        actionNames.add("CUSTOM_DISMISS_ACTION");
                    }
                }
            }
        }

        boolean interesting = !viewId.isEmpty() || !role.isEmpty() || !actionNames.isEmpty()
                || node.isScrollable() || depth <= 2;
        if (interesting) {
            JSONObject no = new JSONObject();
            no.put("d", depth);
            no.put("cls", node.getClassName() == null ? "" : shortClassName(node.getClassName().toString()));
            if (!viewId.isEmpty()) no.put("id", viewId);
            if (!role.isEmpty()) no.put("role", role);
            if (node.isClickable()) no.put("click", true);
            if (node.isScrollable()) no.put("scroll", true);
            if (!actionNames.isEmpty()) {
                JSONArray aa = new JSONArray();
                for (String an : actionNames) aa.put(an);
                no.put("acts", aa);
            }
            out.put(no);
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && out.length() < MAX_DIAG_NODES; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectRedactedStructureNodes(child, depth + 1, out, allUniqueLabels);
                child.recycle();
            }
        }
    }

    private static String shortClassName(String full) {
        int idx = full.lastIndexOf('.');
        return idx >= 0 && idx < full.length() - 1 ? full.substring(idx + 1) : full;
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
            String sessionId = CleanupMode.formatSessionId(request.sessionToken, wallStart);
            String limitation = "最近使用任務清理僅逐張移除可辨識且未受保護的最近任務卡片，絕不點擊「全部清除」；"
                    + "本模式會分開記錄卡片移除確認（RECENTS）與 FLAG_STOPPED 旗標轉變（若 ROM 逐卡移除觸發），絕不互相冒充。";

            RecentsCleanupAccessibilityService svc = instance;
            if (svc == null) {
                CleanupMode.BackendStatus st = isEnabledInSettings(context)
                        ? CleanupMode.BackendStatus.BACKEND_OFFLINE
                        : CleanupMode.BackendStatus.PERMISSION_REQUIRED;
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, st,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "無障礙服務未連線",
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
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "螢幕鎖定安全中止",
                        "螢幕鎖定或熄滅，安全取消最近任務操作",
                        limitation,
                        Collections.emptyList());
            }

            return svc.runRecentsCleanupSession(context, request, sessionId, wallStart, monoStart, limitation);
        }
    }

    private CleanupMode.CleanupResult runRecentsCleanupSession(
            Context context,
            CleanupMode.CleanupRequest request,
            String sessionId,
            long wallStart,
            long monoStart,
            String limitation) {

        if (!sessionActive.compareAndSet(false, true)) {
            return new CleanupMode.CleanupResult(
                    sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                    CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                    request.scope, CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, true, false,
                    SystemClock.elapsedRealtime() - monoStart,
                    "會話重疊安全略過",
                    "已有進行中的最近任務清理工作，略過重複執行",
                    limitation,
                    Collections.emptyList());
        }

        activeSessionToken.set(request.sessionToken);
        cancelRequested.set(false);
        final int ownPidBefore = Process.myPid();

        long sessionDeadline = monoStart + MAX_SESSION_DURATION_MS;
        if (request.deadlineElapsedMs > 0L && request.deadlineElapsedMs < sessionDeadline) {
            sessionDeadline = request.deadlineElapsedMs;
        }

        List<CleanupMode.CleanupItemResult> itemResults = new ArrayList<>();
        int candidatesCount = 0;
        int excludedCount = 0;
        int attemptedCount = 0;
        int confirmedTaskRemoved = 0;
        int confirmedStoppedFlag = 0;
        int unverifiedCount = 0;
        int failedCount = 0;
        boolean cancelled = false;
        boolean timedOut = false;
        boolean openedRecents = false;
        String observedRecentsHost = "";
        CleanupMode.BackendStatus finalStatus = CleanupMode.BackendStatus.AVAILABLE;
        String summaryReason = "";

        try {
            PackageManager pm = context.getPackageManager();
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
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.AVAILABLE,
                        0, excludedCount, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "無候選清理 App",
                        "無符合安全政策的候選清理 App",
                        limitation,
                        itemResults);
            }

            Map<String, String> allLabels = loadAllInstalledLabels(pm);
            Map<String, String> uniqueEligibleLabels = buildUniqueEligibleLabelMap(allLabels, eligibleSet);

            if (isSessionAborted(request, sessionDeadline)) {
                cancelled = request.cancelFlag.get() || cancelRequested.get();
                timedOut = !cancelled;
            } else {
                openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS);
                if (!openedRecents) {
                    return new CleanupMode.CleanupResult(
                            sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                            CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                            request.scope, CleanupMode.BackendStatus.UNSUPPORTED,
                            candidatesCount, excludedCount, 0, 0, 0, 0, 0, 0, 1, false, false,
                            SystemClock.elapsedRealtime() - monoStart,
                            "GLOBAL_ACTION_RECENTS=false",
                            "系統拒絕開啟最近使用任務介面（GLOBAL_ACTION_RECENTS 回傳 false）",
                            limitation,
                            itemResults);
                }

                sleepQuietly(700L);

                AccessibilityNodeInfo initialRoot = findRecentsRootWindow(pm);
                if (initialRoot == null) {
                    finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                    summaryReason = "無法讀取最近使用任務視窗節點（此 ROM 可能限制無障礙檢視最近任務；建議執行「掃描最近任務結構」確認）";
                    itemResults.add(new CleanupMode.CleanupItemResult(
                            "<recents_window>", CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                            "recents_root_window_null"));
                } else {
                    observedRecentsHost = initialRoot.getPackageName() == null
                            ? "" : initialRoot.getPackageName().toString();
                    initialRoot.recycle();

                    Set<String> processedPackages = new HashSet<>();
                    int actionCount = 0;
                    int unidentifiableCards = 0;
                    int scrollSteps = 0;

                    while (actionCount < MAX_ACTIONS_PER_SESSION
                            && !isSessionAborted(request, sessionDeadline)) {

                        AccessibilityNodeInfo scanRoot = findRecentsRootWindow(pm);
                        if (scanRoot == null) break;

                        List<DismissibleCard> cards = findDismissibleCards(scanRoot, uniqueEligibleLabels);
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
                            boolean stoppedBefore = isPackageFlagStopped(pm, targetPkg);
                            boolean actionOk = performCardDismiss(targetCard);
                            String cardLabelCopy = targetCard.label;
                            recycleCards(cards);
                            scanRoot.recycle();

                            if (!actionOk) {
                                failedCount++;
                                itemResults.add(new CleanupMode.CleanupItemResult(
                                        targetPkg, CleanupMode.CleanupItemStatus.FAILED,
                                        "accessibility_dismiss_action_returned_false"));
                            } else {
                                sleepQuietly(420L);
                                Boolean stillPresent = verifyCardStillVisibleInRecents(cardLabelCopy, pm);
                                boolean stoppedAfter = isPackageFlagStopped(pm, targetPkg);
                                boolean flippedStopped = !stoppedBefore && stoppedAfter;

                                CleanupMode.CleanupItemStatus verifyStatus =
                                        resolveDismissVerification(stillPresent);
                                if (verifyStatus == CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED) {
                                    confirmedTaskRemoved++;
                                    itemResults.add(new CleanupMode.CleanupItemResult(
                                            targetPkg,
                                            CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED,
                                            flippedStopped
                                                    ? "card_verified_removed_and_flag_stopped_flipped"
                                                    : "card_verified_removed_processes_unverified"));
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

                                if (flippedStopped) {
                                    confirmedStoppedFlag++;
                                    itemResults.add(new CleanupMode.CleanupItemResult(
                                            targetPkg,
                                            CleanupMode.CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED,
                                            "flag_stopped_false_to_true_after_single_card_dismiss"));
                                }
                            }
                        } else {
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
                        summaryReason = "最近任務清理已取消（任務移除確認 " + confirmedTaskRemoved
                                + "、stopped 轉變 " + confirmedStoppedFlag + "）";
                    } else if (timedOut) {
                        summaryReason = "最近任務清理逾時退出（任務移除確認 " + confirmedTaskRemoved
                                + "、stopped 轉變 " + confirmedStoppedFlag + "）";
                    } else if (confirmedTaskRemoved > 0 || confirmedStoppedFlag > 0) {
                        summaryReason = "已逐卡確認移除 " + confirmedTaskRemoved + " 張卡片"
                                + (confirmedStoppedFlag > 0
                                ? "，且觀測 " + confirmedStoppedFlag + " 項 FLAG_STOPPED 轉為 true"
                                : "（FLAG_STOPPED 未轉變，程序是否終止未驗證）");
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
        } catch (Exception e) {
            Log.e(TAG, "Error during Recents cleanup session", e);
            failedCount++;
            summaryReason = "最近任務清理發生例外：" + e.getClass().getSimpleName();
            itemResults.add(new CleanupMode.CleanupItemResult(
                    "<recents_session>", CleanupMode.CleanupItemStatus.FAILED, e.getClass().getSimpleName()));
        } finally {
            if (openedRecents) {
                try {
                    AccessibilityNodeInfo endRoot = findRecentsRootWindow(context.getPackageManager());
                    if (endRoot != null) {
                        endRoot.recycle();
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        sleepQuietly(250L);
                    }
                } catch (Exception ignored) {
                }
            }
            activeSessionToken.set(0L);
            cancelRequested.set(false);
            sessionActive.set(false);
        }

        int ownPidAfter = Process.myPid();
        String evidence = "Recents宿主=" + (observedRecentsHost.isEmpty() ? "<unreadable>" : observedRecentsHost)
                + ", 逐卡嘗試=" + attemptedCount
                + ", RECENTS確認=" + confirmedTaskRemoved
                + ", FLAG_STOPPED轉變=" + confirmedStoppedFlag
                + ", 未驗證=" + unverifiedCount
                + ", 自身PID=" + ownPidBefore + "->" + ownPidAfter;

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
                confirmedTaskRemoved,
                0,
                confirmedStoppedFlag,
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

    /**
     * Multi-window Recents root lookup: checks active window first, then falls back to
     * {@link #getWindows()} so Android 10 Quickstep ({@code com.android.launcher3}) is found even
     * when {@code getRootInActiveWindow()} returns null or SystemUI status/nav bar.
     */
    private AccessibilityNodeInfo findRecentsRootWindow(PackageManager pm) {
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            String activePkg = active.getPackageName() == null ? "" : active.getPackageName().toString();
            if (isStrictlyRecentsHost(activePkg, pm) && active.getChildCount() > 0) {
                return active;
            }
            active.recycle();
        }

        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows == null) return null;

        AccessibilityNodeInfo fallbackSystemUi = null;
        for (AccessibilityWindowInfo w : windows) {
            if (w == null) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) continue;
            String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
            if (!isStrictlyRecentsHost(pkg, pm) || root.getChildCount() == 0) {
                root.recycle();
                continue;
            }
            // Prefer dedicated Quickstep / Launcher Recents application window over SystemUI overlays
            if ("com.android.launcher3".equals(pkg)
                    || "com.google.android.apps.nexuslauncher".equals(pkg)
                    || "com.sec.android.app.launcher".equals(pkg)
                    || w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) {
                if (fallbackSystemUi != null) fallbackSystemUi.recycle();
                return root;
            }
            if (fallbackSystemUi == null) {
                fallbackSystemUi = root;
            } else {
                root.recycle();
            }
        }
        return fallbackSystemUi;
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

    private static boolean isPackageFlagStopped(PackageManager pm, String pkg) {
        if (pm == null || pkg == null || pkg.isEmpty()) return false;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static final class DismissibleCard {
        final AccessibilityNodeInfo targetNode;
        final String label;
        final int actionId;

        DismissibleCard(AccessibilityNodeInfo targetNode, String label, int actionId) {
            this.targetNode = targetNode;
            this.label = label;
            this.actionId = actionId;
        }
    }

    private List<DismissibleCard> findDismissibleCards(
            AccessibilityNodeInfo root, Map<String, String> uniqueEligibleLabels) {
        List<DismissibleCard> results = new ArrayList<>();
        collectDismissibleCards(root, results, 0, uniqueEligibleLabels);
        return results;
    }

    private void collectDismissibleCards(
            AccessibilityNodeInfo node,
            List<DismissibleCard> out,
            int depth,
            Map<String, String> uniqueEligibleLabels) {
        if (node == null || depth > 14 || out.size() >= 30) return;

        String viewId = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName();
        String ownLabel = extractSemanticLabel(node);

        // HARD BLOCK: never touch any global Clear All / 全部清除 button
        if (isGlobalClearAllControl(ownLabel, viewId)) {
            return;
        }

        int dismissActionId = findCardDismissActionId(node);
        if (dismissActionId != 0) {
            String cardLabel = !ownLabel.isEmpty() ? ownLabel : extractSingleCardDescendantLabel(node, 0, uniqueEligibleLabels);
            if (!cardLabel.isEmpty() && !isGlobalClearAllControl(cardLabel, viewId)) {
                out.add(new DismissibleCard(AccessibilityNodeInfo.obtain(node), cardLabel, dismissActionId));
                return;
            }
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectDismissibleCards(child, out, depth + 1, uniqueEligibleLabels);
                child.recycle();
            }
        }
    }

    private static int findCardDismissActionId(AccessibilityNodeInfo node) {
        List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
        if (actions == null) return 0;
        for (AccessibilityNodeInfo.AccessibilityAction act : actions) {
            if (act.getId() == AccessibilityNodeInfo.ACTION_DISMISS) {
                return AccessibilityNodeInfo.ACTION_DISMISS;
            }
        }
        // Check custom accessibility dismiss actions (e.g., Android 10 Quickstep TaskView custom action)
        for (AccessibilityNodeInfo.AccessibilityAction act : actions) {
            CharSequence al = act.getLabel();
            if (al == null) continue;
            String lower = al.toString().trim().toLowerCase(Locale.ROOT);
            if (isClearAllButtonText(lower)) continue;
            if (lower.equals("dismiss") || lower.equals("close") || lower.equals("remove")
                    || lower.equals("關閉") || lower.equals("移除") || lower.equals("清除")) {
                return act.getId();
            }
        }
        return 0;
    }

    /**
     * Extracts an unambiguous app label from shallow descendants of a Quickstep TaskView card.
     * Returns empty string if multiple distinct app labels are found (prevents matching a parent container).
     */
    private static String extractSingleCardDescendantLabel(
            AccessibilityNodeInfo node, int depth, Map<String, String> uniqueEligibleLabels) {
        if (node == null || depth > 3) return "";
        Set<String> matchedLabels = new LinkedHashSet<>();
        collectDescendantLabels(node, 0, matchedLabels, uniqueEligibleLabels);
        if (matchedLabels.size() == 1) {
            return matchedLabels.iterator().next();
        }
        return "";
    }

    private static void collectDescendantLabels(
            AccessibilityNodeInfo node,
            int depth,
            Set<String> outLabels,
            Map<String, String> uniqueEligibleLabels) {
        if (node == null || depth > 3 || outLabels.size() > 2) return;
        String lbl = extractSemanticLabel(node);
        if (!lbl.isEmpty() && !isClearAllButtonText(lbl)) {
            if (matchUnambiguousEligiblePackage(lbl, uniqueEligibleLabels) != null) {
                outLabels.add(lbl);
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c != null) {
                collectDescendantLabels(c, depth + 1, outLabels, uniqueEligibleLabels);
                c.recycle();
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
        AccessibilityNodeInfo root = findRecentsRootWindow(pm);
        if (root == null) return null;
        try {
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
                || lower.contains("關閉全部")
                || lower.contains("一鍵清理")
                || lower.contains("一键清理");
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
