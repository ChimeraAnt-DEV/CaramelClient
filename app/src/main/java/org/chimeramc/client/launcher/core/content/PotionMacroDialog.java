package org.chimeramc.client.launcher.core.content;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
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
import org.chimeramc.client.util.MainThread;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The potion macro: selects the potion's hotbar slot and presses use, so a throw leaves on the
 * first frame the game accepts it instead of waiting for a human to tap again.
 *
 * <p>Every press goes through {@link GameBridge} — the same seam the on-screen touch controls use —
 * so the game receives an ordinary use-item input and the server sees a normal throw. Nothing here
 * touches game memory and no game value is edited.
 *
 * <p>The plain mode is limited by the game's own throw animation. The rapid mode removes that limit
 * by switching slots between throws, which the game treats as a fresh use. It is still only input
 * injection, but the rate it reaches is beyond a human, so it is gated behind a warning the player
 * must accept once, capped at {@value PotionMacroPlan#MAX_RAPID_THROWS_PER_SECOND} throws a second,
 * jittered so the gaps are not a metronome, and followed by a rest before it can run again. None of
 * that makes it undetectable, and the dialog says so rather than selling an "anti-ban" promise.
 */
public final class PotionMacroDialog {

    /** When the last burst finished, so the next one can be held back for {@code restAfter}. */
    private static long lastBurstEndedAt;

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
        CheckBox rapid = new CheckBox(activity);
        rapid.setText("Rapid throw (switch potion slots between throws)");
        EditText span = number(activity, "Slots holding potions", "2");

        form.addView(slot);
        form.addView(throwsField);
        form.addView(cadence);
        form.addView(selectOnly);
        form.addView(rapid);
        form.addView(span);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Potion Macro")
                .setMessage("Put the potion in the slot above and aim where it should land.\n\n"
                        + "Plain: the macro presses use every gap, so the throw leaves as soon as "
                        + "the game's own throw animation ends. That animation is the game's, and "
                        + "this mode does not shorten it.\n\n"
                        + "Rapid: alternates between the potion slots, so each throw is a fresh "
                        + "use instead of one the animation swallows. Faster than a hand can tap, "
                        + "and a macro many servers ban. It asks for confirmation first.")
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Throw", null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int slotIndex = slot.getSelectedItemPosition() + 1;
            int count;
            int gap;
            int spanValue;
            try {
                count = Integer.parseInt(throwsField.getText().toString().trim());
                gap = Integer.parseInt(cadence.getText().toString().trim());
                spanValue = Integer.parseInt(span.getText().toString().trim());
            } catch (NumberFormatException e) {
                CaramelNoticeBus.post(activity, "throws and gap must be numbers", true);
                return;
            }
            boolean isRapid = rapid.isChecked() && !selectOnly.isChecked();
            if (isRapid && !RapidThrowConsent.isAccepted(activity)) {
                dialog.dismiss();
                warnOnce(activity, () -> run(activity, PotionMacroPlan.planRapid(slotIndex,
                        spanValue, count, gap, ThreadLocalRandom.current().nextLong())));
                return;
            }
            dialog.dismiss();
            List<PotionMacroPlan.Step> steps;
            if (selectOnly.isChecked()) {
                steps = PotionMacroPlan.plan(slotIndex, 1, gap).subList(0, 1);
            } else if (isRapid) {
                steps = PotionMacroPlan.planRapid(slotIndex, spanValue, count, gap,
                        ThreadLocalRandom.current().nextLong());
            } else {
                steps = PotionMacroPlan.plan(slotIndex, count, gap);
            }
            run(activity, steps);
        });
    }

    /**
     * The one-time warning for the rapid mode. It says what the mode does and what it cannot do,
     * because a client that promises "anti-ban" is lying: the honest mitigations are the rate cap,
     * the jitter and the rest, and the honest advice is not to use it where macros are banned.
     */
    private static void warnOnce(Activity activity, Runnable accepted) {
        new AlertDialog.Builder(activity)
                .setTitle("Rapid throw is a macro")
                .setMessage("Rapid throw switches hotbar slots between throws, so the game treats "
                        + "each press as a fresh use and the potion leaves without waiting out the "
                        + "previous throw.\n\n"
                        + "Every throw is still a normal use input: nothing is forged, no packet "
                        + "is invented and no game value is edited.\n\n"
                        + "What it cannot do is make itself invisible. The burst is capped at "
                        + PotionMacroPlan.MAX_RAPID_THROWS_PER_SECOND + " throws a second, the gaps "
                        + "are jittered by " + PotionMacroPlan.RAPID_JITTER_PERCENT + "% and a rest "
                        + "follows every burst — that lowers the signature, it does not remove it. "
                        + "The rate is still faster than a finger can tap, and servers that ban "
                        + "macros will ban this.\n\n"
                        + "Use it only where you accept that risk.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn it on", (d, w) -> {
                    RapidThrowConsent.accept(activity);
                    CaramelNoticeBus.post(activity, "Rapid throw enabled");
                    accepted.run();
                })
                .show();
    }

    /**
     * Schedules {@code steps} on the main thread.
     *
     * @return false when the burst was refused because the input backend cannot inject what it
     *     needs, or because the previous burst's rest has not elapsed; the player is told why and
     *     nothing is scheduled.
     */
    public static boolean run(Activity activity, List<PotionMacroPlan.Step> steps) {
        if (activity == null || steps == null || steps.isEmpty()) return false;

        long now = SystemClock.uptimeMillis();
        long readyAt = lastBurstEndedAt + PotionMacroPlan.restAfter(steps);
        if (lastBurstEndedAt != 0 && now < readyAt) {
            CaramelNoticeBus.postWarning(activity,
                    "Potion macro resting for " + ((readyAt - now) / 1000 + 1) + "s");
            return false;
        }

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

        long at = 0;
        for (PotionMacroPlan.Step step : steps) {
            at += step.delayMs;
            MainThread.postDelayed(() -> perform(step), at);
        }
        lastBurstEndedAt = now + at;

        int presses = PotionMacroPlan.usePresses(steps);
        if (presses > 0) {
            Set<Integer> used = new LinkedHashSet<>();
            for (PotionMacroPlan.Step step : steps) {
                if (step.kind == PotionMacroPlan.Kind.SELECT_SLOT) used.add(step.value);
            }
            String where = used.size() > 1 ? "across slots " + used : "in slot " + used;
            CaramelNoticeBus.post(activity,
                    "Potion macro: " + presses + (presses == 1 ? " throw " : " throws ") + where);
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
