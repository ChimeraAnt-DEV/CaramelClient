package org.chimeramc.client.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.provider.Settings;
import android.view.WindowManager;

import org.chimeramc.client.util.ApiLevels;

/**
 * The window type every HUD surface uses.
 *
 * <p>A {@code TYPE_APPLICATION_PANEL} window is a child of the activity window, and on some devices
 * the game's {@code SurfaceView} is composited above that child, so a HUD module or the editor bar
 * is alive but invisible. When the user has granted the overlay permission the same view can be an
 * application overlay, which is composited above the game surface. Without the permission the panel
 * type is the only one the platform allows, so it stays the fallback.
 */
public final class OverlayWindowType {
    private OverlayWindowType() {
    }

    public static int type(Activity activity) {
        if (ApiLevels.atLeastO() && activity != null && Settings.canDrawOverlays(activity)) {
            return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        }
        return WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
    }

    /** An application overlay has no parent window, so it must not carry a panel token. */
    public static void applyToken(WindowManager.LayoutParams params, Activity activity) {
        params.token = type(activity) == WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
                ? activity.getWindow().getDecorView().getWindowToken()
                : null;
    }
}
