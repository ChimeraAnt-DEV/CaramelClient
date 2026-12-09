package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pins the Java governor to the Rust one: the same scenarios appear in governor.rs. */
public class RustyGovernorTest {

    private static RustyGovernor.Sample sample(int fps, long now) {
        RustyGovernor.Sample s = new RustyGovernor.Sample();
        s.fps = fps;
        s.lowFps = fps;
        s.targetFps = 60;
        s.nowMs = now;
        return s;
    }

    @Test
    public void aSteadyFrameRateChangesNothing() {
        RustyGovernor.State st = new RustyGovernor.State();
        for (int t = 1; t <= 20; t++) {
            st = RustyGovernor.step(st, sample(60, t * 1000L)).state;
            assertEquals(0, st.level);
        }
    }

    @Test
    public void oneSlowSecondDoesNotDropALevel() {
        assertEquals(0, RustyGovernor.step(new RustyGovernor.State(), sample(20, 1000)).state.level);
    }

    @Test
    public void aSustainedDipDropsOneLevelThenWaits() {
        RustyGovernor.State st = new RustyGovernor.State();
        long now = 1000;
        for (int i = 0; i < 4; i++) {
            st = RustyGovernor.step(st, sample(20, now)).state;
            now += 1000;
        }
        assertEquals(1, st.level);
        st = RustyGovernor.step(st, sample(20, now)).state;
        assertEquals("the very next slow second must not drop again", 1, st.level);
    }

    @Test
    public void theLevelIsCapped() {
        RustyGovernor.State st = new RustyGovernor.State();
        long now = 1000;
        for (int i = 0; i < 60; i++) {
            st = RustyGovernor.step(st, sample(10, now)).state;
            now += 1000;
        }
        assertEquals(RustyGovernor.MAX_LEVEL, st.level);
    }

    @Test
    public void recoveryIsSlowerThanTheDrop() {
        RustyGovernor.State st = new RustyGovernor.State();
        st.level = 2;
        st.lastChangeMs = 1;
        long now = 10_000;
        for (int i = 0; i < 6; i++) {
            st = RustyGovernor.step(st, sample(60, now)).state;
            now += 1000;
        }
        assertEquals("six good seconds must not restore a level yet", 2, st.level);
        for (int i = 0; i < 10; i++) {
            st = RustyGovernor.step(st, sample(60, now)).state;
            now += 1000;
        }
        assertTrue("a long good stretch restores a level", st.level < 2);
    }

    @Test
    public void aHotDeviceForcesAFloor() {
        RustyGovernor.Sample s = sample(60, 5000);
        s.thermal = 3;
        RustyGovernor.Decision d = RustyGovernor.step(new RustyGovernor.State(), s);
        assertEquals(3, d.state.level);
        assertEquals("device is hot", d.reason);
    }

    @Test
    public void noReadingLeavesTheLevelAlone() {
        RustyGovernor.State st = new RustyGovernor.State();
        st.level = 1;
        assertEquals(1, RustyGovernor.step(st, sample(0, 9000)).state.level);
    }

    @Test
    public void levelZeroClearsTheOverrides() {
        RustyGovernor.Decision d = RustyGovernor.step(new RustyGovernor.State(), sample(60, 1000));
        assertEquals(-1L, d.overlayMs);
        assertEquals(-1L, d.backgroundMs);
    }

    @Test
    public void theWireFormRoundTrips() {
        RustyGovernor.State st = new RustyGovernor.State();
        RustyGovernor.Decision d = RustyGovernor.decode(
                "level=2;below=5;above=0;last=9;changes=3;overlay=120;background=10000;reason=sustained low frame rate");
        assertNotNull(d);
        assertEquals(2, d.state.level);
        assertEquals(120L, d.overlayMs);
        assertEquals("sustained low frame rate", d.reason);
        assertTrue(RustyGovernor.encode(st, sample(60, 1)).contains("fps=60"));
    }

    @Test
    public void garbageFromTheNativeSideIsRejectedNotTrusted() {
        assertNull(RustyGovernor.decode(null));
        assertNull(RustyGovernor.decode(""));
        assertNull(RustyGovernor.decode("level=9;overlay=1"));
        assertNull(RustyGovernor.decode("level=abc"));
    }
}
