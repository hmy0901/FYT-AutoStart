package com.fyt.autostart;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.pm.PackageInfoCompat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strictly read-only FYT/SYU ROM & OEM package environment inspector.
 *
 * <p>Uses ONLY public Android APIs (Build + PackageManager). Never uses hidden API reflection,
 * never invokes unverified OEM broadcasts/intents, and never trusts a user-installed package just
 * because its name contains "fyt" or "syu".</p>
 */
public final class FytOemEnvironmentInspector {

    public enum FytRomStatus {
        NOT_FYT_DEVICE,
        UNKNOWN_FYT_ROM,
        OEM_INTERFACE_NOT_VERIFIED,
        OEM_SCOPE_UNSAFE,
        SELF_PRESERVATION_UNVERIFIED,
        VERIFIED_OEM_SAFE
    }

    public static final class OemPackageRecord {
        public final String packageName;
        public final String versionName;
        public final long versionCode;
        public final boolean isSystemApp;
        public final boolean isPersistent;

        public OemPackageRecord(String packageName,
                                String versionName,
                                long versionCode,
                                boolean isSystemApp,
                                boolean isPersistent) {
            this.packageName = packageName == null ? "" : packageName;
            this.versionName = versionName == null ? "" : versionName;
            this.versionCode = versionCode;
            this.isSystemApp = isSystemApp;
            this.isPersistent = isPersistent;
        }
    }

    public static final class DeviceSignals {
        public final int apiLevel;
        public final String manufacturer;
        public final String brand;
        public final String model;
        public final String device;
        public final String board;
        public final String product;
        public final String hardware;
        public final String sanitizedFingerprint;
        public final boolean hasAutomotiveFeature;
        public final boolean hasSystemSyuMs;
        public final List<OemPackageRecord> detectedOemPackages;
        public final List<String> homeLauncherPackages;

