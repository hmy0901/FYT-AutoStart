package com.fyt.autostart;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hardened GitHub Releases OTA updater:
 * - Supports Stable & Beta channel routing with strict SemVer 2.0.0 comparison and diagnostic-build exclusion.
 * - Uses controlled in-app HTTPS downloading into FileProvider-backed private cache (avoiding fragile
 *   OEM DownloadManager/BroadcastReceiver failures on Android 10 head units).
 * - Verifies optional SHA-256 checksum, package name, versionCode progression, versionName consistency,
 *   and signing certificate match on a background thread before invoking the system installer.
 */
public final class GitHubUpdateManager {
    private static final String TAG = "GitHubUpdateManager";
    public static final String RELEASES_API_URL =
            "https://api.github.com/repos/hmy0901/FYT-AutoStart/releases?per_page=100";

    private static final int MAX_API_PAGES = 3;
    private static final int MAX_HTTPS_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final long MAX_APK_BYTES = 100L * 1024L * 1024L;

    private static final Pattern SEMVER_PATTERN =
            Pattern.compile("^\\d+(\\.\\d+){1,3}(-[0-9A-Za-z]+(\\.[0-9A-Za-z]+)*)?$");
    private static final Pattern LINK_NEXT_PATTERN =
            Pattern.compile("<([^>]+)>\\s*;\\s*rel=\"next\"");
    private static final Pattern SHA256_HEX_PATTERN =
            Pattern.compile("\\b([0-9a-fA-F]{64})\\b");

    private static final ExecutorService checkExecutor = Executors.newSingleThreadExecutor();
    private static final ExecutorService downloadExecutor = Executors.newSingleThreadExecutor();
    private static final AtomicLong activeCheckToken = new AtomicLong(0L);
    private static final AtomicBoolean downloadInFlight = new AtomicBoolean(false);

    public enum CheckStatus {
        UPDATE_AVAILABLE,
        UP_TO_DATE,
        RATE_LIMITED,
        NETWORK_ERROR,
        SERVER_ERROR,
        HTTP_ERROR,
        PARSE_ERROR
    }

    public static final class ReleaseInfo {
        public final String tagName;
        public final String versionName;
        public final boolean isPrerelease;
        public final String releaseNotes;
        public final String apkDownloadUrl;
        public final String apkFileName;
        public final String sha256DownloadUrl;
        public final long apkSizeBytes;

        public ReleaseInfo(String tagName, String versionName, boolean isPrerelease,
                           String releaseNotes, String apkDownloadUrl, String apkFileName) {
            this(tagName, versionName, isPrerelease, releaseNotes, apkDownloadUrl, apkFileName, "", -1L);
        }

        public ReleaseInfo(String tagName, String versionName, boolean isPrerelease,
                           String releaseNotes, String apkDownloadUrl, String apkFileName,
                           String sha256DownloadUrl, long apkSizeBytes) {
            this.tagName = tagName == null ? "" : tagName;
            this.versionName = versionName == null ? "" : versionName;
            this.isPrerelease = isPrerelease;
            this.releaseNotes = releaseNotes == null ? "" : releaseNotes;
            this.apkDownloadUrl = apkDownloadUrl == null ? "" : apkDownloadUrl;
            this.apkFileName = apkFileName == null ? "" : apkFileName;
            this.sha256DownloadUrl = sha256DownloadUrl == null ? "" : sha256DownloadUrl;
            this.apkSizeBytes = apkSizeBytes;
        }
    }

    public static final class HttpPageResponse {
        public final int statusCode;
        public final String body;
        public final String linkHeader;
        public final String rateLimitRemaining;

        public HttpPageResponse(int statusCode, String body, String linkHeader, String rateLimitRemaining) {
            this.statusCode = statusCode;
            this.body = body == null ? "" : body;
            this.linkHeader = linkHeader == null ? "" : linkHeader;
            this.rateLimitRemaining = rateLimitRemaining == null ? "" : rateLimitRemaining;
        }
    }

    public interface ApiPageFetcher {
        HttpPageResponse fetchPage(String url) throws IOException;
    }

