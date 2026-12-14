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
 * <p><b>The two modes.</b> {@link #plan} is the plain burst: one slot, presses spaced by a fixed
 * cadence. The game refuses a second throw while its own use animation is still running, so the
 * rate is whatever the game allows.
 *
 * <p>{@link #planRapid} re-arms instead of waiting: it alternates between the slots that hold
 * potions, and selecting a different slot clears the previous use, so the next press is a new throw
 * rather than a press the game swallows. Every throw is still an ordinary use input — no packet is
 * forged and no cooldown field is edited — but the resulting rate (capped at {@value
 * #MAX_RAPID_THROWS_PER_SECOND} per second) is faster than a person can tap, and servers that
 * forbid macro use can ban for it. The gaps are jittered by {@value #RAPID_JITTER_PERCENT}% so the
 * burst is not a metronome; that lowers the signature, it does not hide it.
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

    /**
     * Ceiling on a rapid burst. Eight throws a second is already four times a fast human; past it
     * the burst stops looking like a player and starts looking like an exploit.
     */
    public static final int MAX_RAPID_THROWS_PER_SECOND = 8;
    /** The fastest interval that still respects {@link #MAX_RAPID_THROWS_PER_SECOND}. */
    public static final int MIN_RAPID_CADENCE_MS = 1000 / MAX_RAPID_THROWS_PER_SECOND;
    /** Each rapid gap is stretched or shortened by up to this share of itself. */
    public static final int RAPID_JITTER_PERCENT = 20;
    public static final int DEFAULT_RAPID_CADENCE_MS = 130;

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

    /**
     * The steps for one rapid burst: throw from a slot, switch to the next potion slot, throw
     * again, and so on around the ring.
     *
     * <p>Switching slots between throws is what removes the wait — the game treats the new slot as
     * a fresh use, so the press is not swallowed by the previous throw's animation. The gap before
     * each switch is {@code cadenceMs} stretched by up to {@value #RAPID_JITTER_PERCENT}%, never
     * shorter than {@value #MIN_RAPID_CADENCE_MS} and never longer than {@code MAX_CADENCE_MS}.
     * Jitter is drawn from {@code seed} so a test can pin the schedule and a run can vary it.
     *
     * @param firstSlot the lowest slot holding a potion, clamped to 1..9
     * @param slotSpan how many consecutive slots hold potions, clamped to 1..(9 - firstSlot + 1)
     * @param throwCount the number of throws, clamped to 1..{@value #MAX_THROWS}
     * @param cadenceMs the nominal gap between throws, clamped to {@value #MIN_RAPID_CADENCE_MS}..
     *     {@value #MAX_CADENCE_MS}
     * @param seed the jitter seed; the same seed and arguments always produce the same schedule
     */
    public static List<Step> planRapid(int firstSlot, int slotSpan, int throwCount, int cadenceMs,
            long seed) {
        int safeSlot = Math.max(MIN_SLOT, Math.min(MAX_SLOT, firstSlot));
        int span = Math.max(1, Math.min(MAX_SLOT - safeSlot + 1, slotSpan));
        int count = Math.max(1, Math.min(MAX_THROWS, throwCount));
        int cadence = Math.max(MIN_RAPID_CADENCE_MS, Math.min(MAX_CADENCE_MS, cadenceMs));
        java.util.Random jitter = new java.util.Random(seed);

        List<Step> steps = new ArrayList<>(count * 2);
        steps.add(new Step(Kind.SELECT_SLOT, safeSlot, 0L));
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                steps.add(new Step(Kind.SELECT_SLOT, slotAt(safeSlot, span, i), jittered(cadence, jitter)));
            }
            steps.add(new Step(Kind.USE, 0, 0L));
        }
        return Collections.unmodifiableList(steps);
    }

    /** The slot the {@code index}th throw comes from, walking the ring of potion slots. */
    public static int slotAt(int firstSlot, int slotSpan, int index) {
        int safeSlot = Math.max(MIN_SLOT, Math.min(MAX_SLOT, firstSlot));
        int span = Math.max(1, Math.min(MAX_SLOT - safeSlot + 1, slotSpan));
        return safeSlot + Math.floorMod(index, span);
    }

    /** {@code base} stretched by up to {@value #RAPID_JITTER_PERCENT}%, floored at the rate cap. */
    static long jittered(int base, java.util.Random random) {
        int spread = Math.max(1, base * RAPID_JITTER_PERCENT / 100);
        long value = base + random.nextInt(spread * 2 + 1) - spread;
        return Math.max(MIN_RAPID_CADENCE_MS, Math.min(MAX_CADENCE_MS, value));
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

    /**
     * The pause the caller must leave after a burst before starting another, in milliseconds.
     *
     * <p>A burst that ends and immediately restarts is a continuous stream, which is both more
     * obvious than a burst and more punishing to play against; the rest turns the macro into
     * something a player does between fights rather than a held-down trigger.
     */
    public static long restAfter(List<Step> steps) {
        return Math.max(400L, totalMs(steps) * 3 / 2);
    }
}
