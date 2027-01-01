package org.chimeramc.client.core.replay;

/**
 * Drives a loaded packet replay to a finished MP4: ask the screen recorder to start, wait until it
 * is actually writing frames, seek to the first tick, play, and stop the recorder when the replay
 * reaches its last tick (or the wall-clock cap).
 *
 * <p>The capture and the playback are injected, so the rules that matter — record before you play,
 * stop the recorder exactly once, and never report success for a replay that never started — are a
 * JVM test with a fake backend and a fake recorder. The device path binds {@link BerryReplaySource}
 * and the existing {@code ReplayManager} recorder, which already owns the consent dialog and the
 * MP4 writer.
 *
 * <p>The capture is asynchronous: the recorder only becomes active after the system consent result
 * comes back, so {@link #start} moves to {@link State#WAITING} and {@link #tick} promotes it to
 * {@link State#CAPTURING} once frames flow. A consent that never arrives is a failure after
 * {@code waitCapMs}, not a silent hang.
 */
public final class ReplayMp4Export {

    public enum State { IDLE, WAITING, CAPTURING, DONE, FAILED, CANCELLED }

    /** The screen recorder, as the export needs it. */
    public interface Capture {
        /** Asks for consent / starts recording. May complete asynchronously. */
        void request();

        /** True once frames are actually being written. */
        boolean isActive();

        /** Stops the recording and finalises the file. */
        void stop();
    }

    public interface Listener {
        void onExportState(State state, String detail);
    }

    /** How long the recorder may take to start before the export gives up (a declined consent). */
    public static final long DEFAULT_WAIT_CAP_MS = 30_000L;
    /** The longest playback the export will record, whatever the replay's tick range says. */
    public static final long DEFAULT_WALL_CAP_MS = 10 * 60 * 1000L;

    private final BerryReplaySource repley;
    private final Capture capture;
    private final Listener listener;
    private final long waitCapMs;
    private final long wallCapMs;

    private State state = State.IDLE;
    private long lastTick;
    private long waitingSinceMs;
    private long capturingSinceMs;
    private boolean captureActive;

    public ReplayMp4Export(BerryReplaySource repley, Capture capture, Listener listener) {
        this(repley, capture, listener, DEFAULT_WAIT_CAP_MS, DEFAULT_WALL_CAP_MS);
    }

    public ReplayMp4Export(BerryReplaySource repley, Capture capture, Listener listener,
                         long waitCapMs, long wallCapMs) {
        this.repley = repley;
        this.capture = capture;
        this.listener = listener;
        this.waitCapMs = waitCapMs > 0 ? waitCapMs : DEFAULT_WAIT_CAP_MS;
        this.wallCapMs = wallCapMs > 0 ? wallCapMs : DEFAULT_WALL_CAP_MS;
    }

    public State state() {
        return state;
    }

    /**
     * Asks the recorder for consent and arms the export. False when it could not start; the
     * listener has the reason.
     */
    public boolean start(long nowMs) {
        if (state == State.WAITING || state == State.CAPTURING) return false;
        BerryReplaySource.Snapshot snapshot = repley.snapshot();
        if (!snapshot.loaded) {
            finish(State.FAILED, "no replay is loaded");
            return false;
        }
        if (snapshot.lastTick <= snapshot.firstTick) {
            finish(State.FAILED, "the replay has no timeline");
            return false;
        }
        lastTick = snapshot.lastTick;
        capture.request();
        state = State.WAITING;
        waitingSinceMs = nowMs;
        listener.onExportState(state, "waiting for the recorder");
        return true;
    }

    /** Call on a timer while {@link #state} is WAITING or CAPTURING. */
    public void tick(long nowMs) {
        if (state == State.WAITING) {
            if (capture.isActive()) {
                captureActive = true;
                BerryReplaySource.Snapshot snapshot = repley.snapshot();
                int seek = repley.seek(snapshot.firstTick);
                if (seek != 0) {
                    finish(State.FAILED, "the replay refused the seek (" + seek + ")");
                    return;
                }
                int play = repley.play();
                if (play != 0) {
                    finish(State.FAILED, "the replay refused to play (" + play + ")");
                    return;
                }
                state = State.CAPTURING;
                capturingSinceMs = nowMs;
                listener.onExportState(state, "recording the playback");
            } else if (nowMs - waitingSinceMs >= waitCapMs) {
                finish(State.FAILED, "the recorder did not start");
            }
            return;
        }
        if (state != State.CAPTURING) return;
        if (nowMs - capturingSinceMs >= wallCapMs) {
            finish(State.DONE, "the wall-clock cap was reached");
            return;
        }
        BerryReplaySource.Snapshot snapshot = repley.snapshot();
        if (snapshot.tick >= lastTick) finish(State.DONE, "the replay reached its end");
    }

    /** Stops early (user cancel). Safe to call twice. */
    public void cancel() {
        if (state == State.WAITING || state == State.CAPTURING) {
            finish(State.CANCELLED, "cancelled");
        }
    }

    private void finish(State next, String detail) {
        if (captureActive) {
            capture.stop();
            captureActive = false;
        }
        repley.pause();
        state = next;
        listener.onExportState(next, detail);
    }
}
