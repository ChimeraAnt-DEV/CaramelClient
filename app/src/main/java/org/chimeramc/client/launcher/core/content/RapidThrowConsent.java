package org.chimeramc.client.launcher.core.content;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Remembers that the player has been shown the rapid-throw warning and accepted it.
 *
 * <p>The acceptance is per install and is never implied by a default: the checkbox does nothing
 * until the warning has been read once. Resetting it is deliberate — a reinstall, or clearing app
 * data, asks again.
 */
public final class RapidThrowConsent {

    private static final String PREFS = "caramel_pvp_macro";
    private static final String KEY = "rapid_throw_accepted";

    private RapidThrowConsent() {
    }

    public static boolean isAccepted(Context context) {
        return context != null && prefs(context).getBoolean(KEY, false);
    }

    public static void accept(Context context) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY, true).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
