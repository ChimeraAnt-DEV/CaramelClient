package org.chimeramc.client.core.replay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The export records before it plays, and stops the recorder exactly once.
 *
 * <p>The failure this covers: a capture started after playback begins misses the first seconds, and
 * a capture left running when the replay ends fills the file with the game after the replay. Both
 * are silent — the file is valid MP4 either way — so the order and the single stop are asserted
 * directly.
 */
public class ReplayMp4ExportTest {

    /** A backend that answers with a fixed timeline and logs every call. */
    private static final class FakeBackend implements BerryReplaySource.Backend {
        boolean available = true;
        boolean loaded = true;
        long firstTick = 0;
        long lastTick = 100;
        long tick = 0;
        boolean playing;
        int seekResult = 0;
        int playResult = 0;
        final List<String> calls;

        FakeBackend(List<String> calls) {
            this.calls = calls;
        }

        @Override public boolean available() { return available; }
        @Override public boolean loaded() { return loaded; }

        @Override public long[] info() {
            return loaded ? new long[] {1, firstTick, lastTick, 1, 10, 100, 0, 1} : null;
        }

        @Override public long[] playback() {
            return new long[] {1, playing ? 1 : 0, 1, tick,
                    Float.floatToRawIntBits(1f)};
        }

        @Override public int load(byte[] bytes) { calls.add("load"); return 0; }

        @Override public int play() {
            calls.add("play");
            playing = true;
            return playResult;
        }

        @Override public int seek(long at) { calls.add("seek:" + at); return seekResult; }

        @Override public void pause() { calls.add("pause"); playing = false; }
        @Override public void stop() { calls.add("stop"); }
        @Override public void unload() { calls.add("unload"); }
        @Override public void setSpeed(float speed) { calls.add("speed"); }
        @Override public String status() { return ""; }
        @Override public byte[] save() { return new byte[0]; }
    }

    private static final class FakeCapture implements ReplayMp4Export.Capture {
        final List<String> calls;
        boolean active;
        int requests;

        FakeCapture(List<String> calls) {
            this.calls = calls;
        }

        @Override public void request() { requests++; calls.add("capture.request"); }
        @Override public boolean isActive() { return active; }
        @Override public void stop() { calls.add("capture.stop"); active = false; }
    }

    private final List<String> calls = new ArrayList<>();
    private final FakeBackend backend = new FakeBackend(calls);
    private final BerryReplaySource source = new BerryReplaySource(backend);
    private final FakeCapture capture = new FakeCapture(calls);
    private final List<String> states = new ArrayList<>();
    private final ReplayMp4Export export = new ReplayMp4Export(source, capture,
            (state, detail) -> states.add(state.name()), 30_000L, 60_000L);

    @Test
    public void startRequestsTheRecorderAndWaits() {
        assertTrue(export.start(0));
        assertEquals(ReplayMp4Export.State.WAITING, export.state());
        assertEquals(1, capture.requests);
        assertFalse("playback must not start before the recorder is active",
                calls.contains("play"));
    }

    @Test
    public void playbackStartsOnlyOnceTheRecorderIsActive() {
        export.start(0);
        export.tick(100);
        assertEquals(ReplayMp4Export.State.WAITING, export.state());
        assertFalse(calls.contains("seek:0"));

        capture.active = true;
        export.tick(200);
        assertEquals(ReplayMp4Export.State.CAPTURING, export.state());
        final int seek = calls.indexOf("seek:0");
        final int play = calls.indexOf("play");
        assertTrue(seek >= 0 && play > seek);
    }

    @Test
    public void stopsTheRecorderAtTheLastTick() {
        export.start(0);
        capture.active = true;
        export.tick(100);
        backend.tick = backend.lastTick;
        export.tick(200);
        assertEquals(ReplayMp4Export.State.DONE, export.state());
        assertEquals(1, count("capture.stop"));
        assertEquals(1, count("pause"));
        assertEquals("DONE", states.get(states.size() - 1));
    }

    @Test
    public void stopsAtTheWallClockCap() {
        export.start(0);
        capture.active = true;
        export.tick(100);
        backend.tick = 10; // far from the end
        export.tick(100 + 60_000L);
        assertEquals(ReplayMp4Export.State.DONE, export.state());
        assertEquals(1, count("capture.stop"));
    }

    @Test
    public void refusesWithoutALoadedReplay() {
        backend.loaded = false;
        assertFalse(export.start(0));
        assertEquals(ReplayMp4Export.State.FAILED, export.state());
        assertEquals(0, capture.requests);
    }

    @Test
    public void refusesWithoutATimeline() {
        backend.lastTick = backend.firstTick;
        assertFalse(export.start(0));
        assertEquals(ReplayMp4Export.State.FAILED, export.state());
        assertEquals(0, capture.requests);
    }

    @Test
    public void aSeekFailureStopsTheRecorder() {
        backend.seekResult = 7;
        export.start(0);
        capture.active = true;
        export.tick(100);
        assertEquals(ReplayMp4Export.State.FAILED, export.state());
        assertEquals(1, count("capture.stop"));
        assertFalse(calls.contains("play"));
    }

    @Test
    public void aPlayFailureStopsTheRecorder() {
        backend.playResult = 3;
        export.start(0);
        capture.active = true;
        export.tick(100);
        assertEquals(ReplayMp4Export.State.FAILED, export.state());
        assertEquals(1, count("capture.stop"));
    }

    @Test
    public void aDeclinedConsentFailsAfterTheWaitCap() {
        export.start(0);
        export.tick(29_999);
        assertEquals(ReplayMp4Export.State.WAITING, export.state());
        export.tick(30_000);
        assertEquals(ReplayMp4Export.State.FAILED, export.state());
        assertEquals(0, count("capture.stop"));
    }

    @Test
    public void cancelStopsOnceEvenWhenRepeated() {
        export.start(0);
        capture.active = true;
        export.tick(100);
        export.cancel();
        export.cancel();
        assertEquals(ReplayMp4Export.State.CANCELLED, export.state());
        assertEquals(1, count("capture.stop"));
    }

    @Test
    public void startTwiceOnlyRequestsOnce() {
        assertTrue(export.start(0));
        assertFalse(export.start(10));
        assertEquals(1, capture.requests);
    }

    @Test
    public void tickAfterDoneDoesNothing() {
        export.start(0);
        capture.active = true;
        export.tick(100);
        backend.tick = backend.lastTick;
        export.tick(200);
        export.tick(300);
        assertEquals(1, count("capture.stop"));
        assertEquals(ReplayMp4Export.State.DONE, export.state());
    }

    private int count(String call) {
        int n = 0;
        for (String c : calls) {
            if (c.equals(call)) n++;
        }
        return n;
    }
}
