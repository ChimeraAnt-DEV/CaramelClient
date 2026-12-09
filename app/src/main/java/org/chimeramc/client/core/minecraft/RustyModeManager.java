package org.chimeramc.client.core.minecraft;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

import org.chimeramc.client.core.mods.fps.FpsModulesService;
import org.chimeramc.client.core.mods.inbuilt.manager.InbuiltModManager;
import org.chimeramc.client.core.mods.inbuilt.model.ModIds;
import org.chimeramc.client.core.versions.GameVersion;
import org.chimeramc.client.settings.PerformancePresetManager;
import org.chimeramc.client.util.ApiLevels;
import org.chimeramc.client.util.AppLog;

/**
 * Applies Rusty mode: a device-aware profile for the instance the player is about to launch.
 *
 * <p>The plan comes from the Rust crate {@code app/src/main/rust/rusty} through
 * {@link RustyModeNative}; when the library is absent the Java mirror {@link RustyModePlan}
 * computes the same rule. The result is written to the instance's own {@code options.txt} (the game
 * applies it on its next load) and to the launcher's own performance preset. It never touches a
 * running frame — that claim belongs to the game's renderer, which the launcher does not own.
 *
 * <p>Two switches gate it: the Rusty mode module in the Mod Menu, and the per-instance switch in
 * the instance settings. Either being off means the launcher leaves the instance alone.
 */
public final class RustyModeManager {

    private static final String TAG = "RustyMode";

    /** The module config key for the aggressiveness slider. Shared with {@code ModConfigSchema}. */
    public static final String CONFIG_AGGRESSION = "rusty_aggression";
    /** The module config key for writing the game options file. */
    public static final String CONFIG_WRITE_OPTIONS = "rusty_write_options";

    private static volatile RustyModePlan.Plan sLastPlan;
    /**
     * Set when the RustyLoader launch path applied the plan. {@link #applyOnLaunch} consumes it so
     * the module gate cannot run afterwards and reset the host intervals the profile just set.
     */
    private static volatile boolean sLoaderProfileApplied;

    private RustyModeManager() {
    }

    /** The most recently applied plan, for the diagnostics row; null before the first launch. */
    public static RustyModePlan.Plan lastPlan() {
        return sLastPlan;
    }

