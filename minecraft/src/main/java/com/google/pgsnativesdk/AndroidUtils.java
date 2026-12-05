package com.google.pgsnativesdk;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.util.Log;

/**
 * The one Play Games helper the game calls by name but the games AAR does not ship.
 *
 * <p>{@code libminecraftpe.so} resolves {@code com/google/pgsnativesdk/AndroidUtils} and calls
 * {@code launchIntent(Activity, Intent, int)} to start the Play Games overlay from native code.
 * The lookup is logged as {@code LaunchIntent: GetClass(AndroidUtils)}; a failed lookup leaves the
 * JNI thread with a pending {@code ClassNotFoundException}, which breaks the calls that follow it.
 *
 * <p>The behaviour is the game's own: hand the intent to the UI thread and start it for a result,
 * logging the two exceptions {@code startActivityForResult} can throw.
 */
public final class AndroidUtils {

    private static final String TAG = "AndroidUtils";

    private AndroidUtils() {
    }

    public static void launchIntent(Activity activity, Intent intent, int requestCode) {
        if (activity == null) {
            Log.e(TAG, "Activity is null, cannot launch intent.");
            return;
        }
        if (intent == null) {
            Log.e(TAG, "Intent is null, cannot launch intent.");
            return;
        }
        activity.runOnUiThread(() -> {
            Log.d(TAG, "Attempting to launch intent on main thread: " + intent);
            try {
                activity.startActivityForResult(intent, requestCode);
            } catch (SecurityException e) {
                Log.e(TAG, "Security exception for intent: " + intent, e);
            } catch (ActivityNotFoundException e) {
                Log.e(TAG, "Activity not found for intent: " + intent, e);
            }
        });
    }
}