        public DeviceSignals(int apiLevel,
                             String manufacturer,
                             String brand,
                             String model,
                             String device,
                             String board,
                             String product,
                             String hardware,
                             String sanitizedFingerprint,
                             boolean hasAutomotiveFeature,
                             boolean hasSystemSyuMs,
                             List<OemPackageRecord> detectedOemPackages,
                             List<String> homeLauncherPackages) {
            this.apiLevel = apiLevel;
            this.manufacturer = safeStr(manufacturer);
            this.brand = safeStr(brand);
            this.model = safeStr(model);
            this.device = safeStr(device);
            this.board = safeStr(board);
            this.product = safeStr(product);
            this.hardware = safeStr(hardware);
            this.sanitizedFingerprint = sanitizeBuildFingerprint(sanitizedFingerprint);
            this.hasAutomotiveFeature = hasAutomotiveFeature;
            this.hasSystemSyuMs = hasSystemSyuMs;
            this.detectedOemPackages = detectedOemPackages == null
                    ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(detectedOemPackages));
            this.homeLauncherPackages = homeLauncherPackages == null
                    ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(homeLauncherPackages));
        }
    }

    public static final class FytOemAssessment {
        public final FytRomStatus status;
        public final boolean isFytHeadUnitDetected;
        public final String badgeText;
        public final String explanation;
        public final String romSummary;

        public FytOemAssessment(FytRomStatus status,
                                boolean isFytHeadUnitDetected,
                                String badgeText,
                                String explanation,
                                String romSummary) {
            this.status = status;
            this.isFytHeadUnitDetected = isFytHeadUnitDetected;
            this.badgeText = safeStr(badgeText);
            this.explanation = safeStr(explanation);
            this.romSummary = safeStr(romSummary);
        }
    }

    private static final List<String> OBSERVED_OEM_PREFIXES = Arrays.asList(
            "com.syu.",
            "com.fyt.",
            "com.sprd.",
            "com.unisoc.",
            "com.android.launcher66"
    );

    private static final Set<String> OBSERVED_OEM_EXACT = new LinkedHashSet<>(Arrays.asList(
            "com.android.systemui",
            "com.android.launcher3",
            "com.android.launcher66",
            "com.syu.ms",
            "com.syu.car",
            "com.syu.carui",
            "com.syu.canbus",
            "com.syu.carlauncher",
            "com.fyt.launcher"
    ));

    private static final Pattern LONG_HEX_OR_SERIAL =
            Pattern.compile("(?i)\\b([0-9a-f]{2}(:[0-9a-f]{2}){5}|[0-9a-f]{12,})\\b");

    private FytOemEnvironmentInspector() {}

    /**
     * Pure-Java fingerprint sanitizer: preserves ROM identification fields while redacting
     * MAC-like or long hex unique identifiers if any vendor embeds them.
     */
    public static String sanitizeBuildFingerprint(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "unknown";
        }
        String trimmed = raw.trim().replace('\n', ' ').replace('\r', ' ');
        String redacted = LONG_HEX_OR_SERIAL.matcher(trimmed).replaceAll("<redacted_id>");
        if (redacted.length() > 160) {
            redacted = redacted.substring(0, 160);
        }
        return redacted;
    }

    /**
     * Pure-Java evaluation of FYT OEM cleanup readiness.
     *
     * <p>Security invariant: NEVER trusts non-system packages just because their name contains
     * "fyt" or "syu", and NEVER marks an unverified ROM as ready/safe without verified OEM
     * interface evidence.</p>
     */
    public static FytOemAssessment evaluate(DeviceSignals signals) {
        if (signals == null) {
            return new FytOemAssessment(
                    FytRomStatus.NOT_FYT_DEVICE,
                    false,
                    "非 FYT 裝置",
                    "無法取得裝置環境資訊。",
                    "unknown");
        }

        boolean hasSystemFytPackage = signals.hasSystemSyuMs;
        if (!hasSystemFytPackage) {
            for (OemPackageRecord rec : signals.detectedOemPackages) {
                if (!rec.isSystemApp) continue;
                String lower = rec.packageName.toLowerCase(Locale.US);
                if (lower.startsWith("com.syu.") || lower.startsWith("com.fyt.")
                        || "com.android.launcher66".equals(lower)) {
                    hasSystemFytPackage = true;
                    break;
                }
            }
        }

        String boardHardware = (signals.board + " " + signals.hardware + " " + signals.product
                + " " + signals.model + " " + signals.device).toLowerCase(Locale.US);
        boolean mentionsUisOrFytSoc = boardHardware.contains("uis7862")
                || boardHardware.contains("ums512")
                || boardHardware.contains("sp9853")
                || boardHardware.contains("fyt")
                || boardHardware.contains("l6315");

        String romSummary = signals.brand + "/" + signals.model
                + " (API " + signals.apiLevel + ", hw=" + signals.hardware + ")";

        if (!hasSystemFytPackage && !mentionsUisOrFytSoc) {
            return new FytOemAssessment(
                    FytRomStatus.NOT_FYT_DEVICE,
                    false,
                    "非 FYT 車機",
                    "此裝置未偵測到系統級 FYT/SYU 原廠元件（不因一般安裝套件含 fyt/syu 字樣就視為原廠）。",
                    romSummary);
        }

        if (hasSystemFytPackage) {
            // Known real-vehicle ROM evidence (SPRD ums512_1h10 + com.syu.ms):
            // OEM Recents "Clear All" terminated FYT-AutoStart itself (PID changed) and no verified
            // safe third-party OEM API exists yet -> mark SELF_PRESERVATION_UNVERIFIED explicitly.
            boolean isObservedUms512Rom = boardHardware.contains("ums512_1h10")
                    || signals.sanitizedFingerprint.toLowerCase(Locale.US).contains("ums512_1h10");
            if (isObservedUms512Rom) {
                return new FytOemAssessment(
                        FytRomStatus.SELF_PRESERVATION_UNVERIFIED,
                        true,
                        "原廠全清不保自身（待驗證逐卡）",
                        "實車已證實此 UMS512/FYT ROM 原廠「全部清除」會同時終止 FYT-AutoStart 自身且無已驗證之第三方背景介面；"
                                + "為確保安全已封鎖原廠自動全清，請改以「最近任務逐卡無障礙（停車手動）」或於診斷頁掃描最近任務結構。",
                        romSummary);
            }
            return new FytOemAssessment(
                    FytRomStatus.OEM_INTERFACE_NOT_VERIFIED,
                    true,
                    "待實車診斷（未驗證）",
                    "已偵測到系統級 FYT/SYU 車機環境，但此 ROM 原廠一鍵清理之合法第三方介面、權限等級與保護範圍尚未驗證；"
                            + "為確保車機安全暫不啟用，請先執行「FYT 原廠清理診斷」。",
                    romSummary);
        }

        return new FytOemAssessment(
                FytRomStatus.UNKNOWN_FYT_ROM,
                true,
                "未知 FYT ROM",
                "偵測到疑似 FYT/UIS7862 硬體特徵，但未確認系統級 com.syu.* 服務與原廠清理元件；"
                        + "請先執行「FYT 原廠清理診斷」確認實際 ROM 資訊。",
                romSummary);
    }

    /**
     * Collects live read-only device signals using strictly public Android SDK APIs.
     */
    public static DeviceSignals inspectDevice(Context context) {
        boolean hasAuto = false;
        boolean hasSystemSyuMs = false;
        List<OemPackageRecord> oemRecords = new ArrayList<>();
        List<String> homes = new ArrayList<>();

        if (context != null) {
            try {
                PackageManager pm = context.getPackageManager();
                if (pm != null) {
                    hasAuto = pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE);
                    Set<String> homeSet = BackgroundCleanupPolicy.queryHomeLauncherPackages(pm);
                    homes.addAll(homeSet);

                    List<ApplicationInfo> apps = pm.getInstalledApplications(0);
                    if (apps != null) {
                        for (ApplicationInfo ai : apps) {
                            if (ai == null || ai.packageName == null) continue;
                            String pkg = ai.packageName;
                            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                                    || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                            boolean isPersistent = (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;

                            if ("com.syu.ms".equals(pkg) && isSystem) {
                                hasSystemSyuMs = true;
                            }

                            if (shouldRecordOemPackage(pkg, homeSet)) {
                                String verName = "";
                                long verCode = 0L;
                                try {
                                    PackageInfo pi = pm.getPackageInfo(pkg, 0);
                                    if (pi != null) {
                                        verName = pi.versionName == null ? "" : pi.versionName;
                                        verCode = PackageInfoCompat.getLongVersionCode(pi);
                                    }
                                } catch (Exception ignored) {
                                }
                                oemRecords.add(new OemPackageRecord(pkg, verName, verCode, isSystem, isPersistent));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        Collections.sort(homes);
        Collections.sort(oemRecords, (a, b) -> a.packageName.compareTo(b.packageName));

        return new DeviceSignals(
                Build.VERSION.SDK_INT,
                Build.MANUFACTURER,
                Build.BRAND,
                Build.MODEL,
                Build.DEVICE,
                Build.BOARD,
                Build.PRODUCT,
                Build.HARDWARE,
                Build.FINGERPRINT,
                hasAuto,
                hasSystemSyuMs,
                oemRecords,
                homes);
    }

    private static boolean shouldRecordOemPackage(String pkg, Set<String> homeSet) {
        if (pkg == null) return false;
        String lower = pkg.toLowerCase(Locale.US);
        if (OBSERVED_OEM_EXACT.contains(lower)) return true;
        if (homeSet != null && homeSet.contains(pkg)) return true;
        for (String prefix : OBSERVED_OEM_PREFIXES) {
            if (lower.startsWith(prefix)) return true;
        }
        return false;
    }

    private static String safeStr(String s) {
        return s == null ? "" : s.trim();
    }
}
