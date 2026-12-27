package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import org.chimeramc.client.R;
import org.chimeramc.client.util.AppLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Mod Menu drawn with ordinary Android views.
 *
 * <p>The native menu draws from the sweetloader's present hook, which needs libEGL. When that hook
 * cannot exist (a Vulkan renderer) or does not come up, the player would otherwise be told "not
 * available" forever. This panel renders the same catalogue and sends the same events, so the menu
 * works on any graphics backend. It is a view added above the game surface, the same way the
 * logcat overlay and the menu button already are.
 */
final class JavaModMenuPanel {

    /** The controller side: where the catalogue comes from and where events go. */
    interface Host {
        String catalogueJson();

        boolean applyEvent(JSONObject event);
    }

    private static final int ACCENT = 0xFFE0A24A;
    private static final int TEXT = 0xFFF2F4F8;
    private static final int MUTED = 0xFFA6ADBB;

    private final Activity activity;
    private final Host host;
    private FrameLayout root;
    private LinearLayout list;
    private TextView banner;
    private String bannerText = "";
    private String query = "";
    private ScrollView scroll;

    /**
     * One control a controller can land on. Focus is tracked here rather than with Android's view
     * focus: the window can still be in touch mode when the first pad key arrives, and then
     * {@code requestFocus} refuses, so the menu would not move at all.
     */
    private static final class Control {
        final String key;
        final View frame;
        final Runnable activate;      // A: press it
        final java.util.function.IntConsumer adjust; // left / right: -1 or +1, may be null

        Control(String key, View frame, Runnable activate, java.util.function.IntConsumer adjust) {
            this.key = key;
            this.frame = frame;
            this.activate = activate;
            this.adjust = adjust;
        }
    }

    private final List<Control> controls = new ArrayList<>();
    private int focusIndex = -1;
    private String focusKey = "";

