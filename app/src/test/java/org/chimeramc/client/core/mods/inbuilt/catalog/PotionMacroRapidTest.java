package org.chimeramc.client.core.mods.inbuilt.catalog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * The rapid potion schedule: each throw is preceded by a slot switch, the gap never exceeds the
 * rate cap, and the jitter stays inside its band.
 */
public class PotionMacroRapidTest {

    private static List<Integer> selectedSlots(List<PotionMacroPlan.Step> steps) {
        List<Integer> slots = new ArrayList<>();
        for (PotionMacroPlan.Step step : steps) {
            if (step.kind == PotionMacroPlan.Kind.SELECT_SLOT) slots.add(step.value);
        }
        return slots;
    }

    @Test
    public void throwsAlternateBetweenThePotionSlots() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.planRapid(1, 2, 4, 130, 7L);

        assertEquals(List.of(1, 2, 1, 2), selectedSlots(steps));
        assertEquals(4, PotionMacroPlan.usePresses(steps));
        // select, use, select, use, select, use, select, use
        assertEquals(8, steps.size());
    }

    @Test
    public void aSpanOfThreeWalksTheRingAndASpanOfOneStaysPut() {
        assertEquals(List.of(3, 4, 5, 3),
                selectedSlots(PotionMacroPlan.planRapid(3, 3, 4, 200, 1L)));
        assertEquals(List.of(6, 6, 6),
                selectedSlots(PotionMacroPlan.planRapid(6, 1, 3, 200, 1L)));
    }

    @Test
    public void theSpanCannotWalkOffTheHotbar() {
        // Slot 8 can only span two slots, whatever the field says.
        assertEquals(List.of(8, 9, 8), selectedSlots(PotionMacroPlan.planRapid(8, 5, 3, 200, 1L)));
        assertEquals(9, PotionMacroPlan.slotAt(9, 4, 3));
    }

    @Test
    public void aCadenceBelowTheCapIsRaisedToIt() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.planRapid(1, 2, 8, 5, 3L);
        // The first select and every use are immediate; only the inter-throw gaps carry time.
        for (PotionMacroPlan.Step step : steps) {
            if (step.delayMs == 0) continue;
            assertTrue("gap " + step.delayMs + " breaks the rate cap",
                    step.delayMs >= PotionMacroPlan.MIN_RAPID_CADENCE_MS);
        }
        // Eight throws inside a second would be 125ms each; the cap is what makes that the floor.
        assertEquals(125, PotionMacroPlan.MIN_RAPID_CADENCE_MS);
        assertTrue(PotionMacroPlan.totalMs(steps) >= 7 * 125L);
    }

    @Test
    public void gapsAreJitteredButStayInsideTheBand() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.planRapid(1, 2, 8, 200, 11L);
        int spread = 200 * PotionMacroPlan.RAPID_JITTER_PERCENT / 100;
        List<Long> gaps = new ArrayList<>();
        for (PotionMacroPlan.Step step : steps) {
            if (step.kind == PotionMacroPlan.Kind.SELECT_SLOT && step.delayMs > 0) {
                assertTrue("gap " + step.delayMs + " outside 200±" + spread,
                        step.delayMs >= 200 - spread && step.delayMs <= 200 + spread);
                gaps.add(step.delayMs);
            }
        }
        assertEquals(7, gaps.size());
        // A metronome is the signature this is trying not to have.
        assertTrue("every gap identical: " + gaps, gaps.stream().distinct().count() > 1);
    }

    @Test
    public void theSameSeedProducesTheSameScheduleAndAnotherSeedDoesNot() {
        List<PotionMacroPlan.Step> a = PotionMacroPlan.planRapid(1, 2, 8, 180, 99L);
        List<PotionMacroPlan.Step> b = PotionMacroPlan.planRapid(1, 2, 8, 180, 99L);
        assertEquals(a.toString(), b.toString());

        List<PotionMacroPlan.Step> c = PotionMacroPlan.planRapid(1, 2, 8, 180, 100L);
        assertNotEquals(a.toString(), c.toString());
    }

    @Test
    public void theBurstLengthIsCappedLikeThePlainMode() {
        assertEquals(PotionMacroPlan.MAX_THROWS,
                PotionMacroPlan.usePresses(PotionMacroPlan.planRapid(1, 2, 50, 130, 1L)));
        assertEquals(1, PotionMacroPlan.usePresses(PotionMacroPlan.planRapid(1, 2, 0, 130, 1L)));
    }

    @Test
    public void aBurstIsFollowedByARestLongerThanItself() {
        List<PotionMacroPlan.Step> steps = PotionMacroPlan.planRapid(1, 2, 4, 130, 1L);
        long burst = PotionMacroPlan.totalMs(steps);
        assertTrue(PotionMacroPlan.restAfter(steps) >= burst);
        // Even a single press leaves a usable pause.
        assertTrue(PotionMacroPlan.restAfter(PotionMacroPlan.plan(1, 1, 60)) >= 400);
    }
}
