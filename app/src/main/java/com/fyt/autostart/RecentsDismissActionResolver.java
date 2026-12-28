package com.fyt.autostart;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java resolver determining which single-card dismiss AccessibilityAction (if any) is
 * strictly safe to invoke on a verified Recents card node.
 *
 * <p>Core safety invariants:
 * <ul>
 *   <li>NEVER accepts {@code ACTION_CLICK} (16), {@code ACTION_LONG_CLICK} (32), scroll, or focus actions.</li>
 *   <li>NEVER accepts any action on a global Clear All or Split Screen control.</li>
 *   <li>NEVER hardcodes ROM-specific custom action IDs — inspects live {@code getActionList()}
 *       metadata dynamically, requiring a clear single-card dismiss label on a verified profile.</li>
 *   <li>Rejects unlabeled custom actions and rejects ambiguous nodes with multiple candidate custom actions.</li>
 * </ul>
 * </p>
 */
public final class RecentsDismissActionResolver {

    // Standard Android AccessibilityNodeInfo action constants (pure-Java safe)
    public static final int STANDARD_ACTION_CLICK = 16;
    public static final int STANDARD_ACTION_LONG_CLICK = 32;
    public static final int STANDARD_ACTION_SELECT = 4;
    public static final int STANDARD_ACTION_SCROLL_FORWARD = 4096;
    public static final int STANDARD_ACTION_SCROLL_BACKWARD = 8192;
    public static final int STANDARD_ACTION_DISMISS = 1048576; // 0x00100000

    private static final Set<String> EXACT_SINGLE_CARD_DISMISS_LABELS = new HashSet<>(Arrays.asList(
            "dismiss",
            "close",
            "remove",
            "dismiss task",
            "dismiss app",
            "dismiss item",
            "close task",
            "close app",
            "remove task",
            "remove app",
            "remove item",
            "關閉",
            "移除",
            "清除",
            "關閉應用程式",
            "關閉工作",
            "關閉此項目",
            "關閉項目",
            "移除應用程式",
            "移除工作",
            "移除此項目",
            "移除項目",
            "清除此項目",
            "清除項目",
            "关闭",
            "移除任务",
            "关闭应用"
    ));

    private static final String[] FORBIDDEN_ACTION_KEYWORDS = new String[]{
            "clear all", "close all", "dismiss all", "remove all",
            "全部清除", "全部關閉", "清除全部", "關閉全部", "一鍵清理", "一键清理",
            "split", "分割", "分屏", "multi-window", "multiwindow",
            "app info", "應用程式資訊", "应用信息", "詳細資訊", "詳情",
            "lock", "unlock", "pin", "unpin", "鎖定", "解鎖", "固定", "取消固定",
            "screenshot", "螢幕截圖", "截圖", "select", "選取"
    };

    private static final String[] DISMISS_VERB_PREFIXES = new String[]{
            "dismiss ", "close ", "remove ",
            "關閉 ", "移除 ", "清除 ",
            "關閉", "移除", "清除"
    };

    public enum ActionCategory {
        STANDARD_ACTION_DISMISS,
        VERIFIED_CUSTOM_SINGLE_CARD_DISMISS,
        BLOCKED_CLEAR_ALL_OR_CHROME,
        BLOCKED_NON_DISMISS_ACTION,
        DISMISS_ACTION_UNKNOWN,
        DISMISS_ACTION_AMBIGUOUS
    }

    public static final class ActionResolution {
        public final boolean allowed;
        public final int actionId;
        public final ActionCategory category;
        public final String reasonCode;

        public ActionResolution(boolean allowed, int actionId, ActionCategory category, String reasonCode) {
            this.allowed = allowed;
            this.actionId = actionId;
            this.category = category == null ? ActionCategory.DISMISS_ACTION_UNKNOWN : category;
            this.reasonCode = reasonCode == null ? "" : reasonCode;
        }
    }

    private RecentsDismissActionResolver() {}

