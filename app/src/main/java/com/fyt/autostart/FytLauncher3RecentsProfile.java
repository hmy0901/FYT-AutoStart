package com.fyt.autostart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java Recents host profile and window-safety evaluator encapsulating observed FYT Android 10
 * Launcher3 ({@code com.android.launcher3:id/overview_panel}) structure plus fail-closed generic
 * AOSP Recents handling.
 *
 * <p>Never depends on hardcoded windowIds, fixed coordinates, card ordering, or single Build strings.
 * Hard-blocks global Clear All controls ({@code clear_all_item_view}, {@code clear_all_button},
 * Clear All text) and split-screen controls ({@code task_split_screen}).</p>
 */
public final class FytLauncher3RecentsProfile {

    public static final String LAUNCHER3_PACKAGE = "com.android.launcher3";
    public static final String OVERVIEW_PANEL_VIEW_ID = "com.android.launcher3:id/overview_panel";
    public static final String CLEAR_ALL_ITEM_VIEW_ID = "com.android.launcher3:id/clear_all_item_view";
    public static final String CLEAR_ALL_BUTTON_VIEW_ID = "com.android.launcher3:id/clear_all_button";
    public static final String TASK_SPLIT_SCREEN_VIEW_ID = "com.android.launcher3:id/task_split_screen";
    public static final String RECENTS_MEMORY_INFO_VIEW_ID = "com.android.launcher3:id/recents_memoryinfo";

    public static final int WINDOW_TYPE_APPLICATION = 1;
    public static final int WINDOW_TYPE_INPUT_METHOD = 2;
    public static final int WINDOW_TYPE_SYSTEM = 3;
    public static final int WINDOW_TYPE_ACCESSIBILITY_OVERLAY = 4;
    public static final int WINDOW_TYPE_SPLIT_SCREEN_DIVIDER = 5;

    private static final Set<String> KNOWN_RECENTS_HOSTS = new HashSet<>(Arrays.asList(
            "com.android.launcher3",
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.oneplus.launcher",
            "com.huawei.android.launcher"
    ));

    private static final Set<String> CAMERA_OR_DRIVING_SAFETY_EXACT = new HashSet<>(Arrays.asList(
            "com.syu.fourcamera2",
            "com.syu.backcar",
            "com.syu.frontvideo",
            "com.syu.rightcamera",
            "com.syu.canbusdvr",
            "com.syu.av",
            "com.fvsm.camera",
            "com.android.incallui",
            "com.android.dialer"
    ));

    public enum ProfileId {
        FYT_LAUNCHER3_OVERVIEW,
        GENERIC_AOSP_RECENTS,
        UNSUPPORTED_HOST
    }

    public static final class WindowSnapshot {
        public final int windowId;
        public final int type;
        public final String packageName;
        public final boolean active;
        public final boolean focused;
        public final int boundsLeft;
        public final int boundsTop;
        public final int boundsRight;
        public final int boundsBottom;
        public final int layer;
        public final boolean boundsKnown;

        public WindowSnapshot(int windowId,
                              int type,
                              String packageName,
                              boolean active,
                              boolean focused,
                              int boundsLeft,
                              int boundsTop,
                              int boundsRight,
                              int boundsBottom,
                              int layer,
                              boolean boundsKnown) {
            this.windowId = windowId;
            this.type = type;
            this.packageName = packageName == null ? "" : packageName.trim();
            this.active = active;
            this.focused = focused;
            this.boundsLeft = boundsLeft;
            this.boundsTop = boundsTop;
            this.boundsRight = boundsRight;
            this.boundsBottom = boundsBottom;
            this.layer = layer;
            this.boundsKnown = boundsKnown;
        }

        public long areaPx() {
            if (!boundsKnown) return -1L;
            long w = Math.max(0L, (long) boundsRight - boundsLeft);
            long h = Math.max(0L, (long) boundsBottom - boundsTop);
            return w * h;
        }

        public String boundsSummary() {
            if (!boundsKnown) return "unknown";
            return "[" + boundsLeft + "," + boundsTop + "," + boundsRight + "," + boundsBottom + "]";
        }
    }

