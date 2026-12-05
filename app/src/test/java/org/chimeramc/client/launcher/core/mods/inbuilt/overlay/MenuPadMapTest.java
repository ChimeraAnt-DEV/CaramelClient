package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

public class MenuPadMapTest {

    @Test
    public void theDpadAndFaceButtonsMapToNavigation() {
        assertEquals(MenuPadMap.UP, MenuPadMap.buttonFor(KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(MenuPadMap.DOWN, MenuPadMap.buttonFor(KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(MenuPadMap.LEFT, MenuPadMap.buttonFor(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(MenuPadMap.RIGHT, MenuPadMap.buttonFor(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(MenuPadMap.ACTIVATE, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_A));
        assertEquals(MenuPadMap.CLOSE, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_B));
        assertEquals(MenuPadMap.CLOSE, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_START));
        assertEquals(MenuPadMap.PREV_TAB, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_L1));
        assertEquals(MenuPadMap.NEXT_TAB, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_R1));
    }

    @Test
    public void theNavigationCodesMatchTheNativeMenu() {
        // These numbers are shared with MenuHost.hpp (kPadUp ... kPadNextTab).
        assertEquals(0, MenuPadMap.UP);
        assertEquals(1, MenuPadMap.DOWN);
        assertEquals(2, MenuPadMap.LEFT);
        assertEquals(3, MenuPadMap.RIGHT);
        assertEquals(4, MenuPadMap.ACTIVATE);
        assertEquals(8, MenuPadMap.PREV_TAB);
        assertEquals(9, MenuPadMap.NEXT_TAB);
    }

    @Test
    public void anUnusedPadButtonIsStillSwallowedWhileTheMenuIsOpen() {
        // X, Y and the triggers have no menu action, but must not also act in the world behind it.
        assertEquals(MenuPadMap.NONE, MenuPadMap.buttonFor(KeyEvent.KEYCODE_BUTTON_X));
        assertTrue(MenuPadMap.isPadKey(KeyEvent.KEYCODE_BUTTON_X));
        assertTrue(MenuPadMap.isPadKey(KeyEvent.KEYCODE_BUTTON_R2));
        assertTrue(MenuPadMap.isPadKey(KeyEvent.KEYCODE_BUTTON_THUMBL));
    }

    @Test
    public void aKeyboardLetterIsNotAPadKey() {
        assertFalse(MenuPadMap.isPadKey(KeyEvent.KEYCODE_W));
        assertFalse(MenuPadMap.isPadKey(KeyEvent.KEYCODE_SPACE));
    }

    @Test
    public void aRestingStickMovesNothingAndAHeldStickPicksOneDirection() {
        assertEquals(MenuPadMap.NONE, MenuPadMap.directionOf(0.1f, -0.2f));
        assertEquals(MenuPadMap.UP, MenuPadMap.directionOf(0.1f, -0.9f));
        assertEquals(MenuPadMap.DOWN, MenuPadMap.directionOf(-0.2f, 0.8f));
        assertEquals(MenuPadMap.LEFT, MenuPadMap.directionOf(-0.9f, 0.3f));
        assertEquals(MenuPadMap.RIGHT, MenuPadMap.directionOf(0.9f, -0.3f));
    }
}
