package org.chimeramc.client.core.berry;

import android.view.MotionEvent;

import org.chimeramc.client.core.backend.GameBackend;
import org.chimeramc.client.core.backend.GameBridge;
import org.chimeramc.client.util.MainThread;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Java end of BerryAPI's input-injection seam: one synthesised use press, delivered through the
 * game's own dispatcher.
 *
 * <p>BerryAPI's script bindings reach input through {@code intent.request("use_input")}. The library
 * validates the intent, the server policy and a 32-press-per-second budget, then calls the injector
 * the embedder installed — this class, on the script worker. A press is a real {@code MotionEvent}
 * handed to {@code Activity.dispatchGenericMotionEvent} by {@link GameBridge}, so nothing here
 * reaches into game memory and the server sees an ordinary throw.
 *
 * <p><b>Threading.</b> The game's dispatcher must be driven from the main thread and the script
 * worker is not it, so the press is posted and this method answers "queued", not "delivered". The
 * library's contract is the same: a press it could not hand to the embedder is reported as not
 * delivered so the script sees the feature as unavailable rather than silently dropping it.
 *
 * <p><b>Bounded.</b> At most {@value #MAX_IN_FLIGHT} presses are in flight. A stalled game thread
 * cannot accumulate an unbounded queue of releases, which would otherwise fire as one long hold the
 * moment the thread recovers.
 */
public final class BerryInputBridge {

    /** A hold shorter than one frame is not reliably sampled; this is the floor. */
    public static final int MIN_HOLD_MS = 16;
    /** Past this a tap becomes a hold, which changes what the game does with it. */
    public static final int MAX_HOLD_MS = 250;
    /** A potion throw is a tap, so the default is short. */
    public static final int DEFAULT_HOLD_MS = 40;
    public static final int MAX_IN_FLIGHT = 4;

    /** Hands a runnable to the main thread. Replaced in tests, where there is no looper. */
    public interface Poster {
        boolean post(Runnable runnable);

        boolean postDelayed(Runnable runnable, long delayMs);
    }

    private static final AtomicInteger inFlight = new AtomicInteger();
    private static volatile Poster poster;

    private BerryInputBridge() {
    }

    /**
     * Queues one use press.
     *
     * <p>Called from native code by name ({@code requestUse(I)Z}); keep the name and signature.
     *
     * @param holdMs how long the press is held; clamped to {@value #MIN_HOLD_MS}..
     *     {@value #MAX_HOLD_MS}, and 0 means {@value #DEFAULT_HOLD_MS}
     * @return true when the press was queued for the main thread, false when no game backend can
     *     inject it or too many presses are already in flight
     */
    public static boolean requestUse(int holdMs) {
        if (!GameBridge.hasBackend() || !GameBridge.supports(GameBackend.Feature.MOUSE_BUTTON)) {
            return false;
        }
        if (inFlight.get() >= MAX_IN_FLIGHT) {
            return false;
        }
        final int hold = clampHold(holdMs);
        final Poster main = poster();
        inFlight.incrementAndGet();
        boolean queued = main.post(() -> {
            GameBridge.sendMouseButton(MotionEvent.BUTTON_SECONDARY, true);
            main.postDelayed(() -> {
                GameBridge.sendMouseButton(MotionEvent.BUTTON_SECONDARY, false);
                inFlight.decrementAndGet();
            }, hold);
        });
        if (!queued) {
            inFlight.decrementAndGet();
        }
        return queued;
    }

    /** Presses queued but not yet released. Diagnostics and tests. */
    public static int inFlight() {
        return inFlight.get();
    }

    static int clampHold(int holdMs) {
        if (holdMs <= 0) {
            return DEFAULT_HOLD_MS;
        }
        return Math.max(MIN_HOLD_MS, Math.min(MAX_HOLD_MS, holdMs));
    }

    /** Replaces the main-thread poster. Tests only: the default needs a real looper. */
    static void setPoster(Poster next) {
        poster = next;
    }

    static void resetForTest() {
        poster = null;
        inFlight.set(0);
    }

    private static Poster poster() {
        Poster current = poster;
        if (current != null) {
            return current;
        }
        synchronized (BerryInputBridge.class) {
            if (poster == null) {
                poster = new MainThreadPoster();
            }
            return poster;
        }
    }

    /**
     * The device poster: {@link MainThread}, which owns the main looper for the whole app.
     *
     * <p>{@code MainThread.post} has no return value (a main-looper handler only refuses work when
     * the looper is exiting, which a live session never is), so this reports "queued" once the call
     * returns.
     */
    private static final class MainThreadPoster implements Poster {
        @Override
        public boolean post(Runnable runnable) {
            MainThread.post(runnable);
            return true;
        }

        @Override
        public boolean postDelayed(Runnable runnable, long delayMs) {
            MainThread.postDelayed(runnable, delayMs);
            return true;
        }
    }
}
