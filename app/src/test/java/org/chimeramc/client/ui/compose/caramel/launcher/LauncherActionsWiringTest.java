package org.chimeramc.client.ui.compose.caramel.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * Guards the {@link CaramelLauncherHost.Actions} surface against dead callbacks.
 *
 * <p>An action that the interface declares but no screen references is either a button that does
 * nothing or a leftover from a removed button. Both shipped before: {@code openAccounts} was an
 * empty method, and nothing called it. The test reads the Kotlin sources, so it needs no device.
 */
public class LauncherActionsWiringTest {

    private static final Pattern ACTION = Pattern.compile("^\\s{8}fun (\\w+)\\(", Pattern.MULTILINE);

    @Test
    public void everyActionIsReferencedByAScreen() throws IOException {
        String host = read(new File(launcherDir(), "CaramelLauncherHost.kt"));
        int start = host.indexOf("interface Actions {");
        assertTrue("the Actions interface must still exist", start >= 0);
        int end = host.indexOf("\n    }", start);
        assertTrue("the Actions interface must close", end > start);

        List<String> names = new ArrayList<>();
        Matcher matcher = ACTION.matcher(host.substring(start, end));
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        assertFalse("the Actions interface should declare something", names.isEmpty());

        StringBuilder screens = new StringBuilder();
        File[] files = launcherDir().listFiles();
        assertTrue("the launcher package must exist", files != null);
        for (File file : files) {
            if (file.getName().endsWith(".kt")) {
                screens.append(read(file));
            }
        }

        for (String name : names) {
            boolean used = screens.indexOf("actions::" + name) >= 0
                    || screens.indexOf("actions." + name + "(") >= 0;
            assertTrue("Actions." + name + " is declared but no screen calls it", used);
        }
    }

    private static File launcherDir() {
        return projectRoot().resolve("app/src/main/java/org/chimeramc/client/ui/compose/caramel/launcher").toFile();
    }

    private static java.nio.file.Path projectRoot() {
        java.nio.file.Path dir = java.nio.file.Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (Files.exists(dir.resolve("app/src/main/res/layout"))) return dir;
            dir = dir.getParent();
        }
        throw new IllegalStateException("could not find the project root");
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
