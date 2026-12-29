package com.fyt.autostart;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GitHubUpdateManagerTest {

    private static final String REALISTIC_RELEASES_MATRIX = "["
            + "{\"tag_name\":\"v1.4.0-draft\",\"draft\":true,\"prerelease\":false,\"body\":\"draft\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.4.0.apk\",\"size\":5000000,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.4.0/FYT-AutoStart-v1.4.0.apk\"}]},"
            + "{\"tag_name\":\"v1.4.0-beta.1\",\"draft\":false,\"prerelease\":true,\"body\":\"future beta\","
            + "\"assets\":["
            + "{\"name\":\"unrelated-helper.apk\",\"size\":100000,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.4.0-beta.1/unrelated-helper.apk\"},"
            + "{\"name\":\"FYT-AutoStart-v1.4.0-beta.1-unsigned.apk\",\"size\":5000000,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.4.0-beta.1/FYT-AutoStart-v1.4.0-beta.1-unsigned.apk\"},"
            + "{\"name\":\"FYT-AutoStart-v1.4.0-beta.1.apk\",\"size\":5100000,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.4.0-beta.1/FYT-AutoStart-v1.4.0-beta.1.apk\"},"
            + "{\"name\":\"FYT-AutoStart-v1.4.0-beta.1.apk.sha256\",\"size\":100,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.4.0-beta.1/FYT-AutoStart-v1.4.0-beta.1.apk.sha256\"}"
            + "]},"
            + "{\"tag_name\":\"v1.3.0\",\"draft\":false,\"prerelease\":false,\"body\":\"stable 1.3.0\","
            + "\"assets\":["
            + "{\"name\":\"FYT-AutoStart-v1.3.0.apk\",\"size\":4950000,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0/FYT-AutoStart-v1.3.0.apk\"},"
            + "{\"name\":\"FYT-AutoStart-v1.3.0.apk.sha256\",\"size\":94,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0/FYT-AutoStart-v1.3.0.apk.sha256\"}"
            + "]},"
            + "{\"tag_name\":\"v1.3.0-beta.2.diag.3\",\"draft\":false,\"prerelease\":true,\"body\":\"diag 3\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.3.apk\",\"size\":5079246,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.3/FYT-AutoStart-v1.3.0-beta.2.diag.3.apk\"}]},"
            + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 2\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"size\":5000442,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2/FYT-AutoStart-v1.3.0-beta.2.apk\"}]},"
            + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable 1.2.3\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"size\":5998898,\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.2.3/FYT-AutoStart-v1.2.3.apk\"}]},"
            + "{\"tag_name\":\"not-a-version\",\"draft\":false,\"prerelease\":false,\"body\":\"bad tag\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-bad.apk\",\"browser_download_url\":\"https://example.com/bad.apk\"}]}"
            + "]";

    @Test
    public void t09_semVerComparisonHandlesStableDoubleDigitBetaDiagAndFutureBeta() {
        assertTrue(GitHubUpdateManager.compareVersions("1.4.0-beta.1", "1.3.0") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.10") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.10", "1.3.0-beta.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.2.diag.3") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.3", "1.3.0-beta.2.diag.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.1", "1.3.0-beta.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2", "1.3.0-beta.1") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.1", "1.2.3") > 0);
        assertEquals(0, GitHubUpdateManager.compareVersions("v1.3.0", "1.3.0"));
        assertEquals(0, GitHubUpdateManager.compareVersions("1.3.0-debug", "1.3.0"));
    }

    @Test
    public void t09_completeChannelMatrixMatchesSpecificationTable() throws Exception {
        // 1. Installed v1.2.3 (6): Beta OFF -> v1.3.0 Stable; Beta ON -> v1.4.0-beta.1
        GitHubUpdateManager.ReleaseInfo r123Off =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.2.3", false);
        assertNotNull(r123Off);
        assertEquals("v1.3.0", r123Off.tagName);
        assertFalse(r123Off.isPrerelease);
        assertEquals("FYT-AutoStart-v1.3.0.apk", r123Off.apkFileName);
        assertTrue(r123Off.sha256DownloadUrl.endsWith("FYT-AutoStart-v1.3.0.apk.sha256"));

        GitHubUpdateManager.ReleaseInfo r123On =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.2.3", true);
        assertNotNull(r123On);
        assertEquals("v1.4.0-beta.1", r123On.tagName);
        assertTrue(r123On.isPrerelease);
        assertEquals("FYT-AutoStart-v1.4.0-beta.1.apk", r123On.apkFileName);

        // 2. Installed v1.3.0-beta.2 (8): Beta OFF -> v1.3.0 Stable; Beta ON -> v1.4.0-beta.1
        GitHubUpdateManager.ReleaseInfo rBeta2Off =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0-beta.2", false);
        assertNotNull(rBeta2Off);
        assertEquals("v1.3.0", rBeta2Off.tagName);

        GitHubUpdateManager.ReleaseInfo rBeta2On =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0-beta.2", true);
        assertNotNull(rBeta2On);
        assertEquals("v1.4.0-beta.1", rBeta2On.tagName);

        // 3. Installed v1.3.0-beta.2.diag.3 (11): MUST NOT be blocked by diag tag; upgrades cleanly!
        GitHubUpdateManager.ReleaseInfo rDiag3Off =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0-beta.2.diag.3", false);
        assertNotNull(rDiag3Off);
        assertEquals("v1.3.0", rDiag3Off.tagName);

        GitHubUpdateManager.ReleaseInfo rDiag3On =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0-beta.2.diag.3", true);
        assertNotNull(rDiag3On);
        assertEquals("v1.4.0-beta.1", rDiag3On.tagName);

        // 4. Installed v1.3.0 (12): Beta OFF -> up to date (null); Beta ON -> v1.4.0-beta.1
        assertNull(GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0", false));
        GitHubUpdateManager.ReleaseInfo r130On =
                GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.3.0", true);
        assertNotNull(r130On);
        assertEquals("v1.4.0-beta.1", r130On.tagName);

        // 5. Installed v1.4.0-beta.1 (>=13): turning Beta OFF must NEVER downgrade to v1.3.0
        assertNull(GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.4.0-beta.1", false));
        assertNull(GitHubUpdateManager.selectBestRelease(REALISTIC_RELEASES_MATRIX, "1.4.0-beta.1", true));
    }

    @Test
    public void t09_stablePreferredOverSameBaseBetaEvenWhenBetaEnabled() throws Exception {
        String only130Family = "["
                + "{\"tag_name\":\"v1.3.0\",\"draft\":false,\"prerelease\":false,\"body\":\"stable\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0.apk\",\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0/FYT-AutoStart-v1.3.0.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.3\",\"draft\":false,\"prerelease\":true,\"body\":\"diag3\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.3.apk\",\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2.diag.3/FYT-AutoStart-v1.3.0-beta.2.diag.3.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"browser_download_url\":\"https://github.com/hmy0901/FYT-AutoStart/releases/download/v1.3.0-beta.2/FYT-AutoStart-v1.3.0-beta.2.apk\"}]}"
                + "]";

        // Even with Beta ON, Stable v1.3.0 wins over v1.3.0-beta.2 and v1.3.0-beta.2.diag.3
        GitHubUpdateManager.ReleaseInfo picked =
                GitHubUpdateManager.selectBestRelease(only130Family, "1.3.0-beta.2", true);
        assertNotNull(picked);
        assertEquals("v1.3.0", picked.tagName);
        assertFalse(picked.isPrerelease);

        // With Beta ON on v1.3.0, diagnostic builds are ignored and no downgrade occurs
        assertNull(GitHubUpdateManager.selectBestRelease(only130Family, "1.3.0", true));
    }

    @Test
    public void t09_diagnosticFilterIsExactAndDoesNotExcludeNormalBetaOrStable() throws Exception {
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2.diag.1"));
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2.diag.3"));
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.4.0-diag.1"));
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.4.0-diagnostic.2"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.4.0-beta.1"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.4.0-rc.1"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.4.0-alpha.2"));
    }

    @Test
    public void t10_paginatedCheckHandlesPaginationRateLimitServerErrorTimeoutAndEmptyResponse() {
        // 1. Multi-page Link header follow
        AtomicInteger pageCalls = new AtomicInteger(0);
        GitHubUpdateManager.CheckOutcome paged = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL,
                "1.2.3",
                false,
                url -> {
                    int call = pageCalls.incrementAndGet();
                    if (call == 1) {
                        return new GitHubUpdateManager.HttpPageResponse(
                                200,
                                "[{\"tag_name\":\"v1.4.0-beta.1\",\"draft\":false,\"prerelease\":true,\"assets\":[{\"name\":\"FYT-AutoStart-v1.4.0-beta.1.apk\",\"browser_download_url\":\"https://example.com/b.apk\"}]}]",
                                "<https://api.github.com/repos/hmy0901/FYT-AutoStart/releases?per_page=100&page=2>; rel=\"next\"",
                                "55");
                    }
                    return new GitHubUpdateManager.HttpPageResponse(
                            200,
                            "[{\"tag_name\":\"v1.3.0\",\"draft\":false,\"prerelease\":false,\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0.apk\",\"browser_download_url\":\"https://example.com/130.apk\"}]}]",
                            "",
                            "54");
                });
        assertEquals(2, pageCalls.get());
        assertEquals(GitHubUpdateManager.CheckStatus.UPDATE_AVAILABLE, paged.status);
        assertEquals("v1.3.0", paged.release.tagName);

        // 2. HTTP 403 / 429 Rate limit -> NEVER reported as UP_TO_DATE
        GitHubUpdateManager.CheckOutcome rate403 = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL, "1.3.0", true,
                url -> new GitHubUpdateManager.HttpPageResponse(403, "{\"message\":\"API rate limit exceeded\"}", "", "0"));
        assertEquals(GitHubUpdateManager.CheckStatus.RATE_LIMITED, rate403.status);

        GitHubUpdateManager.CheckOutcome rate429 = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL, "1.3.0", true,
                url -> new GitHubUpdateManager.HttpPageResponse(429, "", "", "0"));
        assertEquals(GitHubUpdateManager.CheckStatus.RATE_LIMITED, rate429.status);

        // 3. HTTP 500 Server error
        GitHubUpdateManager.CheckOutcome err500 = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL, "1.3.0", true,
                url -> new GitHubUpdateManager.HttpPageResponse(500, "Internal Server Error", "", ""));
        assertEquals(GitHubUpdateManager.CheckStatus.SERVER_ERROR, err500.status);

        // 4. Empty response body -> PARSE_ERROR
        GitHubUpdateManager.CheckOutcome empty = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL, "1.3.0", true,
                url -> new GitHubUpdateManager.HttpPageResponse(200, "   ", "", "50"));
        assertEquals(GitHubUpdateManager.CheckStatus.PARSE_ERROR, empty.status);

        // 5. Network timeout -> NETWORK_ERROR
        GitHubUpdateManager.CheckOutcome timeout = GitHubUpdateManager.executePaginatedCheck(
                GitHubUpdateManager.RELEASES_API_URL, "1.3.0", true,
                url -> {
                    throw new SocketTimeoutException("read timed out");
                });
        assertEquals(GitHubUpdateManager.CheckStatus.NETWORK_ERROR, timeout.status);

        // 6. Disallowed external pagination URL is ignored safely
        assertFalse(GitHubUpdateManager.isAllowedGitHubApiUrl("https://evil.example.com/releases?page=2"));
        assertTrue(GitHubUpdateManager.isAllowedGitHubApiUrl(
                "https://api.github.com/repos/hmy0901/FYT-AutoStart/releases?per_page=100&page=2"));
    }

    @Test
    public void t10_apkMetadataAndSha256VerificationRejectsEveryIncompatibleCase() {
        Set<String> prodCert = Collections.singleton("8c288a87639056230417e9ca971c35a7bbce615c3b541f4856bc15cca50b48aa");
        Set<String> otherCert = Collections.singleton("9988776655443322110099887766554433221100998877665544332211009988");
        String shaGood = "2ba312eff18400196c9900997ddd32cf8cd224663d1483fdd8fa3d903383be1a";
        String shaBad = "0000000000000000000000000000000000000000000000000000000000000000";

        // Valid sha256sum sidecar parsing
        assertEquals(shaGood, GitHubUpdateManager.parseSha256FileContent(
                shaGood + "  FYT-AutoStart-v1.3.0.apk\n", "FYT-AutoStart-v1.3.0.apk"));

        // Valid upgrade from diag.3 (11) -> Stable 1.3.0 (12)
        assertTrue(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.0", prodCert,
                "1.3.0", shaGood, shaGood).valid);

        // SHA-256 mismatch -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.0", prodCert,
                "1.3.0", shaGood, shaBad).valid);

        // Downloaded APK versionName mismatches Release tag version -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.1", prodCert,
                "1.3.0", shaGood, shaGood).valid);

        // Wrong package name -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.evil.spoof", 12, "1.3.0", prodCert,
                "1.3.0", shaGood, shaGood).valid);

        // Equal or lower versionCode -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 12, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.0", prodCert,
                "1.3.0", shaGood, shaGood).valid);

        // Wrong signing cert -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.0", otherCert,
                "1.3.0", shaGood, shaGood).valid);

        // Empty cert set (unsigned) -> rejected
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", prodCert,
                "com.fyt.autostart", 12, "1.3.0", Collections.emptySet(),
                "1.3.0", shaGood, shaGood).valid);
    }

    @Test
    public void t10_downloaderRejectsNonHttpsUrlsAndCheckTokenInvalidatesStaleChecks() {
        java.io.File tmpPart = new java.io.File(System.getProperty("java.io.tmpdir"), "ota-test-http.part");
        java.io.File tmpFinal = new java.io.File(System.getProperty("java.io.tmpdir"), "ota-test-http.apk");
        GitHubUpdateManager.DownloadOutcome httpOutcome = GitHubUpdateManager.downloadHttpsFileToDisk(
                "http://insecure.example.com/FYT-AutoStart-v1.3.0.apk",
                tmpPart, tmpFinal, -1L, null);
        assertFalse(httpOutcome.success);
        assertFalse(tmpPart.exists());
        assertFalse(tmpFinal.exists());

        long t1 = GitHubUpdateManager.invalidatePendingChecks();
        long t2 = GitHubUpdateManager.invalidatePendingChecks();
        assertTrue(t2 > t1);
    }
}
