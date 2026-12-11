package org.chimeramc.client.core.minecraft;

import android.os.SystemClock;

import org.chimeramc.client.preloader.PreloaderInput;
import org.chimeramc.client.util.AppExecutors;
import org.chimeramc.client.util.AppLog;

/**
 * A short grace window around a server join.
 *
 * <p>A server that ships a large resource pack makes the join the heaviest moment of the session:
 * the game downloads and applies the pack while its own loading UI is already drawing. The launcher
 * cannot make Bedrock's pack work cheaper, but it can stop adding work of its own. While the guard
 * is active:
 *
 * <ul>
 *   <li>the optional present-frame composite is suppressed by the runtime;</li>
 *   <li>{@link RustyRuntime} holds its shed level at the top, so launcher overlays and background
 *       refresh run at their slowest cadence;</li>
 *   <li>the guard ends itself once the game has been drawing steadily for a moment, or after a
 *       timeout, whichever comes first.</li>
 * </ul>
 *
 * <p>It never changes the game's own frame, never blocks the render thread and never throws. A build
 * without the native library simply skips the native half.
 */
public final class JoinGuard {

    private static final String TAG = "JoinGuard";
    /** Upper bound on the guard; a server that never finishes joining must not pin the launcher. */
    private static final long TIMEOUT_MS = 60_000L;
    /** Do not end before this, even if the menu is already drawing. */
    private static final long MIN_GRACE_MS = 8_000L;
    private static final long POLL_MS = 500L;
    private static final int STABLE_SAMPLES = 4;

    private static volatile boolean active;
    private static volatile long startedMs;
    private static Thread watchdog;

    private JoinGuard() {
    }

    /** Starts the grace window. Safe to call repeatedly; the first call wins. */
    public static synchronized void begin() {
        if (active) return;
        active = true;
        startedMs = SystemClock.elapsedRealtime();
        PreloaderInput.setJoinGrace(true);
        // A server pack is downloaded after the join starts, so the pre-launch scan cannot see it.
        // Re-run PackGuard for the join window; it only edits the pack lists, never the game.
        org.chimeramc.client.core.packguard.PackGuardRuntime.startJoinWatch();
        watchdog = AppExecutors.thread("caramel-join-guard", JoinGuard::watch);
        watchdog.start();
        AppLog.info(TAG, "join grace started");
    }

    /** Ends the grace window. Safe to call repeatedly and from any thread. */
    public static synchronized void end() {
        if (!active) return;
        active = false;
        PreloaderInput.setJoinGrace(false);
        watchdog = null;
        AppLog.info(TAG, "join grace ended");
    }

    /** True while the guard is holding launcher work back. A plain volatile read on the hot path. */
    public static boolean isActive() {
        return active;
    }

    /**
     * Re-applies the guard to the native library after it has been loaded.
     *
     * The launcher starts the guard before the game's native library is open, so the first
     * {@link PreloaderInput#setJoinGrace(boolean)} can be a no-op. The runtime preparer calls this
     * once the library handle is live, which is what lets the present-frame pass actually stand
     * down during the join.
     */
    public static void applyNativeState() {
        PreloaderInput.setJoinGrace(active);
    }

    private static void watch() {
        int stable = 0;
        while (active) {
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                end();
                return;
            }
            long elapsed = SystemClock.elapsedRealtime() - startedMs;
            if (elapsed >= TIMEOUT_MS) {
                end();
                return;
            }
            if (elapsed < MIN_GRACE_MS) continue;
            int[] stats = PreloaderInput.readPlayerRenderStats();
            // stats[3] is msSinceLastRender; a steady value means the renderer is actually drawing
            // rather than sitting in the pack download/apply phase.
            boolean drawing = stats != null && stats.length >= 4 && stats[0] > 0 && stats[3] < 500;
            stable = drawing ? stable + 1 : 0;
            if (stable >= STABLE_SAMPLES) {
                end();
                return;
            }
        }
    }
}
