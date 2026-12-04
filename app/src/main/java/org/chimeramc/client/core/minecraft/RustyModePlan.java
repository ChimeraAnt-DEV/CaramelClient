package org.chimeramc.client.core.minecraft;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The Java mirror of the Rusty mode planner.
 *
 * <p>The Rust crate {@code app/src/main/rust/rusty} is the source of truth; this class exists so
 * the module still produces a plan when the native library is absent (a 32-bit build, a failed
 * load, a host unit test). The two implementations carry the same rule, and
 * {@code RustyModePlanTest} pins the values that matter.
 *
 * <p>The plan is a set of <em>game options</em> the launcher writes to the instance's
 * {@code options.txt} plus two <em>host</em> intervals. It is deliberately not a live renderer
 * hook: Bedrock's renderer is a prebuilt binary, and the honest claim is that this tunes the
 * instance's own settings and the launcher's own work.
 */
public final class RustyModePlan {

    /** The device facts the planner reads. */
    public static final class Input {
        public int ramMb = 4096;
        public int cores = 8;
        public int sdk = 28;
        /** 0 none, 1 light, 2 moderate, 3 severe (PowerManager thermal status). */
        public int thermal;
        public boolean batterySaver;
        public boolean lowMemory;
        /** 0 leaves the game alone, 100 is the most aggressive profile. */
        public int aggression = 70;
        public int targetFps = 60;

        public String encode() {
            return "ram_mb=" + ramMb
                    + ";cores=" + cores
                    + ";sdk=" + sdk
                    + ";thermal=" + thermal
                    + ";battery_saver=" + (batterySaver ? 1 : 0)
                    + ";low_memory=" + (lowMemory ? 1 : 0)
                    + ";aggression=" + aggression
                    + ";target_fps=" + targetFps;
        }
    }

    /** The profile the launcher applies. */
    public static final class Plan {
        public final int renderDistance;
        public final int particleDistance;
        public final int maxFramerate;
        public final boolean clouds;
        public final boolean fancySkies;
        public final boolean smoothLighting;
        public final boolean viewBobbing;
        public final long overlayMs;
        public final long backgroundMs;
        public final String preset;
        public final String reason;

        Plan(int renderDistance, int particleDistance, int maxFramerate, boolean clouds,
             boolean fancySkies, boolean smoothLighting, boolean viewBobbing, long overlayMs,
             long backgroundMs, String preset, String reason) {
            this.renderDistance = renderDistance;
            this.particleDistance = particleDistance;
            this.maxFramerate = maxFramerate;
            this.clouds = clouds;
            this.fancySkies = fancySkies;
            this.smoothLighting = smoothLighting;
            this.viewBobbing = viewBobbing;
            this.overlayMs = overlayMs;
            this.backgroundMs = backgroundMs;
            this.preset = preset;
            this.reason = reason;
        }

        /** The exact {@code options.txt} keys the game reads on its next load. */
        public Map<String, String> options() {
            Map<String, String> out = new LinkedHashMap<>();
            out.put("gfx_viewdistance", String.valueOf(renderDistance));
            out.put("gfx_particleviewdistance", String.valueOf(particleDistance));
            out.put("gfx_max_framerate", String.valueOf(maxFramerate));
            out.put("gfx_toggleclouds", clouds ? "1" : "0");
            out.put("gfx_fancyskies", fancySkies ? "1" : "0");
            out.put("gfx_smoothlighting", smoothLighting ? "1" : "0");
            out.put("gfx_viewbobbing", viewBobbing ? "1" : "0");
            return out;
        }

        /** {@code k=v;k=v}, the wire shape the native library returns. */
        public String encode() {
            return "render_distance=" + renderDistance
                    + ";particle_distance=" + particleDistance
                    + ";max_framerate=" + maxFramerate
                    + ";clouds=" + (clouds ? 1 : 0)
                    + ";fancy_skies=" + (fancySkies ? 1 : 0)
                    + ";smooth_lighting=" + (smoothLighting ? 1 : 0)
                    + ";view_bobbing=" + (viewBobbing ? 1 : 0)
                    + ";overlay_ms=" + overlayMs
                    + ";background_ms=" + backgroundMs
                    + ";preset=" + preset
                    + ";reason=" + reason;
        }
    }

    private RustyModePlan() {
    }