    public static final class CheckOutcome {
        public final CheckStatus status;
        public final ReleaseInfo release;
        public final String currentVersion;
        public final int httpCode;
        public final String message;

        public CheckOutcome(CheckStatus status, ReleaseInfo release, String currentVersion,
                            int httpCode, String message) {
            this.status = status;
            this.release = release;
            this.currentVersion = currentVersion == null ? "" : currentVersion;
            this.httpCode = httpCode;
            this.message = message == null ? "" : message;
        }
    }

    public static final class ApkVerificationResult {
        public final boolean valid;
        public final String reason;

        public ApkVerificationResult(boolean valid, String reason) {
            this.valid = valid;
            this.reason = reason == null ? "" : reason;
        }
    }

    public static final class DownloadOutcome {
        public final boolean success;
        public final File apkFile;
        public final String actualSha256;
        public final String errorReason;

        public DownloadOutcome(boolean success, File apkFile, String actualSha256, String errorReason) {
            this.success = success;
            this.apkFile = apkFile;
            this.actualSha256 = actualSha256 == null ? "" : actualSha256;
            this.errorReason = errorReason == null ? "" : errorReason;
        }
    }

    public interface UpdateCheckCallback {
        void onUpdateAvailable(ReleaseInfo release);
        void onUpToDate(String currentVersion);
        void onError(String message);
    }

    public interface DownloadProgressCallback {
        void onDownloadStarted(String fileName);
        void onDownloadProgress(long bytesRead, long totalBytes);
        void onVerifying(String fileName);
        void onInstallLaunched(File apkFile);
        void onInstallPermissionRequired(File verifiedApkFile);
        void onFailed(String reason);
    }

    private GitHubUpdateManager() {}

    /**
     * Invalidates any in-flight update checks (e.g., when the user toggles the Beta channel switch)
     * so stale responses cannot overwrite fresh UI state.
     */
    public static long invalidatePendingChecks() {
        return activeCheckToken.incrementAndGet();
    }

    public static boolean isDownloadInProgress() {
        return downloadInFlight.get();
    }

    public static long checkForUpdates(Context context, boolean includeBeta, UpdateCheckCallback callback) {
        final Context appCtx = context.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final long token = activeCheckToken.incrementAndGet();

        checkExecutor.execute(() -> {
            CheckOutcome outcome = executePaginatedCheck(
                    RELEASES_API_URL,
                    BuildConfig.VERSION_NAME,
                    includeBeta,
                    url -> performHttpGet(url, "FYT-AutoStart/" + BuildConfig.VERSION_NAME));

            String channel = includeBeta ? "beta+stable" : "stable";
            String diagSummary = String.format(Locale.US,
                    "channel=%s status=%s http=%d current=%s candidate=%s",
                    channel,
                    outcome.status.name(),
                    outcome.httpCode,
                    BuildConfig.VERSION_NAME,
                    outcome.release != null ? outcome.release.tagName : "<none>");
            PrefsManager.saveLastOtaDiagnostic(appCtx, diagSummary);
            PrefsManager.appendDiagnosticLog(appCtx,
                    AppLaunchReliabilityHelper.formatDiagnosticLine(
                            System.currentTimeMillis(), "ota", "OTA_CHECK", "", 0,
                            outcome.status.name(), diagSummary));

            if (activeCheckToken.get() != token) {
                return;
            }
            mainHandler.post(() -> {
                if (activeCheckToken.get() != token) {
                    return;
                }
                if (outcome.status == CheckStatus.UPDATE_AVAILABLE && outcome.release != null) {
                    callback.onUpdateAvailable(outcome.release);
                } else if (outcome.status == CheckStatus.UP_TO_DATE) {
                    callback.onUpToDate(outcome.currentVersion);
                } else {
                    callback.onError(outcome.message);
                }
            });
        });
        return token;
    }

