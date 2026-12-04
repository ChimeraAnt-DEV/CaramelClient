package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MenuOpenGateTest {

    @Test
    public void aLiveMenuOpensImmediately() {
        MenuOpenGate gate = new MenuOpenGate();
        assertTrue(gate.request(true));
        assertFalse(gate.isPending());
        assertFalse(gate.shouldOpenNow(true));
    }

    @Test
    public void anEarlyTapIsHeldUntilTheMenuIsLive() {
        MenuOpenGate gate = new MenuOpenGate();
        assertFalse(gate.request(false));
        assertTrue(gate.isPending());
        assertFalse(gate.shouldOpenNow(false));
        assertTrue(gate.shouldOpenNow(true));
        assertFalse(gate.isPending());
        assertFalse(gate.shouldOpenNow(true));
    }

    @Test
    public void closingCancelsAPendingOpen() {
        MenuOpenGate gate = new MenuOpenGate();
        gate.request(false);
        gate.clear();
        assertFalse(gate.shouldOpenNow(true));
    }
}
