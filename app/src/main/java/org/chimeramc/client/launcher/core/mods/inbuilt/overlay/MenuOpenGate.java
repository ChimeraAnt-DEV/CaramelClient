package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

/**
 * Remembers a Mod Menu open request until the native menu can actually draw.
 *
 * <p>The menu lives in the sweetloader's present hook, which installs a frame or two after the game
 * activity starts. A tap in that window used to be refused outright, which read as a broken button
 * on a slow launch. This gate keeps the request and releases it on the first frame the menu reports
 * itself live, so the same tap works on every build regardless of how long the hook takes.
 *
 * <p>Pure and Android-free so the rule is unit-tested without a device.
 */
final class MenuOpenGate {

    private boolean pending;

    /** Records the request; returns true when the menu can open immediately. */
    boolean request(boolean live) {
        if (live) {
            pending = false;
            return true;
        }
        pending = true;
        return false;
    }

    /** Returns true once, when a pending request meets a live menu. */
    boolean shouldOpenNow(boolean live) {
        if (!pending || !live) return false;
        pending = false;
        return true;
    }

    boolean isPending() {
        return pending;
    }

    void clear() {
        pending = false;
    }
}
