package org.chimeramc.client.core.mods.inbuilt.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The step list a potion macro executes: select the potion's hotbar slot, then press the use button
 * at a fixed cadence.
 *
 * <p>Pure and Android-free so the schedule is unit-testable without a device; the launcher turns
 * each step into a {@code GameBridge} call. Nothing here reaches into game memory — the use press is
 * the same input a player's finger produces, so the server sees an ordinary throw.
 *
 * <p><b>About the "delay".</b> The game will not throw twice inside its own item cooldown, and no
 * client can shorten that without becoming a cooldown bypass a server may treat as cheating. What
 * this macro removes is the player's own delay: the slot is selected for you and the use button is
 * pressed every {@code cadenceMs}, so the throw leaves on the first frame the game accepts it
 * instead of waiting for a human to tap again. The dialog says exactly that.
 */
public final class PotionMacroPlan {

    public static final int MIN_SLOT = 1;
    public static final int MAX_SLOT = 9;
    /** A burst longer than this is not a macro any more; it is holding the button down. */
    public static final int MAX_THROWS = 8;
    /**
     * The floor on the use cadence. Below a few frames the presses coalesce into a held button,
     * which the game reads as "keep using" rather than "use again", so the burst would stall.
     */
    public static final int MIN_CADENCE_MS = 60;
    public static final int MAX_CADENCE_MS = 1000;
    public static final int DEFAULT_CADENCE_MS = 120;

    /** What one scheduled step does. */
    public enum Kind {
        /** Select the hotbar slot in {@link Step#value} (1..9). */
        SELECT_SLOT,
        /** Press and release the use button, which throws the held potion. */
        USE,
    }

    /** One step and the delay before it runs, in milliseconds from the previous step. */
    public static final class Step {
        public final Kind kind;
        public final int value;
        public final long delayMs;

        Step(Kind kind, int value, long delayMs) {
            this.kind = kind;
            this.value = value;
            this.delayMs = delayMs;
        }

        @Override
        public String toString() {
            return kind + (kind == Kind.SELECT_SLOT ? "(" + value + ")" : "") + "@" + delayMs + "ms";
        }
    }

    private PotionMacroPlan() {
    }

    /**
     * The steps for one burst.
     *
     * <p>Out-of-range input is clamped rather than refused: the dialog's fields are free text, and a
     * burst of "0 throws" or a slot of "12" is a typo, not a request to fail. The first use press
     * carries no delay — the slot is already selected — and every later press waits one cadence.
     *
     * @param slot the hotbar slot holding the potion, clamped to 1..9
     * @param throwCount the number of use presses, clamped to 1..{@value #MAX_THROWS}
     * @param cadenceMs the delay between presses, clamped to {@value #MIN_CADENCE_MS}..{@value
     *     #MAX_CADENCE_MS}
     */
    public static List<Step> plan(int slot, int throwCount, int cadenceMs) {
        int safeSlot = Math.max(MIN_SLOT, Math.min(MAX_SLOT, slot));
        int count = Math.max(1, Math.min(MAX_THROWS, throwCount));
        int cadence = Math.max(MIN_CADENCE_MS, Math.min(MAX_CADENCE_MS, cadenceMs));

        List<Step> steps = new ArrayList<>(count + 1);
        steps.add(new Step(Kind.SELECT_SLOT, safeSlot, 0L));
        for (int i = 0; i < count; i++) {
            steps.add(new Step(Kind.USE, 0, i == 0 ? 0L : cadence));
        }
        return Collections.unmodifiableList(steps);
    }

    /** How many use presses {@code steps} contains, so the caller can report what it did. */
    public static int usePresses(List<Step> steps) {
        int n = 0;
        for (Step step : steps) {
            if (step.kind == Kind.USE) n++;
        }
        return n;
    }

    /** The wall-clock length of {@code steps} from the first to the last, in milliseconds. */
    public static long totalMs(List<Step> steps) {
        long total = 0;
        for (Step step : steps) total += step.delayMs;
        return total;
    }
}
