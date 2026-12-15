package org.chimeramc.client.core.replay;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The switch that decides whether the game process records a packet replay, and the note it reads.
 *
 * <p>The recorder runs inside the game process, so this class does two things rather than one: it
 * persists the user's choice, and it writes the JSON note that the native side reads at hook-install
 * time. Writing the note on every launch (not only on change) is deliberate — a stale note from a
 * previous launch must never outlive the setting that produced it.
 */
public final class PacketReplaySettings {

    private static final String PREFS = "packet_replay";
    private static final String KEY_ENABLED = "enabled";

    private PacketReplaySettings() {
    }

    /** Where finished recordings are written. */
    public static File directory(Context context) {
        return new File(context.getFilesDir(), "replays");
    }

    /** The note the native runtime reads. Its path is passed at launch. */
    public static File configFile(Context context) {
        return new File(context.getFilesDir(), "replay_config.json");
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(KEY_ENABLED, false);
    }

    /**
     * Turns recording on or off. Returns the error text when the note could not be written, so a
     * caller can show it rather than a switch that silently does nothing.
     */
    public static String setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        return writeConfig(context);
    }

    /**
     * Writes the note for the current setting. Called at launch before the game libraries load.
     *
     * @return "" on success, or a message naming what went wrong.
     */
    public static String writeConfig(Context context) {
        final File directory = directory(context);
        //noinspection ResultOfMethodCallIgnored
        directory.mkdirs();

        final boolean enabled = isEnabled(context);
        final JSONObject document = new JSONObject();
        try {
            document.put("enabled", enabled);
            document.put("directory", directory.getAbsolutePath());
        } catch (JSONException e) {
            return "The replay note could not be built: " + e.getMessage();
        }

        final File target = configFile(context);
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(document.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            return "The replay note could not be written to " + target + ": " + e.getMessage();
        }
        return "";
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
