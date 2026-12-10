package org.chimeramc.client.launcher.core.minecraft;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * The loader the player picks is the loader the process actually loads.
 *
 * <p>AGDK's {@code GameActivity} loads the library named by the {@code android.app.lib_name}
 * meta-data of its own activity, and that value is fixed per activity. Every launch path used to
 * start {@code MinecraftActivity} (pinned to {@code sweetloader}), so a RustyLoader selection was
 * silently ignored: the game came up under SweetLoader, or, once the Rust loader was the only one
 * present, not at all. Each loader therefore has its own activity, and the launch paths ask
 * {@link MinecraftGameActivity} which one to start.
 */
public class LoaderActivitySelectionTest {

    private static final String[] LAUNCH_PATHS = {
        "app/src/main/java/org/chimeramc/client/launcher/ui/activities/IntentHandler.java",
        "app/src/main/java/org/chimeramc/client/launcher/core/minecraft/MinecraftLoadingActivity.kt",
        "app/src/main/java/org/chimeramc/client/launcher/core/minecraft/MinecraftForegroundService.kt",
        "app/src/main/java/org/chimeramc/client/launcher/core/minecraft/MinecraftImportIntents.java",
    };

    @Test
    public void everyLaunchPathAsksTheLibraryWhichActivityToStart() throws IOException {
        for (String path : LAUNCH_PATHS) {
            String source = read(path);
            assertTrue(path + " must resolve the game activity from the loaded library",
                    source.contains("MinecraftGameActivity.forCurrentProcess()"));
            assertFalse(path + " must not hard-code the SweetLoader activity",
                    source.contains("MinecraftActivity.class")
                            || source.contains("MinecraftActivity::class.java"));
        }
    }

    @Test
    public void eachLoaderActivityDeclaresItsOwnLibrary() throws IOException {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue("the RustyLoader activity must exist",
                manifest.contains(".core.minecraft.RustyMinecraftActivity"));
        assertTrue("the RustyLoader activity must load librustyloader.so",
                manifest.contains("android:value=\"rustyloader\""));
        assertTrue("the SweetLoader activity must load libsweetloader.so",
                manifest.contains("android:value=\"sweetloader\""));
        int rusty = manifest.indexOf("RustyMinecraftActivity");
        int rustyLib = manifest.indexOf("android:value=\"rustyloader\"", rusty);
        int rustyEnd = manifest.indexOf("</activity>", rusty);
        assertTrue("the rustyloader lib_name must belong to the RustyLoader activity",
                rustyLib > rusty && rustyLib < rustyEnd);
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(root().resolve(relativePath)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (Files.exists(dir.resolve("app/src/main/res/layout"))) return dir;
            dir = dir.getParent();
        }
        throw new IllegalStateException("could not find the project root");
    }
}
