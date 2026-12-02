package org.chimeramc.client.core.minecraft;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * A {@code minecraft://} URI waiting to be handed to the game on its next launch.
 *
 * <p>The launcher can start the game, but the server to join has to reach Bedrock's own
 * {@code processIntent()}, which reads {@code ACTION_VIEW} data. A server tap therefore stores the
 * connect URI here and {@link MinecraftLauncher} attaches it to the game intent.
 */
public final class PendingGameUri {

    private static final String PREFS = "pending_game_uri";
    private static final String KEY_URI = "uri";

    private PendingGameUri() {
    }

    public static void put(Context context, String uri) {
        if (uri == null || uri.trim().isEmpty()) return;
        prefs(context).edit().putString(KEY_URI, uri).apply();
    }

    /** Reads and clears the URI, so a later ordinary launch cannot replay it. */
    public static String take(Context context) {
        SharedPreferences prefs = prefs(context);
        String uri = prefs.getString(KEY_URI, null);
        if (uri != null) prefs.edit().remove(KEY_URI).apply();
        return uri;
    }

    public static void clear(Context context) {
        prefs(context).edit().remove(KEY_URI).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
