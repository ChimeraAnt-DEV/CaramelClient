package org.chimeramc.client.core.minecraft;

import android.app.Activity;
import android.graphics.Rect;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;

import org.chimeramc.client.preloader.PreloaderInput;
import org.chimeramc.client.util.AppLog;
import org.chimeramc.client.util.MainThread;
import org.json.JSONObject;

/**
 * Applies the adaptive budget's resolution scale to the game's surface.
 *
 * <p>The native budget publishes a scale from the present hook. A {@link SurfaceView} renders into
 * a buffer that the compositor stretches to the view, so shrinking that buffer lowers the pixels
 * the game shades without touching the game's own options or draw calls. The scale is polled at a
 * low cadence and only changed when it moves, so a steady frame costs nothing here.
 *
 * <p>Fail-closed: no surface, no budget reading, or a refused call leaves the surface at its layout
 * size. The controller is stopped and the surface restored when the game is paused.
 */
public final class AdaptiveResolutionController {
    private static final long POLL_MS = 750L;
    private static final float MIN_SCALE = 0.5f;
    private static final float EPSILON = 0.01f;

    private final Activity activity;
    private final MainThread.Scope scope = MainThread.scope();
    private final Runnable poll = this::pollOnce;
    private SurfaceView surface;
    private float appliedScale = 1f;
    private boolean running;

    public AdaptiveResolutionController(Activity activity) {
        this.activity = activity;
    }

    public void start() {
        if (running) return;
        running = true;
        scope.post(poll);
    }

    public void stop() {
        running = false;
        scope.close();
        restore();
    }

    private void pollOnce() {
        if (!running) return;
        try {
            final String text = PreloaderInput.readAdaptiveBudget();
            if (text != null) {
                final JSONObject json = new JSONObject(text);
                applyScale((float) json.optDouble("resolutionScale", 1.0));
            }
        } catch (Throwable error) {
            AppLog.warnOnce("CaramelClient", "AdaptiveResolutionController:poll",
                    "Ignored a failure reading the adaptive resolution", error);
        } finally {
            if (running) scope.postDelayed(poll, POLL_MS);
        }
    }

    private void applyScale(float scale) {
        if (Float.isNaN(scale) || Float.isInfinite(scale)) return;
        scale = Math.max(MIN_SCALE, Math.min(1f, scale));
        final SurfaceView view = surfaceView();
        if (view == null) return;
        final int width = view.getWidth();
        final int height = view.getHeight();
        if (width <= 0 || height <= 0) return;
        if (scale >= 1f - EPSILON) {
            if (appliedScale < 1f - EPSILON) restore(view);
            return;
        }
        final int targetWidth = Math.max(1, Math.round(width * scale));
        final int targetHeight = Math.max(1, Math.round(height * scale));
        final SurfaceHolder holder = view.getHolder();
        final Rect frame = holder.getSurfaceFrame();
        if (Math.abs(scale - appliedScale) < EPSILON
                && frame.width() == targetWidth && frame.height() == targetHeight) {
            return;
        }
        try {
            holder.setFixedSize(targetWidth, targetHeight);
            appliedScale = scale;
        } catch (Throwable error) {
            AppLog.warnOnce("CaramelClient", "AdaptiveResolutionController:apply",
                    "Ignored a refused surface resize", error);
        }
    }

    private void restore() {
        if (surface != null) restore(surface);
    }

    private void restore(SurfaceView view) {
        try {
            view.getHolder().setSizeFromLayout();
        } catch (Throwable error) {
            AppLog.warnOnce("CaramelClient", "AdaptiveResolutionController:restore",
                    "Ignored a refused surface restore", error);
        }
        appliedScale = 1f;
    }

    private SurfaceView surfaceView() {
        if (surface != null && surface.isAttachedToWindow()
                && surface.getHolder().getSurface() != null) {
            return surface;
        }
        final View root = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        surface = findSurfaceView(root);
        return surface;
    }

    private static SurfaceView findSurfaceView(View view) {
        if (view instanceof SurfaceView) return (SurfaceView) view;
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                final SurfaceView found = findSurfaceView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