    JavaModMenuPanel(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    boolean isShowing() {
        return root != null && root.getParent() != null;
    }

    void show(String bannerText) {
        this.bannerText = bannerText == null ? "" : bannerText;
        if (isShowing()) {
            updateBanner();
            rebuild();
            return;
        }
        root = build();
        activity.addContentView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rebuild();
    }

    void hide() {
        if (root == null) return;
        ViewGroup parent = (ViewGroup) root.getParent();
        if (parent != null) parent.removeView(root);
        root = null;
        list = null;
        banner = null;
        scroll = null;
        controls.clear();
        focusIndex = -1;
        focusKey = "";
    }

    /**
     * Applies one controller button. Up and down move the highlight, left and right adjust a
     * slider, A presses the highlighted control, and the shoulder buttons page the list.
     */
    void handlePad(int button) {
        if (root == null) return;
        switch (button) {
            case MenuPadMap.UP:
                moveFocus(-1);
                break;
            case MenuPadMap.DOWN:
                moveFocus(1);
                break;
            case MenuPadMap.LEFT:
                adjustFocused(-1);
                break;
            case MenuPadMap.RIGHT:
                adjustFocused(1);
                break;
            case MenuPadMap.ACTIVATE:
                if (focusIndex >= 0 && focusIndex < controls.size()) {
                    controls.get(focusIndex).activate.run();
                } else {
                    moveFocus(1);
                }
                break;
            case MenuPadMap.PREV_TAB:
                page(-1);
                break;
            case MenuPadMap.NEXT_TAB:
                page(1);
                break;
            default:
                break;
        }
    }

    private void moveFocus(int step) {
        if (controls.isEmpty()) return;
        focusIndex = focusIndex < 0 ? (step > 0 ? 0 : controls.size() - 1)
                : Math.max(0, Math.min(controls.size() - 1, focusIndex + step));
        focusKey = controls.get(focusIndex).key;
        paintFocus();
        revealFocused();
    }

    private void adjustFocused(int direction) {
        if (focusIndex < 0 || focusIndex >= controls.size()) return;
        final Control c = controls.get(focusIndex);
        if (c.adjust != null) c.adjust.accept(direction);
    }

    private void page(int direction) {
        if (scroll == null) return;
        scroll.smoothScrollBy(0, direction * (int) (scroll.getHeight() * 0.8f));
    }

    private void paintFocus() {
        final GradientDrawable ring = new GradientDrawable();
        ring.setColor(0x22E0A24A);
        ring.setCornerRadius(dp(10));
        ring.setStroke(dp(2), ACCENT);
        for (int i = 0; i < controls.size(); i++) {
            controls.get(i).frame.setBackground(i == focusIndex ? ring : null);
        }
    }

    private void revealFocused() {
        if (scroll == null || focusIndex < 0 || focusIndex >= controls.size()) return;
        final View frame = controls.get(focusIndex).frame;
        scroll.post(() -> {
            final android.graphics.Rect rect = new android.graphics.Rect();
            frame.getDrawingRect(rect);
            list.offsetDescendantRectToMyCoords(frame, rect);
            rect.inset(0, -dp(24));
            scroll.requestChildRectangleOnScreen(list, rect, false);
        });
    }

    private FrameLayout build() {
        final FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackgroundColor(0x99000000);
        scrim.setClickable(true);                       // owns every touch while open
        scrim.setOnClickListener(v -> hide());          // a tap outside the card closes it

        final DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        final int width = Math.min(dp(560), (int) (dm.widthPixels * 0.92f));
        final int height = (int) (dm.heightPixels * 0.86f);

        final LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2171A24);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x33FFFFFF);
        card.setBackground(bg);
        card.setClickable(true);                        // a tap inside must not close the panel
        scrim.addView(card, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));

        final LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final android.widget.ImageView logo = new android.widget.ImageView(activity);
        logo.setImageResource(R.drawable.ic_caramel_logo);
        final LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        logoLp.rightMargin = dp(8);
        header.addView(logo, logoLp);
        final TextView title = text(activity.getString(R.string.mod_menu_title), 19, TEXT, true);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView close = text("\u2715", 18, MUTED, true);
        close.setPadding(dp(12), dp(4), dp(4), dp(4));
        close.setContentDescription(activity.getString(R.string.mod_menu_close));
        close.setOnClickListener(v -> hide());
        header.addView(close);
        card.addView(header);

        banner = text("", 11, ACCENT, false);
        banner.setPadding(0, dp(4), 0, dp(6));
        card.addView(banner);
        updateBanner();

        final EditText search = new EditText(activity);
        search.setHint(R.string.mod_menu_search_hint);
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                rebuild();
            }
        });
        card.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(activity);
        scroll.setFocusable(false);
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return scrim;
    }

    private void updateBanner() {
        if (banner == null) return;
        banner.setText(bannerText);
        banner.setVisibility(bannerText.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void rebuild() {
        if (list == null) return;
        list.removeAllViews();
        controls.clear();
        JSONObject doc;
        try {
            doc = new JSONObject(host.catalogueJson());
        } catch (JSONException e) {
            AppLog.warnOnce("JavaModMenuPanel", "catalogue", "The module list could not be read", e);
            addEmpty(activity.getString(R.string.mod_menu_empty_modules));
            return;
        }
        final JSONArray modules = doc.optJSONArray("modules");
        String lastGroup = null;
        int shown = 0;
        for (int i = 0; modules != null && i < modules.length(); i++) {
            final JSONObject m = modules.optJSONObject(i);
            if (m == null || !matches(m)) continue;
            final String group = m.optString("group", "");
            if (!group.equals(lastGroup) && !group.isEmpty()) {
                final TextView g = text(group.toUpperCase(Locale.ROOT), 11, ACCENT, true);
                g.setPadding(0, dp(12), 0, dp(4));
                list.addView(g);
                lastGroup = group;
            }
            list.addView(row(m));
            shown++;
        }
        if (shown == 0) {
            final String reason = doc.optString("empty_reason", "");
            addEmpty(reason.isEmpty() ? activity.getString(R.string.mod_menu_empty_modules) : reason);
        }
        // Keep the highlight on the same control across a rebuild (toggling a module rebuilds).
        focusIndex = -1;
        for (int i = 0; i < controls.size(); i++) {
            if (controls.get(i).key.equals(focusKey)) {
                focusIndex = i;
                break;
            }
        }
        paintFocus();
        FocusHighlightGuard.disableTree(list);
    }

    private boolean matches(JSONObject m) {
        if (query.isEmpty()) return true;
        return m.optString("name", "").toLowerCase(Locale.ROOT).contains(query)
                || m.optString("description", "").toLowerCase(Locale.ROOT).contains(query);
    }

    private void addEmpty(String message) {
        final TextView empty = text(message, 13, MUTED, false);
        empty.setPadding(0, dp(24), 0, 0);
        empty.setGravity(Gravity.CENTER);
        list.addView(empty);
    }

    private View row(JSONObject m) {
        final String key = m.optString("stable_key", "");
        final String unavailable = m.optString("unavailable", "");
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        final LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(m.optString("name", key), 15, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (unavailable.isEmpty()) {
            final Switch toggle = new Switch(activity);
            final String riskWarning = m.optString("risk_warning", "");
            final boolean[] reverting = {false};
            toggle.setChecked(m.optBoolean("enabled"));
            toggle.setOnCheckedChangeListener((b, checked) -> {
                if (reverting[0]) {
                    reverting[0] = false;
                    return;
                }
                if (checked && !riskWarning.isEmpty()) {
                    new AlertDialog.Builder(activity)
                            .setTitle(R.string.mod_server_risk_title)
                            .setMessage(riskWarning + "\n\n"
                                    + activity.getString(R.string.mod_server_risk_detail))
                            .setPositiveButton(R.string.mod_server_risk_enable, (dialog, which) -> {
                                send("accept_risk", key, "true");
                                send("toggle_module", key, "true");
                                list.post(this::rebuild);
                            })
                            .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                                reverting[0] = true;
                                toggle.setChecked(false);
                            })
                            .show();
                    return;
                }
                send("toggle_module", key, String.valueOf(checked));
                list.post(this::rebuild);                // refresh enabled states and configs
            });
            top.addView(toggle);
            controls.add(new Control(key, top, toggle::performClick, null));
        }
        row.addView(top);

        final String description = m.optString("description", "");
        if (!description.isEmpty()) row.addView(text(description, 12, MUTED, false));
        if (!unavailable.isEmpty()) row.addView(text(unavailable, 12, ACCENT, false));

        final JSONArray configs = m.optJSONArray("configs");
        if (unavailable.isEmpty() && m.optBoolean("enabled") && configs != null) {
            for (int i = 0; i < configs.length(); i++) {
                final JSONObject c = configs.optJSONObject(i);
                if (c != null) row.addView(config(key, c));
            }
        }
        final View divider = new View(activity);
        divider.setBackgroundColor(0x1FFFFFFF);
        row.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        ((LinearLayout.LayoutParams) divider.getLayoutParams()).topMargin = dp(8);
        return row;
    }

    private View config(String moduleKey, JSONObject c) {
        final String configKey = c.optString("key", "");
        final String label = c.optString("label", configKey);
        final String kind = c.optString("kind", "readonly");
        final LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(6), 0, 0);
        switch (kind) {
            case "toggle": {
                final Switch s = new Switch(activity);
                s.setText(label);
                s.setTextColor(TEXT);
                s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                s.setChecked(c.optDouble("float_value", 0) >= 0.5);
                s.setOnCheckedChangeListener((b, checked) ->
                        send("set_config", moduleKey, configKey + "=" + checked));
                box.addView(s);
                controls.add(new Control(moduleKey + "/" + configKey, box, s::performClick, null));
                break;
            }
            case "slider": {
                final double min = c.optDouble("float_min", 0);
                final double max = c.optDouble("float_max", 1);
                final double value = c.optDouble("float_value", min);
                final boolean whole = min == Math.rint(min) && max == Math.rint(max)
                        && !c.optString("value", "").contains(".");
                final TextView caption = text(label + ": " + format(value, whole), 13, TEXT, false);
                box.addView(caption);
                final SeekBar bar = new SeekBar(activity);
                bar.setMax(1000);
                bar.setProgress(max > min ? (int) (1000 * (value - min) / (max - min)) : 0);
                bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                        caption.setText(label + ": " + format(min + (max - min) * p / 1000.0, whole));
                    }
                    @Override public void onStartTrackingTouch(SeekBar sb) { }
                    @Override public void onStopTrackingTouch(SeekBar sb) {
                        commitSlider(sb, moduleKey, configKey, min, max, whole);
                    }
                });
                box.addView(bar);
                // Controller: left and right nudge the slider by 5% of its range and apply it.
                controls.add(new Control(moduleKey + "/" + configKey, box,
                        () -> { },
                        direction -> {
                            bar.setProgress(Math.max(0, Math.min(1000, bar.getProgress() + direction * 50)));
                            commitSlider(bar, moduleKey, configKey, min, max, whole);
                        }));
                break;
            }
            default:
                box.addView(text(label + ": " + c.optString("value", ""), 12, MUTED, false));
                break;
        }
        return box;
    }

    private void commitSlider(SeekBar bar, String moduleKey, String configKey,
                              double min, double max, boolean whole) {
        final double v = min + (max - min) * bar.getProgress() / 1000.0;
        send("set_config", moduleKey, configKey + "=" + format(v, whole));
    }

    private static String format(double v, boolean whole) {
        return whole ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.2f", v);
    }

    private void send(String kind, String key, String value) {
        try {
            host.applyEvent(new JSONObject().put("kind", kind).put("key", key).put("value", value));
        } catch (JSONException e) {
            AppLog.warnOnce("JavaModMenuPanel", "event", "A menu event could not be built", e);
        }
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        final TextView t = new TextView(activity);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, activity.getResources().getDisplayMetrics()));
    }
}
