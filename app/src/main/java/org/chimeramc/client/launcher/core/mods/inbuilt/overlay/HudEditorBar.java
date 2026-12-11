package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import org.chimeramc.client.R;
import org.chimeramc.client.core.mods.inbuilt.model.ModIds;
import org.chimeramc.client.core.mods.inbuilt.overlay.InbuiltOverlayManager;
import org.chimeramc.client.core.mods.inbuilt.overlay.OverlayWindowType;
import org.chimeramc.client.util.AppLog;

import java.util.ArrayList;
import java.util.List;

/**
 * The HUD editing studio shown while the overlay layout is being edited.
 *
 * <p>It is a real editor, not a hint bar: pick any HUD module from the selector, drag its live
 * overlay on the game surface, and use the size and opacity sliders here. A module that is off, or
 * that failed to appear at a reachable position, is still in the selector; editing it writes its
 * stored config and a "Centre" action repairs an off-screen position. Done (or Back) leaves the
 * mode and reopens the menu.
 */
final class HudEditorBar {

    private final Activity activity;
    private final InbuiltOverlayManager manager;
    private FrameLayout bar;
    private WindowManager windowManager;
    private boolean addedToWindowManager;
    private Spinner selector;
    private SeekBar sizeSlider;
    private SeekBar opacitySlider;
    private TextView sizeValue;
    private TextView opacityValue;
    private boolean updating;
    private boolean listenerInstalled;

    HudEditorBar(Activity activity, InbuiltOverlayManager manager) {
        this.activity = activity;
        this.manager = manager;
    }

    boolean isShowing() {
        return bar != null && (addedToWindowManager || bar.getParent() != null);
    }

