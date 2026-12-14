package org.chimeramc.client.core.mods.inbuilt.catalog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.util.List;

import org.junit.Test;

/** The potion macro's schedule: the slot is selected once, then the use button is pressed. */
public class PotionMacroPlanTest {

    @Test
    public void selectsTheSlotOnceThenUsesTheRequestedNumberOfTimes() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.plan(3, 4, 120);

        assertEquals(5, steps.size());
        assertEquals(PotionMacroPlan.Kind.SELECT_SLOT, steps.get(0).kind);
        assertEquals(3, steps.get(0).value);
        for (int i = 1; i < steps.size(); i++) {
            assertEquals(PotionMacroPlan.Kind.USE, steps.get(i).kind);
        }
        assertEquals(4, PotionMacroPlan.usePresses(steps));
    }

    @Test
    public void theFirstPressIsImmediateAndTheRestWaitOneCadence() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.plan(1, 3, 150);

        assertEquals(0L, steps.get(1).delayMs);
        assertEquals(150L, steps.get(2).delayMs);
        assertEquals(150L, steps.get(3).delayMs);
        assertEquals(300L, PotionMacroPlan.totalMs(steps));
    }

    @Test
    public void aSingleThrowIsTheCommonCaseAndSelectsBeforeUsing() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.plan(9, 1, PotionMacroPlan.DEFAULT_CADENCE_MS);

        assertEquals(2, steps.size());
        assertEquals(PotionMacroPlan.Kind.SELECT_SLOT, steps.get(0).kind);
        assertEquals(PotionMacroPlan.Kind.USE, steps.get(1).kind);
        assertEquals(9, steps.get(0).value);
        assertEquals(1, PotionMacroPlan.usePresses(steps));
    }

    @Test
    public void outOfRangeInputIsClampedRatherThanRefused() {
        List<PotionMacroPlan.Step> low = PotionMacroPlan.plan(0, 0, 0);
        assertEquals(PotionMacroPlan.MIN_SLOT, low.get(0).value);
        assertEquals(1, PotionMacroPlan.usePresses(low));
        // The only delay is a press, and the floor applies to it.
        assertEquals(PotionMacroPlan.MIN_CADENCE_MS, PotionMacroPlan.plan(1, 2, 0).get(2).delayMs);

        List<PotionMacroPlan.Step> high = PotionMacroPlan.plan(99, 99, 99_999);
        assertEquals(PotionMacroPlan.MAX_SLOT, high.get(0).value);
        assertEquals(PotionMacroPlan.MAX_THROWS, PotionMacroPlan.usePresses(high));
        assertEquals(PotionMacroPlan.MAX_CADENCE_MS, high.get(2).delayMs);
    }

    @Test
    public void thePlanIsReadOnlySoACallerCannotEditAScheduledBurst() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.plan(2, 2, 100);
        try {
            steps.clear();
            fail("the plan must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }
}
