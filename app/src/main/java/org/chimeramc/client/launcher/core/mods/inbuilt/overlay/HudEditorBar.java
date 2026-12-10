package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.chimeramc.client.R;

/**
 * The small bar shown while the HUD layout is being edited.
 *
 * <p>The HUD modules are the launcher's own overlays, and they already have an edit mode (outlines,
 * grid snapping, drag to move, position saved on release). What was missing was any way to enter it
 * from the menu. The bar is the editor's chrome: what to do, and a Done button that leaves the
 * mode and reopens the menu. It is a plain view above the game, like the compatibility menu.
 */
final class HudEditorBar {

    private final Activity activity;
    private FrameLayout bar;
    private PopupWindow popup;

    HudEditorBar(Activity activity) {
        this.activity = activity;
    }

    boolean isShowing() {
        return popup != null && popup.isShowing();
    }

    void show(Runnable onDone) {
        if (isShowing()) return;
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(10), dp(10), dp(10));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2171A24);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0x44FFFFFF);
        row.setBackground(bg);

        final LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        final TextView title = text(activity.getString(R.string.mod_menu_hud_editor), 15, 0xFFF2F4F8, true);
        final TextView hint = text(activity.getString(R.string.mod_menu_hud_editor_hint), 12, 0xFFA6ADBB, false);
        texts.addView(title);
        texts.addView(hint);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView done = text(activity.getString(R.string.mod_menu_hud_editor_done), 14, 0xFF10131C, true);
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(18), dp(8), dp(18), dp(8));
        final GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(0xFFE0A24A);
        doneBg.setCornerRadius(dp(16));
        done.setBackground(doneBg);
        done.setOnClickListener(v -> onDone.run());
        final LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        doneParams.setMarginStart(dp(14));
        row.addView(done, doneParams);

        bar = new FrameLayout(activity);
        bar.setPadding(0, dp(12), 0, 0);
        bar.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        // A PopupWindow is its own window, so it paints above the game's surface view. Added as a
        // content child the bar could sit under the GL surface, which is what left the editor with
        // no visible way out.
        popup = new PopupWindow(bar, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, false);
        popup.setBackgroundDrawable(null);
        popup.setOutsideTouchable(false);
        popup.setTouchable(true);
        popup.setClippingEnabled(false);
        try {
            popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.TOP, 0, 0);
        } catch (RuntimeException e) {
            // A window token that is not attached yet throws here, and an editor with no bar has no
            // way out. The bar is then parented into the activity instead, where it is reachable
            // even if it draws under the game surface: leaving the editor matters more than looks.
            popup = null;
            final View decor = activity.getWindow().getDecorView();
            if (!(decor instanceof ViewGroup)) return;
            final ViewGroup root = (ViewGroup) decor;
            root.addView(bar, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP));
            bar.setTag("hud-editor-bar");
        }
    }

    void hide() {
        if (popup != null) {
            popup.dismiss();
            popup = null;
        }
        if (bar != null && bar.getParent() instanceof ViewGroup) {
            ((ViewGroup) bar.getParent()).removeView(bar);
        }
        bar = null;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        final TextView t = new TextView(activity);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, activity.getResources().getDisplayMetrics()));
    }
}
