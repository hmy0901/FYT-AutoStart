package com.fyt.autostart;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class GitHubUpdateManager {
    private static final String TAG = "GitHubUpdateManager";
    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/hmy0901/FYT-AutoStart/releases";

    private static final Pattern SEMVER_PATTERN =
            Pattern.compile("^\\d+(\\.\\d+){1,3}(-[0-9A-Za-z]+(\\.[0-9A-Za-z]+)*)?$");

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    public static class ReleaseInfo {
        public final String tagName;
        public final String versionName;
        public final boolean isPrerelease;
        public final String releaseNotes;
        public final String apkDownloadUrl;
        public final String apkFileName;

        public ReleaseInfo(String tagName, String versionName, boolean isPrerelease,
                           String releaseNotes, String apkDownloadUrl, String apkFileName) {
            this.tagName = tagName;
            this.versionName = versionName;
            this.isPrerelease = isPrerelease;
            this.releaseNotes = releaseNotes;
            this.apkDownloadUrl = apkDownloadUrl;
            this.apkFileName = apkFileName;
        }
    }

    public static class ApkVerificationResult {
        public final boolean valid;
        public final String reason;

        public ApkVerificationResult(boolean valid, String reason) {
            this.valid = valid;
            this.reason = reason;
        }
    }

    public interface UpdateCheckCallback {
        void onUpdateAvailable(ReleaseInfo release);
        void onUpToDate(String currentVersion);
        void onError(String message);
    }

    private GitHubUpdateManager() {}

    public static void checkForUpdates(Context context, boolean includeBeta, UpdateCheckCallback callback) {
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(RELEASES_API_URL);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "FYT-AutoStart/" + BuildConfig.VERSION_NAME);

                int code = conn.getResponseCode();
                if (code != 200) {
                    mainHandler.post(() -> callback.onError("GitHub API 回應錯誤 (" + code + ")"));
                    return;
                }

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                reader.close();

                ReleaseInfo candidate = selectBestRelease(
                        sb.toString(), BuildConfig.VERSION_NAME, includeBeta);

                if (candidate != null) {
                    mainHandler.post(() -> callback.onUpdateAvailable(candidate));
                } else {
                    mainHandler.post(() -> callback.onUpToDate(BuildConfig.VERSION_NAME));
                }
            } catch (Exception e) {
                Log.e(TAG, "Update check failed", e);
                mainHandler.post(() -> callback.onError("檢查更新失敗：" + e.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    /**
     * Pure-Java release selector for GitHub Releases API JSON.
     * - Skips drafts, invalid version tags, and releases without a valid signed release APK asset.
     * - When {@code includeBeta} is false, skips both GitHub {@code prerelease == true} and
     *   prerelease semver tags (e.g. {@code -beta.1}).
     * - Never recommends an older or equal version (turning Beta off never forces downgrade).
     */
    public static ReleaseInfo selectBestRelease(String releasesJson, String currentRawVersion,
                                                boolean includeBeta) throws JSONException {
        JSONArray releases = new JSONArray(releasesJson);
        String currentVer = normalizeVersion(currentRawVersion);
        ReleaseInfo bestCandidate = null;

        for (int i = 0; i < releases.length(); i++) {
            JSONObject rel = releases.optJSONObject(i);
            if (rel == null) continue;
            if (rel.optBoolean("draft", false)) continue;

            String tag = rel.optString("tag_name", "");
            String normalized = normalizeVersion(tag);
            if (!isValidSemVer(normalized)) continue;

            // Never auto-push diagnostic-only releases to Stable or general Beta OTA channels
            if (isDiagnosticOnlyVersion(normalized)) continue;

            boolean isPrerelease = rel.optBoolean("prerelease", false) || isPrereleaseVersion(normalized);
            if (isPrerelease && !includeBeta) continue;

            JSONArray assets = rel.optJSONArray("assets");
            String[] selectedApk = selectBestApkAsset(assets);
            if (selectedApk == null) continue;

            if (bestCandidate == null || compareVersions(normalized, bestCandidate.versionName) > 0) {
                bestCandidate = new ReleaseInfo(
                        tag,
                        normalized,
                        isPrerelease,
                        rel.optString("body", ""),
                        selectedApk[0],
                        selectedApk[1]
                );
            }
        }

        if (bestCandidate != null && isValidSemVer(currentVer)
                && compareVersions(bestCandidate.versionName, currentVer) > 0) {
            return bestCandidate;
        }
        return null;
    }

    /**
     * Selects a valid APK release asset from GitHub release assets, rejecting unsigned/debug
     * and non-HTTPS assets, and preferring standard {@code FYT-AutoStart*.apk} naming.
     *
     * @return {@code [downloadUrl, fileName]} or {@code null} if no suitable asset exists.
     */
    static String[] selectBestApkAsset(JSONArray assets) {
        if (assets == null) return null;
        String fallbackUrl = null;
        String fallbackName = null;

        for (int j = 0; j < assets.length(); j++) {
            JSONObject asset = assets.optJSONObject(j);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim();
            String url = asset.optString("browser_download_url", "").trim();
            String lower = name.toLowerCase(Locale.US);

            if (!lower.endsWith(".apk")) continue;
            if (!url.toLowerCase(Locale.US).startsWith("https://")) continue;
            // Reject unsigned, debug, or diagnostic-only artifacts from OTA release selection
            if (lower.contains("unsigned")
                    || lower.contains("-debug")
                    || lower.contains("_debug")
                    || lower.contains(".diag.")
                    || lower.contains("-diag")
                    || lower.contains("_diag")
                    || lower.contains("local-candidate")) {
                continue;
            }

            if (lower.startsWith("fyt-autostart")) {
                return new String[]{url, name};
            }
            if (fallbackUrl == null) {
                fallbackUrl = url;
                fallbackName = name;
            }
        }

        if (fallbackUrl != null) {
            return new String[]{fallbackUrl, fallbackName};
        }
        return null;
    }

    public static void downloadAndInstall(Context context, ReleaseInfo release) {
        final Context appCtx = context.getApplicationContext();
        try {
            DownloadManager dm = (DownloadManager) appCtx.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                Toast.makeText(appCtx, "無法存取系統下載管理員", Toast.LENGTH_SHORT).show();
                return;
            }

            String fileName = release.apkFileName.isEmpty()
                    ? "FYT-AutoStart-" + release.tagName + ".apk"
                    : release.apkFileName;

            File targetDir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (targetDir != null) {
                File oldFile = new File(targetDir, fileName);
                if (oldFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    oldFile.delete();
                }
            }

            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(release.apkDownloadUrl));
            request.setTitle("FYT 開機序列啟動 " + release.tagName);
            request.setDescription("正在下載更新安裝檔...");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(appCtx, Environment.DIRECTORY_DOWNLOADS, fileName);

            final long downloadId = dm.enqueue(request);
            Toast.makeText(appCtx, "開始下載更新：" + fileName, Toast.LENGTH_SHORT).show();

            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                    if (id != downloadId) return;
                    try {
                        appCtx.unregisterReceiver(this);
                    } catch (Exception ignored) {
                    }
                    installDownloadedApk(appCtx, dm, downloadId, fileName);
                }
            };

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver,
                        new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                        Context.RECEIVER_EXPORTED);
            } else {
                appCtx.registerReceiver(receiver,
                        new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            }
        } catch (Exception e) {
            Log.e(TAG, "Download failed", e);
            Toast.makeText(appCtx, "下載更新失敗：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static void installDownloadedApk(Context appCtx, DownloadManager dm,
                                             long downloadId, String fileName) {
        try {
            DownloadManager.Query query = new DownloadManager.Query().setFilterById(downloadId);
            boolean downloadSucceeded = false;
            try (Cursor cursor = dm.query(query)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    downloadSucceeded = (statusIdx >= 0
                            && cursor.getInt(statusIdx) == DownloadManager.STATUS_SUCCESSFUL);
                }
            }
            if (!downloadSucceeded) {
                Toast.makeText(appCtx, "更新檔下載未成功", Toast.LENGTH_SHORT).show();
                return;
            }

            File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            File apkFile = new File(dir, fileName);
            if (!apkFile.exists()) {
                Toast.makeText(appCtx, "找不到已下載的 APK 檔案", Toast.LENGTH_SHORT).show();
                return;
            }

            ApkVerificationResult verification = verifyDownloadedApkFile(appCtx, apkFile);
            if (!verification.valid) {
                Log.w(TAG, "Rejected downloaded APK (" + fileName + "): " + verification.reason);
                //noinspection ResultOfMethodCallIgnored
                apkFile.delete();
                Toast.makeText(appCtx, "已拒絕安裝不相容更新檔：" + verification.reason, Toast.LENGTH_LONG).show();
                return;
            }

            Uri contentUri = FileProvider.getUriForFile(
                    appCtx, appCtx.getPackageName() + ".fileprovider", apkFile);

            Intent installIntent = new Intent(Intent.ACTION_VIEW);
            installIntent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            appCtx.startActivity(installIntent);
        } catch (Exception e) {
            Log.e(TAG, "Install failed", e);
            Toast.makeText(appCtx, "喚起安裝程式失敗：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Verifies downloaded APK package name, version progression, and signing certificate
     * compatibility against the currently installed app before invoking the Android installer.
     */
    private static ApkVerificationResult verifyDownloadedApkFile(Context appCtx, File apkFile) {
        try {
            PackageManager pm = appCtx.getPackageManager();
            PackageInfo apkInfo = getPackageArchiveInfoWithSignatures(pm, apkFile.getAbsolutePath());
            if (apkInfo == null) {
                return new ApkVerificationResult(false, "APK 損毀或無法解析");
            }

            PackageInfo installedInfo = getInstalledPackageInfoWithSignatures(pm, appCtx.getPackageName());
            if (installedInfo == null) {
                return new ApkVerificationResult(false, "無法取得目前已安裝套件簽章資訊");
            }

            long apkVersionCode = PackageInfoCompat.getLongVersionCode(apkInfo);
            long currentVersionCode = PackageInfoCompat.getLongVersionCode(installedInfo);
            Set<String> apkCerts = extractCertSha256Digests(apkInfo);
            Set<String> installedCerts = extractCertSha256Digests(installedInfo);

            return verifyApkMetadata(
                    appCtx.getPackageName(),
                    currentVersionCode,
                    BuildConfig.VERSION_NAME,
                    installedCerts,
                    apkInfo.packageName,
                    apkVersionCode,
                    apkInfo.versionName,
                    apkCerts);
        } catch (Exception e) {
            Log.e(TAG, "APK verification exception", e);
            return new ApkVerificationResult(false, "驗證過程發生例外：" + e.getClass().getSimpleName());
        }
    }

    /**
     * Pure-Java APK metadata & signature compatibility verifier.
     */
    public static ApkVerificationResult verifyApkMetadata(
            String expectedPackageName,
            long currentVersionCode,
            String currentVersionName,
            Set<String> installedCertSha256,
            String apkPackageName,
            long apkVersionCode,
            String apkVersionName,
            Set<String> apkCertSha256) {

        if (apkPackageName == null || !apkPackageName.equals(expectedPackageName)) {
            return new ApkVerificationResult(false, "套件名稱不符 (" + apkPackageName + ")");
        }

        if (apkVersionCode <= currentVersionCode) {
            return new ApkVerificationResult(false,
                    "版本號未高於目前版本 (" + apkVersionCode + " <= " + currentVersionCode + ")");
        }

        String normApkVer = normalizeVersion(apkVersionName);
        String normCurVer = normalizeVersion(currentVersionName);
        if (!isValidSemVer(normApkVer) || (isValidSemVer(normCurVer)
                && compareVersions(normApkVer, normCurVer) <= 0)) {
            return new ApkVerificationResult(false,
                    "版本名稱未高於目前版本 (" + apkVersionName + " <= " + currentVersionName + ")");
        }

        if (apkCertSha256 == null || apkCertSha256.isEmpty()) {
            return new ApkVerificationResult(false, "APK 未包含有效簽章憑證");
        }
        if (installedCertSha256 == null || installedCertSha256.isEmpty()) {
            return new ApkVerificationResult(false, "無法比對目前安裝版本的簽章憑證");
        }

        boolean certMatches = false;
        for (String cert : apkCertSha256) {
            if (installedCertSha256.contains(cert)) {
                certMatches = true;
                break;
            }
        }
        if (!certMatches) {
            return new ApkVerificationResult(false, "簽章憑證與目前安裝版本不相容");
        }

        return new ApkVerificationResult(true, "verified");
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo getPackageArchiveInfoWithSignatures(PackageManager pm, String apkPath) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageInfo info = pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES);
            if (info != null && info.signingInfo != null) {
                return info;
            }
        }
        return pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES);
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo getInstalledPackageInfoWithSignatures(PackageManager pm, String pkg)
            throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            if (info != null && info.signingInfo != null) {
                return info;
            }
        }
        return pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
    }

    @SuppressWarnings("deprecation")
    private static Set<String> extractCertSha256Digests(PackageInfo info) {
        if (info == null) return Collections.emptySet();
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo != null) {
            SigningInfo si = info.signingInfo;
            sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
        }
        if ((sigs == null || sigs.length == 0) && info.signatures != null) {
            sigs = info.signatures;
        }
        if (sigs == null || sigs.length == 0) {
            return Collections.emptySet();
        }
        Set<String> digests = new HashSet<>();
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Signature sig : sigs) {
                if (sig == null) continue;
                byte[] hash = md.digest(sig.toByteArray());
                StringBuilder hex = new StringBuilder();
                for (byte b : hash) {
                    hex.append(String.format(Locale.US, "%02X", b));
                }
                digests.add(hex.toString());
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to hash signing certificate", e);
        }
        return digests;
    }

    public static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int plusIdx = s.indexOf('+');
        if (plusIdx >= 0) {
            s = s.substring(0, plusIdx);
        }
        // Strip local debug build suffix if comparing debug builds
        if (s.endsWith("-debug")) {
            s = s.substring(0, s.length() - "-debug".length());
        }
        return s.trim();
    }

    public static boolean isValidSemVer(String normalized) {
        return normalized != null && SEMVER_PATTERN.matcher(normalized).matches();
    }

    public static boolean isPrereleaseVersion(String normalized) {
        return normalized != null && normalized.contains("-");
    }

    /**
     * Identifies diagnostic-only prerelease tags (e.g. {@code 1.3.0-beta.2.diag.1}, {@code 1.3.0-diag.1})
     * so neither Stable nor general Beta OTA channels auto-push manual diagnostic builds.
     */
    public static boolean isDiagnosticOnlyVersion(String normalized) {
        if (normalized == null) return false;
        int dash = normalized.indexOf('-');
        if (dash < 0 || dash >= normalized.length() - 1) return false;
        String pre = normalized.substring(dash + 1).toLowerCase(Locale.US);
        String[] identifiers = pre.split("\\.");
        for (String id : identifiers) {
            if ("diag".equals(id) || "diagnostic".equals(id) || id.startsWith("diag")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Semantic version compare (SemVer 2.0.0 compliant):
     * 1.3.0 > 1.3.0-beta.10 > 1.3.0-beta.2 > 1.3.0-beta.1 > 1.2.3
     */
    public static int compareVersions(String v1, String v2) {
        String norm1 = normalizeVersion(v1);
        String norm2 = normalizeVersion(v2);

        String[] parts1 = norm1.split("-", 2);
        String[] parts2 = norm2.split("-", 2);

        String[] nums1 = parts1[0].split("\\.");
        String[] nums2 = parts2[0].split("\\.");
        int maxLen = Math.max(nums1.length, nums2.length);
        for (int i = 0; i < maxLen; i++) {
            int n1 = i < nums1.length ? parseIntSafe(nums1[i]) : 0;
            int n2 = i < nums2.length ? parseIntSafe(nums2[i]) : 0;
            if (n1 != n2) return Integer.compare(n1, n2);
        }

        boolean hasPre1 = parts1.length > 1 && !parts1[1].isEmpty();
        boolean hasPre2 = parts2.length > 1 && !parts2[1].isEmpty();
        if (!hasPre1 && !hasPre2) return 0;
        if (!hasPre1) return 1;  // stable > prerelease
        if (!hasPre2) return -1;

        String[] pre1 = parts1[1].split("\\.");
        String[] pre2 = parts2[1].split("\\.");
        int preLen = Math.max(pre1.length, pre2.length);
        for (int i = 0; i < preLen; i++) {
            if (i >= pre1.length) return -1;
            if (i >= pre2.length) return 1;
            String s1 = pre1[i];
            String s2 = pre2[i];
            boolean isNum1 = s1.matches("\\d+");
            boolean isNum2 = s2.matches("\\d+");
            if (isNum1 && isNum2) {
                int cmp = Integer.compare(parseIntSafe(s1), parseIntSafe(s2));
                if (cmp != 0) return cmp;
            } else if (isNum1 != isNum2) {
                // Per SemVer 2.0.0: numeric identifiers always have lower precedence than non-numeric
                return isNum1 ? -1 : 1;
            } else {
                int cmp = s1.compareToIgnoreCase(s2);
                if (cmp != 0) return cmp;
            }
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }
}
