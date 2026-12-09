package org.chimeramc.client.launcher.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class InputFaultBreakerTest {

    @Test
    public void aFewScatteredFaultsNeverTrip() {
        InputFaultBreaker b = new InputFaultBreaker(5, 10_000L);
        assertFalse(b.record(0, "a"));
        assertFalse(b.record(20_000, "b"));
        assertFalse(b.record(40_000, "c"));
        assertFalse(b.record(60_000, "d"));
        assertFalse(b.record(80_000, "e"));
        assertFalse("faults a long way apart must not trip it", b.isOpen());
    }

    @Test
    public void aBurstTripsTheBreakerOnTheFifthFault() {
        InputFaultBreaker b = new InputFaultBreaker(5, 10_000L);
        for (int i = 0; i < 4; i++) assertFalse(b.record(i * 1000L, "x"));
        assertTrue(b.record(4000, "x"));
        assertTrue(b.isOpen());
    }

    @Test
    public void onceOpenItStaysOpenUntilReset() {
        InputFaultBreaker b = new InputFaultBreaker(2, 1000L);
        b.record(0, "first");
        assertTrue(b.record(10, "second"));
        assertFalse("a tripped breaker does not report a second trip", b.record(20, "third"));
        assertTrue(b.isOpen());
        b.reset();
        assertFalse(b.isOpen());
        assertEquals("", b.firstFault());
    }

    @Test
    public void theFirstFaultIsKeptForTheLog() {
        InputFaultBreaker b = new InputFaultBreaker(3, 5000L);
        b.record(0, "key: NullPointerException");
        b.record(1, "motion: other");
        assertEquals("key: NullPointerException", b.firstFault());
    }

    @Test
    public void aSlowTrickleAcrossTheWindowDoesNotTrip() {
        InputFaultBreaker b = new InputFaultBreaker(3, 1000L);
        b.record(0, "a");
        b.record(900, "b");
        assertFalse("the first and third are more than a window apart", b.record(1500, "c"));
    }
}
