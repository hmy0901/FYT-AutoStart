package com.fyt.autostart;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.DisplayMetrics;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mode C: Dedicated, opt-in AccessibilityService for safely removing verified Recent Tasks cards
 * one by one, plus one-shot, read-only, privacy-redacted Recents UI structure diagnostics.
 *
 * <p>Strictly isolated from {@link AssistTriggerAccessibilityService} (Gemini voice remains
 * {@code canRetrieveWindowContent="false"}). Lifecycle and authorization are decoupled via
 * {@link RecentsAccessibilityGateway} / {@link AndroidRecentsAccessibilityGateway} so authorization
 * and OS binding state are never conflated, and no strong static reference leaks the Service.</p>
 *
 * <p>Phase 3 per-card safety architecture:
 * <ul>
 *   <li>Window safety guard ({@link FytLauncher3RecentsProfile#evaluateWindowSafety}) blocks on
 *       reversing camera / driving-safety overlays, split-screen, IME, or unexpected active windows.</li>
 *   <li>Host profile ({@link FytLauncher3RecentsProfile#matchHostProfile}) scopes FYT Android 10
 *       Launcher3 strictly to {@code com.android.launcher3:id/overview_panel} and hard-blocks
 *       {@code clear_all_item_view}, {@code clear_all_button}, {@code task_split_screen}, and Clear All text.</li>
 *   <li>Shared card identity resolver ({@link RecentsCardIdentityResolver}) enforces unique label
 *       resolution, pre-overview foreground protection, immutable {@link BackgroundCleanupPolicy},
 *       and explicit single/two-card target filtering.</li>
 *   <li>Live action resolver ({@link RecentsDismissActionResolver}) accepts ONLY standard
 *       {@code ACTION_DISMISS} or verified single-card custom dismiss actions from live
 *       {@code getActionList()} — NEVER {@code ACTION_CLICK}, NEVER hardcoded custom IDs.</li>
 *   <li>Strict evidence verifier ({@link RecentsEvidenceVerifier}) verifies same-host after-snapshot,
 *       tri-state {@code ApplicationInfo.FLAG_STOPPED}, and {@code ownPid} separately without
 *       equating {@code performAction=true} to removal or force-stop.</li>
 * </ul>
 * </p>
 */
public class RecentsCleanupAccessibilityService extends AccessibilityService {
    private static final String TAG = "RecentsCleanupA11y";

    private static final int MAX_ACTIONS_PER_SESSION = 18;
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

    private static final AtomicBoolean sessionActive = new AtomicBoolean(false);
    private static final AtomicLong activeSessionToken = new AtomicLong(0L);
    private static final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private static volatile RecentsAccessibilityGateway.CancelReason lastCancelReason = null;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(this);
        if (gw != null) {
            gw.onServiceBound(this);
        }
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
                if (FytLauncher3RecentsProfile.isCameraOrDrivingSafetyPackage(p)) {
                    Log.w(TAG, "Camera/safety window state changed during Recents session: " + p + "; aborting.");
                    onGatewayCancelRequested(0L, RecentsAccessibilityGateway.CancelReason.CAMERA_OR_SAFETY_OVERLAY);
                } else if (!isAllowedRecentsHostPackage(p, getPackageManager(), getPackageName())) {
                    Log.w(TAG, "Unexpected window appeared during Recents session: " + p + "; aborting.");
                    onGatewayCancelRequested(0L, RecentsAccessibilityGateway.CancelReason.UNEXPECTED_WINDOW);
                }
            }
        }
    }

    @Override
    public void onInterrupt() {
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(this);
        if (gw != null) {
            gw.onServiceInterrupted(this);
        } else {
            onGatewayCancelRequested(0L, RecentsAccessibilityGateway.CancelReason.SERVICE_INTERRUPTED);
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(this);
        if (gw != null) {
            gw.onServiceDisconnected(this, "ON_UNBIND");
        } else {
            onGatewayCancelRequested(0L, RecentsAccessibilityGateway.CancelReason.SERVICE_DISCONNECTED);
        }
        sessionActive.set(false);
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(this);
        if (gw != null) {
            gw.onServiceDisconnected(this, "ON_DESTROY");
        } else {
            onGatewayCancelRequested(0L, RecentsAccessibilityGateway.CancelReason.SERVICE_DISCONNECTED);
        }
        sessionActive.set(false);
        super.onDestroy();
    }

    void onGatewayCancelRequested(long sessionToken, RecentsAccessibilityGateway.CancelReason reason) {
        if (sessionToken == 0L || activeSessionToken.get() == sessionToken) {
            lastCancelReason = reason;
            cancelRequested.set(true);
        }
    }

    private static AndroidRecentsAccessibilityGateway getAndroidGateway(Context context) {
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
        return (gw instanceof AndroidRecentsAccessibilityGateway)
                ? (AndroidRecentsAccessibilityGateway) gw : null;
    }

    private static RecentsCleanupAccessibilityService getBoundService(Context context) {
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(context);
        return gw != null ? gw.getBoundServiceOrNull() : null;
    }

    public static boolean isConnected() {
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(null);
        if (gw == null) return false;
        return gw.snapshot().connection == RecentsAccessibilityGateway.ConnectionState.CONNECTED;
    }

    /**
     * Strictly checks Android Settings authorization independently from live service binding
     * (never lies by returning true solely because an in-memory instance reference exists).
     */
    public static boolean isEnabledInSettings(Context context) {
        if (context == null) return false;
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
        if (gw == null) return false;
        return gw.snapshot().authorization == RecentsAccessibilityGateway.AuthorizationState.GRANTED;
    }

    public static void cancelActiveSession(long sessionToken) {
        cancelActiveSession(sessionToken, RecentsAccessibilityGateway.CancelReason.USER_CANCELLED);
    }

    public static void cancelActiveSession(long sessionToken, RecentsAccessibilityGateway.CancelReason reason) {
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(null);
        if (gw != null) {
            gw.cancelSession(sessionToken, reason);
        } else if (sessionToken == 0L || activeSessionToken.get() == sessionToken) {
            lastCancelReason = reason;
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

    // region Pure-Java Backward-Compatible Matcher Helpers

    public static String matchUnambiguousEligiblePackage(
            String rawCardText,
            Map<String, String> uniqueLabelLowerToPackage) {

        if (rawCardText == null || uniqueLabelLowerToPackage == null || uniqueLabelLowerToPackage.isEmpty()) {
            return null;
        }
        String trimmed = rawCardText.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("<APP_CARD:") || trimmed.startsWith("<CLEAR_ALL")) {
            return null;
        }
        String normalized = trimmed.toLowerCase(Locale.ROOT);

        String direct = uniqueLabelLowerToPackage.get(normalized);
        if (direct != null) {
            return direct;
        }

        String stripped = normalized;
        String[] prefixes = new String[]{"dismiss ", "close ", "remove ", "移除 ", "關閉 ", "清除 ", "移除", "關閉", "清除"};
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

    public static CleanupMode.CleanupItemStatus resolveDismissVerification(
            Boolean stillVisibleInVerifiedRecents) {
        if (Boolean.FALSE.equals(stillVisibleInVerifiedRecents)) {
            return CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED;
        }
        return CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED;
    }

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

    public static String classifyDiagnosticSemanticRole(
            String rawText,
            String viewIdResourceName,
            Map<String, String> allUniqueAppLabels) {
        if (isGlobalClearAllControl(rawText, viewIdResourceName)) {
            return "<CLEAR_ALL_CONTROL_BLOCKED>";
        }
        if (FytLauncher3RecentsProfile.isBlockedControl(rawText, viewIdResourceName)) {
            return "<BLOCKED_CHROME_CONTROL>";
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

    // endregion

    // region Read-Only Privacy-Redacted Recents UI Structure Diagnostic

    public static JSONObject captureRecentsStructureDiagnostic(Context context) {
        JSONObject out = new JSONObject();
        try {
            out.put("capturedAtWallMs", System.currentTimeMillis());
            RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
            if (gw != null) {
                RecentsAccessibilityGateway.AccessibilityHealth health = gw.snapshot();
                out.put("a11yHealth", health.toJson());
                if (!health.isAuthorizedAndConnected()) {
                    out.put("status", health.authorization == RecentsAccessibilityGateway.AuthorizationState.DISABLED
                            ? "A11Y_NOT_AUTHORIZED"
                            : (health.hasContradictionOrUnknown() ? "A11Y_STATE_UNKNOWN_OR_CONTRADICTION" : "SERVICE_NOT_CONNECTED"));
                    out.put("note", "無障礙授權：" + health.getAuthorizationLabel()
                            + "｜服務連線：" + health.getConnectionLabel()
                            + "。請先至系統無障礙開啟「FYT 最近任務清理輔助」並確認已連線。");
                    return out;
                }
            }

            RecentsCleanupAccessibilityService svc = getBoundService(context);
            if (svc == null) {
                out.put("status", "SERVICE_NOT_CONNECTED");
                out.put("note", "「FYT 最近任務清理輔助」目前未連線。");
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
        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(context);
        cancelRequested.set(false);
        lastCancelReason = null;
        if (gw != null) {
            gw.onSessionStateChanged(0L, RecentsAccessibilityGateway.SessionState.SCANNING,
                    "read_only_scan", "scan-" + System.currentTimeMillis(), "structure_scan_started");
        }

        boolean opened = false;
        try {
            PackageManager pm = context.getPackageManager();
            Set<String> homes = BackgroundCleanupPolicy.queryHomeLauncherPackages(pm);
            Map<String, String> allLabels = loadAllInstalledLabels(pm);
            Map<String, String> allUniqueLabels = buildUniqueEligibleLabelMap(allLabels, allLabels.keySet());
            List<BackgroundCleanupPolicy.CleanupDecision> policyDecisions =
                    BackgroundCleanupPolicy.planCleanupForDevice(
                            context,
                            BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                            PrefsManager.getLaunchQueue(context),
                            PrefsManager.getCleanupExcludedPackages(context));
            Set<String> preOverviewFg = BackgroundCleanupPolicy.queryRecentlyActiveForegroundPackages(context);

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

            List<FytLauncher3RecentsProfile.WindowSnapshot> winSnaps = snapshotInteractiveWindows();
            JSONArray windowsArr = new JSONArray();
            for (FytLauncher3RecentsProfile.WindowSnapshot ws : winSnaps) {
                JSONObject wo = new JSONObject();
                wo.put("windowId", ws.windowId);
                wo.put("type", ws.type);
                wo.put("pkg", ws.packageName);
                wo.put("active", ws.active);
                wo.put("focused", ws.focused);
                wo.put("layer", ws.layer);
                wo.put("bounds", ws.boundsSummary());
                wo.put("isRecentsHost", FytLauncher3RecentsProfile.isKnownRecentsHostPackage(
                        ws.packageName, homes, getPackageName()));
                windowsArr.put(wo);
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

                FytLauncher3RecentsProfile.WindowSafetyAssessment safety =
                        FytLauncher3RecentsProfile.evaluateWindowSafety(
                                hostPkg, winSnaps, getDisplayAreaPx(context), homes, getPackageName());
                JSONObject safetyJson = new JSONObject();
                safetyJson.put("safeToProceed", safety.safeToProceed);
                safetyJson.put("blockReasonCode", safety.blockReasonCode);
                if (!safety.nonBlockingOverlayWarnings.isEmpty()) {
                    JSONArray wa = new JSONArray();
                    for (String w : safety.nonBlockingOverlayWarnings) wa.put(w);
                    safetyJson.put("nonBlockingOverlayWarnings", wa);
                }
                out.put("windowSafety", safetyJson);

                FytLauncher3RecentsProfile.NodeSnapshot rootSnap = snapshotNodeTree(recentsRoot, 0);
                FytLauncher3RecentsProfile.HostProfileMatch profileMatch =
                        FytLauncher3RecentsProfile.matchHostProfile(rootSnap, homes, getPackageName());
                out.put("profileId", profileMatch.profileId.name());
                out.put("overviewScrollable", profileMatch.overviewScrollable);
                out.put("clearAllControlDetected", profileMatch.clearAllControlDetected);

                // Resolve candidate cards through the SHARED resolver + action resolver for transparent telemetry
                RecentsCardIdentityResolver.ResolutionContext idCtx =
                        new RecentsCardIdentityResolver.ResolutionContext(
                                getPackageName(), hostPkg, allLabels,
                                RecentsCardIdentityResolver.indexDecisions(policyDecisions),
                                preOverviewFg, Collections.emptySet());
                List<RecentsCardIdentityResolver.CardIdentityResult> cardIds =
                        RecentsCardIdentityResolver.resolveCards(profileMatch.candidateCardNodes, idCtx);
                JSONArray cardsArr = new JSONArray();
                for (RecentsCardIdentityResolver.CardIdentityResult ci : cardIds) {
                    RecentsDismissActionResolver.ActionResolution actRes =
                            RecentsDismissActionResolver.resolve(ci.cardNode, profileMatch.profileId, ci.matchedAppLabel);
                    JSONObject co = new JSONObject();
                    co.put("pkg", ci.resolvedPackage);
                    co.put("confidence", ci.confidence.name());
                    co.put("identitySource", ci.identitySource.name());
                    co.put("policyReason", ci.reasonCode);
                    co.put("eligibleForExecution", ci.eligibleForExecution);
                    co.put("duplicateCardCount", ci.duplicateCardCountForPackage);
                    co.put("dismissAllowed", actRes.allowed);
                    co.put("dismissActionId", actRes.actionId);
                    co.put("dismissCategory", actRes.category.name());
                    co.put("dismissReason", actRes.reasonCode);
                    cardsArr.put(co);
                }
                out.put("resolvedCards", cardsArr);

                JSONArray nodesArr = new JSONArray();
                boolean[] truncated = new boolean[]{false};
                collectRedactedStructureNodes(rootSnap, nodesArr, allUniqueLabels, truncated);
                out.put("nodeCount", nodesArr.length());
                out.put("nodesTruncated", truncated[0]);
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
            lastCancelReason = null;
            sessionActive.set(false);
            if (gw != null) {
                gw.onSessionStateChanged(0L, RecentsAccessibilityGateway.SessionState.IDLE,
                        "read_only_scan", "", "structure_scan_ended");
            }
        }
    }

    private void collectRedactedStructureNodes(
            FytLauncher3RecentsProfile.NodeSnapshot node,
            JSONArray out,
            Map<String, String> allUniqueLabels,
            boolean[] truncated) throws JSONException {
        if (node == null || node.depth > MAX_DIAG_DEPTH) return;
        if (out.length() >= MAX_DIAG_NODES) {
            truncated[0] = true;
            return;
        }

        String rawLabel = node.primaryLabel();
        String role = classifyDiagnosticSemanticRole(rawLabel, node.viewId, allUniqueLabels);
        String matchedAppLabel = role.startsWith("<APP_CARD:") ? rawLabel : "";

        List<String> actionNames = new ArrayList<>();
        for (FytLauncher3RecentsProfile.ActionSnapshot act : node.actions) {
            String classified = RecentsDismissActionResolver.classifyActionForDiagnostics(act, matchedAppLabel);
            if (!classified.startsWith("CUSTOM_OTHER_ID:") || !role.isEmpty() || !node.viewId.isEmpty()) {
                actionNames.add(classified);
            }
        }

        boolean interesting = !node.viewId.isEmpty() || !role.isEmpty() || !actionNames.isEmpty()
                || node.scrollable || node.depth <= 2;
        if (interesting) {
            JSONObject no = new JSONObject();
            no.put("d", node.depth);
            no.put("cls", shortClassName(node.className));
            if (!node.viewId.isEmpty()) no.put("id", node.viewId);
            if (!role.isEmpty()) no.put("role", role);
            if (node.clickable) no.put("click", true);
            if (node.scrollable) no.put("scroll", true);
            if (!actionNames.isEmpty()) {
                JSONArray aa = new JSONArray();
                for (String an : actionNames) aa.put(an);
                no.put("acts", aa);
            }
            out.put(no);
        }

        for (FytLauncher3RecentsProfile.NodeSnapshot child : node.children) {
            collectRedactedStructureNodes(child, out, allUniqueLabels, truncated);
        }
    }

    private static String shortClassName(String full) {
        if (full == null) return "";
        int idx = full.lastIndexOf('.');
        return idx >= 0 && idx < full.length() - 1 ? full.substring(idx + 1) : full;
    }

    // endregion

    // region Per-Card Cleanup Backend Execution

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
            String limitation = "最近使用任務逐卡清理僅對可唯一辨識、通過安全政策且經確認之單一卡片執行公開無障礙移除動作，絕不點擊「全部清除」或分割畫面鈕；"
                    + "本模式嚴格分開記錄卡片移除確認（RECENTS）與 FLAG_STOPPED 轉變，若僅移除卡片則誠實標記為任務移除（RECENTS_ONLY），不冒充強制停止或原廠全清。";

            RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(context);
            RecentsAccessibilityGateway.AccessibilityHealth health = gw != null ? gw.snapshot() : null;
            if (health != null && !health.isAuthorizedAndConnected()) {
                CleanupMode.BackendStatus st = health.hasContradictionOrUnknown()
                        ? CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD
                        : (health.authorization == RecentsAccessibilityGateway.AuthorizationState.DISABLED
                        ? CleanupMode.BackendStatus.PERMISSION_REQUIRED
                        : CleanupMode.BackendStatus.BACKEND_OFFLINE);
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, st,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "auth=" + health.authorization.name() + ",conn=" + health.connection.name(),
                        "無障礙授權：" + health.getAuthorizationLabel() + "｜服務連線：" + health.getConnectionLabel() + "，已安全略過清理",
                        limitation,
                        Collections.singletonList(new CleanupMode.CleanupItemResult(
                                "<accessibility>", CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED,
                                st.name() + ":" + health.lastReason)));
            }

            RecentsCleanupAccessibilityService svc = getBoundService(context);
            if (svc == null) {
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.BACKEND_OFFLINE,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "bound_service_null",
                        "獨立無障礙清理服務尚未連線，已安全略過清理",
                        limitation,
                        Collections.singletonList(new CleanupMode.CleanupItemResult(
                                "<accessibility>", CleanupMode.CleanupItemStatus.PERMISSION_REQUIRED,
                                "SERVICE_DISCONNECTED")));
            }

            if (isScreenLockedOrOff(context)) {
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "SCREEN_LOCKED_OR_OFF",
                        "螢幕鎖定或熄滅，安全取消最近任務操作",
                        limitation,
                        Collections.emptyList());
            }

            boolean isCar = BackgroundCleanupPolicy.isLikelyCarHeadUnit(context);
            if (isCar && !request.parkedSafetyConfirmed) {
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "SAFETY_NOT_CONFIRMED",
                        "車機端逐卡測試須由使用者明確確認車輛完全停妥、無倒車影像後手動執行，已安全取消。",
                        limitation,
                        Collections.singletonList(new CleanupMode.CleanupItemResult(
                                "<safety_gate>", CleanupMode.CleanupItemStatus.CANCELLED,
                                "SAFETY_NOT_CONFIRMED")));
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
                    "SESSION_OVERLAP_GUARD",
                    "已有進行中的最近任務清理工作，略過重複執行",
                    limitation,
                    Collections.emptyList());
        }

        AndroidRecentsAccessibilityGateway gw = getAndroidGateway(context);
        activeSessionToken.set(request.sessionToken);
        cancelRequested.set(false);
        lastCancelReason = null;
        final int ownPidBefore = Process.myPid();

        if (gw != null) {
            gw.onSessionStateChanged(request.sessionToken, RecentsAccessibilityGateway.SessionState.SCANNING,
                    request.triggerSource, sessionId, "recents_cleanup_started");
        }

        long sessionDeadline = monoStart + MAX_SESSION_DURATION_MS;
        if (request.deadlineElapsedMs > 0L && request.deadlineElapsedMs < sessionDeadline) {
            sessionDeadline = request.deadlineElapsedMs;
        }

        List<CleanupMode.CleanupItemResult> itemResults = new ArrayList<>();
        JSONArray perCardTelemetry = new JSONArray();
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
        String observedProfile = FytLauncher3RecentsProfile.ProfileId.UNSUPPORTED_HOST.name();
        String safetyNote = "";
        CleanupMode.BackendStatus finalStatus = CleanupMode.BackendStatus.AVAILABLE;
        String summaryReason = "";

        try {
            PackageManager pm = context.getPackageManager();
            Set<String> homes = BackgroundCleanupPolicy.queryHomeLauncherPackages(pm);
            // CRITICAL: Capture pre-overview active foreground apps BEFORE opening Recents!
            Set<String> preOverviewForeground = BackgroundCleanupPolicy.queryRecentlyActiveForegroundPackages(context);

            List<BackgroundCleanupPolicy.CleanupDecision> decisions =
                    BackgroundCleanupPolicy.planCleanupForDevice(
                            context, request.scope, request.launchQueue, request.userExcludedPackages);
            Map<String, BackgroundCleanupPolicy.CleanupDecision> decisionMap =
                    RecentsCardIdentityResolver.indexDecisions(decisions);

            Set<String> eligibleSet = new HashSet<>();
            for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
                if (d.isEligible()) {
                    if (request.explicitTargetPackages.isEmpty() || request.explicitTargetPackages.contains(d.packageName)) {
                        eligibleSet.add(d.packageName);
                        candidatesCount++;
                    }
                } else if (d.disposition != BackgroundCleanupPolicy.Disposition.SKIPPED_NOT_IN_QUEUE) {
                    excludedCount++;
                    itemResults.add(new CleanupMode.CleanupItemResult(
                            d.packageName, mapPolicyDisposition(d.disposition), d.reason));
                }
            }

            if (eligibleSet.isEmpty()) {
                return new CleanupMode.CleanupResult(
                        sessionId, wallStart, request.triggerSource, request.requestedMode, CleanupMode.RECENTS_A11Y,
                        CleanupMode.ACTION_KIND_RECENTS_REMOVE, CleanupMode.EFFECT_RECENTS_ONLY,
                        request.scope, CleanupMode.BackendStatus.AVAILABLE,
                        0, excludedCount, 0, 0, 0, 0, 0, 0, 0, false, false,
                        SystemClock.elapsedRealtime() - monoStart,
                        "NO_ELIGIBLE_CANDIDATES",
                        "無符合安全政策的候選清理 App",
                        limitation,
                        itemResults);
            }

            Map<String, String> allLabels = loadAllInstalledLabels(pm);
            int maxCards = Math.min(MAX_ACTIONS_PER_SESSION, request.maxCardsPerSession);

            if (isSessionAborted(request, sessionDeadline, gw)) {
                cancelled = isCancelled(request);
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

                // Bounded wait for verified Recents window to stabilize (no busy loop)
                AccessibilityNodeInfo initialRoot = waitForRecentsRootWindow(pm, sessionDeadline, request, gw);
                if (initialRoot == null) {
                    finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                    summaryReason = "無法讀取最近使用任務視窗節點（建議先執行「掃描原廠最近任務結構」確認）";
                    itemResults.add(new CleanupMode.CleanupItemResult(
                            "<recents_window>", CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                            "recents_root_window_null"));
                } else {
                    observedRecentsHost = initialRoot.getPackageName() == null
                            ? "" : initialRoot.getPackageName().toString();
                    initialRoot.recycle();

                    Set<String> processedPackages = new HashSet<>();
                    int actionCount = 0;
                    int skippedUnknownOrAmbiguous = 0;

                    while (actionCount < maxCards && !isSessionAborted(request, sessionDeadline, gw)) {
                        // 1. Re-verify window safety BEFORE reading/dispatching EVERY single card!
                        List<FytLauncher3RecentsProfile.WindowSnapshot> winSnaps = snapshotInteractiveWindows();
                        AccessibilityNodeInfo scanRoot = findRecentsRootWindow(pm);
                        if (scanRoot == null) {
                            safetyNote = "HOST_UNREADABLE_MID_SESSION";
                            break;
                        }
                        String currentHost = scanRoot.getPackageName() == null ? "" : scanRoot.getPackageName().toString();
                        FytLauncher3RecentsProfile.WindowSafetyAssessment winSafety =
                                FytLauncher3RecentsProfile.evaluateWindowSafety(
                                        currentHost, winSnaps, getDisplayAreaPx(context), homes, getPackageName());
                        if (!winSafety.safeToProceed) {
                            scanRoot.recycle();
                            safetyNote = winSafety.blockReasonCode;
                            finalStatus = CleanupMode.BackendStatus.BLOCKED_SAFETY_GUARD;
                            cancelled = true;
                            summaryReason = winSafety.detail;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    "<window_safety>", CleanupMode.CleanupItemStatus.CANCELLED,
                                    winSafety.blockReasonCode));
                            break;
                        }
                        if (!winSafety.nonBlockingOverlayWarnings.isEmpty() && safetyNote.isEmpty()) {
                            safetyNote = winSafety.nonBlockingOverlayWarnings.get(0);
                        }

                        // 2. Match Recents host profile strictly (e.g. Launcher3 overview_panel)
                        FytLauncher3RecentsProfile.NodeSnapshot rootSnap = snapshotNodeTree(scanRoot, 0);
                        FytLauncher3RecentsProfile.HostProfileMatch profileMatch =
                                FytLauncher3RecentsProfile.matchHostProfile(rootSnap, homes, getPackageName());
                        observedProfile = profileMatch.profileId.name();

                        if (!profileMatch.isSupportedForPerCardExecution()) {
                            scanRoot.recycle();
                            finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                            summaryReason = "未符合受支援之最近任務結構（" + profileMatch.detail + "），安全中止不盲目點擊";
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    "<recents_profile>", CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                                    profileMatch.detail));
                            break;
                        }

                        // 3. Resolve visible cards via shared strict identity resolver
                        RecentsCardIdentityResolver.ResolutionContext idCtx =
                                new RecentsCardIdentityResolver.ResolutionContext(
                                        getPackageName(), currentHost, allLabels, decisionMap,
                                        preOverviewForeground, request.explicitTargetPackages);
                        List<RecentsCardIdentityResolver.CardIdentityResult> resolvedCards =
                                RecentsCardIdentityResolver.resolveCards(profileMatch.candidateCardNodes, idCtx);

                        RecentsCardIdentityResolver.CardIdentityResult chosenCard = null;
                        RecentsDismissActionResolver.ActionResolution chosenAction = null;
                        int chosenIndexInOverview = -1;

                        for (int idx = 0; idx < resolvedCards.size(); idx++) {
                            RecentsCardIdentityResolver.CardIdentityResult ci = resolvedCards.get(idx);
                            if (!ci.eligibleForExecution) {
                                if (ci.confidence == RecentsCardIdentityResolver.Confidence.AMBIGUOUS_DUPLICATE_LABEL
                                        || ci.confidence == RecentsCardIdentityResolver.Confidence.UNKNOWN_UNMATCHED) {
                                    skippedUnknownOrAmbiguous++;
                                }
                                continue;
                            }
                            if (processedPackages.contains(ci.resolvedPackage)) {
                                continue;
                            }
                            RecentsDismissActionResolver.ActionResolution ar =
                                    RecentsDismissActionResolver.resolve(
                                            ci.cardNode, profileMatch.profileId, ci.matchedAppLabel);
                            if (!ar.allowed) {
                                processedPackages.add(ci.resolvedPackage);
                                skippedUnknownOrAmbiguous++;
                                itemResults.add(new CleanupMode.CleanupItemResult(
                                        ci.resolvedPackage, CleanupMode.CleanupItemStatus.SKIPPED_UNKNOWN,
                                        ar.category.name() + ":" + ar.reasonCode));
                                continue;
                            }
                            chosenCard = ci;
                            chosenAction = ar;
                            chosenIndexInOverview = idx;
                            break;
                        }

                        if (chosenCard == null || chosenAction == null) {
                            scanRoot.recycle();
                            // Do NOT blindly scroll past unseen cards when doing bounded safe trials
                            break;
                        }

                        // 4. Final pre-dispatch safety & live-node lookup (NEVER use stale node!)
                        String targetPkg = chosenCard.resolvedPackage;
                        String targetLabel = chosenCard.matchedAppLabel;
                        int targetCardCountBefore = countCardsForPackage(resolvedCards, targetPkg);
                        RecentsEvidenceVerifier.OverviewObservation beforeObs =
                                new RecentsEvidenceVerifier.OverviewObservation(
                                        currentHost, profileMatch.profileId, profileMatch.overviewScrollable,
                                        true, resolvedCards.size(), targetCardCountBefore);

                        if (isSessionAborted(request, sessionDeadline, gw)) {
                            scanRoot.recycle();
                            break;
                        }

                        // Locate exact live AccessibilityNodeInfo inside scanRoot (never Clear All / split_screen)
                        AccessibilityNodeInfo liveCardNode = findLiveCardNodeForDispatch(
                                scanRoot, profileMatch.profileId, chosenIndexInOverview, targetLabel, chosenAction.actionId);
                        if (liveCardNode == null) {
                            scanRoot.recycle();
                            processedPackages.add(targetPkg);
                            unverifiedCount++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED,
                                    "LIVE_NODE_STALE_BEFORE_DISPATCH"));
                            continue;
                        }

                        processedPackages.add(targetPkg);
                        attemptedCount++;
                        actionCount++;

                        Boolean flagStoppedBefore = readPackageFlagStoppedTriState(pm, targetPkg);
                        if (gw != null) {
                            gw.onSessionStateChanged(request.sessionToken,
                                    RecentsAccessibilityGateway.SessionState.ACTION_IN_FLIGHT,
                                    request.triggerSource, sessionId,
                                    "dispatch:" + targetPkg + ":act=" + chosenAction.actionId);
                        }

                        boolean actionReturnedTrue = false;
                        boolean actionThrew = false;
                        try {
                            actionReturnedTrue = liveCardNode.performAction(chosenAction.actionId);
                        } catch (Exception ex) {
                            actionThrew = true;
                            Log.w(TAG, "performAction threw on " + targetPkg, ex);
                        } finally {
                            liveCardNode.recycle();
                            scanRoot.recycle();
                        }

                        // 5. Bounded wait & independent after-snapshot + FLAG_STOPPED verification
                        sleepQuietly(450L);
                        boolean disconnectedDuringAction = (gw != null && !gw.snapshot().isAuthorizedAndConnected())
                                || lastCancelReason == RecentsAccessibilityGateway.CancelReason.SERVICE_DISCONNECTED
                                || lastCancelReason == RecentsAccessibilityGateway.CancelReason.SERVICE_INTERRUPTED;
                        boolean timedOutNow = SystemClock.elapsedRealtime() >= sessionDeadline;

                        RecentsEvidenceVerifier.OverviewObservation afterObs = null;
                        if (actionReturnedTrue && !actionThrew && !disconnectedDuringAction) {
                            afterObs = captureAfterOverviewObservation(
                                    pm, homes, allLabels, decisionMap, preOverviewForeground,
                                    request.explicitTargetPackages, targetPkg);
                        }
                        Boolean flagStoppedAfter = readPackageFlagStoppedTriState(pm, targetPkg);

                        RecentsEvidenceVerifier.PerCardVerificationResult vr =
                                RecentsEvidenceVerifier.verify(
                                        targetPkg,
                                        chosenAction.actionId,
                                        chosenAction.category.name(),
                                        beforeObs,
                                        actionReturnedTrue,
                                        actionThrew,
                                        timedOutNow && !actionReturnedTrue,
                                        disconnectedDuringAction,
                                        afterObs,
                                        flagStoppedBefore,
                                        flagStoppedAfter,
                                        ownPidBefore,
                                        Process.myPid());

                        perCardTelemetry.put(vr.toJson());

                        if (vr.cardOutcomeStatus == CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED) {
                            confirmedTaskRemoved++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg, CleanupMode.CleanupItemStatus.TASK_REMOVED_CONFIRMED, vr.reasonCode));
                        } else if (vr.cardOutcomeStatus == CleanupMode.CleanupItemStatus.FAILED) {
                            failedCount++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg, CleanupMode.CleanupItemStatus.FAILED, vr.reasonCode));
                        } else if (vr.cardOutcomeStatus == CleanupMode.CleanupItemStatus.CANCELLED) {
                            cancelled = true;
                            unverifiedCount++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg, CleanupMode.CleanupItemStatus.CANCELLED, vr.reasonCode));
                        } else {
                            unverifiedCount++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg, CleanupMode.CleanupItemStatus.REQUEST_SENT_UNVERIFIED, vr.reasonCode));
                        }

                        if (vr.stoppedFlagConfirmed) {
                            confirmedStoppedFlag++;
                            itemResults.add(new CleanupMode.CleanupItemResult(
                                    targetPkg,
                                    CleanupMode.CleanupItemStatus.STOPPED_FLAG_TRANSITION_CONFIRMED,
                                    "flag_stopped_false_to_true_after_single_card_dismiss"));
                        }

                        if (gw != null && !disconnectedDuringAction) {
                            gw.onSessionStateChanged(request.sessionToken,
                                    RecentsAccessibilityGateway.SessionState.SCANNING,
                                    request.triggerSource, sessionId, "post_action_verified:" + vr.reasonCode);
                        }
                        if (disconnectedDuringAction) {
                            finalStatus = CleanupMode.BackendStatus.BACKEND_OFFLINE;
                            summaryReason = "逐卡動作派送後無障礙服務中斷，已立即停止後續動作";
                            break;
                        }
                    }

                    if (!cancelled) {
                        cancelled = isCancelled(request);
                    }
                    timedOut = !cancelled && SystemClock.elapsedRealtime() >= sessionDeadline;

                    if (summaryReason.isEmpty()) {
                        if (cancelled) {
                            summaryReason = "最近任務逐卡清理已取消（任務移除確認 " + confirmedTaskRemoved
                                    + "、stopped 轉變 " + confirmedStoppedFlag + "）";
                        } else if (timedOut) {
                            summaryReason = "最近任務逐卡清理逾時退出（任務移除確認 " + confirmedTaskRemoved
                                    + "、stopped 轉變 " + confirmedStoppedFlag + "）";
                        } else if (confirmedTaskRemoved > 0 || confirmedStoppedFlag > 0) {
                            summaryReason = "已逐卡確認移除 " + confirmedTaskRemoved + " 張卡片"
                                    + (confirmedStoppedFlag > 0
                                    ? "，且觀測 " + confirmedStoppedFlag + " 項 FLAG_STOPPED 轉為 true（獨立程序終止未驗證）"
                                    : "（僅任務移除 RECENTS_ONLY，FLAG_STOPPED 未轉變，不等效原廠全清）");
                        } else if (attemptedCount > 0) {
                            summaryReason = "已送出 " + attemptedCount + " 次逐卡動作但未達移除確認條件（詳見診斷理由碼）";
                        } else if (skippedUnknownOrAmbiguous > 0) {
                            finalStatus = CleanupMode.BackendStatus.UNVERIFIED_ON_PLATFORM;
                            summaryReason = "未找到可安全唯一辨識且具合法單卡移除動作之目標卡片（已保守跳過）";
                        } else if (!request.explicitTargetPackages.isEmpty()) {
                            summaryReason = "目前最近任務可見範圍內未發現所選目標卡片（請先開啟該無害 App 後再試）";
                        } else {
                            summaryReason = "最近任務畫面目前無符合條件的可移除卡片";
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error during Recents cleanup session", e);
            failedCount++;
            summaryReason = "最近任務逐卡清理發生例外：" + e.getClass().getSimpleName();
            itemResults.add(new CleanupMode.CleanupItemResult(
                    "<recents_session>", CleanupMode.CleanupItemStatus.FAILED, e.getClass().getSimpleName()));
        } finally {
            // Only press BACK to leave Recents if our Recents host is still active AND service wasn't taken over
            if (openedRecents && lastCancelReason != RecentsAccessibilityGateway.CancelReason.CAMERA_OR_SAFETY_OVERLAY
                    && lastCancelReason != RecentsAccessibilityGateway.CancelReason.UNEXPECTED_WINDOW) {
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
            lastCancelReason = null;
            sessionActive.set(false);
            if (gw != null) {
                gw.onSessionStateChanged(request.sessionToken, RecentsAccessibilityGateway.SessionState.ENDED,
                        request.triggerSource, sessionId, "recents_cleanup_ended");
            }
        }

        int ownPidAfter = Process.myPid();
        String evidence = "profile=" + observedProfile
                + ", host=" + (observedRecentsHost.isEmpty() ? "<unreadable>" : observedRecentsHost)
                + ", 逐卡嘗試=" + attemptedCount
                + ", RECENTS確認=" + confirmedTaskRemoved
                + ", FLAG_STOPPED轉變=" + confirmedStoppedFlag
                + ", 未驗證=" + unverifiedCount
                + ", 自身PID=" + ownPidBefore + "->" + ownPidAfter
                + (safetyNote.isEmpty() ? "" : ", safety=" + safetyNote);

        // Save structured per-card trial telemetry into FytDiagnosticManager for easy JSON/TXT export
        try {
            JSONObject trialSummary = new JSONObject();
            trialSummary.put("sessionId", sessionId);
            trialSummary.put("wallTimeMs", wallStart);
            trialSummary.put("triggerSource", request.triggerSource);
            trialSummary.put("profileId", observedProfile);
            trialSummary.put("recentsHostPackage", observedRecentsHost);
            trialSummary.put("parkedSafetyConfirmed", request.parkedSafetyConfirmed);
            trialSummary.put("maxCardsPerSession", request.maxCardsPerSession);
            trialSummary.put("ownPidBefore", ownPidBefore);
            trialSummary.put("ownPidAfter", ownPidAfter);
            trialSummary.put("attemptedCount", attemptedCount);
            trialSummary.put("confirmedTaskRemovedCount", confirmedTaskRemoved);
            trialSummary.put("confirmedStoppedFlagCount", confirmedStoppedFlag);
            trialSummary.put("unverifiedCount", unverifiedCount);
            trialSummary.put("failedCount", failedCount);
            trialSummary.put("safetyNote", safetyNote);
            trialSummary.put("cards", perCardTelemetry);
            FytDiagnosticManager.savePerCardTrialTelemetry(context, trialSummary);
        } catch (Exception ignored) {
        }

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

    // endregion

    // region Live Window & Node Helpers

    private AccessibilityNodeInfo waitForRecentsRootWindow(
            PackageManager pm,
            long deadlineMs,
            CleanupMode.CleanupRequest request,
            AndroidRecentsAccessibilityGateway gw) {
        long waitCap = Math.min(deadlineMs, SystemClock.elapsedRealtime() + 1_600L);
        sleepQuietly(500L);
        while (SystemClock.elapsedRealtime() < waitCap && !isSessionAborted(request, deadlineMs, gw)) {
            AccessibilityNodeInfo root = findRecentsRootWindow(pm);
            if (root != null) {
                return root;
            }
            sleepQuietly(180L);
        }
        return findRecentsRootWindow(pm);
    }

    private AccessibilityNodeInfo findRecentsRootWindow(PackageManager pm) {
        Set<String> homes = BackgroundCleanupPolicy.queryHomeLauncherPackages(pm);
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            String activePkg = active.getPackageName() == null ? "" : active.getPackageName().toString();
            if (FytLauncher3RecentsProfile.isKnownRecentsHostPackage(activePkg, homes, getPackageName())
                    && active.getChildCount() > 0) {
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
            if (!FytLauncher3RecentsProfile.isKnownRecentsHostPackage(pkg, homes, getPackageName())
                    || root.getChildCount() == 0) {
                root.recycle();
                continue;
            }
            if (FytLauncher3RecentsProfile.LAUNCHER3_PACKAGE.equals(pkg)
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

    private List<FytLauncher3RecentsProfile.WindowSnapshot> snapshotInteractiveWindows() {
        List<FytLauncher3RecentsProfile.WindowSnapshot> out = new ArrayList<>();
        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows == null) return out;
        Rect rect = new Rect();
        for (AccessibilityWindowInfo w : windows) {
            if (w == null) continue;
            AccessibilityNodeInfo r = w.getRoot();
            String pkg = (r != null && r.getPackageName() != null) ? r.getPackageName().toString() : "";
            if (r != null) r.recycle();
            boolean boundsKnown = false;
            try {
                w.getBoundsInScreen(rect);
                boundsKnown = (rect.right >= rect.left && rect.bottom >= rect.top);
            } catch (Exception ignored) {
            }
            out.add(new FytLauncher3RecentsProfile.WindowSnapshot(
                    w.getId(), w.getType(), pkg, w.isActive(), w.isFocused(),
                    rect.left, rect.top, rect.right, rect.bottom, w.getLayer(), boundsKnown));
        }
        return out;
    }

    private FytLauncher3RecentsProfile.NodeSnapshot snapshotNodeTree(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 12) return null;
        String cls = node.getClassName() == null ? "" : node.getClassName().toString();
        String viewId = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName();
        String desc = node.getContentDescription() == null ? "" : node.getContentDescription().toString();
        String text = node.getText() == null ? "" : node.getText().toString();
        String pkg = node.getPackageName() == null ? "" : node.getPackageName().toString();

        List<FytLauncher3RecentsProfile.ActionSnapshot> acts = new ArrayList<>();
        List<AccessibilityNodeInfo.AccessibilityAction> liveActs = node.getActionList();
        if (liveActs != null) {
            for (AccessibilityNodeInfo.AccessibilityAction a : liveActs) {
                if (a == null) continue;
                acts.add(new FytLauncher3RecentsProfile.ActionSnapshot(
                        a.getId(), a.getLabel() == null ? "" : a.getLabel().toString()));
            }
        }

        List<FytLauncher3RecentsProfile.NodeSnapshot> children = new ArrayList<>();
        int count = Math.min(node.getChildCount(), 60);
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c != null) {
                FytLauncher3RecentsProfile.NodeSnapshot cs = snapshotNodeTree(c, depth + 1);
                if (cs != null) children.add(cs);
                c.recycle();
            }
        }

        return new FytLauncher3RecentsProfile.NodeSnapshot(
                depth, cls, viewId, desc, text, pkg,
                node.isClickable(), node.isScrollable(), acts, children);
    }

    /**
     * Locates the exact live {@link AccessibilityNodeInfo} corresponding to the approved card right
     * before dispatching {@code performAction(expectedActionId)}, re-verifying that the live node is
     * NOT a Clear All / Split Screen control and STILL exposes {@code expectedActionId}.
     */
    private AccessibilityNodeInfo findLiveCardNodeForDispatch(
            AccessibilityNodeInfo root,
            FytLauncher3RecentsProfile.ProfileId profileId,
            int expectedCardIndex,
            String expectedLabel,
            int expectedActionId) {
        if (root == null || expectedActionId == 0) return null;

        if (profileId == FytLauncher3RecentsProfile.ProfileId.FYT_LAUNCHER3_OVERVIEW) {
            List<AccessibilityNodeInfo> panels =
                    root.findAccessibilityNodeInfosByViewId(FytLauncher3RecentsProfile.OVERVIEW_PANEL_VIEW_ID);
            if (panels == null || panels.isEmpty()) return null;
            AccessibilityNodeInfo found = null;
            try {
                AccessibilityNodeInfo panel = panels.get(0);
                int nonBlockedIdx = 0;
                int childCount = panel.getChildCount();
                for (int i = 0; i < childCount; i++) {
                    AccessibilityNodeInfo child = panel.getChild(i);
                    if (child == null) continue;
                    String vid = child.getViewIdResourceName() == null ? "" : child.getViewIdResourceName();
                    String lbl = extractSemanticLabel(child);
                    if (FytLauncher3RecentsProfile.isBlockedControl(lbl, vid)) {
                        child.recycle();
                        continue;
                    }
                    boolean idxMatch = (nonBlockedIdx == expectedCardIndex);
                    nonBlockedIdx++;
                    if (idxMatch && liveNodeHasApprovedAction(child, expectedActionId)
                            && liveNodeMatchesExpectedLabel(child, expectedLabel)) {
                        found = child; // caller recycles
                        break;
                    }
                    child.recycle();
                }
            } finally {
                for (AccessibilityNodeInfo p : panels) {
                    try {
                        p.recycle();
                    } catch (Exception ignored) {
                    }
                }
            }
            return found;
        }

        return findGenericLiveCardRecursive(root, expectedLabel, expectedActionId, 0);
    }

    private AccessibilityNodeInfo findGenericLiveCardRecursive(
            AccessibilityNodeInfo node, String expectedLabel, int expectedActionId, int depth) {
        if (node == null || depth > 10) return null;
        String vid = node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName();
        String lbl = extractSemanticLabel(node);
        if (FytLauncher3RecentsProfile.isBlockedControl(lbl, vid)) return null;

        if (liveNodeHasApprovedAction(node, expectedActionId)
                && liveNodeMatchesExpectedLabel(node, expectedLabel)) {
            return AccessibilityNodeInfo.obtain(node);
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c != null) {
                AccessibilityNodeInfo res = findGenericLiveCardRecursive(c, expectedLabel, expectedActionId, depth + 1);
                c.recycle();
                if (res != null) return res;
            }
        }
        return null;
    }

    private static boolean liveNodeHasApprovedAction(AccessibilityNodeInfo node, int expectedActionId) {
        if (node == null || expectedActionId == RecentsDismissActionResolver.STANDARD_ACTION_CLICK
                || expectedActionId == RecentsDismissActionResolver.STANDARD_ACTION_LONG_CLICK) {
            return false;
        }
        List<AccessibilityNodeInfo.AccessibilityAction> acts = node.getActionList();
        if (acts == null) return false;
        for (AccessibilityNodeInfo.AccessibilityAction a : acts) {
            if (a != null && a.getId() == expectedActionId) {
                return true;
            }
        }
        return false;
    }

    private static boolean liveNodeMatchesExpectedLabel(AccessibilityNodeInfo node, String expectedLabel) {
        if (node == null || expectedLabel == null || expectedLabel.trim().isEmpty()) return false;
        String own = extractSemanticLabel(node);
        if (!own.isEmpty() && own.toLowerCase(Locale.ROOT).contains(expectedLabel.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return liveDescendantContainsLabel(node, expectedLabel.trim().toLowerCase(Locale.ROOT), 0);
    }

    private static boolean liveDescendantContainsLabel(AccessibilityNodeInfo node, String expectedLower, int depth) {
        if (node == null || depth > 3) return false;
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c == null) continue;
            String vid = c.getViewIdResourceName() == null ? "" : c.getViewIdResourceName();
            String lbl = extractSemanticLabel(c);
            boolean match = !FytLauncher3RecentsProfile.isBlockedControl(lbl, vid)
                    && !lbl.isEmpty()
                    && lbl.toLowerCase(Locale.ROOT).contains(expectedLower);
            if (!match) {
                match = liveDescendantContainsLabel(c, expectedLower, depth + 1);
            }
            c.recycle();
            if (match) return true;
        }
        return false;
    }

    private RecentsEvidenceVerifier.OverviewObservation captureAfterOverviewObservation(
            PackageManager pm,
            Set<String> homes,
            Map<String, String> allLabels,
            Map<String, BackgroundCleanupPolicy.CleanupDecision> decisionMap,
            Set<String> preOverviewFg,
            Set<String> explicitTargets,
            String targetPkg) {
        AccessibilityNodeInfo afterRoot = findRecentsRootWindow(pm);
        if (afterRoot == null) return null;
        try {
            String afterHost = afterRoot.getPackageName() == null ? "" : afterRoot.getPackageName().toString();
            FytLauncher3RecentsProfile.NodeSnapshot afterSnap = snapshotNodeTree(afterRoot, 0);
            FytLauncher3RecentsProfile.HostProfileMatch afterMatch =
                    FytLauncher3RecentsProfile.matchHostProfile(afterSnap, homes, getPackageName());
            RecentsCardIdentityResolver.ResolutionContext ctx =
                    new RecentsCardIdentityResolver.ResolutionContext(
                            getPackageName(), afterHost, allLabels, decisionMap, preOverviewFg, explicitTargets);
            List<RecentsCardIdentityResolver.CardIdentityResult> afterCards =
                    RecentsCardIdentityResolver.resolveCards(afterMatch.candidateCardNodes, ctx);
            int targetCountAfter = countCardsForPackage(afterCards, targetPkg);
            return new RecentsEvidenceVerifier.OverviewObservation(
                    afterHost, afterMatch.profileId, afterMatch.overviewScrollable,
                    afterMatch.isSupportedForPerCardExecution(),
                    afterCards.size(), targetCountAfter);
        } finally {
            afterRoot.recycle();
        }
    }

    private static int countCardsForPackage(
            List<RecentsCardIdentityResolver.CardIdentityResult> cards, String pkg) {
        int c = 0;
        if (cards == null || pkg == null || pkg.isEmpty()) return 0;
        for (RecentsCardIdentityResolver.CardIdentityResult ci : cards) {
            if (pkg.equals(ci.resolvedPackage)) c++;
        }
        return c;
    }

    private boolean isCancelled(CleanupMode.CleanupRequest request) {
        return request.cancelFlag.get() || cancelRequested.get();
    }

    private boolean isSessionAborted(
            CleanupMode.CleanupRequest request,
            long deadlineMs,
            AndroidRecentsAccessibilityGateway gw) {
        if (request.cancelFlag.get() || cancelRequested.get()) return true;
        if (SystemClock.elapsedRealtime() >= deadlineMs) return true;
        if (gw != null && !gw.snapshot().isAuthorizedAndConnected()) {
            lastCancelReason = RecentsAccessibilityGateway.CancelReason.SERVICE_DISCONNECTED;
            cancelRequested.set(true);
            return true;
        }
        return false;
    }

    private static Boolean readPackageFlagStoppedTriState(PackageManager pm, String pkg) {
        if (pm == null || pkg == null || pkg.isEmpty()) return null;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (Exception e) {
            return null;
        }
    }

    private static long getDisplayAreaPx(Context context) {
        try {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            if (dm != null && dm.widthPixels > 0 && dm.heightPixels > 0) {
                return (long) dm.widthPixels * (long) dm.heightPixels;
            }
        } catch (Exception ignored) {
        }
        return 1024L * 600L;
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
                || lower.contains("dismiss all")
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

    // endregion
}
