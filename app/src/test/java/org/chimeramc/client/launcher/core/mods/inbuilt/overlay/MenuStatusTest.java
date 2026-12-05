package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The decision the menu button makes when the native menu is not live: wait a moment for it, or open
 * the compatibility menu now. Getting this wrong is the difference between a working menu and a
 * "not available" notice that never goes away.
 */
public class MenuStatusTest {

    private static String json(boolean wanted, boolean hook, long presents, boolean live, String reason) {
        return "{\"wanted\":" + wanted + ",\"hook\":" + hook + ",\"imgui\":" + live
                + ",\"live\":" + live + ",\"open\":false,\"presents\":" + presents
                + ",\"frames\":0,\"w\":1920,\"h\":1080,\"reason\":\"" + reason + "\"}";
    }

    @Test
    public void aLiveMenuNeverFallsBack() {
        assertTrue(MenuStatus.parse(json(true, true, 500, true, "")).nativeMayStillArrive());
    }

    @Test
    public void aRunningHookWithFramesPassingMeansTheMenuIsAboutToArrive() {
        assertTrue(MenuStatus.parse(json(true, true, 12, false, "starting")).nativeMayStillArrive());
    }

    @Test
    public void noPresentHookMeansWaitingCannotHelp() {
        // A Vulkan renderer, or libEGL not found: there is nothing to hook, ever.
        MenuStatus status = MenuStatus.parse(json(true, false, 0, false, "no present hook"));
        assertFalse(status.nativeMayStillArrive());
        assertEquals("no present hook", status.reason);
    }

    @Test
    public void aHookThatHasSeenNoFrameYetDoesNotCountAsRunning() {
        assertFalse(MenuStatus.parse(json(true, true, 0, false, "no frame")).nativeMayStillArrive());
    }

    @Test
    public void aMenuThatWasNeverRequestedIsNotPending() {
        assertFalse(MenuStatus.parse(json(false, true, 40, false, "not requested")).nativeMayStillArrive());
    }

    @Test
    public void unreadableStatusFallsBackInsteadOfHanging() {
        assertFalse(MenuStatus.parse("not json").nativeMayStillArrive());
        assertFalse(MenuStatus.parse("").nativeMayStillArrive());
        assertFalse(MenuStatus.parse(null).nativeMayStillArrive());
    }
}
