package org.chimeramc.client.core.minecraft;

import android.os.SystemClock;

import org.chimeramc.client.core.mods.fps.FpsModulesService;
import org.chimeramc.client.settings.ThermalGovernor;
import org.chimeramc.client.util.AppLog;

import java.util.Arrays;

/**
 * Rusty mode while the game is being played.
 *
 * <p>{@link RustyModeManager} plans once, at launch. This is the part that reacts: it measures the
 * frames the game is producing, asks the Rust governor ({@link RustyGovernor} is the fallback) for
 * a shed level about once a second, and applies the level to the work the launcher owns.
 *
 * <p>What a level does is deliberately limited to what the launcher really controls: how often its
 * own overlays tick and how often its background work runs. Level 0 clears every override. It does
 * not change the game's renderer or options, and the status text says so rather than implying a
 * frame-rate gain it cannot guarantee.
 *
 * <p>Cheap when idle: {@link #onFrame} returns after one volatile read when Rusty mode is off.
 */
public final class RustyRuntime {

    private static final String TAG = "RustyRuntime";
    private static final int WINDOW = 180;
    private static final long EVALUATE_EVERY_MS = 1000L;
    /** A gap longer than this is a pause or a loading screen, not a slow frame. */
    private static final long MAX_FRAME_NS = 1_000_000_000L;

    private static final long[] FRAME_NS = new long[WINDOW];
    private static volatile boolean active;
    private static int count;
    private static int next;
    private static long lastFrameNs;
    private static long lastEvaluateMs;
    private static int targetFps = 60;
    private static RustyGovernor.State state = new RustyGovernor.State();
    private static volatile String status = "";

    private RustyRuntime() {
    }

    /** Starts governing for a session. {@code target} is the instance's frame-rate goal. */
    public static synchronized void start(int target) {
        targetFps = target;
        state = new RustyGovernor.State();
        count = 0;
        next = 0;
        lastFrameNs = 0L;
        lastEvaluateMs = SystemClock.elapsedRealtime();
        status = "Rusty mode is watching the frame rate";
        active = true;
    }

    /** Stops governing and clears every override, so the launcher returns to its normal cadence. */
    public static synchronized void stop() {
        JoinGuard.end();
        if (!active) return;
        active = false;
        FpsModulesService.applyRustyIntervals(-1L, -1L);
        status = "";
    }

    /** One line for diagnostics: the current level and what the governor last did. */
    public static String status() {
        return status;
    }

    /** Called once per game frame from the game tick. */
    public static void onFrame(long nowNs) {
        if (!active) return;
        // A server join is the heaviest moment of the session: the game is applying a server pack
        // while its own loading UI draws. Hold the launcher at the top shed level and skip the
        // frame-rate window entirely, so the guard is judged on the join, not on the launcher.
        if (JoinGuard.isActive()) {
            if (state.level != RustyGovernor.MAX_LEVEL) {
                state.level = RustyGovernor.MAX_LEVEL;
                FpsModulesService.applyRustyIntervals(250L, 30_000L);
                status = "join grace: launcher work paused";
            }
            lastFrameNs = nowNs;
            count = 0;
            return;
        }
        if (lastFrameNs != 0L) {
            long dt = nowNs - lastFrameNs;
            if (dt > 0L && dt < MAX_FRAME_NS) {
                FRAME_NS[next] = dt;
                next = (next + 1) % WINDOW;
                if (count < WINDOW) count++;
            }
        }
        lastFrameNs = nowNs;
        long nowMs = SystemClock.elapsedRealtime();
        if (nowMs - lastEvaluateMs >= EVALUATE_EVERY_MS) {
            lastEvaluateMs = nowMs;
            evaluate(nowMs);
        }
    }

    private static void evaluate(long nowMs) {
        if (count < 30) return;                       // not enough frames for a fair reading
        long[] copy = Arrays.copyOf(FRAME_NS, count);
        long sum = 0L;
        for (long v : copy) sum += v;
        Arrays.sort(copy);
        int fps = (int) Math.round(count * 1_000_000_000.0 / sum);
        long p99 = copy[Math.min(copy.length - 1, (int) Math.floor(copy.length * 0.99))];
        int lowFps = p99 > 0 ? (int) Math.round(1_000_000_000.0 / p99) : fps;

        RustyGovernor.Sample sample = new RustyGovernor.Sample();
        sample.fps = fps;
        sample.lowFps = lowFps;
        sample.thermal = Math.max(0, Math.min(3, ThermalGovernor.severity()));
        sample.targetFps = targetFps;
        sample.nowMs = nowMs;

        RustyGovernor.Decision decision = RustyGovernor.decode(
                RustyModeNative.govern(RustyGovernor.encode(state, sample)));
        boolean viaRust = decision != null;
        if (decision == null) decision = RustyGovernor.step(state, sample);

        int before = state.level;
        state = decision.state;
        status = "Rusty level " + state.level + " (" + fps + " fps, low " + lowFps + "), "
                + decision.reason + (viaRust ? "" : " [Java governor]");
        if (state.level != before) {
            FpsModulesService.applyRustyIntervals(decision.overlayMs, decision.backgroundMs);
            AppLog.info(TAG, status);
        }
    }
}
