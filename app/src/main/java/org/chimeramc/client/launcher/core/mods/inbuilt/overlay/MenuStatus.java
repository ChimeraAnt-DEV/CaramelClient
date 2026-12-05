package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the native menu reports about itself, parsed from {@code PreloaderMenu.status()}.
 *
 * <p>Android-free so the decision it drives (wait a moment for the native menu, or open the
 * compatibility menu now) is unit-tested without a device.
 */
final class MenuStatus {

    final boolean wanted;
    final boolean hook;
    final boolean imgui;
    final boolean live;
    final boolean open;
    final long presents;
    final long frames;
    final int width;
    final int height;
    final String reason;

    private MenuStatus(boolean wanted, boolean hook, boolean imgui, boolean live, boolean open,
                       long presents, long frames, int width, int height, String reason) {
        this.wanted = wanted;
        this.hook = hook;
        this.imgui = imgui;
        this.live = live;
        this.open = open;
        this.presents = presents;
        this.frames = frames;
        this.width = width;
        this.height = height;
        this.reason = reason == null ? "" : reason;
    }

    static MenuStatus unknown(String reason) {
        return new MenuStatus(false, false, false, false, false, 0, 0, 0, 0, reason);
    }

    static MenuStatus parse(String json) {
        if (json == null || json.isEmpty()) return unknown("no status from the sweetloader");
        try {
            JSONObject o = new JSONObject(json);
            return new MenuStatus(
                    o.optBoolean("wanted"), o.optBoolean("hook"), o.optBoolean("imgui"),
                    o.optBoolean("live"), o.optBoolean("open"),
                    o.optLong("presents"), o.optLong("frames"),
                    o.optInt("w"), o.optInt("h"), o.optString("reason", ""));
        } catch (JSONException e) {
            return unknown("unreadable menu status");
        }
    }

    /**
     * Whether waiting a moment can still bring the native menu up.
     *
     * <p>True when it is live, or when the present hook is installed and frames are passing, which
     * means the first menu frame is a few presents away. False when there is no present hook (a
     * Vulkan renderer, or libEGL not found): no amount of waiting changes that.
     */
    boolean nativeMayStillArrive() {
        if (live) return true;
        return wanted && hook && presents > 0;
    }
}
