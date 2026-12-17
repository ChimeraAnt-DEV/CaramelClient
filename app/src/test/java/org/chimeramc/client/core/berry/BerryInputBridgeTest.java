package org.chimeramc.client.core.berry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;

import org.chimeramc.client.core.backend.GameBackend;
import org.chimeramc.client.core.backend.GameBridge;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Pins the injector's contract: a press reaches the backend as a press-then-release pair, the hold
 * is clamped, a session with no backend answers "not delivered" instead of pretending, and the
 * in-flight cap holds so a stalled main thread cannot accumulate releases.
 */
public class BerryInputBridgeTest {

    /** Records what the injector asked the game to do, and nothing else. */
    private static class RecordingBackend implements GameBackend {
        final List<String> calls = new ArrayList<>();
        boolean mouseSupported = true;

        @Override
        public String name() {
            return "test";
        }

        @Override
        public String version() {
            return "1.0";
        }

        @Override
        public int apiVersion() {
            return API_VERSION;
        }

        @Override
        public boolean supports(Feature feature) {
            return feature != Feature.MOUSE_BUTTON || mouseSupported;
        }

        @Override
        public boolean sendKey(int bedrockKeyCode, boolean down) {
            return true;
        }

        @Override
        public boolean sendMouseButton(int androidButton, boolean down) {
            calls.add(androidButton + ":" + down);
            return true;
        }

        @Override
        public boolean sendScroll(float vertical) {
            return true;
        }

        @Override
        public boolean sendLookDelta(float deltaX, float deltaY) {
            return true;
        }

        @Override
        public boolean sendPointer(float x, float y) {
            return true;
        }

        @Override
        public int readFps() {
            return -1;
        }

        @Override
        public void releaseAll() {
        }
    }

    /** Collects what would have been posted, so a test can run it at its own pace. */
    private static class QueuedPoster implements BerryInputBridge.Poster {
        final List<Runnable> immediate = new ArrayList<>();
        final List<Runnable> delayed = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();
        boolean refuse;

        @Override
        public boolean post(Runnable runnable) {
            if (refuse) {
                return false;
            }
            immediate.add(runnable);
            return true;
        }

        @Override
        public boolean postDelayed(Runnable runnable, long delayMs) {
            delayed.add(runnable);
            delays.add(delayMs);
            return true;
        }
    }

    private final QueuedPoster poster = new QueuedPoster();

    @Before
    public void setUp() {
        BerryInputBridge.resetForTest();
        BerryInputBridge.setPoster(poster);
        GameBridge.unregister();
    }

    @After
    public void tearDown() {
        GameBridge.unregister();
        BerryInputBridge.resetForTest();
    }

    @Test
    public void noBackendAnswersNotDelivered() {
        assertFalse(BerryInputBridge.requestUse(0));
        assertTrue(poster.immediate.isEmpty());
    }

    @Test
    public void backendWithoutMouseButtonAnswersNotDelivered() {
        RecordingBackend backend = new RecordingBackend();
        backend.mouseSupported = false;
        GameBridge.register(backend);

        assertFalse(BerryInputBridge.requestUse(0));
        assertTrue(poster.immediate.isEmpty());
    }

    @Test
    public void pressIsDeliveredAsADownThenUpPair() {
        RecordingBackend backend = new RecordingBackend();
        GameBridge.register(backend);

        assertTrue(BerryInputBridge.requestUse(0));
        assertTrue(backend.calls.isEmpty());
        assertEquals(1, BerryInputBridge.inFlight());

        poster.immediate.get(0).run();
        assertEquals(1, backend.calls.size());
        assertEquals(MotionEvent.BUTTON_SECONDARY + ":true", backend.calls.get(0));
        assertEquals(BerryInputBridge.DEFAULT_HOLD_MS, (long) poster.delays.get(0));

        poster.delayed.get(0).run();
        assertEquals(2, backend.calls.size());
        assertEquals(MotionEvent.BUTTON_SECONDARY + ":false", backend.calls.get(1));
        assertEquals(0, BerryInputBridge.inFlight());
    }

    @Test
    public void holdIsClamped() {
        assertEquals(BerryInputBridge.DEFAULT_HOLD_MS, BerryInputBridge.clampHold(0));
        assertEquals(BerryInputBridge.DEFAULT_HOLD_MS, BerryInputBridge.clampHold(-5));
        assertEquals(BerryInputBridge.MIN_HOLD_MS, BerryInputBridge.clampHold(1));
        assertEquals(BerryInputBridge.MAX_HOLD_MS, BerryInputBridge.clampHold(5000));
        assertEquals(90, BerryInputBridge.clampHold(90));
    }

    @Test
    public void inFlightIsCappedSoAStalledThreadCannotPileUp() {
        GameBridge.register(new RecordingBackend());

        for (int i = 0; i < BerryInputBridge.MAX_IN_FLIGHT; i++) {
            assertTrue(BerryInputBridge.requestUse(0));
        }
        assertFalse(BerryInputBridge.requestUse(0));
        assertEquals(BerryInputBridge.MAX_IN_FLIGHT, BerryInputBridge.inFlight());

        // Draining one press frees exactly one slot.
        poster.immediate.get(0).run();
        poster.delayed.get(0).run();
        assertTrue(BerryInputBridge.requestUse(0));
    }

    @Test
    public void aRefusedPostDoesNotLeakTheInFlightSlot() {
        GameBridge.register(new RecordingBackend());
        poster.refuse = true;

        assertFalse(BerryInputBridge.requestUse(0));
        assertEquals(0, BerryInputBridge.inFlight());
    }
}
