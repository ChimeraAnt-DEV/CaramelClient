package org.chimeramc.client.launcher.core.content;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus;

/**
 * A combat effect macro: types {@code /effect} as the player.
 *
 * <p>This is the one combat effect a client can apply without touching the game's memory: the
 * command engine runs it, and the server decides whether it is allowed. It is therefore a macro,
 * not a cheat engine — a session without cheats or operator refuses the command, and a server that
 * restricts {@code /effect} ignores it. The dialog says so instead of pretending otherwise.
 */
public final class CombatEffectDialog {

    /** The effects a PvP macro realistically applies, in the order the spinner shows them. */
    private static final String[] EFFECTS = {
            "minecraft:strength", "minecraft:speed", "minecraft:resistance",
            "minecraft:regeneration", "minecraft:absorption", "minecraft:fire_resistance",
            "minecraft:jump_boost", "minecraft:night_vision", "minecraft:haste",
    };

    private CombatEffectDialog() {
    }

    /** Shows the macro editor; {@code sender} types the finished command. */
    public static void show(Activity activity, WorldEditDialog.CommandSender sender) {
        if (activity == null || sender == null) return;

        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, pad, pad, pad);

        Spinner effect = new Spinner(activity);
        effect.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, EFFECTS));

        EditText seconds = number(activity, "Seconds", "30");
        EditText amplifier = number(activity, "Amplifier (0 = level I)", "1");

        form.addView(effect);
        form.addView(seconds);
        form.addView(amplifier);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Combat Effect")
                .setMessage("Types /effect @s as you. Needs cheats or operator; a server that "
                        + "restricts commands ignores it.")
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int duration;
            int level;
            try {
                duration = Integer.parseInt(seconds.getText().toString().trim());
                level = Integer.parseInt(amplifier.getText().toString().trim());
            } catch (NumberFormatException e) {
                CaramelNoticeBus.post(activity, "seconds and amplifier must be numbers", true);
                return;
            }
            String command = "/effect @s " + EFFECTS[effect.getSelectedItemPosition()]
                    + " " + Math.max(1, duration) + " " + Math.max(0, level) + " true";
            dialog.dismiss();
            sender.send(command);
        });
    }

    private static EditText number(Activity activity, String hint, String value) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        return field;
    }
}