    /**
     * Pure-Java paginated release checker testable with mock {@link ApiPageFetcher}.
     */
    public static CheckOutcome executePaginatedCheck(
            String firstPageUrl,
            String currentRawVersion,
            boolean includeBeta,
            ApiPageFetcher fetcher) {
        JSONArray combined = new JSONArray();
        String nextUrl = firstPageUrl;
        int pagesFetched = 0;

        try {
            while (nextUrl != null && !nextUrl.isEmpty() && pagesFetched < MAX_API_PAGES) {
                HttpPageResponse resp = fetcher.fetchPage(nextUrl);
                pagesFetched++;

                if (resp.statusCode == 429
                        || (resp.statusCode == 403 && "0".equals(resp.rateLimitRemaining.trim()))) {
                    return new CheckOutcome(CheckStatus.RATE_LIMITED, null, currentRawVersion,
                            resp.statusCode, "GitHub API 暫時達到頻率上限 (HTTP " + resp.statusCode + ")，請稍後重試");
                }
                if (resp.statusCode == 403) {
                    return new CheckOutcome(CheckStatus.RATE_LIMITED, null, currentRawVersion,
                            resp.statusCode, "GitHub API 存取受限或限速 (HTTP 403)，請稍後重試");
                }
                if (resp.statusCode >= 500) {
                    return new CheckOutcome(CheckStatus.SERVER_ERROR, null, currentRawVersion,
                            resp.statusCode, "GitHub 伺服器暫時異常 (HTTP " + resp.statusCode + ")，請稍後重試");
                }
                if (resp.statusCode != 200) {
                    return new CheckOutcome(CheckStatus.HTTP_ERROR, null, currentRawVersion,
                            resp.statusCode, "GitHub API 回應異常 (HTTP " + resp.statusCode + ")");
                }

                String trimmed = resp.body.trim();
                if (trimmed.isEmpty()) {
                    return new CheckOutcome(CheckStatus.PARSE_ERROR, null, currentRawVersion,
                            resp.statusCode, "GitHub 回傳空白內容，無法判讀版本資訊");
                }
                JSONArray pageArray = new JSONArray(trimmed);
                for (int i = 0; i < pageArray.length(); i++) {
                    combined.put(pageArray.get(i));
                }

                String candidateNext = parseNextPageUrl(resp.linkHeader);
                if (candidateNext != null && isAllowedGitHubApiUrl(candidateNext)) {
                    nextUrl = candidateNext;
                } else {
                    nextUrl = null;
                }
            }

            ReleaseInfo best = selectBestRelease(combined.toString(), currentRawVersion, includeBeta);
            if (best != null) {
                return new CheckOutcome(CheckStatus.UPDATE_AVAILABLE, best, currentRawVersion,
                        200, "發現新版本 " + best.tagName);
            }
            return new CheckOutcome(CheckStatus.UP_TO_DATE, null, currentRawVersion,
                    200, "目前已是最新版本");
        } catch (SocketTimeoutException e) {
            return new CheckOutcome(CheckStatus.NETWORK_ERROR, null, currentRawVersion,
                    0, "連線 GitHub 逾時，請確認網路狀態後重試");
        } catch (UnknownHostException e) {
            return new CheckOutcome(CheckStatus.NETWORK_ERROR, null, currentRawVersion,
                    0, "無法連線至 GitHub（目前無網際網路或 DNS 解析失敗）");
        } catch (IOException e) {
            return new CheckOutcome(CheckStatus.NETWORK_ERROR, null, currentRawVersion,
                    0, "網路讀取失敗：" + e.getClass().getSimpleName());
        } catch (JSONException e) {
            return new CheckOutcome(CheckStatus.PARSE_ERROR, null, currentRawVersion,
                    200, "版本資料格式異常，無法解析 GitHub Releases 回應");
        }
    }

