package org.chimeramc.client.launcher.core.content;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import org.chimeramc.client.core.backend.GameBackend;
import org.chimeramc.client.core.backend.GameBridge;
import org.chimeramc.client.core.mods.inbuilt.catalog.PotionMacroPlan;
import org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus;

import java.util.List;

/**
 * The potion macro: selects the potion's hotbar slot and presses use, so a throw leaves on the
 * first frame the game accepts it instead of waiting for a human to tap again.
 *
 * <p>Every press goes through {@link GameBridge} — the same seam the on-screen touch controls use —
 * so the game receives an ordinary use-item input and the server sees a normal throw. Nothing here
 * touches game memory and no cooldown is bypassed: the game still refuses a second throw inside its
 * own cooldown, and the dialog says so rather than promising an impossible "no delay".
 *
 * <p>The macro refuses to run when the input backend is missing or does not advertise the two
 * capabilities it needs, because a burst that silently does nothing is worse than a clear refusal.
 */
public final class PotionMacroDialog {

    private PotionMacroDialog() {
    }

    /** Shows the macro editor; the burst runs when the player confirms. */
    public static void show(Activity activity) {
        if (activity == null) return;

        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, pad, pad, pad);

        String[] slots = new String[PotionMacroPlan.MAX_SLOT];
        for (int i = 0; i < slots.length; i++) slots[i] = "Slot " + (i + 1);
        Spinner slot = new Spinner(activity);
        slot.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, slots));

        EditText throwsField = number(activity, "Throws", "1");
        EditText cadence = number(activity, "Gap between presses (ms)",
                String.valueOf(PotionMacroPlan.DEFAULT_CADENCE_MS));
        CheckBox selectOnly = new CheckBox(activity);
        selectOnly.setText("Only select the slot (no throw)");

        form.addView(slot);
        form.addView(throwsField);
        form.addView(cadence);
        form.addView(selectOnly);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Potion Macro")
                .setMessage("Put the potion in the slot above, aim where it should land, then run. "
                        + "The macro presses use every gap, so the throw leaves as soon as the "
                        + "game's own cooldown ends. The cooldown itself is the game's, not the "
                        + "client's: no client can shorten it without a cooldown bypass a server "
                        + "may treat as cheating.")
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Throw", null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int slotIndex = slot.getSelectedItemPosition() + 1;
            int count;
            int gap;
            try {
                count = Integer.parseInt(throwsField.getText().toString().trim());
                gap = Integer.parseInt(cadence.getText().toString().trim());
            } catch (NumberFormatException e) {
                CaramelNoticeBus.post(activity, "throws and gap must be numbers", true);
                return;
            }
            dialog.dismiss();
            List<PotionMacroPlan.Step> steps = selectOnly.isChecked()
                    ? PotionMacroPlan.plan(slotIndex, 1, gap).subList(0, 1)
                    : PotionMacroPlan.plan(slotIndex, count, gap);
            run(activity, steps);
        });
    }

    /**
     * Schedules {@code steps} on the main thread.
     *
     * @return false when the burst was refused because the input backend cannot inject what it
     *     needs; the player is told why and nothing is scheduled.
     */
    public static boolean run(Activity activity, List<PotionMacroPlan.Step> steps) {
        if (activity == null || steps == null || steps.isEmpty()) return false;

        GameBackend.Feature missing = null;
        if (!GameBridge.supports(GameBackend.Feature.HOTBAR_SLOT)) {
            missing = GameBackend.Feature.HOTBAR_SLOT;
        } else if (!GameBridge.supports(GameBackend.Feature.MOUSE_BUTTON)) {
            missing = GameBackend.Feature.MOUSE_BUTTON;
        }
        if (missing != null) {
            CaramelNoticeBus.postWarning(activity,
                    "Potion macro needs the game input backend (" + missing + "), which this "
                            + "session does not provide");
            return false;
        }

        Handler handler = new Handler(Looper.getMainLooper());
        long at = 0;
        for (PotionMacroPlan.Step step : steps) {
            at += step.delayMs;
            handler.postDelayed(() -> perform(step), at);
        }
        int presses = PotionMacroPlan.usePresses(steps);
        if (presses > 0) {
            CaramelNoticeBus.post(activity,
                    "Potion macro: " + presses + (presses == 1 ? " throw" : " throws")
                            + " in slot " + steps.get(0).value);
        }
        return true;
    }

    private static void perform(PotionMacroPlan.Step step) {
        switch (step.kind) {
            case SELECT_SLOT:
                GameBridge.selectHotbarSlot(step.value);
                break;
            case USE:
                GameBridge.sendMouseButton(MotionEvent.BUTTON_SECONDARY, true);
                GameBridge.sendMouseButton(MotionEvent.BUTTON_SECONDARY, false);
                break;
            default:
                break;
        }
    }

    private static EditText number(Activity activity, String hint, String value) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        return field;
    }
}