    /**
     * Resolves the single approved dismiss action on {@code cardNode} under {@code profileId}.
     *
     * @param cardNode        the live card node snapshot (must NOT be a blocked control)
     * @param profileId       verified host profile from {@link FytLauncher3RecentsProfile}
     * @param matchedAppLabel optional unique app label matched on this card (used to verify
     *                        labels like {@code "Dismiss Calculator"} or {@code "移除計算機"})
     */
    public static ActionResolution resolve(
            FytLauncher3RecentsProfile.NodeSnapshot cardNode,
            FytLauncher3RecentsProfile.ProfileId profileId,
            String matchedAppLabel) {

        if (cardNode == null || FytLauncher3RecentsProfile.isBlockedControlNode(cardNode)
                || FytLauncher3RecentsProfile.subtreeContainsClearAll(cardNode, 0)) {
            return new ActionResolution(false, 0,
                    ActionCategory.BLOCKED_CLEAR_ALL_OR_CHROME, "BLOCKED_CONTROL_NODE");
        }

        if (profileId == null || profileId == FytLauncher3RecentsProfile.ProfileId.UNSUPPORTED_HOST) {
            return new ActionResolution(false, 0,
                    ActionCategory.DISMISS_ACTION_UNKNOWN, "UNSUPPORTED_HOST_PROFILE");
        }

        // Priority 1: Standard Android AccessibilityNodeInfo.ACTION_DISMISS
        for (FytLauncher3RecentsProfile.ActionSnapshot act : cardNode.actions) {
            if (act != null && act.id == STANDARD_ACTION_DISMISS) {
                return new ActionResolution(true, STANDARD_ACTION_DISMISS,
                        ActionCategory.STANDARD_ACTION_DISMISS, "STANDARD_ACTION_DISMISS");
            }
        }

        // Priority 2: Verified single-card custom dismiss action (e.g. Android 10 Quickstep TaskView)
        // Must come from live node getActionList(), NEVER hardcoded IDs, NEVER unlabeled actions!
        List<FytLauncher3RecentsProfile.ActionSnapshot> matchedCustom = new ArrayList<>();
        for (FytLauncher3RecentsProfile.ActionSnapshot act : cardNode.actions) {
            if (act == null) continue;
            if (isDisallowedStandardAction(act.id)) {
                continue;
            }
            if (isVerifiedSingleCardCustomDismissLabel(act.label, matchedAppLabel)) {
                matchedCustom.add(act);
            }
        }

        if (matchedCustom.size() == 1) {
            FytLauncher3RecentsProfile.ActionSnapshot only = matchedCustom.get(0);
            return new ActionResolution(true, only.id,
                    ActionCategory.VERIFIED_CUSTOM_SINGLE_CARD_DISMISS,
                    "CUSTOM_SINGLE_CARD_DISMISS_VERIFIED");
        }
        if (matchedCustom.size() > 1) {
            return new ActionResolution(false, 0,
                    ActionCategory.DISMISS_ACTION_AMBIGUOUS,
                    "MULTIPLE_CUSTOM_DISMISS_ACTIONS:" + matchedCustom.size());
        }

        return new ActionResolution(false, 0,
                ActionCategory.DISMISS_ACTION_UNKNOWN, "NO_VERIFIED_DISMISS_ACTION");
    }

    /**
     * Classifies a single live action for privacy-safe diagnostic reporting without leaking raw
     * non-whitelist text.
     */
    public static String classifyActionForDiagnostics(
            FytLauncher3RecentsProfile.ActionSnapshot act,
            String matchedAppLabel) {
        if (act == null) return "UNKNOWN";
        if (act.id == STANDARD_ACTION_DISMISS) return "ACTION_DISMISS";
        if (act.id == STANDARD_ACTION_CLICK) return "ACTION_CLICK";
        if (act.id == STANDARD_ACTION_LONG_CLICK) return "ACTION_LONG_CLICK";
        if (act.id == STANDARD_ACTION_SCROLL_FORWARD) return "ACTION_SCROLL_FORWARD";
        if (act.id == STANDARD_ACTION_SCROLL_BACKWARD) return "ACTION_SCROLL_BACKWARD";
        if (act.label.isEmpty()) {
            return "CUSTOM_UNLABELED_ID:" + act.id;
        }
        String lower = act.label.toLowerCase(Locale.ROOT);
        for (String bad : FORBIDDEN_ACTION_KEYWORDS) {
            if (lower.contains(bad)) {
                return "CUSTOM_FORBIDDEN_CONTROL_ID:" + act.id;
            }
        }
        if (isVerifiedSingleCardCustomDismissLabel(act.label, matchedAppLabel)) {
            return "VERIFIED_CUSTOM_DISMISS_ID:" + act.id;
        }
        return "CUSTOM_OTHER_ID:" + act.id + "(len=" + act.label.length() + ")";
    }

    private static boolean isDisallowedStandardAction(int actionId) {
        return actionId == STANDARD_ACTION_CLICK
                || actionId == STANDARD_ACTION_LONG_CLICK
                || actionId == STANDARD_ACTION_SELECT
                || actionId == STANDARD_ACTION_SCROLL_FORWARD
                || actionId == STANDARD_ACTION_SCROLL_BACKWARD
                || actionId == 1 // ACTION_FOCUS
                || actionId == 2 // ACTION_CLEAR_FOCUS
                || actionId == 8 // ACTION_CLEAR_SELECTION
                || actionId == 64 // ACTION_ACCESSIBILITY_FOCUS
                || actionId == 128; // ACTION_CLEAR_ACCESSIBILITY_FOCUS
    }

    public static boolean isVerifiedSingleCardCustomDismissLabel(String rawLabel, String matchedAppLabel) {
        if (rawLabel == null) return false;
        String lower = rawLabel.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return false;

        // Hard reject any global Clear All, split-screen, app-info, lock, or pin label
        for (String forbidden : FORBIDDEN_ACTION_KEYWORDS) {
            if (lower.contains(forbidden)) {
                return false;
            }
        }

        if (EXACT_SINGLE_CARD_DISMISS_LABELS.contains(lower)) {
            return true;
        }

        // Also allow "<dismiss verb> <this card's own matched app label>" (e.g. "Dismiss Calculator", "移除計算機")
        if (matchedAppLabel != null && !matchedAppLabel.trim().isEmpty()) {
            String appLower = matchedAppLabel.trim().toLowerCase(Locale.ROOT);
            for (String prefix : DISMISS_VERB_PREFIXES) {
                if (lower.startsWith(prefix)) {
                    String rest = lower.substring(prefix.length()).trim();
                    if (rest.equals(appLower)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
