package com.fyt.autostart;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Negative verification tests guaranteeing v1.3.0 Stable contains zero production background-cleanup
 * backends/services/dependencies and uses unified "啟動前等 X 秒" wording across resources.
 */
public class StableNoCleanupAndWordingTest {

    private static File resolveAppDir() {
        File cwd = new File(System.getProperty("user.dir", "."));
        if (new File(cwd, "src/main/AndroidManifest.xml").isFile()) {
            return cwd;
        }
        return new File(cwd, "app");
    }

    @Test
    public void t01_t02_removedCleanupClassesAreNotPresentOnClasspath() {
        List<String> removedClasses = Arrays.asList(
                "com.fyt.autostart.CleanupEngine",
                "com.fyt.autostart.CleanupMode",
                "com.fyt.autostart.CleanupCapabilityEvaluator",
                "com.fyt.autostart.BackgroundCleanupPolicy",
                "com.fyt.autostart.NativeBackgroundCleanupBackend",
                "com.fyt.autostart.ShizukuCleanupBackend",
                "com.fyt.autostart.RecentsCleanupAccessibilityService",
                "com.fyt.autostart.FytCleanupDiagnosticSession",
                "com.fyt.autostart.FytDiagnosticManager",
                "com.fyt.autostart.FytLauncher3RecentsProfile"
        );
        for (String cls : removedClasses) {
            boolean found;
            try {
                Class.forName(cls);
                found = true;
            } catch (ClassNotFoundException e) {
                found = false;
            }
            assertFalse("Removed experimental cleanup class must not exist in Stable: " + cls, found);
        }
    }

    @Test
    public void t02_manifestRemovesCleanupServiceShizukuAndKillBgWhileKeepingGeminiA11y() throws Exception {
        File appDir = resolveAppDir();
        String manifest = new String(
                Files.readAllBytes(new File(appDir, "src/main/AndroidManifest.xml").toPath()),
                StandardCharsets.UTF_8);

        assertFalse(manifest.contains("KILL_BACKGROUND_PROCESSES"));
        assertFalse(manifest.contains("RecentsCleanupAccessibilityService"));
        assertFalse(manifest.contains("ShizukuProvider"));
        assertFalse(manifest.contains("moe.shizuku.privileged.api"));

        // Gemini minimalist AccessibilityService & Morphe Photos query MUST remain intact
        assertTrue(manifest.contains("AssistTriggerAccessibilityService"));
        assertTrue(manifest.contains("accessibility_service_config"));
        assertTrue(manifest.contains("app.morphe.android.apps.photos"));

        String assistConfig = new String(
                Files.readAllBytes(new File(appDir, "src/main/res/xml/accessibility_service_config.xml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(assistConfig.contains("android:canRetrieveWindowContent=\"false\""));
    }

    @Test
    public void t08_waitWordingIsUnifiedAcrossModelAndStringResources() throws Exception {
        assertEquals("啟動前等 0 秒", LaunchItem.formatWaitBeforeLaunch(0));
        assertEquals("啟動前等 1 秒", LaunchItem.formatWaitBeforeLaunch(1));
        assertEquals("啟動前等 20 秒", LaunchItem.formatWaitBeforeLaunch(20));
        assertEquals("啟動前等 300 秒", LaunchItem.formatWaitBeforeLaunch(999));
        assertEquals("啟動前等 0 秒", LaunchItem.formatWaitBeforeLaunch(-5));

        File appDir = resolveAppDir();
        String stringsXml = new String(
                Files.readAllBytes(new File(appDir, "src/main/res/values/strings.xml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(stringsXml.contains("啟動前等 %1$d 秒"));
        assertFalse(stringsXml.contains("cleanup_switch_title"));
        assertFalse(stringsXml.contains("accessibility_recents_cleanup_label"));

        String itemXml = new String(
                Files.readAllBytes(new File(appDir, "src/main/res/layout/item_launch_app.xml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(itemXml.contains("switchItemEnabled"));
        assertTrue(itemXml.contains("啟動前等 5 秒"));
        assertFalse(itemXml.contains("啟動前 5 秒"));
    }
}
