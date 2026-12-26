package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.format.DateUtils;

import org.chimeramc.client.R;
import org.chimeramc.client.core.minecraft.PlaytimeManager;
import org.chimeramc.client.util.LauncherStorage;
import org.chimeramc.client.util.AppLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds the world the player last had open in an instance, for the Mod Menu's "last world" card.
 *
 * <p>The game keeps each world in {@code minecraftWorlds/<id>/} with its name in
 * {@code levelname.txt}, its save in {@code level.dat} and the picture it shows in its own menu as
 * {@code world_icon.jpeg}. The newest {@code level.dat} is the world last played. Bedrock does not
 * record time per world, so the hours shown are the instance's playtime, and the card says so.
 *
 * <p>The three decisions that can be wrong are pure and unit-tested: which world is newest, how its
 * name is read, and how a picture's pixels are laid out for the native menu.
 */
public final class LastWorldProvider {

    public static final int IMAGE_WIDTH = 256;
    public static final int IMAGE_HEIGHT = 144;
    private static final int MAX_NAME_CHARS = 48;

    private LastWorldProvider() {
    }

    /** One world folder and when it was last saved. */
    static final class WorldEntry {
        final File dir;
        final String folderName;
        final long lastSavedMs;

        WorldEntry(File dir, String folderName, long lastSavedMs) {
            this.dir = dir;
            this.folderName = folderName;
            this.lastSavedMs = lastSavedMs;
        }
    }

    /** What the card shows. */
    public static final class Info {
        public final String name;
        public final String line1;
        public final String line2;
        /** IMAGE_WIDTH x IMAGE_HEIGHT, or null when the world has no picture. */
        public final byte[] rgba;
        public final int width;
        public final int height;
        /** The world's save folder ({@code minecraftWorlds/<id>}), for a stage that wants more. */
        public final File worldDir;

        public Info(String name, String line1, String line2, byte[] rgba, int width, int height,
                    File worldDir) {
            this.name = name;
            this.line1 = line1;
            this.line2 = line2;
            this.rgba = rgba;
            this.width = width;
            this.height = height;
            this.worldDir = worldDir;
        }
    }

    /** The most recently saved world, or null for none. Ties keep the first. */
    static WorldEntry newest(List<WorldEntry> worlds) {
        WorldEntry best = null;
        if (worlds == null) return null;
        for (WorldEntry w : worlds) {
            if (w == null) continue;
            if (best == null || w.lastSavedMs > best.lastSavedMs) best = w;
        }
        return best;
    }

    /**
     * A display name from the raw contents of {@code levelname.txt}: the first line, trimmed and
     * capped, or {@code fallback} when it is blank.
     */
    static String readableName(String raw, String fallback) {
        String name = raw == null ? "" : raw;
        int newline = name.indexOf('\n');
        if (newline >= 0) name = name.substring(0, newline);
        name = name.replace("\r", "").trim();
        if (name.isEmpty()) return fallback == null ? "" : fallback;
        if (name.length() > MAX_NAME_CHARS) name = name.substring(0, MAX_NAME_CHARS).trim();
        return name;
    }

    /** Android's ARGB ints as the byte order a GL texture wants: R, G, B, A per pixel. */
    static byte[] rgbaFromArgb(int[] argb) {
        byte[] out = new byte[argb.length * 4];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            out[i * 4] = (byte) ((p >> 16) & 0xFF);
            out[i * 4 + 1] = (byte) ((p >> 8) & 0xFF);
            out[i * 4 + 2] = (byte) (p & 0xFF);
            out[i * 4 + 3] = (byte) ((p >>> 24) & 0xFF);
        }
        return out;
    }

    /**
     * The card for {@code profileId}, or null when the instance has no world yet. Reads files and
     * decodes a picture, so it must not run on the game's main thread.
     */
    public static Info find(Context context, String profileId) {
        try {
            List<WorldEntry> worlds = new ArrayList<>();
            for (File root : LauncherStorage.getCandidateGameDataDirs(context, profileId, true)) {
                File[] dirs = new File(root, "minecraftWorlds").listFiles(File::isDirectory);
                if (dirs == null) continue;
                for (File dir : dirs) {
                    File level = new File(dir, "level.dat");
                    if (level.isFile()) worlds.add(new WorldEntry(dir, dir.getName(), level.lastModified()));
                }
            }
            WorldEntry world = newest(worlds);
            if (world == null) return null;

            String name = readableName(readFirstChunk(new File(world.dir, "levelname.txt")), world.folderName);
            String line1 = context.getString(R.string.mod_menu_last_world_played,
                    DateUtils.getRelativeTimeSpanString(world.lastSavedMs, System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS).toString());
            long played = profileId == null ? 0L : PlaytimeManager.getTotalMs(profileId);
            String line2 = played > 0L
                    ? context.getString(R.string.mod_menu_last_world_hours, PlaytimeManager.formatPlaytime(played))
                    : "";
            return new Info(name, line1, line2, decodePicture(new File(world.dir, "world_icon.jpeg")),
                    IMAGE_WIDTH, IMAGE_HEIGHT, world.dir);
        } catch (Throwable t) {
            AppLog.warnOnce("LastWorldProvider", "find", "Could not read the last world", t);
            return null;
        }
    }

    private static String readFirstChunk(File file) {
        if (!file.isFile()) return "";
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            char[] buffer = new char[256];
            int read = reader.read(buffer);
            return read <= 0 ? "" : new String(buffer, 0, read);
        } catch (IOException e) {
            return "";
        }
    }

    /** The world's picture, centre-cropped to 16:9 and scaled to the card's size, as RGBA bytes. */
    private static byte[] decodePicture(File file) {
        if (!file.isFile()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= IMAGE_WIDTH && bounds.outHeight / (sample * 2) >= IMAGE_HEIGHT) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap source = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (source == null) return null;
        Bitmap cropped = source;
        Bitmap scaled = null;
        try {
            // Crop to 16:9 around the centre so the card is never stretched.
            int cropWidth = source.getWidth();
            int cropHeight = Math.round(cropWidth * IMAGE_HEIGHT / (float) IMAGE_WIDTH);
            if (cropHeight > source.getHeight()) {
                cropHeight = source.getHeight();
                cropWidth = Math.round(cropHeight * IMAGE_WIDTH / (float) IMAGE_HEIGHT);
            }
            int x = (source.getWidth() - cropWidth) / 2;
            int y = (source.getHeight() - cropHeight) / 2;
            cropped = Bitmap.createBitmap(source, x, y, cropWidth, cropHeight);
            scaled = Bitmap.createScaledBitmap(cropped, IMAGE_WIDTH, IMAGE_HEIGHT, true);
            int[] argb = new int[IMAGE_WIDTH * IMAGE_HEIGHT];
            scaled.getPixels(argb, 0, IMAGE_WIDTH, 0, 0, IMAGE_WIDTH, IMAGE_HEIGHT);
            return rgbaFromArgb(argb);
        } finally {
            if (scaled != null && scaled != cropped) scaled.recycle();
            if (cropped != source) cropped.recycle();
            source.recycle();
        }
    }
}
