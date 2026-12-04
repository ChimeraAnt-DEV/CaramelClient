package org.chimeramc.client.core.minecraft;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The per-instance switches that are not game options and not part of the version record.
 *
 * <p>They live in their own preference file keyed by the instance's directory name, so adding one
 * cannot grow {@code GameVersion} or {@code VersionManager} and cannot leak between instances. The
 * defaults are the safe ones: Rusty mode is offered but only acts when the module is also enabled;
 * keeping the screen on and applying a preset are off until asked for.
 */
public final class InstancePreferences {

    private static final String PREFS_NAME = "instance_preferences";
    private static final String KEY_RUSTY_MODE = "rusty_mode_";
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on_";
    private static final String KEY_APPLY_PRESET = "apply_performance_preset_";

    private InstancePreferences() {
    }

    /** Rusty mode for this instance; on by default so enabling the module is enough. */
    public static boolean isRustyModeEnabled(Context context, String instanceId) {
        return prefs(context).getBoolean(KEY_RUSTY_MODE + key(instanceId), true);
    }

    public static void setRustyModeEnabled(Context context, String instanceId, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_RUSTY_MODE + key(instanceId), enabled).apply();
    }

    /** Whether the game activity should hold the screen awake for this instance. */
    public static boolean isKeepScreenOnEnabled(Context context, String instanceId) {
        return prefs(context).getBoolean(KEY_KEEP_SCREEN_ON + key(instanceId), false);
    }

    public static void setKeepScreenOnEnabled(Context context, String instanceId, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_KEEP_SCREEN_ON + key(instanceId), enabled).apply();
    }

    /** Whether a session should apply the Performance preset before the game starts. */
    public static boolean isApplyPerformancePresetEnabled(Context context, String instanceId) {
        return prefs(context).getBoolean(KEY_APPLY_PRESET + key(instanceId), false);
    }

    public static void setApplyPerformancePresetEnabled(Context context, String instanceId,
                                                        boolean enabled) {
        prefs(context).edit().putBoolean(KEY_APPLY_PRESET + key(instanceId), enabled).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String key(String instanceId) {
        return instanceId == null || instanceId.isEmpty() ? "default" : instanceId;
    }
}