    void show(Runnable onDone) {
        if (isShowing()) return;
        final List<String> ids = manager.hudEditorModIds();

        final LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2171A24);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x44FFFFFF);
        card.setBackground(bg);

        final LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final TextView title = text(activity.getString(R.string.mod_menu_hud_editor), 15,
                0xFFF2F4F8, true);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView done = text(activity.getString(R.string.mod_menu_hud_editor_done), 14,
                0xFFFFFFFF, true);
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(18), dp(7), dp(18), dp(7));
        final GradientDrawable doneBg = new GradientDrawable();
        doneBg.setColor(0xFF3D7BFF);
        doneBg.setCornerRadius(dp(16));
        done.setBackground(doneBg);
        done.setOnClickListener(v -> onDone.run());
        final TextView close = text("\u2715", 16, 0xFFA6ADBB, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(10), dp(4), dp(10), dp(4));
        close.setOnClickListener(v -> onDone.run());
        final LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeParams.setMarginEnd(dp(10));
        header.addView(close, closeParams);
        header.addView(done);
        card.addView(header);

        final TextView hint = text(activity.getString(R.string.mod_menu_hud_editor_hint), 12,
                0xFFA6ADBB, false);
        hint.setPadding(0, dp(4), 0, dp(8));
        card.addView(hint);

        final LinearLayout pickRow = new LinearLayout(activity);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);
        pickRow.setGravity(Gravity.CENTER_VERTICAL);
        pickRow.addView(text("Module", 13, 0xFFA6ADBB, false));
        selector = new Spinner(activity, Spinner.MODE_DROPDOWN);
        final List<String> labels = new ArrayList<>(ids.size());
        for (String id : ids) labels.add(label(id));
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, labels);
        selector.setAdapter(adapter);
        final LinearLayout.LayoutParams pickParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pickParams.setMarginStart(dp(12));
        pickRow.addView(selector, pickParams);
        card.addView(pickRow);

        sizeValue = text("", 12, 0xFFA6ADBB, false);
        card.addView(sliderRow("Size", sizeValue, 24, 120, (progress, fromUser) -> {
            if (!fromUser || updating) return;
            manager.setSelectedHudEditorButtonSize(progress);
            sizeValue.setText(progress + " dp");
        }, slider -> sizeSlider = slider));

        opacityValue = text("", 12, 0xFFA6ADBB, false);
        card.addView(sliderRow("Opacity", opacityValue, 10, 100, (progress, fromUser) -> {
            if (!fromUser || updating) return;
            manager.setSelectedHudEditorOpacity(progress);
            opacityValue.setText(progress + "%");
        }, slider -> opacitySlider = slider));

        final TextView centre = text("Centre selected", 13, 0xFFF2F4F8, true);
        centre.setGravity(Gravity.CENTER);
        centre.setPadding(dp(14), dp(9), dp(14), dp(9));
        final GradientDrawable centreBg = new GradientDrawable();
        centreBg.setColor(0xFF232B3A);
        centreBg.setCornerRadius(dp(14));
        centre.setBackground(centreBg);
        centre.setOnClickListener(v -> manager.centerSelectedHudEditorMod());
        final LinearLayout.LayoutParams centreParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        centreParams.topMargin = dp(8);
        card.addView(centre, centreParams);

        bar = new FrameLayout(activity);
        bar.setPadding(dp(12), 0, dp(12), dp(24));
        bar.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
        // A PopupWindow can sit behind the game's SurfaceView on some devices, which is exactly
        // the "editor opened but I cannot see or leave it" failure. Use the same application-panel
        // window the HUD overlays use, so the bar is above the surface and owns its touches.
        windowManager = (WindowManager) activity.getSystemService(Context.WINDOW_SERVICE);
        final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                OverlayWindowType.type(activity),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        OverlayWindowType.applyToken(params, activity);
        try {
            windowManager.addView(bar, params);
            addedToWindowManager = true;
        } catch (RuntimeException e) {
            final View decor = activity.getWindow().getDecorView();
            if (!(decor instanceof ViewGroup)) return;
            ((ViewGroup) decor).addView(bar, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM));
            bar.setTag("hud-editor-bar");
        }

        selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updating || position < 0 || position >= ids.size()) return;
                manager.selectHudEditorMod(ids.get(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        manager.setHudEditorSelectionListener((sizeDp, opacity) -> {
            updating = true;
            try {
                if (sizeSlider != null) {
                    sizeSlider.setProgress(Math.max(0, Math.min(96, sizeDp - 24)));
                }
                if (opacitySlider != null) {
                    opacitySlider.setProgress(Math.max(0, Math.min(90, opacity - 10)));
                }
                if (sizeValue != null) sizeValue.setText(sizeDp + " dp");
                if (opacityValue != null) opacityValue.setText(opacity + "%");
                final String selected = manager.getSelectedHudEditorModId();
                final int index = ids.indexOf(selected);
                if (index >= 0 && selector != null && selector.getSelectedItemPosition() != index) {
                    selector.setSelection(index);
                }
            } finally {
                updating = false;
            }
        });
        listenerInstalled = true;

        // Start on a real module. The spinner's first item is only a label until it is selected,
        // and the editor must never open with "Module" showing but nothing actually selected.
        if (!ids.isEmpty()) {
            final String selected = manager.getSelectedHudEditorModId();
            int index = ids.indexOf(selected);
            if (index < 0) index = 0;
            updating = true;
            try {
                selector.setSelection(index);
            } finally {
                updating = false;
            }
            manager.selectHudEditorMod(ids.get(index));
        }
    }

    void hide() {
        if (listenerInstalled) {
            manager.setHudEditorSelectionListener(null);
            listenerInstalled = false;
        }
        if (bar != null) {
            if (addedToWindowManager && windowManager != null) {
                try {
                    windowManager.removeView(bar);
                } catch (RuntimeException error) {
                    AppLog.warnOnce("HudEditorBar", "remove",
                            "Could not remove the HUD editor bar", error);
                }
            } else if (bar.getParent() instanceof ViewGroup) {
                ((ViewGroup) bar.getParent()).removeView(bar);
            }
        }
        addedToWindowManager = false;
        windowManager = null;
        bar = null;
        selector = null;
        sizeSlider = null;
        opacitySlider = null;
        sizeValue = null;
        opacityValue = null;
    }

    private LinearLayout sliderRow(String label, TextView value, int min, int max,
                                   ProgressListener onProgress, SliderSink sink) {
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(label, 13, 0xFFA6ADBB, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(value);
        row.addView(head);
        final SeekBar slider = new SeekBar(activity);
        slider.setMax(max - min);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                onProgress.onProgress(progress + min, fromUser);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        row.addView(slider);
        sink.set(slider);
        return row;
    }

    private interface ProgressListener {
        void onProgress(int progress, boolean fromUser);
    }

    private interface SliderSink {
        void set(SeekBar slider);
    }

    private String label(String id) {
        if (id == null) return "";
        switch (id) {
            case ModIds.FPS_DISPLAY: return "FPS display";
            case ModIds.CPS_DISPLAY: return "CPS display";
            case ModIds.ARMOR_HUD: return "Armor HUD";
            case ModIds.HIT_TIMING: return "Hit timing";
            case ModIds.HITBOX: return "Hitbox";
            case ModIds.REACH_INDICATOR: return "Reach indicator";
            case ModIds.TRAJECTORY_PREDICTION: return "Trajectory prediction";
            case ModIds.HIT_PREDICTION: return "Hit prediction";
            case ModIds.KILL_EFFECTS: return "Kill effects";
            case ModIds.VOICE_CHAT: return "Voice chat";
            case ModIds.LIST_PLAYERS: return "Player list";
            case ModIds.DEBUG_MENU: return "Debug menu";
            case ModIds.MOD_MENU: return "Mod menu button";
            case ModIds.QUICK_DROP: return "Quick drop";
            case ModIds.CAMERA_PERSPECTIVE: return "Perspective";
            case ModIds.TOGGLE_HUD: return "Toggle HUD";
            case ModIds.AUTO_SPRINT: return "Auto sprint";
            case ModIds.CHICK_PET: return "Chick pet";
            case ModIds.ZOOM: return "Zoom";
            case ModIds.SNAPLOOK: return "Snaplook";
            case ModIds.VIRTUAL_CURSOR: return "Virtual cursor";
            case ModIds.GYRO: return "Gyro";
            default:
                String spaced = id.replace('_', ' ');
                return spaced.isEmpty() ? id
                        : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
        }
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
