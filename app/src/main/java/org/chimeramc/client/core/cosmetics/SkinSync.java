package org.chimeramc.client.core.cosmetics;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.chimeramc.client.core.auth.storage.XalExporter;
import org.chimeramc.client.util.AppLog;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Keeps the Cosmetics skin in step with the skin the player has on in their instance.
 *
 * <p>The chain is: the skin on in the instance, captured while the game runs, is stored for that
 * instance, and the Cosmetics tab shows the stored skin of the instance that is selected. It used
 * to be one global cache, so a different instance (or a guest session) overwrote it and the tab
 * fell back to a default character.
 *
 * <p>Two rules decide what is stored:
 * <ul>
 *   <li><b>Only a signed-in session counts.</b> A game that is not signed in shows a guest
 *       character, and that must never become the player's cosmetics skin. Signing in on the
 *       instance is what starts the sync.</li>
 *   <li><b>A plain default skin is not stored.</b> It carries no information, and keeping it would
 *       hide the account skin the tab can fall back to.</li>
 * </ul>
 *
 * <p>Everything here is best-effort and fail-closed: any error means "no synced skin", never a
 * crash.
 */
public final class SkinSync {

    private static final String TAG = "SkinSync";
    private static final String DIR = "skin_sync";
    /** How often the running game is asked for its skin. Cheap, but there is no need to hurry. */
    static final long POLL_INTERVAL_MS = 4000L;

    private static volatile String activeProfileId;
    private static volatile String selectedProfileId;
    private static volatile long lastPollMs;

    private SkinSync() {
    }

    /** The instance the running game belongs to. Set when a session starts. */
    public static void setActiveProfile(String profileId) {
        activeProfileId = profileId;
    }

    /** The instance the running game belongs to, or null when no game is running. */
    public static String activeProfile() {
        return activeProfileId;
    }

    /** The instance picked in the launcher, whose skin the Cosmetics tab shows. */
    public static void setSelectedProfile(String profileId) {
        selectedProfileId = profileId;
    }

    /**
     * Whether a capture should be stored.
     *
     * <p>Pure, so the two rules above are pinned by a unit test.
     */
    static boolean shouldStore(boolean signedIn, boolean looksLikeDefault) {
        return signedIn && !looksLikeDefault;
    }

    /** A file-name-safe form of a profile id. */
    static String safeName(String profileId) {
        return profileId == null ? "" : profileId.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** True when the game has a Microsoft account to sign in with (exported or signed in by hand). */
    public static boolean signedInOnInstance(Context context) {
        try {
            String id = XalExporter.currentAccountId(context);
            return id != null && !id.trim().isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Stores a skin the running game just captured, for the active instance.
     *
     * <p>Called by the capture feed whenever it decodes a skin.
     */
    public static void onCapture(Context context, PlayerSkinProvider.SkinBitmap skin) {
        try {
            String profile = activeProfileId;
            if (context == null || profile == null || skin == null || skin.bitmap == null) return;
            boolean isDefault = false;
            Bitmap steve = PlayerSkinProvider.steveSkinFromAssets(context);
            if (steve != null) {
                isDefault = steve.sameAs(PlayerSkinProvider.normalise(skin.bitmap));
            }
            if (!shouldStore(signedInOnInstance(context), isDefault)) return;
            File dir = new File(context.getFilesDir(), DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            String name = safeName(profile);
            File png = new File(dir, name + ".png");
            ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024);
            skin.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            byte[] bytes = out.toByteArray();
            if (png.isFile() && Arrays.equals(Files.readAllBytes(png.toPath()), bytes)) return; // unchanged
            File tmp = new File(dir, name + ".png.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
            }
            if (!tmp.renameTo(png)) {
                tmp.delete();
                return;
            }
            JSONObject meta = new JSONObject().put("slim", skin.slim).put("stamp", System.currentTimeMillis());
            Files.write(new File(dir, name + ".json").toPath(),
                    meta.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "onCapture", "Could not store the synced skin", t);
        }
    }

    /**
     * Asks the running game for its skin, at most every few seconds.
     *
     * <p>Called from the game's frame tick. Reading is what makes the feed store a changed skin, so
     * a skin changed in the Dressing Room reaches the launcher without anything else prompting it.
     */
    public static void poll(Context context) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastPollMs < POLL_INTERVAL_MS) return;
        lastPollMs = now;
        try {
            GameSkinSource.read(context);
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "poll", "Polling the game's skin failed", t);
        }
    }

    /** The synced skin of the selected instance, or null when it has none. */
    public static PlayerSkinProvider.SkinBitmap readSelected(Context context) {
        try {
            String profile = selectedProfileId;
            if (context == null || profile == null) return null;
            File dir = new File(context.getFilesDir(), DIR);
            File png = new File(dir, safeName(profile) + ".png");
            if (!png.isFile()) return null;
            Bitmap decoded = BitmapFactory.decodeFile(png.getAbsolutePath());
            if (decoded == null) return null;
            boolean slim = false;
            File metaFile = new File(dir, safeName(profile) + ".json");
            if (metaFile.isFile()) {
                slim = new JSONObject(new String(Files.readAllBytes(metaFile.toPath()),
                        StandardCharsets.UTF_8)).optBoolean("slim", false);
            }
            return new PlayerSkinProvider.SkinBitmap(PlayerSkinProvider.normalise(decoded), false, false,
                    "Your skin in this instance", slim);
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "readSelected", "Could not read the synced skin", t);
            return null;
        }
    }

    /**
     * A value that changes whenever the selected instance's synced skin does, for a view to watch.
     * Zero when there is none.
     */
    public static long selectedStamp(Context context) {
        try {
            String profile = selectedProfileId;
            if (context == null || profile == null) return 0L;
            File png = new File(new File(context.getFilesDir(), DIR), safeName(profile) + ".png");
            return png.isFile() ? png.lastModified() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }
}
