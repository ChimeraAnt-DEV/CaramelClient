package org.chimeramc.client.launcher.controller;

/**
 * A circuit breaker for the controller input path.
 *
 * <p>Controller input runs on the game's main thread for every key and stick event. If something in
 * that path throws, the exception used to propagate out of the activity and take the game down; a
 * path that throws on every event would also do it repeatedly. The breaker lets the path fail
 * safe: a fault is recorded and the event falls through to the platform's default handling, and if
 * faults keep coming the controller extras are switched off for the rest of the session so the
 * game stays playable.
 *
 * <p>Pure and Android-free (time is passed in), so the thresholds are unit-tested.
 */
public final class InputFaultBreaker {

    /** Faults within the window that trip the breaker. */
    private final int maxFaults;
    private final long windowMs;
    private final long[] stamps;
    private int count;
    private boolean open;
    private String firstFault = "";

    public InputFaultBreaker(int maxFaults, long windowMs) {
        this.maxFaults = Math.max(1, maxFaults);
        this.windowMs = Math.max(1L, windowMs);
        this.stamps = new long[this.maxFaults];
    }

    /** True once tripped. The caller skips the guarded path while this holds. */
    public synchronized boolean isOpen() {
        return open;
    }

    /** The first fault's description, for the log. Empty until a fault is recorded. */
    public synchronized String firstFault() {
        return firstFault;
    }

    /**
     * Records one fault.
     *
     * @return true when this fault tripped the breaker.
     */
    public synchronized boolean record(long nowMs, String description) {
        if (open) return false;
        if (firstFault.isEmpty() && description != null) firstFault = description;
        // Keep the newest maxFaults timestamps; the breaker trips when they all fall inside the window.
        if (count < maxFaults) {
            stamps[count++] = nowMs;
        } else {
            System.arraycopy(stamps, 1, stamps, 0, maxFaults - 1);
            stamps[maxFaults - 1] = nowMs;
        }
        if (count == maxFaults && stamps[maxFaults - 1] - stamps[0] <= windowMs) {
            open = true;
            return true;
        }
        return false;
    }

    /** Closes the breaker again (a new session). */
    public synchronized void reset() {
        open = false;
        count = 0;
        firstFault = "";
    }
}
