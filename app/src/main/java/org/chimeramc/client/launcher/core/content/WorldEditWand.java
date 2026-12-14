package org.chimeramc.client.launcher.core.content;

import android.app.Activity;
import android.view.KeyEvent;

import org.chimeramc.client.core.mods.inbuilt.catalog.WorldEditPlan;
import org.chimeramc.client.launcher.core.content.WorldEditDialog.CommandSender;
import org.chimeramc.client.ui.compose.caramel.CaramelNoticeBus;

import java.util.List;

/**
 * The Axiom-style wand: two presses of one key select the two corners of the last-used edit, and
 * the third press (or the next pair) applies it.
 *
 * <p>A tool that reacts to "a wooden axe in hand" would need the held item, which is a game read
 * the client does not have. The key is the honest substitute: it is the same gesture (select,
 * select, apply) without pretending to read an inventory it cannot see.
 *
 * <p>Corners come from the local-player feed, which is the same reading the dialog prefills from,
 * so the wand never guesses a position.
 */
public final class WorldEditWand {

    /** The key that captures a corner. G is unbound in vanilla Bedrock. */
    public static final int BIND_KEY = KeyEvent.KEYCODE_G;

    private static volatile CommandSender sender;
    private static volatile float[] position;
    private static volatile int[] cornerA;
    private static volatile int[] cornerB;
    private static volatile String block = "stone";
    private static volatile WorldEditPlan.Mode mode = WorldEditPlan.Mode.FILL;
    private static volatile String replacement = "air";

    private WorldEditWand() {
    }

    /** Called by the module runtime so the wand types through the same injected key path. */
    public static void attach(CommandSender commandSender) {
        sender = commandSender;
    }

    /** Called by the runtime's position pump; a reading older than the last is simply replaced. */
    public static void offerPosition(float[] playerPosition) {
        if (playerPosition != null && playerPosition.length >= 3) position = playerPosition;
    }

    /** The settings the next wand edit uses: whatever the dialog last ran. */
    public static void configure(String blockId, WorldEditPlan.Mode editMode, String replaceWith) {
        if (blockId != null && !blockId.trim().isEmpty()) block = blockId.trim();
        if (editMode != null) mode = editMode;
        if (replaceWith != null) replacement = replaceWith.trim();
    }

    /** Forgets the selection, e.g. when the player leaves the world. */
    public static void clearSelection() {
        cornerA = null;
        cornerB = null;
    }

    /** Human-readable state for the module's scope line. */
    public static String describe() {
        if (cornerA == null) return "press " + keyName() + " to set corner 1";
        if (cornerB == null) return "corner 1 set; press " + keyName() + " again for corner 2";
        return "corners set; press " + keyName() + " to apply " + mode.name().toLowerCase()
                + " of " + block;
    }

    /**
     * Handles a key press. Returns true when the wand consumed it, so the game does not also see
     * the key.
     */
    public static boolean onKey(Activity activity, int keyCode, int action) {
        if (keyCode != BIND_KEY || action != KeyEvent.ACTION_DOWN) return false;
        float[] pos = position;
        if (pos == null) {
            CaramelNoticeBus.post(activity, "No position yet: join a world first", true);
            return true;
        }
        int[] corner = {floor(pos[0]), floor(pos[1]), floor(pos[2])};
        if (cornerA == null) {
            cornerA = corner;
            cornerB = null;
            CaramelNoticeBus.post(activity, "Corner 1: " + format(corner), false);
            return true;
        }
        if (cornerB == null) {
            cornerB = corner;
            CaramelNoticeBus.post(activity,
                    "Corner 2: " + format(corner) + " — press " + keyName() + " to apply", false);
            return true;
        }
        // Third press applies, then the pair is dropped so the next press starts a new selection.
        int[] a = cornerA;
        int[] b = cornerB;
        cornerA = null;
        cornerB = null;
        run(activity, a, b);
        return true;
    }

    private static void run(Activity activity, int[] a, int[] b) {
        CommandSender out = sender;
        if (out == null) {
            CaramelNoticeBus.post(activity, "World Edit is not running in this session", true);
            return;
        }
        List<String> commands;
        try {
            commands = WorldEditPlan.cuboid(a[0], a[1], a[2], b[0], b[1], b[2], block, mode,
                    replacement);
        } catch (RuntimeException e) {
            CaramelNoticeBus.post(activity, e.getMessage(), true);
            return;
        }
        WorldEditDialog.run(activity, commands, out);
    }

    private static int floor(float value) {
        return (int) Math.floor(value);
    }

    private static String format(int[] corner) {
        return corner[0] + " " + corner[1] + " " + corner[2];
    }

    private static String keyName() {
        return "G";
    }
}
