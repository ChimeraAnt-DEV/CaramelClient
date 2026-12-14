package org.chimeramc.client.launcher.core.content;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;

import org.chimeramc.client.core.mods.inbuilt.catalog.WorldEditPlan;
import org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus;
import org.chimeramc.client.util.MainThread;

import java.util.List;

/**
 * The World Edit module's editor: a selection, a block, an operation, and a typed command queue.
 *
 * <p>Bedrock exposes no block write to a client, so this edits through the game's own command
 * engine ({@code /fill}, {@code /setblock}, {@code /clone}) using the same key-injection path a
 * player's command takes. That means it is honest about its requirement: a world without cheats or
 * operator simply refuses the commands, and the dialog says so before anything is typed.
 *
 * <p>The queue is spaced out rather than fired at once: chat commands are typed character by
 * character, and sending the next one before the previous has committed leaves a half-typed line.
 */
public final class WorldEditDialog {

    /** How long one typed command needs before the next may start. */
    private static final long COMMAND_SPACING_MS = 180L;

    private WorldEditDialog() {
    }

    /** Where a built command goes; the runtime supplies its chat-injection sender. */
    public interface CommandSender {
        void send(String command);
    }

    /**
     * Shows the editor.
     *
     * @param position the local player's feet position, or null when the feed has no reading; the
     *                 fields then start at 0 and the player types the corners
     */
    public static void show(Activity activity, float[] position, CommandSender sender) {
        if (activity == null || sender == null) return;

        int px = position == null ? 0 : (int) Math.floor(position[0]);
        int py = position == null ? 64 : (int) Math.floor(position[1]);
        int pz = position == null ? 0 : (int) Math.floor(position[2]);

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        form.setPadding(pad, pad, pad, pad);

        EditText block = field(activity, "Block (minecraft:stone)", "minecraft:stone");
        EditText x1 = numberField(activity, "x1", px);
        EditText y1 = numberField(activity, "y1", py);
        EditText z1 = numberField(activity, "z1", pz);
        EditText x2 = numberField(activity, "x2", px + 5);
        EditText y2 = numberField(activity, "y2", py + 5);
        EditText z2 = numberField(activity, "z2", pz + 5);

        Spinner mode = new Spinner(activity);
        ArrayAdapter<String> modes = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Fill", "Hollow", "Outline", "Replace", "Walls"});
        mode.setAdapter(modes);

        EditText replacement = field(activity, "Replace this block (Replace only)", "minecraft:dirt");

        form.addView(block);
        form.addView(row(activity, x1, y1, z1));
        form.addView(row(activity, x2, y2, z2));
        form.addView(mode);
        form.addView(replacement);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("World Edit")
                .setMessage("Types Bedrock commands as you. Needs cheats or operator; "
                        + "the server still decides whether each one runs.")
                .setView(form)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Run", null)
                .create();
        dialog.show();

        // Overridden so a bad field keeps the dialog open instead of closing on a refusal.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> commands;
            try {
                WorldEditPlan.Mode selected = WorldEditPlan.Mode.values()[mode.getSelectedItemPosition()];
                commands = WorldEditPlan.cuboid(
                        integer(x1), integer(y1), integer(z1),
                        integer(x2), integer(y2), integer(z2),
                        block.getText().toString(), selected, replacement.getText().toString());
                WorldEditWand.configure(block.getText().toString(), selected,
                        replacement.getText().toString());
            } catch (RuntimeException e) {
                CaramelNoticeBus.post(activity, e.getMessage(), true);
                return;
            }
            dialog.dismiss();
            run(activity, commands, sender);
        });
    }

    /** Types the commands one at a time, spaced so each has committed before the next starts. */
    static void run(Activity activity, List<String> commands, CommandSender sender) {
        if (commands.isEmpty()) return;
        long seconds = Math.max(1, commands.size() * COMMAND_SPACING_MS / 1000);
        CaramelNoticeBus.post(activity,
                commands.size() + " command(s), about " + seconds + "s", false);

        for (int i = 0; i < commands.size(); i++) {
            String command = commands.get(i);
            MainThread.postDelayed(() -> sender.send(command), i * COMMAND_SPACING_MS);
        }
    }

    private static LinearLayout row(Activity activity, EditText a, EditText b, EditText c) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private static EditText field(Activity activity, String hint, String value) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        return field;
    }

    private static EditText numberField(Activity activity, String hint, int value) {
        EditText field = field(activity, hint, Integer.toString(value));
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return field;
    }

    private static int integer(EditText field) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("coordinates must be whole numbers");
        }
    }
}
