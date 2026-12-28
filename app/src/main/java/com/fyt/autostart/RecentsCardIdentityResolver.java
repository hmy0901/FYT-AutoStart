package com.fyt.autostart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared pure-Java card identity resolver used by BOTH the read-only diagnostic scanner and the
 * strict per-card dismiss executor.
 *
 * <p>Diagnostic output may display identified cards (including self/protected cards for visibility),
 * while execution requires {@link CardIdentityResult#eligibleForExecution} to be {@code true},
 * enforcing unique app-label resolution, immutable {@link BackgroundCleanupPolicy}, pre-overview
 * foreground protection, shared-UID / work-profile protection, and explicit target filtering.</p>
 */
public final class RecentsCardIdentityResolver {

    public enum Confidence {
        HIGH_UNIQUE_LABEL,
        AMBIGUOUS_DUPLICATE_LABEL,
        HOST_SELF_OR_OWN_APP,
        PROTECTED_BY_POLICY,
        FOREGROUND_PROTECTED,
        NOT_IN_EXPLICIT_TARGETS,
        BLOCKED_CONTROL,
        UNKNOWN_UNMATCHED
    }

    public enum IdentitySource {
        NODE_CONTENT_DESC_UNIQUE,
        NODE_TEXT_UNIQUE,
        DESCENDANT_UNIQUE_LABEL,
        NONE
    }

    public static final class CardIdentityResult {
        public final FytLauncher3RecentsProfile.NodeSnapshot cardNode;
        public final Confidence confidence;
        public final IdentitySource identitySource;
        public final String resolvedPackage;
        public final String matchedAppLabel;
        public final String reasonCode;
        public final boolean eligibleForExecution;
        public final int duplicateCardCountForPackage;

        public CardIdentityResult(FytLauncher3RecentsProfile.NodeSnapshot cardNode,
                                  Confidence confidence,
                                  IdentitySource identitySource,
                                  String resolvedPackage,
                                  String matchedAppLabel,
                                  String reasonCode,
                                  boolean eligibleForExecution,
                                  int duplicateCardCountForPackage) {
            this.cardNode = cardNode;
            this.confidence = confidence == null ? Confidence.UNKNOWN_UNMATCHED : confidence;
            this.identitySource = identitySource == null ? IdentitySource.NONE : identitySource;
            this.resolvedPackage = resolvedPackage == null ? "" : resolvedPackage;
            this.matchedAppLabel = matchedAppLabel == null ? "" : matchedAppLabel;
            this.reasonCode = reasonCode == null ? "" : reasonCode;
            this.eligibleForExecution = eligibleForExecution;
            this.duplicateCardCountForPackage = Math.max(0, duplicateCardCountForPackage);
        }
    }

    public static final class ResolutionContext {
        public final String ownPackage;
        public final String hostPackage;
        public final Map<String, String> allInstalledPackageToLabel;
        public final Map<String, BackgroundCleanupPolicy.CleanupDecision> policyDecisions;
        public final Set<String> preOverviewForegroundPackages;
        public final Set<String> explicitTargetPackages; // empty means normal policy scope

        public ResolutionContext(String ownPackage,
                                 String hostPackage,
                                 Map<String, String> allInstalledPackageToLabel,
                                 Map<String, BackgroundCleanupPolicy.CleanupDecision> policyDecisions,
                                 Set<String> preOverviewForegroundPackages,
                                 Set<String> explicitTargetPackages) {
            this.ownPackage = ownPackage == null ? "" : ownPackage;
            this.hostPackage = hostPackage == null ? "" : hostPackage;
            this.allInstalledPackageToLabel = allInstalledPackageToLabel == null
                    ? Collections.emptyMap() : allInstalledPackageToLabel;
            this.policyDecisions = policyDecisions == null
                    ? Collections.emptyMap() : policyDecisions;
            this.preOverviewForegroundPackages = preOverviewForegroundPackages == null
                    ? Collections.emptySet() : preOverviewForegroundPackages;
            this.explicitTargetPackages = explicitTargetPackages == null
                    ? Collections.emptySet() : explicitTargetPackages;
        }
    }

    private RecentsCardIdentityResolver() {}

    /**
     * Resolves all candidate cards inside an overview snapshot, counting duplicate cards per package
     * so multi-task duplicates are tracked accurately without blindly dismissing all tasks.
     */
    public static List<CardIdentityResult> resolveCards(
            List<FytLauncher3RecentsProfile.NodeSnapshot> candidateNodes,
            ResolutionContext ctx) {
        if (candidateNodes == null || candidateNodes.isEmpty() || ctx == null) {
            return Collections.emptyList();
        }

        // Build label -> list of packages across ALL installed apps so duplicate display names are caught!
        Map<String, List<String>> normalizedLabelToPackages = new HashMap<>();
        for (Map.Entry<String, String> e : ctx.allInstalledPackageToLabel.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            String norm = e.getValue().trim().toLowerCase(Locale.ROOT);
            if (norm.isEmpty()) continue;
            List<String> list = normalizedLabelToPackages.get(norm);
            if (list == null) {
                list = new ArrayList<>();
                normalizedLabelToPackages.put(norm, list);
            }
            list.add(e.getKey());
        }

        // First pass: resolve raw package identity per card node
        List<RawCardResolution> firstPass = new ArrayList<>(candidateNodes.size());
        Map<String, Integer> packageCardCounts = new HashMap<>();
        for (FytLauncher3RecentsProfile.NodeSnapshot node : candidateNodes) {
            RawCardResolution raw = resolveRawNodeIdentity(node, normalizedLabelToPackages);
            firstPass.add(raw);
            if (!raw.pkg.isEmpty()) {
                Integer c = packageCardCounts.get(raw.pkg);
                packageCardCounts.put(raw.pkg, c == null ? 1 : c + 1);
            }
        }

        // Second pass: apply strict safety, ownership, foreground, duplicate-card, and target rules
        List<CardIdentityResult> results = new ArrayList<>(firstPass.size());
        for (RawCardResolution raw : firstPass) {
            results.add(applyPolicyAndSafety(raw, packageCardCounts, ctx));
        }
        return results;
    }

    private static final class RawCardResolution {
        final FytLauncher3RecentsProfile.NodeSnapshot node;
        final String pkg;
        final String matchedLabel;
        final IdentitySource source;
        final boolean blockedControl;
        final boolean ambiguousLabel;

        RawCardResolution(FytLauncher3RecentsProfile.NodeSnapshot node,
                          String pkg,
                          String matchedLabel,
                          IdentitySource source,
                          boolean blockedControl,
                          boolean ambiguousLabel) {
            this.node = node;
            this.pkg = pkg == null ? "" : pkg;
            this.matchedLabel = matchedLabel == null ? "" : matchedLabel;
            this.source = source == null ? IdentitySource.NONE : source;
            this.blockedControl = blockedControl;
            this.ambiguousLabel = ambiguousLabel;
        }
    }

    private static RawCardResolution resolveRawNodeIdentity(
            FytLauncher3RecentsProfile.NodeSnapshot node,
            Map<String, List<String>> normalizedLabelToPackages) {
        if (node == null) {
            return new RawCardResolution(null, "", "", IdentitySource.NONE, true, false);
        }
        if (FytLauncher3RecentsProfile.isBlockedControlNode(node)
                || FytLauncher3RecentsProfile.subtreeContainsClearAll(node, 0)) {
            return new RawCardResolution(node, "", "", IdentitySource.NONE, true, false);
        }

        // 1. Check node's own contentDescription first, then text
        if (!node.contentDescription.isEmpty()) {
            LabelMatch m = matchNormalizedLabel(node.contentDescription, normalizedLabelToPackages);
            if (m.ambiguous) {
                return new RawCardResolution(node, "", "", IdentitySource.NONE, false, true);
            }
            if (!m.pkg.isEmpty()) {
                return new RawCardResolution(node, m.pkg, m.matchedLabel,
                        IdentitySource.NODE_CONTENT_DESC_UNIQUE, false, false);
            }
        }
        if (!node.text.isEmpty()) {
            LabelMatch m = matchNormalizedLabel(node.text, normalizedLabelToPackages);
            if (m.ambiguous) {
                return new RawCardResolution(node, "", "", IdentitySource.NONE, false, true);
            }
            if (!m.pkg.isEmpty()) {
                return new RawCardResolution(node, m.pkg, m.matchedLabel,
                        IdentitySource.NODE_TEXT_UNIQUE, false, false);
            }
        }

        // 2. Check shallow descendants (depth <= 3, excluding blocked child nodes like task_split_screen)
        Map<String, String> foundPkgs = new LinkedHashMap<>();
        boolean[] sawAmbiguous = new boolean[]{false};
        collectDescendantMatches(node, 0, normalizedLabelToPackages, foundPkgs, sawAmbiguous);
        if (sawAmbiguous[0] || foundPkgs.size() > 1) {
            return new RawCardResolution(node, "", "", IdentitySource.NONE, false, true);
        }
        if (foundPkgs.size() == 1) {
            Map.Entry<String, String> only = foundPkgs.entrySet().iterator().next();
            return new RawCardResolution(node, only.getKey(), only.getValue(),
                    IdentitySource.DESCENDANT_UNIQUE_LABEL, false, false);
        }

        return new RawCardResolution(node, "", "", IdentitySource.NONE, false, false);
    }

    private static void collectDescendantMatches(
            FytLauncher3RecentsProfile.NodeSnapshot node,
            int depth,
            Map<String, List<String>> normalizedLabelToPackages,
            Map<String, String> outPkgToLabel,
            boolean[] sawAmbiguous) {
        if (node == null || depth > 3 || outPkgToLabel.size() > 2 || sawAmbiguous[0]) return;
        for (FytLauncher3RecentsProfile.NodeSnapshot child : node.children) {
            if (child == null || FytLauncher3RecentsProfile.isBlockedControlNode(child)) continue;
            String lbl = child.primaryLabel();
            if (!lbl.isEmpty()) {
                LabelMatch m = matchNormalizedLabel(lbl, normalizedLabelToPackages);
                if (m.ambiguous) {
                    sawAmbiguous[0] = true;
                    return;
                }
                if (!m.pkg.isEmpty()) {
                    outPkgToLabel.put(m.pkg, m.matchedLabel);
                }
            }
            collectDescendantMatches(child, depth + 1, normalizedLabelToPackages, outPkgToLabel, sawAmbiguous);
        }
    }

    private static final class LabelMatch {
        final String pkg;
        final String matchedLabel;
        final boolean ambiguous;

        LabelMatch(String pkg, String matchedLabel, boolean ambiguous) {
            this.pkg = pkg;
            this.matchedLabel = matchedLabel;
            this.ambiguous = ambiguous;
        }
    }

    private static LabelMatch matchNormalizedLabel(
            String rawLabel,
            Map<String, List<String>> normalizedLabelToPackages) {
        if (rawLabel == null) return new LabelMatch("", "", false);
        String trimmed = rawLabel.trim();
        if (trimmed.isEmpty()) return new LabelMatch("", "", false);

        // Hard guard: never accept spoofed "<APP_CARD:...>" format string as identity bypass!
        if (trimmed.startsWith("<APP_CARD:") || trimmed.startsWith("<CLEAR_ALL")) {
            return new LabelMatch("", "", false);
        }

        String norm = trimmed.toLowerCase(Locale.ROOT);
        LabelMatch direct = lookupExact(norm, trimmed, normalizedLabelToPackages);
        if (direct != null) return direct;

        // Strip standard OS Recents accessibility wrapper prefixes/suffixes safely
        String stripped = norm;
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
        if (!stripped.isEmpty() && !stripped.equals(norm)) {
            LabelMatch afterStrip = lookupExact(stripped, stripped, normalizedLabelToPackages);
            if (afterStrip != null) return afterStrip;
        }
        return new LabelMatch("", "", false);
    }

    private static LabelMatch lookupExact(
            String normalizedKey,
            String displayLabel,
            Map<String, List<String>> normalizedLabelToPackages) {
        List<String> pkgs = normalizedLabelToPackages.get(normalizedKey);
        if (pkgs == null || pkgs.isEmpty()) return null;
        if (pkgs.size() > 1) {
            return new LabelMatch("", "", true);
        }
        return new LabelMatch(pkgs.get(0), displayLabel, false);
    }

    private static CardIdentityResult applyPolicyAndSafety(
            RawCardResolution raw,
            Map<String, Integer> packageCardCounts,
            ResolutionContext ctx) {

        if (raw.blockedControl) {
            return new CardIdentityResult(raw.node, Confidence.BLOCKED_CONTROL, IdentitySource.NONE,
                    "", "", "BLOCKED_CONTROL", false, 0);
        }
        if (raw.ambiguousLabel) {
            return new CardIdentityResult(raw.node, Confidence.AMBIGUOUS_DUPLICATE_LABEL, IdentitySource.NONE,
                    "", "", "IDENTITY_AMBIGUOUS", false, 0);
        }
        if (raw.pkg.isEmpty()) {
            return new CardIdentityResult(raw.node, Confidence.UNKNOWN_UNMATCHED, IdentitySource.NONE,
                    "", "", "IDENTITY_UNKNOWN", false, 0);
        }

        int cardCount = packageCardCounts.containsKey(raw.pkg) ? packageCardCounts.get(raw.pkg) : 1;

        // 1. Self & Recents host are ALWAYS untouchable
        if (raw.pkg.equals(ctx.ownPackage)
                || "com.fyt.autostart".equals(raw.pkg)
                || "com.fyt.autostart.debug".equals(raw.pkg)
                || raw.pkg.equals(ctx.hostPackage)) {
            return new CardIdentityResult(raw.node, Confidence.HOST_SELF_OR_OWN_APP, raw.source,
                    raw.pkg, raw.matchedLabel, "SKIPPED_SELF_OR_HOST", false, cardCount);
        }

        // 2. Pre-overview active foreground app MUST be protected (never cleared just because Launcher3 took focus!)
        if (ctx.preOverviewForegroundPackages.contains(raw.pkg)) {
            return new CardIdentityResult(raw.node, Confidence.FOREGROUND_PROTECTED, raw.source,
                    raw.pkg, raw.matchedLabel, "SKIPPED_PRE_OVERVIEW_FOREGROUND", false, cardCount);
        }

        // 3. Shared immutable BackgroundCleanupPolicy check
        BackgroundCleanupPolicy.CleanupDecision decision = ctx.policyDecisions.get(raw.pkg);
        if (decision == null) {
            // Unknown package not present in policy plan -> fail closed!
            return new CardIdentityResult(raw.node, Confidence.PROTECTED_BY_POLICY, raw.source,
                    raw.pkg, raw.matchedLabel, "PROTECTED_NOT_IN_POLICY_PLAN", false, cardCount);
        }
        if (!decision.isEligible()) {
            return new CardIdentityResult(raw.node, Confidence.PROTECTED_BY_POLICY, raw.source,
                    raw.pkg, raw.matchedLabel, "PROTECTED:" + decision.disposition.name(), false, cardCount);
        }

        // 4. Multi-card same package without distinct task token -> conservatively mark non-eligible for blind bulk removal
        if (cardCount > 1) {
            return new CardIdentityResult(raw.node, Confidence.AMBIGUOUS_DUPLICATE_LABEL, raw.source,
                    raw.pkg, raw.matchedLabel, "MULTI_TASK_SAME_PACKAGE_CONSERVATIVE_SKIP", false, cardCount);
        }

        // 5. Targeted manual trial filter (if explicit targets specified, ONLY those targets may be executed)
        if (!ctx.explicitTargetPackages.isEmpty() && !ctx.explicitTargetPackages.contains(raw.pkg)) {
            return new CardIdentityResult(raw.node, Confidence.NOT_IN_EXPLICIT_TARGETS, raw.source,
                    raw.pkg, raw.matchedLabel, "NOT_SELECTED_FOR_TRIAL", false, cardCount);
        }

        return new CardIdentityResult(raw.node, Confidence.HIGH_UNIQUE_LABEL, raw.source,
                raw.pkg, raw.matchedLabel, "ELIGIBLE", true, cardCount);
    }

    /**
     * Convenience helper building a policy decision map keyed by package name.
     */
    public static Map<String, BackgroundCleanupPolicy.CleanupDecision> indexDecisions(
            List<BackgroundCleanupPolicy.CleanupDecision> decisions) {
        Map<String, BackgroundCleanupPolicy.CleanupDecision> map = new LinkedHashMap<>();
        if (decisions != null) {
            for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
                if (d != null && d.packageName != null && !d.packageName.isEmpty()) {
                    map.put(d.packageName, d);
                }
            }
        }
        return map;
    }
}