    /** Whether the module is enabled in the Mod Menu. */
    public static boolean isModuleEnabled(Context context) {
        if (context == null) return false;
        try {
            return InbuiltModManager.getInstance(context)
                    .resolveInbuiltModEnabled(ModIds.RUSTY_MODE, false);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Applies the profile for {@code version} if both switches are on.
     *
     * @return true when a plan was applied (the options file may still have been unwritable)
     */
    public static boolean applyOnLaunch(Context context, GameVersion version) {
        if (context == null || version == null) return false;
        if (sLoaderProfileApplied) {
            sLoaderProfileApplied = false;
            return true;
        }
        String instanceId = instanceId(version);
        if (!isModuleEnabled(context)
                || !InstancePreferences.isRustyModeEnabled(context, instanceId)) {
            FpsModulesService.applyRustyIntervals(-1, -1);
            RustyRuntime.stop();
            return false;
        }
        return applyPlan(context, version);
    }

    /**
     * Applies the device-aware performance plan for a launch that chose RustyLoader.
     *
     * <p>The loader is the performance choice, so its contract is the profile; the Rusty mode
     * module switch is not required. The plan is still a visible settings write: it lowers the
     * instance's view and particle distance, caps the frame rate and turns off clouds, fancy skies,
     * smooth lighting and view bobbing in {@code options.txt}, which the game applies on its next
     * load. It is the same rule {@link #applyOnLaunch} uses, not a second policy.
     *
     * @return true when a plan was applied (the options file may still have been unwritable)
     */
    public static boolean applyForRustyLoader(Context context, GameVersion version) {
        if (context == null || version == null) return false;
        boolean applied = applyPlan(context, version);
        if (applied) sLoaderProfileApplied = true;
        return applied;
    }

    private static boolean applyPlan(Context context, GameVersion version) {
        try {
            RustyModePlan.Plan plan = planFor(context, version);
            sLastPlan = plan;
            // The plan's host cadence is real: PlaytimeManager applies the FPS host plan on session
            // start, and the merge only ever slows the launcher down.
            FpsModulesService.applyRustyIntervals(plan.overlayMs, plan.backgroundMs);
            boolean wrote = false;
            if (writeOptionsEnabled(context)) {
                wrote = InstanceOptionsStore.write(context, version, plan.options());
            }
            PerformancePresetManager.apply(context,
                    "BATTERY".equals(plan.preset)
                            ? PerformancePresetManager.Preset.BATTERY
                            : PerformancePresetManager.Preset.PERFORMANCE);
            // From here the launcher also reacts while the game runs: it watches the frame rate and
            // sheds its own work as soon as the game starts to struggle or the device runs hot.
            RustyRuntime.start(targetFps(context, version));
            AppLog.info(TAG, "Applied " + RustyModePlan.describe(plan)
                    + (wrote ? " (options written)" : " (options unchanged)"));
            return true;
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "applyPlan", "The performance plan could not be applied", t);
            return false;
        }
    }

    /** The plan for an instance, without applying it (diagnostics and tests). */
    public static RustyModePlan.Plan planFor(Context context, GameVersion version) {
        RustyModePlan.Input input = inputFor(context, version);
        if (org.chimeramc.client.settings.FeatureSettings.getInstance().isForceJavaRustyPlanner()) {
            return RustyModePlan.compute(input);
        }
        RustyModePlan.Plan nativePlan = RustyModePlan.decode(RustyModeNative.plan(input.encode()));
        return nativePlan != null ? nativePlan : RustyModePlan.compute(input);
    }

    private static boolean writeOptionsEnabled(Context context) {
        try {
            return InbuiltModManager.getInstance(context)
                    .getModConfigBool(CONFIG_WRITE_OPTIONS, true);
        } catch (Throwable t) {
            return true;
        }
    }

    private static RustyModePlan.Input inputFor(Context context, GameVersion version) {
        RustyModePlan.Input input = new RustyModePlan.Input();
        input.ramMb = totalRamMb(context);
        input.cores = Runtime.getRuntime().availableProcessors();
        input.sdk = Build.VERSION.SDK_INT;
        input.aggression = aggression(context);
        input.targetFps = targetFps(context, version);
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (power != null) {
            input.batterySaver = power.isPowerSaveMode();
            input.thermal = thermalLevel(power);
        }
        input.lowMemory = isLowMemory(context);
        return input;
    }

    private static int aggression(Context context) {
        try {
            return InbuiltModManager.getInstance(context).getModConfigInt(CONFIG_AGGRESSION, 70);
        } catch (Throwable t) {
            return 70;
        }
    }

    private static int targetFps(Context context, GameVersion version) {
        String stored = InstanceOptionsStore.get(context, version, "gfx_max_framerate");
        if (stored != null) {
            try {
                int parsed = Integer.parseInt(stored.trim());
                if (parsed > 0) return parsed;
            } catch (NumberFormatException e) {
                AppLog.warnOnce(TAG, "targetFps",
                        "The instance's max framerate is unreadable; using 60", e);
            }
        }
        return 60;
    }

    private static int totalRamMb(Context context) {
        ActivityManager manager =
                (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return 4096;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        long mb = info.totalMem / (1024L * 1024L);
        return mb <= 0 ? 4096 : (int) Math.min(Integer.MAX_VALUE, mb);
    }

    private static boolean isLowMemory(Context context) {
        ActivityManager manager =
                (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return false;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        return info.lowMemory;
    }

    /**
     * Maps the platform thermal status onto the planner's four levels. The platform reports seven
     * (none, light, moderate, severe, critical, emergency, shutdown); the planner only needs to
     * distinguish "warm" (2) from "throttling" (3), so the last three collapse into 3.
     */
    @SuppressLint("NewApi") // guarded by ApiLevels.atLeastQ(); lint cannot see through it
    private static int thermalLevel(PowerManager power) {
        if (!ApiLevels.atLeastQ()) return 0;
        int status = power.getCurrentThermalStatus();
        if (status >= 4) return 3;
        if (status >= 2) return 2;
        return status;
    }

    /** The stable id the per-instance preferences are keyed by. */
    public static String instanceId(GameVersion version) {
        if (version == null) return "default";
        if (version.directoryName != null && !version.directoryName.isEmpty()) {
            return version.directoryName;
        }
        return version.displayName == null ? "default" : version.displayName;
    }
}
