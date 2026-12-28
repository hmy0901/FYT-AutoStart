package com.fyt.autostart;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GitHubUpdateManagerTest {

    private static final String SAMPLE_RELEASES_JSON = "["
            + "{\"tag_name\":\"v1.4.0-draft\",\"draft\":true,\"prerelease\":false,\"body\":\"draft\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.4.0.apk\",\"browser_download_url\":\"https://example.com/1.4.0.apk\"}]},"
            + "{\"tag_name\":\"v1.3.0-beta.10\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 10\","
            + "\"assets\":["
            + "{\"name\":\"FYT-AutoStart-v1.3.0-beta.10-unsigned.apk\",\"browser_download_url\":\"https://example.com/unsigned.apk\"},"
            + "{\"name\":\"FYT-AutoStart-v1.3.0-beta.10.apk\",\"browser_download_url\":\"https://example.com/beta10.apk\"}"
            + "]},"
            + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 2\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"browser_download_url\":\"https://example.com/beta2.apk\"}]},"
            + "{\"tag_name\":\"v1.3.0-beta.1\",\"draft\":false,\"prerelease\":false,\"body\":\"mislabeled beta\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.1.apk\",\"browser_download_url\":\"https://example.com/beta1.apk\"}]},"
            + "{\"tag_name\":\"v1.2.4\",\"draft\":false,\"prerelease\":false,\"body\":\"only unsigned\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.4-unsigned.apk\",\"browser_download_url\":\"https://example.com/1.2.4-unsigned.apk\"}]},"
            + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable 1.2.3\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"browser_download_url\":\"https://example.com/1.2.3.apk\"}]},"
            + "{\"tag_name\":\"not-a-version\",\"draft\":false,\"prerelease\":false,\"body\":\"bad tag\","
            + "\"assets\":[{\"name\":\"FYT-AutoStart-bad.apk\",\"browser_download_url\":\"https://example.com/bad.apk\"}]}"
            + "]";

    @Test
    public void semVerComparisonHandlesStableAndDoubleDigitBetaCorrectly() {
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.10") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.10", "1.3.0-beta.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2", "1.3.0-beta.1") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.1", "1.2.3") > 0);
        assertEquals(0, GitHubUpdateManager.compareVersions("v1.3.0-beta.1", "1.3.0-beta.1"));
        assertEquals(0, GitHubUpdateManager.compareVersions("1.3.0-beta.1-debug", "1.3.0-beta.1"));
    }

    @Test
    public void stableChannelSkipsDraftPrereleaseAndUnsignedAssets() throws Exception {
        GitHubUpdateManager.ReleaseInfo best =
                GitHubUpdateManager.selectBestRelease(SAMPLE_RELEASES_JSON, "1.2.2", false);
        assertNotNull(best);
        assertEquals("v1.2.3", best.tagName);
        assertFalse(best.isPrerelease);
        assertEquals("FYT-AutoStart-v1.2.3.apk", best.apkFileName);

        // On 1.2.3 with Beta OFF: no update (beta.1, beta.2, beta.10, draft, and unsigned 1.2.4 all skipped)
        assertNull(GitHubUpdateManager.selectBestRelease(SAMPLE_RELEASES_JSON, "1.2.3", false));
    }

    @Test
    public void betaChannelPicksBeta10OverBeta2AndSkipsUnsignedAsset() throws Exception {
        GitHubUpdateManager.ReleaseInfo best =
                GitHubUpdateManager.selectBestRelease(SAMPLE_RELEASES_JSON, "1.2.3", true);
        assertNotNull(best);
        assertEquals("v1.3.0-beta.10", best.tagName);
        assertTrue(best.isPrerelease);
        assertEquals("FYT-AutoStart-v1.3.0-beta.10.apk", best.apkFileName);
    }

    @Test
    public void disablingBetaDoesNotForceDowngradeFromBetaBuild() throws Exception {
        // User is on 1.3.0-beta.1 and turns OFF Beta updates; latest stable is 1.2.3 -> must NOT downgrade
        assertNull(GitHubUpdateManager.selectBestRelease(SAMPLE_RELEASES_JSON, "1.3.0-beta.1", false));

        // When 1.3.0 stable arrives, Beta OFF upgrades cleanly from 1.3.0-beta.1 to 1.3.0
        String withStable130 = "["
                + "{\"tag_name\":\"v1.3.0\",\"draft\":false,\"prerelease\":false,\"body\":\"stable 1.3.0\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0.apk\",\"browser_download_url\":\"https://example.com/1.3.0.apk\"}]}"
                + "]";
        GitHubUpdateManager.ReleaseInfo upgrade =
                GitHubUpdateManager.selectBestRelease(withStable130, "1.3.0-beta.1", false);
        assertNotNull(upgrade);
        assertEquals("v1.3.0", upgrade.tagName);
    }

    @Test
    public void apkMetadataVerificationRejectsMismatchedPackageVersionAndSignature() {
        Set<String> prodCert = Collections.singleton("AABBCCDD11223344");
        Set<String> otherCert = Collections.singleton("9988776655443322");

        // Valid upgrade
        assertTrue(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 6, "1.2.3", prodCert,
                "com.fyt.autostart", 7, "1.3.0-beta.1", prodCert).valid);

        // Wrong package name
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 6, "1.2.3", prodCert,
                "com.evil.spoof", 7, "1.3.0-beta.1", prodCert).valid);

        // Equal or lower versionCode
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 7, "1.3.0-beta.1", prodCert,
                "com.fyt.autostart", 7, "1.3.0-beta.2", prodCert).valid);

        // Lower versionName
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 7, "1.3.0-beta.2", prodCert,
                "com.fyt.autostart", 8, "1.3.0-beta.1", prodCert).valid);

        // Incompatible signature
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 6, "1.2.3", prodCert,
                "com.fyt.autostart", 7, "1.3.0-beta.1", otherCert).valid);

        // Unsigned APK (empty cert set)
        assertFalse(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 6, "1.2.3", prodCert,
                "com.fyt.autostart", 7, "1.3.0-beta.1", Collections.emptySet()).valid);
    }

    @Test
    public void diagnosticOnlyReleasesAreNeverAutoPushedToBetaOrStableUsers() throws Exception {
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2.diag.1"));
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-diag.1"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.3"));
        assertFalse(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0"));

        String releasesWithDiag = "["
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.1\",\"draft\":false,\"prerelease\":true,\"body\":\"diag only\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.1.apk\",\"browser_download_url\":\"https://example.com/diag1.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"browser_download_url\":\"https://example.com/beta2.apk\"}]},"
                + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable 1.2.3\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"browser_download_url\":\"https://example.com/1.2.3.apk\"}]}"
                + "]";

        // General Beta user on beta.2 with Beta ON must NOT be auto-pushed v1.3.0-beta.2.diag.1
        assertNull(GitHubUpdateManager.selectBestRelease(releasesWithDiag, "1.3.0-beta.2", true));
        // General Beta user on beta.1 with Beta ON gets beta.2 (NOT beta.2.diag.1)
        GitHubUpdateManager.ReleaseInfo forBeta1 =
                GitHubUpdateManager.selectBestRelease(releasesWithDiag, "1.3.0-beta.1", true);
        assertNotNull(forBeta1);
        assertEquals("v1.3.0-beta.2", forBeta1.tagName);
        // Stable user on 1.2.3 with Beta OFF gets nothing
        assertNull(GitHubUpdateManager.selectBestRelease(releasesWithDiag, "1.2.3", false));

        // User already installed 1.3.0-beta.2.diag.1 upgrades cleanly to real v1.3.0-beta.3 when released
        String withRealBeta3 = "["
                + "{\"tag_name\":\"v1.3.0-beta.3\",\"draft\":false,\"prerelease\":true,\"body\":\"real beta 3\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.3.apk\",\"browser_download_url\":\"https://example.com/beta3.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.1\",\"draft\":false,\"prerelease\":true,\"body\":\"diag only\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.1.apk\",\"browser_download_url\":\"https://example.com/diag1.apk\"}]}"
                + "]";
        GitHubUpdateManager.ReleaseInfo upgrade =
                GitHubUpdateManager.selectBestRelease(withRealBeta3, "1.3.0-beta.2.diag.1", true);
        assertNotNull(upgrade);
        assertEquals("v1.3.0-beta.3", upgrade.tagName);
    }

    @Test
    public void phase2DiagnosticCandidateOrderingAndIsolation() throws Exception {
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2.diag.2"));
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.1", "1.3.0-beta.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.2", "1.3.0-beta.2.diag.1") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.3", "1.3.0-beta.2.diag.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.3") > 0);

        String releases = "["
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.2\",\"draft\":false,\"prerelease\":true,\"body\":\"diag 2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.2.apk\",\"browser_download_url\":\"https://example.com/diag2.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.1\",\"draft\":false,\"prerelease\":true,\"body\":\"diag 1\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.1.apk\",\"browser_download_url\":\"https://example.com/diag1.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"browser_download_url\":\"https://example.com/beta2.apk\"}]},"
                + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"browser_download_url\":\"https://example.com/1.2.3.apk\"}]}"
                + "]";

        // General Beta user on beta.2 with new updater must NOT be auto-pushed diag.2
        assertNull(GitHubUpdateManager.selectBestRelease(releases, "1.3.0-beta.2", true));
        // Stable user on 1.2.3 must NOT be pushed diag.2
        assertNull(GitHubUpdateManager.selectBestRelease(releases, "1.2.3", false));

        // User on diag.2 (code 10) upgrades cleanly to real v1.3.0-beta.3 (code 11)
        assertTrue(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 10, "1.3.0-beta.2.diag.2", Collections.singleton("CERT1"),
                "com.fyt.autostart", 11, "1.3.0-beta.3", Collections.singleton("CERT1")).valid);
    }

    @Test
    public void t12_phase3DiagnosticCandidateOrderingIsolationAndNoDowngrade() throws Exception {
        assertTrue(GitHubUpdateManager.isDiagnosticOnlyVersion("1.3.0-beta.2.diag.3"));
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.2.diag.3", "1.3.0-beta.2.diag.2") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0-beta.3", "1.3.0-beta.2.diag.3") > 0);
        assertTrue(GitHubUpdateManager.compareVersions("1.3.0", "1.3.0-beta.3") > 0);

        String releases = "["
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.3\",\"draft\":false,\"prerelease\":true,\"body\":\"diag 3\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.3.apk\",\"browser_download_url\":\"https://example.com/diag3.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2.diag.2\",\"draft\":false,\"prerelease\":true,\"body\":\"diag 2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.diag.2.apk\",\"browser_download_url\":\"https://example.com/diag2.apk\"}]},"
                + "{\"tag_name\":\"v1.3.0-beta.2\",\"draft\":false,\"prerelease\":true,\"body\":\"beta 2\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.3.0-beta.2.apk\",\"browser_download_url\":\"https://example.com/beta2.apk\"}]},"
                + "{\"tag_name\":\"v1.2.3\",\"draft\":false,\"prerelease\":false,\"body\":\"stable\","
                + "\"assets\":[{\"name\":\"FYT-AutoStart-v1.2.3.apk\",\"browser_download_url\":\"https://example.com/1.2.3.apk\"}]}"
                + "]";

        // General Beta & Stable users with new updater must NOT receive diag.3
        assertNull(GitHubUpdateManager.selectBestRelease(releases, "1.3.0-beta.2", true));
        assertNull(GitHubUpdateManager.selectBestRelease(releases, "1.2.3", false));
        // Turning Beta OFF while on diag.3 must NOT downgrade to v1.2.3
        assertNull(GitHubUpdateManager.selectBestRelease(releases, "1.3.0-beta.2.diag.3", false));

        // diag.3 (code 11) upgrades cleanly to formal v1.3.0-beta.3 (code 12) with matching cert
        assertTrue(GitHubUpdateManager.verifyApkMetadata(
                "com.fyt.autostart", 11, "1.3.0-beta.2.diag.3", Collections.singleton("CERT1"),
                "com.fyt.autostart", 12, "1.3.0-beta.3", Collections.singleton("CERT1")).valid);
    }
}
