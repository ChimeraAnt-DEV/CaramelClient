package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.view.KeyEvent;

/**
 * Maps Android controller key codes to the Mod Menu's logical buttons.
 *
 * <p>Pure (the key codes are compile-time constants), so the mapping is unit-tested without a
 * device. The numbers for the navigation buttons match the native menu's {@code kPad*} codes.
 */
final class MenuPadMap {

    static final int NONE = -1;
    static final int UP = 0;
    static final int DOWN = 1;
    static final int LEFT = 2;
    static final int RIGHT = 3;
    static final int ACTIVATE = 4;
    static final int CLOSE = 5;
    static final int PREV_TAB = 8;
    static final int NEXT_TAB = 9;

    private MenuPadMap() {
    }

    /** The logical button for a key code, or {@link #NONE} when the menu has no use for it. */
    static int buttonFor(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return RIGHT;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return ACTIVATE;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BACK:
                return CLOSE;
            case KeyEvent.KEYCODE_BUTTON_L1:
                return PREV_TAB;
            case KeyEvent.KEYCODE_BUTTON_R1:
                return NEXT_TAB;
            default:
                return NONE;
        }
    }

    /**
     * True for a key the open menu must swallow even when it has no use for it, so a pad button the
     * menu ignores (X, Y, a trigger, a stick click) cannot also jump or attack in the world behind.
     */
    static boolean isPadKey(int keyCode) {
        return (keyCode >= KeyEvent.KEYCODE_BUTTON_A && keyCode <= KeyEvent.KEYCODE_BUTTON_MODE)
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    /** Dead zone for the left stick, so a resting stick never moves the selection. */
    static final float STICK_DEAD_ZONE = 0.35f;

    /** Which direction a stick/hat reading points, or {@link #NONE} inside the dead zone. */
    static int directionOf(float x, float y) {
        final float ax = Math.abs(x);
        final float ay = Math.abs(y);
        if (Math.max(ax, ay) < STICK_DEAD_ZONE) return NONE;
        if (ay >= ax) return y < 0 ? UP : DOWN;
        return x < 0 ? LEFT : RIGHT;
    }
}
