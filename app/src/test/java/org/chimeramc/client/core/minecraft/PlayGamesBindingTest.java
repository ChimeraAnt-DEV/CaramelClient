package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.content.Intent;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * The Play Games surface {@code libminecraftpe.so} binds by name.
 *
 * <p>The game's own dex is not loaded: native code calls into the stubs this app ships. Its identity
 * layer resolves {@code com/google/android/gms/games/PlayGames}, {@code GamesSignInClient},
 * {@code AuthResponse}, {@code AuthScope} and {@code com/google/pgsnativesdk/AndroidUtils} through
 * JNI, and logs a failure for each one it cannot find. The library was declared in the version
 * catalog, the manifest APP_ID and the R8 keep rule were present, but the dependency itself was
 * never added to the app, so every one of those lookups failed. These tests fail if it is dropped
 * again.
 */
public class PlayGamesBindingTest {

    private static final String[] CLASSES_BOUND_BY_THE_GAME = {
            "com.google.android.gms.games.PlayGames",
            "com.google.android.gms.games.PlayGamesSdk",
            "com.google.android.gms.games.GamesSignInClient",
            "com.google.android.gms.games.gamessignin.AuthResponse",
            "com.google.android.gms.games.gamessignin.AuthScope",
            "com.google.android.gms.games.AnnotatedData",
            "com.google.android.gms.games.RecallAccess",
            "com.google.android.gms.games.achievement.Achievement",
            "com.google.android.gms.games.achievement.AchievementBuffer",
            "com.google.pgsnativesdk.AndroidUtils",
    };

    @Test
    public void everyClassTheGameLooksUpIsOnTheClasspath() {
        for (String name : CLASSES_BOUND_BY_THE_GAME) {
            try {
                Class.forName(name, false, getClass().getClassLoader());
            } catch (ClassNotFoundException missing) {
                fail(name + " is not in the APK, so the game's lookup fails and the identity layer "
                        + "cannot start: " + missing);
            }
        }
    }

    @Test
    public void theSignInClientKeepsTheSignaturesTheGameBinds() throws Exception {
        Class<?> playGames = Class.forName("com.google.android.gms.games.PlayGames");
        Method factory = playGames.getMethod("getGamesSignInClient", Activity.class);
        assertTrue("getGamesSignInClient must stay static", Modifier.isStatic(factory.getModifiers()));

        Class<?> client = Class.forName("com.google.android.gms.games.GamesSignInClient");
        assertEquals(client, factory.getReturnType());
        assertNotNull(client.getMethod("isAuthenticated"));
        assertNotNull(client.getMethod("signIn"));
        assertNotNull(client.getMethod("requestServerSideAccess", String.class, boolean.class));
        assertNotNull(client.getMethod("requestServerSideAccess", String.class, boolean.class, List.class));
    }

    @Test
    public void theOverlayHelperTheGamesAarOmitsIsProvided() throws Exception {
        Class<?> utils = Class.forName("com.google.pgsnativesdk.AndroidUtils");
        Method launch = utils.getMethod("launchIntent", Activity.class, Intent.class, int.class);
        assertTrue("launchIntent is called from native code, so it must be static",
                Modifier.isStatic(launch.getModifiers()));
        assertEquals(void.class, launch.getReturnType());
    }

    @Test
    public void theManifestStillCarriesThePlayGamesAppId() throws IOException {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue("the SDK reads com.google.android.gms.games.APP_ID from the manifest",
                manifest.contains("com.google.android.gms.games.APP_ID"));
        assertTrue("the APP_ID must not be empty",
                manifest.matches("(?s).*com\\.google\\.android\\.gms\\.games\\.APP_ID\"\\s+"
                        + "android:value=\"\\d+\".*"));
    }

    @Test
    public void releaseBuildsKeepBothPackages() throws IOException {
        String rules = read("app/proguard-rules.pro");
        assertTrue("-keep class com.google.android.gms.games.** is missing",
                rules.contains("-keep class com.google.android.gms.games.** { *; }"));
        assertTrue("-keep class com.google.pgsnativesdk.** is missing",
                rules.contains("-keep class com.google.pgsnativesdk.** { *; }"));
    }

    private static String read(String relative) throws IOException {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            Path candidate = dir.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                return new String(Files.readAllBytes(candidate), StandardCharsets.UTF_8);
            }
            dir = dir.getParent();
        }
        throw new IOException("cannot find " + relative);
    }
}
