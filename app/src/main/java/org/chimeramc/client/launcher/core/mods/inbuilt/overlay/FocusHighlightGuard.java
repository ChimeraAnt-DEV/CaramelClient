package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/**
 * Stops Android drawing its default focus highlight over the game.
 *
 * <p>Connecting a controller moves the window out of touch mode. A focusable view then takes focus
 * and the framework paints its default focus highlight, a translucent white rectangle, over that
 * view for as long as it holds focus. Several overlay layouts are {@code focusable}, and the game
 * view can be too, so a pad connecting left a whitish layer on screen that never went away. The
 * menu draws its own focus ring, so the platform one is only ever noise.
 */
public final class FocusHighlightGuard {

    private FocusHighlightGuard() {
    }

    /** Disables the highlight on every view now, and on any view that later takes focus. */
    public static void install(Activity activity) {
        if (activity == null || activity.getWindow() == null) return;
        final View decor = activity.getWindow().getDecorView();
        disableTree(decor);
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener(
                new ViewTreeObserver.OnGlobalFocusChangeListener() {
                    @Override
                    public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                        if (newFocus != null) {
                            disable(newFocus);
                            newFocus.invalidate();
                        }
                    }
                });
    }

    /** Disables the highlight on a view and everything beneath it. */
    public static void disableTree(View view) {
        if (view == null) return;
        disable(view);
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                disableTree(group.getChildAt(i));
            }
        }
    }

    private static void disable(View view) {
        view.setDefaultFocusHighlightEnabled(false);
    }
}
