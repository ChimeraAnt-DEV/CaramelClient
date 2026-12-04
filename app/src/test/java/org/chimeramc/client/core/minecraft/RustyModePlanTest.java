package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RustyModePlanTest {

    private static RustyModePlan.Input input() {
        RustyModePlan.Input in = new RustyModePlan.Input();
        in.ramMb = 8192;
        in.aggression = 70;
        return in;
    }

    @Test
    public void aThrottledDeviceIsCappedAndKeptCool() {
        RustyModePlan.Input in = input();
        in.thermal = 3;
        in.targetFps = 120;
        RustyModePlan.Plan plan = RustyModePlan.compute(in);
        assertEquals(30, plan.maxFramerate);
        assertEquals("BATTERY", plan.preset);
        assertEquals("thermal_throttled", plan.reason);
        assertTrue(plan.renderDistance <= 8);
    }

    @Test
    public void batterySaverIsTreatedAsAThrottle() {
        RustyModePlan.Input in = input();
        in.batterySaver = true;
        RustyModePlan.Plan plan = RustyModePlan.compute(in);
        assertEquals(30, plan.maxFramerate);
        assertEquals("battery_saver", plan.reason);
        assertEquals("BATTERY", plan.preset);
    }

    @Test
    public void anAggressiveProfileDropsCloudsAndPacing() {
        RustyModePlan.Input in = input();
        in.aggression = 90;
        RustyModePlan.Plan plan = RustyModePlan.compute(in);
        assertFalse(plan.clouds);
        assertFalse(plan.fancySkies);
        assertFalse(plan.viewBobbing);
        assertEquals(48L, plan.overlayMs);
        assertEquals(300_000L, plan.backgroundMs);
        assertEquals("aggressive", plan.reason);
    }

    @Test
    public void aGentleProfileLeavesTheGameAlone() {
        RustyModePlan.Input in = input();
        in.aggression = 0;
        RustyModePlan.Plan plan = RustyModePlan.compute(in);
        assertTrue(plan.clouds);
        assertTrue(plan.fancySkies);
        assertTrue(plan.viewBobbing);
        assertEquals(0L, plan.overlayMs);
        assertEquals(0L, plan.backgroundMs);
        assertEquals("gentle", plan.reason);
    }

    @Test
    public void lowMemoryOutranksTheOtherReasons() {
        RustyModePlan.Input in = input();
        in.lowMemory = true;
        in.batterySaver = true;
        in.thermal = 3;
        assertEquals("low_memory", RustyModePlan.compute(in).reason);
    }

    @Test
    public void distancesStayInsideTheSafeRange() {
        int[] aggressions = {0, 25, 50, 75, 100};
        for (int aggression : aggressions) {
            for (int thermal = 0; thermal <= 3; thermal++) {
                RustyModePlan.Input in = input();
                in.aggression = aggression;
                in.thermal = thermal;
                in.ramMb = 2048;
                RustyModePlan.Plan plan = RustyModePlan.compute(in);
                assertTrue(plan.renderDistance >= 4 && plan.renderDistance <= 16);
                assertTrue(plan.particleDistance >= 2 && plan.particleDistance <= 10);
            }
        }
    }

    @Test
    public void theOptionsMapUsesTheGamesOwnKeys() {
        RustyModePlan.Input in = input();
        in.aggression = 0;
        RustyModePlan.Plan plan = RustyModePlan.compute(in);
        assertEquals("12", plan.options().get("gfx_viewdistance"));
        assertEquals("10", plan.options().get("gfx_particleviewdistance"));
        assertEquals("60", plan.options().get("gfx_max_framerate"));
        assertEquals("1", plan.options().get("gfx_toggleclouds"));
        assertEquals("1", plan.options().get("gfx_fancyskies"));
        assertEquals("1", plan.options().get("gfx_smoothlighting"));
        assertEquals("1", plan.options().get("gfx_viewbobbing"));
    }

    @Test
    public void theWireRoundTrips() {
        RustyModePlan.Input in = input();
        in.aggression = 65;
        in.targetFps = 90;
        in.thermal = 1;
        RustyModePlan.Plan original = RustyModePlan.compute(in);
        RustyModePlan.Plan decoded = RustyModePlan.decode(original.encode());
        assertNotNull(decoded);
        assertEquals(original.renderDistance, decoded.renderDistance);
        assertEquals(original.particleDistance, decoded.particleDistance);
        assertEquals(original.maxFramerate, decoded.maxFramerate);
        assertEquals(original.overlayMs, decoded.overlayMs);
        assertEquals(original.preset, decoded.preset);
        assertEquals(original.reason, decoded.reason);
    }

    @Test
    public void aMalformedNativeReplyIsRejected() {
        assertNull(RustyModePlan.decode(null));
        assertNull(RustyModePlan.decode(""));
        assertNull(RustyModePlan.decode("render_distance=8;preset=PERFORMANCE"));
        assertNull(RustyModePlan.decode("render_distance=x;particle_distance=4;max_framerate=60;"
                + "overlay_ms=0;background_ms=0;preset=BALANCED;reason=device_profile"));
    }

    @Test
    public void describeNeverClaimsAFrameRateThePlanCannotMeasure() {
        String text = RustyModePlan.describe(RustyModePlan.compute(input()));
        assertFalse(text.toLowerCase(java.util.Locale.ROOT).contains("fps gain"));
        assertTrue(text.contains("cap 60 fps"));
    }
}