    private static HttpPageResponse performHttpGet(String urlStr, String userAgent) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IOException("Refusing non-HTTPS OTA API URL");
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setUseCaches(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", userAgent);

            int code = conn.getResponseCode();
            String link = conn.getHeaderField("Link");
            String remaining = conn.getHeaderField("X-RateLimit-Remaining");

            InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }
            }
            return new HttpPageResponse(code, sb.toString(), link, remaining);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static String parseNextPageUrl(String linkHeader) {
        if (linkHeader == null || linkHeader.trim().isEmpty()) return null;
        Matcher m = LINK_NEXT_PATTERN.matcher(linkHeader);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    public static boolean isAllowedGitHubApiUrl(String urlStr) {
        if (urlStr == null) return false;
        String lower = urlStr.trim().toLowerCase(Locale.US);
        return lower.startsWith("https://api.github.com/repos/hmy0901/fyt-autostart/releases");
    }

    /**
     * Pure-Java release selector for GitHub Releases API JSON.
     * - Skips drafts, invalid version tags, diagnostic-only builds, and releases without a valid signed APK asset.
     * - When {@code includeBeta} is false, skips both GitHub {@code prerelease == true} and prerelease semver tags.
     * - When {@code includeBeta} is true, selects the highest valid Stable or normal Beta/RC/Alpha version
     *   (Stable wins over same-base Beta; newer-base Beta wins over older Stable; diagnostic builds always skipped).
     * - Never recommends an older or equal version (turning Beta off never forces downgrade).
     * - Installed diagnostic versions (e.g. 1.3.0-beta.2.diag.3) still upgrade cleanly to Stable or newer normal Beta.
     */
    public static ReleaseInfo selectBestRelease(String releasesJson, String currentRawVersion,
                                                boolean includeBeta) throws JSONException {
        JSONArray releases = new JSONArray(releasesJson);
        String currentVer = normalizeVersion(currentRawVersion);
        if (!isValidSemVer(currentVer)) {
            return null;
        }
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
            SelectedAsset selectedApk = selectBestApkAssetDetailed(assets, normalized);
            if (selectedApk == null) continue;

            if (bestCandidate == null || compareVersions(normalized, bestCandidate.versionName) > 0) {
                bestCandidate = new ReleaseInfo(
                        tag,
                        normalized,
                        isPrerelease,
                        rel.optString("body", ""),
                        selectedApk.downloadUrl,
                        selectedApk.fileName,
                        selectedApk.sha256Url,
                        selectedApk.sizeBytes
                );
            }
        }

        if (bestCandidate != null && compareVersions(bestCandidate.versionName, currentVer) > 0) {
            return bestCandidate;
        }
        return null;
    }

    static final class SelectedAsset {
        final String downloadUrl;
        final String fileName;
        final String sha256Url;
        final long sizeBytes;

        SelectedAsset(String downloadUrl, String fileName, String sha256Url, long sizeBytes) {
            this.downloadUrl = downloadUrl;
            this.fileName = fileName;
            this.sha256Url = sha256Url;
            this.sizeBytes = sizeBytes;
        }
    }

    static String[] selectBestApkAsset(JSONArray assets) {
        SelectedAsset asset = selectBestApkAssetDetailed(assets, "");
        if (asset == null) return null;
        return new String[]{asset.downloadUrl, asset.fileName};
    }

    static SelectedAsset selectBestApkAssetDetailed(JSONArray assets, String expectedVersion) {
        if (assets == null) return null;
        String exactUrl = null;
        String exactName = null;
        long exactSize = -1L;

        String prefixUrl = null;
        String prefixName = null;
        long prefixSize = -1L;

        String expectedLower = expectedVersion == null ? "" : expectedVersion.toLowerCase(Locale.US);

        for (int j = 0; j < assets.length(); j++) {
            JSONObject asset = assets.optJSONObject(j);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim();
            String url = asset.optString("browser_download_url", "").trim();
            long size = asset.optLong("size", -1L);
            String lower = name.toLowerCase(Locale.US);

            if (!lower.endsWith(".apk")) continue;
            if (!url.toLowerCase(Locale.US).startsWith("https://")) continue;
            if (lower.contains("unsigned")
                    || lower.contains("-debug")
                    || lower.contains("_debug")
                    || lower.contains(".diag.")
                    || lower.contains("-diag")
                    || lower.contains("_diag")
                    || lower.contains("local-candidate")) {
                continue;
            }
            // Only accept official FYT-AutoStart APK assets (reject unrelated packages)
            if (!lower.startsWith("fyt-autostart")) {
                continue;
            }

            if (!expectedLower.isEmpty() && lower.equals("fyt-autostart-v" + expectedLower + ".apk")) {
                exactUrl = url;
                exactName = name;
                exactSize = size;
                break;
            }
            if (prefixUrl == null) {
                prefixUrl = url;
                prefixName = name;
                prefixSize = size;
            }
        }

        String chosenUrl = exactUrl != null ? exactUrl : prefixUrl;
        String chosenName = exactName != null ? exactName : prefixName;
        long chosenSize = exactUrl != null ? exactSize : prefixSize;
        if (chosenUrl == null || chosenName == null) {
            return null;
        }

        // Look for matching .sha256 sidecar asset in the same release
        String sha256Url = "";
        String expectedShaName = (chosenName + ".sha256").toLowerCase(Locale.US);
        for (int j = 0; j < assets.length(); j++) {
            JSONObject asset = assets.optJSONObject(j);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim().toLowerCase(Locale.US);
            String url = asset.optString("browser_download_url", "").trim();
            if (name.equals(expectedShaName) && url.toLowerCase(Locale.US).startsWith("https://")) {
                sha256Url = url;
                break;
            }
        }

        return new SelectedAsset(chosenUrl, chosenName, sha256Url, chosenSize);
    }

    /**
     * Parses a standard sha256sum sidecar file (e.g. {@code <64-hex>  FYT-AutoStart-v1.3.0.apk}).
     */
    public static String parseSha256FileContent(String content, String expectedFileName) {
        if (content == null || content.trim().isEmpty()) return "";
        String[] lines = content.split("\\r?\\n");
        String firstMatch = "";
        String expectedLower = expectedFileName == null ? "" : expectedFileName.trim().toLowerCase(Locale.US);
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            Matcher m = SHA256_HEX_PATTERN.matcher(trimmed);
            if (m.find()) {
                String hash = m.group(1).toLowerCase(Locale.US);
                if (firstMatch.isEmpty()) {
                    firstMatch = hash;
                }
                if (!expectedLower.isEmpty() && trimmed.toLowerCase(Locale.US).contains(expectedLower)) {
                    return hash;
                }
            }
        }
        return firstMatch;
    }

    public static void downloadAndInstall(Context context, ReleaseInfo release) {
        downloadAndInstall(context, release, null);
    }

    /**
     * Downloads the release APK over HTTPS into app-private cache, verifies optional SHA-256,
     * validates packageName / versionCode / versionName / signing certificate on a background thread,
     * and launches the standard Android installer via FileProvider.
     */
    public static void downloadAndInstall(Context context, ReleaseInfo release,
                                          DownloadProgressCallback callback) {
        final Context appCtx = context.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        if (release == null || release.apkDownloadUrl.isEmpty()
                || !release.apkDownloadUrl.toLowerCase(Locale.US).startsWith("https://")) {
            notifyFailure(mainHandler, callback, "無效的 HTTPS 更新檔下載網址");
            return;
        }
        if (!downloadInFlight.compareAndSet(false, true)) {
            notifyFailure(mainHandler, callback, "已有更新檔正在下載或驗證中，請稍候");
            return;
        }

        final String safeFileName = sanitizeApkFileName(
                release.apkFileName.isEmpty() ? "FYT-AutoStart-" + release.tagName + ".apk" : release.apkFileName);

        mainHandler.post(() -> {
            if (callback != null) callback.onDownloadStarted(safeFileName);
        });

        downloadExecutor.execute(() -> {
            File partFile = null;
            File finalApk = null;
            try {
                File otaDir = new File(appCtx.getCacheDir(), "ota_updates");
                if (!otaDir.exists() && !otaDir.mkdirs()) {
                    throw new IOException("無法建立本機暫存下載目錄");
                }
                cleanOldTempFiles(otaDir);

                partFile = new File(otaDir, safeFileName + ".part");
                finalApk = new File(otaDir, safeFileName);
                if (partFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    partFile.delete();
                }
                if (finalApk.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    finalApk.delete();
                }

                // 1. Optional sidecar SHA-256 fetch
                String expectedSha256 = "";
                if (!release.sha256DownloadUrl.isEmpty()) {
                    try {
                        String shaContent = downloadSmallTextHttps(release.sha256DownloadUrl);
                        expectedSha256 = parseSha256FileContent(shaContent, safeFileName);
                    } catch (Exception e) {
                        Log.w(TAG, "Optional SHA-256 sidecar fetch failed; falling back to APK signature check", e);
                    }
                }

                // 2. Controlled HTTPS stream download with live SHA-256 digest
                DownloadOutcome dl = downloadHttpsFileToDisk(
                        release.apkDownloadUrl,
                        partFile,
                        finalApk,
                        release.apkSizeBytes,
                        (read, total) -> mainHandler.post(() -> {
                            if (callback != null) callback.onDownloadProgress(read, total);
                        }));

                if (!dl.success || dl.apkFile == null) {
                    recordOtaEvent(appCtx, "OTA_DOWNLOAD", "FAILED",
                            "file=" + safeFileName + " reason=" + dl.errorReason);
                    notifyFailure(mainHandler, callback, dl.errorReason);
                    return;
                }

                mainHandler.post(() -> {
                    if (callback != null) callback.onVerifying(safeFileName);
                });

                // 3. Verify SHA-256 + APK packageName + versionCode + versionName + signing cert
                ApkVerificationResult verification = verifyDownloadedApkFile(
                        appCtx, dl.apkFile, release.versionName, expectedSha256, dl.actualSha256);
                if (!verification.valid) {
                    Log.w(TAG, "Rejected downloaded APK (" + safeFileName + "): " + verification.reason);
                    //noinspection ResultOfMethodCallIgnored
                    dl.apkFile.delete();
                    recordOtaEvent(appCtx, "OTA_VERIFY", "REJECTED",
                            "file=" + safeFileName + " reason=" + verification.reason);
                    notifyFailure(mainHandler, callback, "已拒絕安裝不相容更新檔：" + verification.reason);
                    return;
                }

                recordOtaEvent(appCtx, "OTA_VERIFY", "VERIFIED",
                        "file=" + safeFileName + " target=" + release.versionName);

                // 4. Check Android 8+ install permission cleanly before launching system installer
                boolean canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                        || appCtx.getPackageManager().canRequestPackageInstalls();
                final File verifiedFile = dl.apkFile;
                if (!canInstall) {
                    recordOtaEvent(appCtx, "OTA_INSTALL", "PERMISSION_REQUIRED", "file=" + safeFileName);
                    mainHandler.post(() -> {
                        if (callback != null) {
                            callback.onInstallPermissionRequired(verifiedFile);
                        }
                    });
                    return;
                }

                // 5. Launch standard Android package installer via FileProvider
                mainHandler.post(() -> {
                    boolean launched = launchSystemInstaller(appCtx, verifiedFile);
                    if (launched) {
                        recordOtaEvent(appCtx, "OTA_INSTALL", "INSTALLER_LAUNCHED", "file=" + safeFileName);
                        if (callback != null) callback.onInstallLaunched(verifiedFile);
                    } else {
                        recordOtaEvent(appCtx, "OTA_INSTALL", "LAUNCH_FAILED", "file=" + safeFileName);
                        if (callback != null) callback.onFailed("無法喚起系統安裝程式，請確認安裝未知來源權限");
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "OTA download/install pipeline failed", e);
                if (partFile != null && partFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    partFile.delete();
                }
                if (finalApk != null && finalApk.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    finalApk.delete();
                }
                String msg = "下載或驗證更新失敗：" + e.getClass().getSimpleName();
                recordOtaEvent(appCtx, "OTA_DOWNLOAD", "EXCEPTION", e.getClass().getSimpleName());
                notifyFailure(mainHandler, callback, msg);
            } finally {
                downloadInFlight.set(false);
            }
        });
    }

    public static boolean launchSystemInstaller(Context context, File verifiedApkFile) {
        if (context == null || verifiedApkFile == null || !verifiedApkFile.isFile()) {
            return false;
        }
        try {
            Context appCtx = context.getApplicationContext();
            Uri contentUri = FileProvider.getUriForFile(
                    appCtx, appCtx.getPackageName() + ".fileprovider", verifiedApkFile);

            Intent installIntent = new Intent(Intent.ACTION_VIEW);
            installIntent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            appCtx.startActivity(installIntent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to invoke system installer", e);
            return false;
        }
    }

    interface ByteProgressListener {
        void onBytes(long read, long total);
    }

    /**
     * Controlled HTTPS file downloader with strict HTTPS redirect checks, size guard,
     * streaming SHA-256 computation, and atomic rename.
     */
    static DownloadOutcome downloadHttpsFileToDisk(
            String urlStr,
            File partFile,
            File finalFile,
            long expectedSizeBytes,
            ByteProgressListener progressListener) {
        HttpURLConnection conn = null;
        try {
            conn = openHttpsWithRedirects(urlStr, "FYT-AutoStart/" + BuildConfig.VERSION_NAME);
            int code = conn.getResponseCode();
            if (code != 200) {
                return new DownloadOutcome(false, null, "", "下載伺服器回應錯誤 (HTTP " + code + ")");
            }
            long contentLength = conn.getContentLengthLong();
            long totalExpected = contentLength > 0 ? contentLength : expectedSizeBytes;
            if (totalExpected > MAX_APK_BYTES) {
                return new DownloadOutcome(false, null, "", "檔案大小超出安全上限");
            }

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long totalRead = 0L;
            long lastNotifyBytes = 0L;

            try (InputStream is = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream fos = new FileOutputStream(partFile)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = is.read(buf)) != -1) {
                    totalRead += n;
                    if (totalRead > MAX_APK_BYTES) {
                        throw new IOException("APK exceeded safety size limit");
                    }
                    fos.write(buf, 0, n);
                    md.update(buf, 0, n);
                    if (progressListener != null && (totalRead - lastNotifyBytes >= 64 * 1024 || totalRead == totalExpected)) {
                        lastNotifyBytes = totalRead;
                        progressListener.onBytes(totalRead, totalExpected);
                    }
                }
                fos.flush();
            }

            if (totalRead == 0L || (contentLength > 0 && totalRead != contentLength)) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                return new DownloadOutcome(false, null, "", "下載不完整（連線中斷，請重試）");
            }

            if (finalFile.exists() && !finalFile.delete()) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                return new DownloadOutcome(false, null, "", "無法覆寫舊的暫存安裝檔");
            }
            if (!partFile.renameTo(finalFile)) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                return new DownloadOutcome(false, null, "", "無法完成安裝檔寫入");
            }

            String hex = toHexLower(md.digest());
            return new DownloadOutcome(true, finalFile, hex, "");
        } catch (SocketTimeoutException e) {
            cleanupFileQuietly(partFile);
            return new DownloadOutcome(false, null, "", "下載逾時，請確認網路後重試");
        } catch (IOException e) {
            cleanupFileQuietly(partFile);
            return new DownloadOutcome(false, null, "", "下載中斷：" + e.getClass().getSimpleName());
        } catch (Exception e) {
            cleanupFileQuietly(partFile);
            return new DownloadOutcome(false, null, "", "下載過程發生例外：" + e.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String downloadSmallTextHttps(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = openHttpsWithRedirects(urlStr, "FYT-AutoStart/" + BuildConfig.VERSION_NAME);
            if (conn.getResponseCode() != 200) {
                throw new IOException("HTTP " + conn.getResponseCode());
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                int lines = 0;
                while ((line = br.readLine()) != null && lines < 20) {
                    sb.append(line).append('\n');
                    lines++;
                }
            }
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static HttpURLConnection openHttpsWithRedirects(String startUrl, String userAgent) throws IOException {
        String current = startUrl;
        for (int hop = 0; hop <= MAX_HTTPS_REDIRECTS; hop++) {
            URL url = new URL(current);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IOException("Refusing non-HTTPS redirect target");
            }
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", userAgent);

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.trim().isEmpty()) {
                    throw new IOException("Empty redirect location");
                }
                URL resolved = new URL(url, location);
                if (!"https".equalsIgnoreCase(resolved.getProtocol())) {
                    throw new IOException("Blocked downgrade redirect to non-HTTPS");
                }
                current = resolved.toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private static void cleanOldTempFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().endsWith(".part") || f.getName().endsWith(".apk")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    private static void cleanupFileQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static String sanitizeApkFileName(String raw) {
        String clean = raw == null ? "update.apk" : raw.replaceAll("[^0-9A-Za-z._-]", "_");
        if (!clean.toLowerCase(Locale.US).endsWith(".apk")) {
            clean = clean + ".apk";
        }
        return clean;
    }

    private static void notifyFailure(Handler mainHandler, DownloadProgressCallback callback, String reason) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onFailed(reason));
    }

    private static void recordOtaEvent(Context appCtx, String event, String outcome, String detail) {
        PrefsManager.appendDiagnosticLog(appCtx,
                AppLaunchReliabilityHelper.formatDiagnosticLine(
                        System.currentTimeMillis(), "ota", event, "", 0, outcome, detail));
    }

    /**
     * Verifies downloaded APK integrity, package name, version progression, release version match,
     * and signing certificate compatibility against the currently installed app.
     */
    private static ApkVerificationResult verifyDownloadedApkFile(
            Context appCtx,
            File apkFile,
            String expectedReleaseVersionName,
            String expectedFileSha256,
            String actualFileSha256) {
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
                    apkCerts,
                    expectedReleaseVersionName,
                    expectedFileSha256,
                    actualFileSha256);
        } catch (Exception e) {
            Log.e(TAG, "APK verification exception", e);
            return new ApkVerificationResult(false, "驗證過程發生例外：" + e.getClass().getSimpleName());
        }
    }

    /**
     * Pure-Java APK metadata & signature compatibility verifier (overload without release-match/sha256).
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
        return verifyApkMetadata(
                expectedPackageName,
                currentVersionCode,
                currentVersionName,
                installedCertSha256,
                apkPackageName,
                apkVersionCode,
                apkVersionName,
                apkCertSha256,
                "",
                "",
                "");
    }

    /**
     * Pure-Java full APK verifier: checks SHA-256 (when provided), packageName, strictly increasing
     * versionCode & versionName, consistency with expected release versionName, and matching cert SHA-256.
     */
    public static ApkVerificationResult verifyApkMetadata(
            String expectedPackageName,
            long currentVersionCode,
            String currentVersionName,
            Set<String> installedCertSha256,
            String apkPackageName,
            long apkVersionCode,
            String apkVersionName,
            Set<String> apkCertSha256,
            String expectedReleaseVersionName,
            String expectedFileSha256,
            String actualFileSha256) {

        if (expectedFileSha256 != null && !expectedFileSha256.trim().isEmpty()) {
            if (actualFileSha256 == null
                    || !expectedFileSha256.trim().equalsIgnoreCase(actualFileSha256.trim())) {
                return new ApkVerificationResult(false, "檔案 SHA-256 校驗不符，可能下載損毀或遭竄改");
            }
        }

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

        if (expectedReleaseVersionName != null && !expectedReleaseVersionName.trim().isEmpty()) {
            String normExpected = normalizeVersion(expectedReleaseVersionName);
            if (!normApkVer.equals(normExpected)) {
                return new ApkVerificationResult(false,
                        "下載 APK 版本 (" + normApkVer + ") 與 Release 標示 (" + normExpected + ") 不一致");
            }
        }

        if (apkCertSha256 == null || apkCertSha256.isEmpty()) {
            return new ApkVerificationResult(false, "APK 未包含有效簽章憑證");
        }
        if (installedCertSha256 == null || installedCertSha256.isEmpty()) {
            return new ApkVerificationResult(false, "無法比對目前安裝版本的簽章憑證");
        }

        boolean certMatches = false;
        for (String cert : apkCertSha256) {
            if (cert == null) continue;
            for (String installed : installedCertSha256) {
                if (installed != null && cert.equalsIgnoreCase(installed)) {
                    certMatches = true;
                    break;
                }
            }
            if (certMatches) break;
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
                digests.add(toHexLower(md.digest(sig.toByteArray())));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to hash signing certificate", e);
        }
        return digests;
    }

    private static String toHexLower(byte[] hash) {
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(String.format(Locale.US, "%02x", b));
        }
        return hex.toString();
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
     * 1.4.0-beta.1 > 1.3.0 > 1.3.0-beta.10 > 1.3.0-beta.2.diag.3 > 1.3.0-beta.2 > 1.3.0-beta.1 > 1.2.3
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
