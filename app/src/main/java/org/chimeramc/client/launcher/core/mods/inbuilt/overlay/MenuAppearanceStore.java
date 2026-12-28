package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.regex.Pattern;

/**
 * Saves the Mod Menu's appearance (accent, panel colour, glass, text contrast).
 *
 * <p>The menu draws in the sweetloader, which has no storage of its own, so it raises an
 * "appearance" event with an encoded string and the launcher keeps it here. The string is checked
 * before it is stored or handed back, because it is pushed into native code on every launch.
 */
final class MenuAppearanceStore {

    private static final String PREFS = "mod_menu_appearance";
    private static final String KEY = "encoded";
    /** {@code accent=RRGGBB;panel=RRGGBB;glass=N;on=0|1;text=0|1|2;fs=F;ms=F;cr=N;shd=0|1;ff=0|1}, subset, any order. */
    private static final Pattern VALID = Pattern.compile(
            "(?:(?:accent|panel)=[0-9A-Fa-f]{1,6}|glass=\\d{1,3}|on=[01]|text=[0-2]|fs=[0-9.]+|ms=[0-9.]+|cr=\\d{1,2}|shd=[01]|ff=[01])(?:;(?:(?:accent|panel)=[0-9A-Fa-f]{1,6}|glass=\\d{1,3}|on=[01]|text=[0-2]|fs=[0-9.]+|ms=[0-9.]+|cr=\\d{1,2}|shd=[01]|ff=[01]))*;?");

    private static final Pattern CR = Pattern.compile("(?:^|;)cr=(\\d{1,2})(?:;|$)");

    private MenuAppearanceStore() {
    }

    /** Whether {@code encoded} is a well-formed appearance string of sane length. */
    static boolean isValid(String encoded) {
        if (encoded == null || encoded.length() > 128) return false;
        if (!VALID.matcher(encoded).matches()) return false;
        // The corner radius slider is 8-24 dp; the syntax check above accepts any 1-2 digits.
        java.util.regex.Matcher m = CR.matcher(encoded);
        while (m.find()) {
            int radius = Integer.parseInt(m.group(1));
            if (radius < 8 || radius > 24) return false;
        }
        return true;
    }

    /** The saved string, or null when nothing valid is saved. */
    static String load(Context context) {
        if (context == null) return null;
        String saved = prefs(context).getString(KEY, null);
        return isValid(saved) ? saved : null;
    }

    /** Saves {@code encoded} if it is well formed. Returns whether it was stored. */
    static boolean save(Context context, String encoded) {
        if (context == null || !isValid(encoded)) return false;
        prefs(context).edit().putString(KEY, encoded).apply();
        return true;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