    /** The one rule, mirroring {@code rusty-core::plan}. */
    public static Plan compute(Input input) {
        Input in = input == null ? new Input() : input;
        int aggression = clamp(in.aggression, 0, 100);
        int thermal = clamp(in.thermal, 0, 3);
        int targetFps = clamp(in.targetFps, 30, 240);

        int render;
        if (in.ramMb < 3072) {
            render = 6;
        } else if (in.ramMb < 4096) {
            render = 8;
        } else if (in.ramMb < 6144) {
            render = 10;
        } else {
            render = 12;
        }
        render -= (aggression * 4 + 50) / 100;
        if (thermal >= 2) render -= 2;
        if (thermal >= 3) render -= 2;
        if (in.batterySaver || in.lowMemory) render -= 2;
        render = clamp(render, 4, 16);

        int particle = render - 2;
        if (aggression >= 70) particle -= 1;
        if (thermal >= 2) particle -= 1;
        particle = clamp(particle, 2, 10);

        int maxFramerate;
        if (thermal >= 3 || in.batterySaver || in.lowMemory) {
            maxFramerate = Math.min(targetFps, 30);
        } else if (thermal >= 2) {
            maxFramerate = Math.min(targetFps, 60);
        } else {
            maxFramerate = targetFps;
        }

        long overlayMs = aggression >= 80 ? 48L : aggression >= 50 ? 32L : aggression >= 25 ? 16L : 0L;
        long backgroundMs = aggression >= 80 ? 300_000L
                : aggression >= 50 ? 120_000L : aggression >= 25 ? 60_000L : 0L;
        String preset = thermal >= 2 || in.batterySaver || in.lowMemory
                ? "BATTERY" : "PERFORMANCE";
        String reason;
        if (in.lowMemory) {
            reason = "low_memory";
        } else if (in.batterySaver) {
            reason = "battery_saver";
        } else if (thermal >= 3) {
            reason = "thermal_throttled";
        } else if (thermal >= 2) {
            reason = "thermal_warm";
        } else if (aggression >= 80) {
            reason = "aggressive";
        } else if (aggression <= 20) {
            reason = "gentle";
        } else {
            reason = "device_profile";
        }

        return new Plan(render, particle, maxFramerate, aggression < 50, aggression < 70, true,
                aggression < 60, overlayMs, backgroundMs, preset, reason);
    }

    /**
     * Decodes the native library's {@code k=v;k=v} document. Returns null when a required field is
     * missing, so a truncated or malformed native reply falls back to {@link #compute}.
     */
    public static Plan decode(String text) {
        if (text == null || text.isEmpty()) return null;
        Map<String, String> map = new LinkedHashMap<>();
        for (String part : text.split(";")) {
            int equals = part.indexOf('=');
            if (equals > 0) {
                map.put(part.substring(0, equals).trim(), part.substring(equals + 1).trim());
            }
        }
        try {
            Integer render = integer(map, "render_distance");
            Integer particle = integer(map, "particle_distance");
            Integer fps = integer(map, "max_framerate");
            Long overlay = longValue(map, "overlay_ms");
            Long background = longValue(map, "background_ms");
            String preset = map.get("preset");
            String reason = map.get("reason");
            if (render == null || particle == null || fps == null || overlay == null
                    || background == null || preset == null || reason == null) {
                return null;
            }
            return new Plan(render, particle, fps, bool(map.get("clouds")),
                    bool(map.get("fancy_skies")), bool(map.get("smooth_lighting")),
                    bool(map.get("view_bobbing")), overlay, background, preset, reason);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Integer integer(Map<String, String> map, String key) {
        try {
            return Integer.parseInt(map.get(key));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Long longValue(Map<String, String> map, String key) {
        try {
            return Long.parseLong(map.get(key));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean bool(String value) {
        return "1".equals(value) || "true".equalsIgnoreCase(value);
    }

    private static int clamp(int value, int low, int high) {
        return Math.max(low, Math.min(high, value));
    }

    /** A short, honest description of what the plan changes. */
    public static String describe(Plan plan) {
        if (plan == null) return "No plan";
        return String.format(Locale.ROOT,
                "View distance %d, particles %d, cap %d fps, %s (%s)",
                plan.renderDistance, plan.particleDistance, plan.maxFramerate,
                plan.preset.toLowerCase(Locale.ROOT), plan.reason);
    }
}
