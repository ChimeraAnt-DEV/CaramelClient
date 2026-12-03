package org.chimeramc.client.core.startup;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * {@link StartupPhases} classifies what may run before the first frame, but nothing made
 * {@code Application.onCreate} obey that classification, so the deferred work drifted back onto
 * the first-frame path and the launcher took seconds to show a pixel.
 *
 * <p>This test reads the source and fails if a step the table calls deferred is called from
 * {@code onCreate}. It is a source check on purpose: the alternative is a device measurement,
 * which no build in this repository can run.
 */
public class ApplicationStartupOrderTest {

    private static final String[] DEFERRED = {
            "LogcatOverlayManager.init",
            "PlaytimeManager.init",
            "MinecraftSessionRestarter.install",
            "ReplayManager.init",
            "NativeCosmeticsRuntime.init",
            "StorageMigrationService.reconcileOnProcessStart",
    };

    @Test
    public void onCreateDoesNotCallDeferredSteps() throws IOException {
        String source = readApplicationSource();
        int onCreate = source.indexOf("override fun onCreate");
        int deferred = source.indexOf("private fun runDeferredStartup");
        assertTrue("Application.kt must keep an onCreate and a runDeferredStartup",
                onCreate >= 0 && deferred > onCreate);

        String onCreateBody = source.substring(onCreate, deferred);
        for (String call : DEFERRED) {
            assertFalse(call + " is deferred and must run in runDeferredStartup, not onCreate",
                    onCreateBody.contains(call));
        }
    }

    private static String readApplicationSource() throws IOException {
        Path file = projectRoot()
                .resolve("app/src/main/java/org/chimeramc/client/launcher/core/minecraft/Application.kt");
        assertTrue("Application.kt not found at " + file, Files.isRegularFile(file));
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static Path projectRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (Files.exists(dir.resolve("app/src/main/res/layout"))) return dir;
            dir = dir.getParent();
        }
        throw new IllegalStateException("could not find the project root");
    }
}
