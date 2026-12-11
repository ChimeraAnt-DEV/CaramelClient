package org.chimeramc.client.core.packguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PackGuardPolicyTest {
    private static final long MIB = PackGuardPolicy.MIB;

    @Test
    public void aThreeGigabytePhoneGetsTheSameConservativeBudgetAsRust() {
        PackGuardPolicy.Limits limits = PackGuardPolicy.forDevice(3072 * MIB, 512 * MIB);
        assertEquals(256 * MIB, limits.perPackTextureBytes);
        assertEquals(1024 * MIB, limits.maxExpandedBytes);
        assertEquals(768 * MIB, limits.maxTextureBytes);
    }

    @Test
    public void anOversizedTextureIsReducedButAWholePackOverBudgetIsBlocked() {
        PackGuardPolicy.Limits limits = PackGuardPolicy.forDevice(3072 * MIB, 512 * MIB);
        assertEquals(PackGuardReport.VERDICT_REDUCE, PackGuardPolicy.decide(
                limits, 20 * MIB, 0, 10, 300 * MIB, 8192, false));
        assertEquals(PackGuardReport.VERDICT_BLOCK, PackGuardPolicy.decide(
                limits, 20 * MIB, 0, 10, 900 * MIB, 1024, false));
    }

    @Test
    public void unsafeArchivesAreAlwaysBlocked() {
        PackGuardPolicy.Limits limits = PackGuardPolicy.forDevice(3072 * MIB, 512 * MIB);
        assertEquals(PackGuardReport.VERDICT_BLOCK,
                PackGuardPolicy.decide(limits, 1, 1, 1, 1, 1, true));
        assertTrue(PackGuardPolicy.textureBytes(1024, 1024) > 5 * MIB);
    }
}
