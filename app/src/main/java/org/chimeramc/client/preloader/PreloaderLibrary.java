package org.chimeramc.client.preloader;

import android.content.Context;
import android.util.Log;

/**
 * Chooses which preloader library this process loads.
 *
 * <p>SweetLoader and RustyLoader export the same JNI surface, so exactly one may be loaded per
 * process: loading both would leave every native lookup resolving to whichever library the linker
 * saw first. The launcher writes the selection and loads the chosen library before the launch path
 * makes its first {@code PreloaderInput} call; the game activity runs in the same process, so it
 * uses that copy. A process that has already loaded a library keeps it; changing the choice takes
 * effect on the next app start.
 */
public final class PreloaderLibrary {
    public static final String SWEETLOADER = "sweetloader";
    public static final String RUSTYLOADER = "rustyloader";

    private static final String TAG = "PreloaderLibrary";
    private static final String PREFS = "caramel_preloader";
    private static final String KEY = "library";

    // RustyLoader is the client's own fork. A fresh install must run it, not the older SweetLoader
    // it forked from; an explicit saved choice still wins.
    private static volatile String selected = RUSTYLOADER;
    private static volatile String loaded;

    private PreloaderLibrary() {}

    /** Reads the saved choice. Call before the first JNI call in this process. */
    public static synchronized void init(Context context) {
        String stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, RUSTYLOADER);
        selected = normalize(stored);
    }

    /** Saves and applies a choice, for the launcher process that is about to start the game. */
    public static synchronized void select(Context context, String library) {
        selected = normalize(library);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, selected).apply();
        if (loaded != null && !loaded.equals(selected)) {
            // The process already has the other library's JNI surface; loading the second would
            // leave symbol resolution ambiguous. The saved choice takes effect on the next start.
            Log.w(TAG, "lib" + loaded + ".so is already loaded; lib" + selected
                    + ".so takes effect after an app restart");
        }
    }

    public static String selected() {
        return selected;
    }

    /**
     * The library this process actually runs on: the loaded one when something already loaded it,
     * the saved choice otherwise.
     *
     * <p>Callers that pick an activity whose manifest names a library must use this, not
     * {@link #selected()}: after a mid-process change the saved choice and the loaded library
     * disagree, and the activity has to match what is mapped or a second preloader gets loaded.
     */
    public static synchronized String active() {
        return loaded != null ? loaded : selected;
    }

    /**
     * Loads the selected library once.
     *
     * @return true when this process has a preloader JNI surface; false when the selected library
     *         is not packaged, which the caller must treat as "no native features" rather than
     *         calling into it.
     */
    public static synchronized boolean load() {
        if (loaded != null) return true;
        String name = selected;
        try {
            System.loadLibrary(name);
            loaded = name;
            return true;
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to load lib" + name + ".so", e);
            return false;
        }
    }

    private static String normalize(String library) {
        return RUSTYLOADER.equals(library) ? RUSTYLOADER : SWEETLOADER;
    }
}