    public static final class ActionSnapshot {
        public final int id;
        public final String label;

        public ActionSnapshot(int id, String label) {
            this.id = id;
            this.label = label == null ? "" : label.trim();
        }
    }

    public static final class NodeSnapshot {
        public final int depth;
        public final String className;
        public final String viewId;
        public final String contentDescription;
        public final String text;
        public final String packageName;
        public final boolean clickable;
        public final boolean scrollable;
        public final List<ActionSnapshot> actions;
        public final List<NodeSnapshot> children;

        public NodeSnapshot(int depth,
                            String className,
                            String viewId,
                            String contentDescription,
                            String text,
                            String packageName,
                            boolean clickable,
                            boolean scrollable,
                            List<ActionSnapshot> actions,
                            List<NodeSnapshot> children) {
            this.depth = depth;
            this.className = className == null ? "" : className.trim();
            this.viewId = viewId == null ? "" : viewId.trim();
            this.contentDescription = contentDescription == null ? "" : contentDescription.trim();
            this.text = text == null ? "" : text.trim();
            this.packageName = packageName == null ? "" : packageName.trim();
            this.clickable = clickable;
            this.scrollable = scrollable;
            this.actions = actions == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(actions));
            this.children = children == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(children));
        }

        public String primaryLabel() {
            if (!contentDescription.isEmpty()) return contentDescription;
            return text;
        }
    }

    public static final class WindowSafetyAssessment {
        public final boolean safeToProceed;
        public final String blockReasonCode;
        public final String detail;
        public final List<String> nonBlockingOverlayWarnings;

        public WindowSafetyAssessment(boolean safeToProceed,
                                      String blockReasonCode,
                                      String detail,
                                      List<String> nonBlockingOverlayWarnings) {
            this.safeToProceed = safeToProceed;
            this.blockReasonCode = blockReasonCode == null ? "" : blockReasonCode;
            this.detail = detail == null ? "" : detail;
            this.nonBlockingOverlayWarnings = nonBlockingOverlayWarnings == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(nonBlockingOverlayWarnings));
        }
    }

    public static final class HostProfileMatch {
        public final ProfileId profileId;
        public final String hostPackage;
        public final NodeSnapshot overviewContainer;
        public final boolean overviewScrollable;
        public final List<NodeSnapshot> candidateCardNodes;
        public final boolean clearAllControlDetected;
        public final String detail;

        public HostProfileMatch(ProfileId profileId,
                                String hostPackage,
                                NodeSnapshot overviewContainer,
                                boolean overviewScrollable,
                                List<NodeSnapshot> candidateCardNodes,
                                boolean clearAllControlDetected,
                                String detail) {
            this.profileId = profileId == null ? ProfileId.UNSUPPORTED_HOST : profileId;
            this.hostPackage = hostPackage == null ? "" : hostPackage;
            this.overviewContainer = overviewContainer;
            this.overviewScrollable = overviewScrollable;
            this.candidateCardNodes = candidateCardNodes == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(candidateCardNodes));
            this.clearAllControlDetected = clearAllControlDetected;
            this.detail = detail == null ? "" : detail;
        }

        public boolean isSupportedForPerCardExecution() {
            return profileId == ProfileId.FYT_LAUNCHER3_OVERVIEW
                    || profileId == ProfileId.GENERIC_AOSP_RECENTS;
        }
    }

    private FytLauncher3RecentsProfile() {}

    public static boolean isKnownRecentsHostPackage(String pkg, Set<String> homeLaunchers, String ownPackage) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        String trimmed = pkg.trim();
        if (trimmed.equals(ownPackage)) return false;
        if (KNOWN_RECENTS_HOSTS.contains(trimmed)) return true;
        return homeLaunchers != null && homeLaunchers.contains(trimmed);
    }

    public static boolean isCameraOrDrivingSafetyPackage(String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        String lower = pkg.trim().toLowerCase(Locale.ROOT);
        if (CAMERA_OR_DRIVING_SAFETY_EXACT.contains(lower)) return true;
        if (lower.startsWith("com.fvsm.")) return true;
        String[] segs = lower.split("\\.");
        for (String seg : segs) {
            if ("backcar".equals(seg) || "rearcam".equals(seg) || "reverse".equals(seg)
                    || "reversecam".equals(seg) || "fourcamera2".equals(seg) || "fourcamera".equals(seg)
                    || "rightcamera".equals(seg) || "frontvideo".equals(seg) || "backvideo".equals(seg)
                    || "avm".equals(seg) || "avm360".equals(seg) || "incallui".equals(seg)
                    || "canbusdvr".equals(seg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Evaluates all visible interactive windows for safety before dispatching ANY Recents action.
     *
     * <p>Fail-closed rules:
     * <ul>
     *   <li>If expected host is missing or not a supported Recents host -> BLOCK (HOST_CHANGED).</li>
     *   <li>If a split-screen divider window is present -> BLOCK (SPLIT_SCREEN_ACTIVE).</li>
     *   <li>If ANY camera / reversing / driving-safety package is active, focused, TYPE_APPLICATION,
     *       covers >= 25% of display area, or has unknown bounds -> BLOCK (CAMERA_OR_SAFETY_OVERLAY_ACTIVE).</li>
     *   <li>If ANY unknown non-SystemUI TYPE_SYSTEM overlay is active, focused, or covers >= 45%
     *       of display area -> BLOCK (UNEXPECTED_OVERLAY_ACTIVE).</li>
     * </ul>
     * Tiny/hidden backgrounded system overlays (like resident {@code com.syu.fourcamera2} when
     * NOT active/focused and verified small/zero bounds) are logged as warnings without falsely
     * claiming reversing is active; if bounds cannot be verified, fails closed.</p>
     */
    public static WindowSafetyAssessment evaluateWindowSafety(
            String activeHostPackage,
            List<WindowSnapshot> windows,
            long displayAreaPx,
            Set<String> homeLaunchers,
            String ownPackage) {

        if (!isKnownRecentsHostPackage(activeHostPackage, homeLaunchers, ownPackage)) {
            return new WindowSafetyAssessment(false, "HOST_CHANGED",
                    "非預期前景宿主：" + (activeHostPackage == null ? "<null>" : activeHostPackage),
                    Collections.emptyList());
        }
        if (windows == null || windows.isEmpty()) {
            return new WindowSafetyAssessment(true, "", "single_active_host_verified", Collections.emptyList());
        }

        int hostLayer = Integer.MIN_VALUE;
        for (WindowSnapshot w : windows) {
            if (w != null && activeHostPackage.equals(w.packageName) && w.type == WINDOW_TYPE_APPLICATION) {
                hostLayer = Math.max(hostLayer, w.layer);
            }
        }

        List<String> warnings = new ArrayList<>();
        long safeDisplayArea = displayAreaPx > 0L ? displayAreaPx : (1024L * 600L);

        for (WindowSnapshot w : windows) {
            if (w == null) continue;

            if (w.type == WINDOW_TYPE_SPLIT_SCREEN_DIVIDER) {
                return new WindowSafetyAssessment(false, "SPLIT_SCREEN_ACTIVE",
                        "偵測到分割畫面分隔視窗，取消逐卡清理。", warnings);
            }
            if (w.type == WINDOW_TYPE_INPUT_METHOD && (w.active || w.focused)) {
                return new WindowSafetyAssessment(false, "IME_ACTIVE",
                        "偵測到輸入法視窗作用中，取消逐卡清理。", warnings);
            }

            String pkg = w.packageName;
            if (pkg.isEmpty() || pkg.equals(activeHostPackage) || pkg.equals(ownPackage)
                    || "com.android.systemui".equals(pkg)) {
                continue;
            }

            long area = w.areaPx();
            double coverage = (w.boundsKnown && area >= 0L) ? ((double) area / (double) safeDisplayArea) : -1.0;

            if (isCameraOrDrivingSafetyPackage(pkg)) {
                boolean blocking = w.active || w.focused
                        || w.type == WINDOW_TYPE_APPLICATION
                        || !w.boundsKnown
                        || coverage >= 0.25;
                if (blocking) {
                    return new WindowSafetyAssessment(false, "CAMERA_OR_SAFETY_OVERLAY_ACTIVE",
                            "偵測到車機影像／倒車或通話安全視窗（" + pkg + ", bounds=" + w.boundsSummary() + "），立即中止清理。",
                            warnings);
                }
                warnings.add("non_blocking_camera_system_window:" + pkg + ":" + w.boundsSummary());
                continue;
            }

            // Other non-host windows: block if active/focused/fullscreen overlay or another app window on top
            if (w.active || w.focused) {
                return new WindowSafetyAssessment(false, "UNEXPECTED_WINDOW_ACTIVE",
                        "偵測到非預期作用中視窗（" + pkg + "），已中止清理。", warnings);
            }
            if (w.type == WINDOW_TYPE_SYSTEM || w.type == WINDOW_TYPE_ACCESSIBILITY_OVERLAY) {
                if (w.boundsKnown && coverage >= 0.45 && (hostLayer == Integer.MIN_VALUE || w.layer >= hostLayer)) {
                    return new WindowSafetyAssessment(false, "UNEXPECTED_OVERLAY_ACTIVE",
                            "偵測到大面積覆蓋視窗（" + pkg + ", bounds=" + w.boundsSummary() + "），已中止清理。",
                            warnings);
                }
                warnings.add("non_blocking_overlay:" + pkg + ":" + w.boundsSummary());
            }
        }

        return new WindowSafetyAssessment(true, "", "window_safety_verified", warnings);
    }

    /**
     * Hard-blocks global Clear All controls, split-screen buttons, app-info controls, and non-card chrome.
     * Checked against BOTH viewId and text/contentDescription — even if mislabeled!
     */
    public static boolean isBlockedControlNode(NodeSnapshot node) {
        if (node == null) return true;
        return isBlockedControl(node.primaryLabel(), node.viewId)
                || isBlockedControl(node.text, node.viewId)
                || isBlockedControl(node.contentDescription, node.viewId);
    }

    public static boolean isBlockedControl(String label, String viewId) {
        if (RecentsCleanupAccessibilityService.isGlobalClearAllControl(label, viewId)) {
            return true;
        }
        if (viewId != null && !viewId.isEmpty()) {
            String lower = viewId.toLowerCase(Locale.ROOT);
            if (lower.equals(CLEAR_ALL_ITEM_VIEW_ID)
                    || lower.equals(CLEAR_ALL_BUTTON_VIEW_ID)
                    || lower.equals(TASK_SPLIT_SCREEN_VIEW_ID)
                    || lower.equals(RECENTS_MEMORY_INFO_VIEW_ID)
                    || lower.contains("split_screen")
                    || lower.contains("multiwindow")
                    || lower.contains("multi_window")
                    || lower.contains("app_info")
                    || lower.contains("clear_all")
                    || lower.contains("clearall")
                    || lower.contains("dismiss_all")
                    || lower.contains("close_all")
                    || lower.contains("clean_all")) {
                return true;
            }
        }
        if (label != null && !label.isEmpty()) {
            String l = label.trim().toLowerCase(Locale.ROOT);
            if (l.contains("split screen") || l.contains("分割畫面") || l.contains("分屏")
                    || l.contains("應用程式資訊") || l.contains("app info")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether a node or any descendant is a global Clear All control (prevents ever treating
     * a container wrapping Clear All as a single app card!).
     */
    public static boolean subtreeContainsClearAll(NodeSnapshot node, int depth) {
        if (node == null || depth > 6) return false;
        if (RecentsCleanupAccessibilityService.isGlobalClearAllControl(node.primaryLabel(), node.viewId)
                || RecentsCleanupAccessibilityService.isGlobalClearAllControl(node.text, node.viewId)
                || RecentsCleanupAccessibilityService.isGlobalClearAllControl(node.contentDescription, node.viewId)) {
            return true;
        }
        for (NodeSnapshot child : node.children) {
            if (subtreeContainsClearAll(child, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Matches the live root snapshot against the observed FYT Launcher3 overview profile first,
     * falling back conservatively to generic AOSP Recents only when a valid Recents host has
     * non-blocked dismissible task cards. Fails closed on unsupported hosts or empty chrome.
     */
    public static HostProfileMatch matchHostProfile(
            NodeSnapshot root,
            Set<String> homeLaunchers,
            String ownPackage) {
        if (root == null) {
            return new HostProfileMatch(ProfileId.UNSUPPORTED_HOST, "", null, false,
                    Collections.emptyList(), false, "root_null");
        }
        String hostPkg = root.packageName;
        boolean hasClearAll = subtreeContainsClearAll(root, 0);

        // Priority 1: Observed FYT Android 10 Launcher3 overview_panel profile
        if (LAUNCHER3_PACKAGE.equals(hostPkg)) {
            NodeSnapshot overviewPanel = findNodeByViewId(root, OVERVIEW_PANEL_VIEW_ID, 0);
            if (overviewPanel != null) {
                List<NodeSnapshot> cards = new ArrayList<>();
                for (NodeSnapshot child : overviewPanel.children) {
                    if (child == null) continue;
                    // Strictly exclude any Clear All / split-screen / memory info node or container holding Clear All
                    if (isBlockedControlNode(child) || subtreeContainsClearAll(child, 0)) {
                        continue;
                    }
                    cards.add(child);
                }
                return new HostProfileMatch(
                        ProfileId.FYT_LAUNCHER3_OVERVIEW,
                        hostPkg,
                        overviewPanel,
                        overviewPanel.scrollable,
                        cards,
                        hasClearAll,
                        "matched_launcher3_overview_panel:cards=" + cards.size()
                                + ",scrollable=" + overviewPanel.scrollable);
            }
            // Fail closed if Launcher3 is showing normal Home screen (no overview_panel!)
            return new HostProfileMatch(ProfileId.UNSUPPORTED_HOST, hostPkg, null, false,
                    Collections.emptyList(), hasClearAll,
                    "launcher3_without_overview_panel_fail_closed");
        }

        // Priority 2: Generic AOSP / OEM Recents host (never SystemUI status/nav bars without cards)
        if (!isKnownRecentsHostPackage(hostPkg, homeLaunchers, ownPackage)) {
            return new HostProfileMatch(ProfileId.UNSUPPORTED_HOST, hostPkg, null, false,
                    Collections.emptyList(), hasClearAll, "unsupported_host:" + hostPkg);
        }

        List<NodeSnapshot> genericCards = new ArrayList<>();
        boolean scrollable = collectGenericCards(root, 0, genericCards);
        if (genericCards.isEmpty() && "com.android.systemui".equals(hostPkg)) {
            // Do NOT treat SystemUI status bar / notification shade as Recents host!
            return new HostProfileMatch(ProfileId.UNSUPPORTED_HOST, hostPkg, null, false,
                    Collections.emptyList(), hasClearAll, "systemui_no_recents_cards_fail_closed");
        }

        return new HostProfileMatch(
                ProfileId.GENERIC_AOSP_RECENTS,
                hostPkg,
                root,
                scrollable,
                genericCards,
                hasClearAll,
                "matched_generic_recents:cards=" + genericCards.size());
    }

    private static NodeSnapshot findNodeByViewId(NodeSnapshot node, String targetId, int depth) {
        if (node == null || depth > 8) return null;
        if (targetId.equals(node.viewId)) {
            return node;
        }
        for (NodeSnapshot child : node.children) {
            NodeSnapshot found = findNodeByViewId(child, targetId, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean collectGenericCards(NodeSnapshot node, int depth, List<NodeSnapshot> out) {
        if (node == null || depth > 10 || out.size() >= 30) return false;
        if (isBlockedControlNode(node)) return false;

        boolean anyScrollable = node.scrollable;
        if (!subtreeContainsClearAll(node, 0)) {
            for (ActionSnapshot act : node.actions) {
                if (act.id == RecentsDismissActionResolver.STANDARD_ACTION_DISMISS) {
                    out.add(node);
                    return anyScrollable;
                }
            }
        }
        for (NodeSnapshot child : node.children) {
            if (collectGenericCards(child, depth + 1, out)) {
                anyScrollable = true;
            }
        }
        return anyScrollable;
    }
}
