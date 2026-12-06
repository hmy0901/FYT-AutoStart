package com.fyt.autostart;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GitHubUpdateManager {
    private static final String TAG = "GitHubUpdateManager";
    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/hmy0901/FYT-AutoStart/releases";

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

    public interface UpdateCheckCallback {
        void onUpdateAvailable(ReleaseInfo release);
        void onUpToDate(String currentVersion);
        void onError(String message);
    }

    private GitHubUpdateManager() {}

    public static void checkForUpdates(Context context, boolean includeBeta, UpdateCheckCallback callback) {
        final Context appCtx = context.getApplicationContext();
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

                JSONArray releases = new JSONArray(sb.toString());
                ReleaseInfo bestCandidate = null;

                for (int i = 0; i < releases.length(); i++) {
                    JSONObject rel = releases.getJSONObject(i);
                    if (rel.optBoolean("draft", false)) continue;
                    boolean prerelease = rel.optBoolean("prerelease", false);
                    if (prerelease && !includeBeta) continue;

                    String tag = rel.optString("tag_name", "");
                    String normalized = normalizeVersion(tag);
                    if (normalized.isEmpty()) continue;

                    JSONArray assets = rel.optJSONArray("assets");
                    String apkUrl = "";
                    String apkName = "";
                    if (assets != null) {
                        for (int j = 0; j < assets.length(); j++) {
                            JSONObject asset = assets.getJSONObject(j);
                            String name = asset.optString("name", "");
                            if (name.toLowerCase().endsWith(".apk")) {
                                apkUrl = asset.optString("browser_download_url", "");
                                apkName = name;
                                break;
                            }
                        }
                    }
                    if (apkUrl.isEmpty()) continue;

                    if (bestCandidate == null || compareVersions(normalized, bestCandidate.versionName) > 0) {
                        bestCandidate = new ReleaseInfo(
                                tag,
                                normalized,
                                prerelease,
                                rel.optString("body", ""),
                                apkUrl,
                                apkName
                        );
                    }
                }

                String currentVer = normalizeVersion(BuildConfig.VERSION_NAME);
                if (bestCandidate != null && compareVersions(bestCandidate.versionName, currentVer) > 0) {
                    ReleaseInfo finalBest = bestCandidate;
                    mainHandler.post(() -> callback.onUpdateAvailable(finalBest));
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
            try (Cursor cursor = dm.query(query)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    if (statusIdx >= 0 && cursor.getInt(statusIdx) != DownloadManager.STATUS_SUCCESSFUL) {
                        Toast.makeText(appCtx, "更新檔下載未成功", Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
            }

            File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            File apkFile = new File(dir, fileName);
            if (!apkFile.exists()) {
                Toast.makeText(appCtx, "找不到已下載的 APK 檔案", Toast.LENGTH_SHORT).show();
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

    public static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        return s;
    }

    /**
     * Semantic version compare: 1.2.0 > 1.2.0-beta.2 > 1.2.0-beta.1 > 1.1.0
     */
    public static int compareVersions(String v1, String v2) {
        String[] parts1 = v1.split("-", 2);
        String[] parts2 = v2.split("-", 2);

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
            } else {
                int cmp = s1.compareToIgnoreCase(s2);
                if (cmp != 0) return cmp;
            }
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
