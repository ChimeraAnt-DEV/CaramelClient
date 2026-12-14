package org.chimeramc.client.core.mods.inbuilt.catalog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;

import org.junit.Test;

/**
 * The world-edit command planner.
 *
 * <p>Pinned here: the exact command text (a wrong argument order is a command the game refuses at
 * the player's expense), the {@code /fill} chunking (Bedrock refuses more than 32768 blocks per
 * call, so a large cuboid must arrive as several commands that each stay inside the limit), and the
 * refusals (an out-of-bounds y or a nonsensical radius is reported rather than typed).
 */
public class WorldEditPlanTest {

    @Test
    public void aSmallCuboidIsOneFill() {
        List<String> commands = WorldEditPlan.cuboid(0, 64, 0, 3, 66, 3,
                "minecraft:stone", WorldEditPlan.Mode.FILL, null);
        assertEquals(1, commands.size());
        assertEquals("fill 0 64 0 3 66 3 minecraft:stone", commands.get(0));
    }

    @Test
    public void cornersMayArriveInAnyOrder() {
        List<String> commands = WorldEditPlan.cuboid(3, 66, 3, 0, 64, 0,
                "stone", WorldEditPlan.Mode.FILL, null);
        assertEquals("fill 0 64 0 3 66 3 stone", commands.get(0));
    }

    @Test
    public void hollowAndOutlineUseTheGameArgument() {
        assertEquals("fill 0 64 0 3 66 3 stone hollow",
                WorldEditPlan.cuboid(0, 64, 0, 3, 66, 3, "stone",
                        WorldEditPlan.Mode.HOLLOW, null).get(0));
        assertEquals("fill 0 64 0 3 66 3 stone outline",
                WorldEditPlan.cuboid(0, 64, 0, 3, 66, 3, "stone",
                        WorldEditPlan.Mode.OUTLINE, null).get(0));
    }

    @Test
    public void replaceCarriesTheOldBlock() {
        assertEquals("fill 0 64 0 3 66 3 stone replace dirt",
                WorldEditPlan.cuboid(0, 64, 0, 3, 66, 3, "stone",
                        WorldEditPlan.Mode.REPLACE, "dirt").get(0));
    }

    @Test
    public void replaceWithoutATargetIsRefused() {
        try {
            WorldEditPlan.cuboid(0, 64, 0, 3, 66, 3, "stone", WorldEditPlan.Mode.REPLACE, null);
            fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("block id"));
        }
    }

    @Test
    public void wallsAreFourThinCuboids() {
        List<String> commands = WorldEditPlan.cuboid(0, 64, 0, 4, 66, 4, "stone",
                WorldEditPlan.Mode.WALLS, null);
        assertEquals(4, commands.size());
        assertEquals("fill 0 64 0 4 66 0 stone", commands.get(0));
        assertEquals("fill 0 64 4 4 66 4 stone", commands.get(1));
        assertEquals("fill 0 64 1 0 66 3 stone", commands.get(2));
        assertEquals("fill 4 64 1 4 66 3 stone", commands.get(3));
    }

    @Test
    public void aDegenerateWallDoesNotEmitDuplicateSlabs() {
        List<String> commands = WorldEditPlan.cuboid(0, 64, 0, 0, 66, 0, "stone",
                WorldEditPlan.Mode.WALLS, null);
        assertEquals(1, commands.size());
    }

    @Test
    public void aLargeCuboidIsSplitIntoLegalFills() {
        // 200 * 10 * 20 = 40000 blocks, above the 32768 limit, so two slabs along x.
        List<String> commands = WorldEditPlan.cuboid(0, 0, 0, 199, 9, 19, "stone",
                WorldEditPlan.Mode.FILL, null);
        assertEquals(2, commands.size());
        long total = 0;
        for (String command : commands) {
            String[] parts = command.split(" ");
            long dx = Math.abs(Long.parseLong(parts[4]) - Long.parseLong(parts[1])) + 1;
            long dy = Math.abs(Long.parseLong(parts[5]) - Long.parseLong(parts[2])) + 1;
            long dz = Math.abs(Long.parseLong(parts[6]) - Long.parseLong(parts[3])) + 1;
            assertTrue(dx * dy * dz <= WorldEditPlan.FILL_LIMIT);
            total += dx * dy * dz;
        }
        assertEquals(40000, total);
    }

    @Test
    public void aSolidSphereCountsTheBlocksInsideTheRadius() {
        // radius 1 solid: centre plus six neighbours = 7 blocks.
        assertEquals(7, WorldEditPlan.sphere(0, 64, 0, 1, "stone", false).size());
    }

    @Test
    public void aHollowSphereKeepsOnlyTheShell() {
        // radius 2: 33 blocks inside, 7 inside the radius-1 sphere, so 26 in the shell.
        assertEquals(26, WorldEditPlan.sphere(0, 64, 0, 2, "stone", true).size());
    }

    @Test
    public void aSphereAboveTheCapIsRefused() {
        try {
            WorldEditPlan.sphere(0, 64, 0, WorldEditPlan.MAX_SPHERE_RADIUS + 1, "stone", false);
            fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("radius"));
        }
    }

    @Test
    public void aCylinderIsLayeredSetblocks() {
        List<String> commands = WorldEditPlan.cylinder(0, 64, 0, 1, 3, "stone", false);
        assertEquals(3 * 5, commands.size());
        assertTrue(commands.contains("setblock 0 64 0 stone"));
        assertTrue(commands.contains("setblock 0 66 0 stone"));
    }

    @Test
    public void cloneNamesBothCornersAndTheDestination() {
        assertEquals("clone 0 64 0 3 66 3 10 64 10",
                WorldEditPlan.clone(3, 66, 3, 0, 64, 0, 10, 64, 10));
    }

    @Test
    public void anOversizedCloneIsRefused() {
        try {
            WorldEditPlan.clone(0, 0, 0, 199, 9, 19, 500, 0, 0);
            fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("volume"));
        }
    }

    @Test
    public void aBlockIdWithShellCharactersIsRefused() {
        try {
            WorldEditPlan.cuboid(0, 64, 0, 1, 65, 1, "stone; kill @s",
                    WorldEditPlan.Mode.FILL, null);
            fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("invalid block id"));
        }
    }

    @Test
    public void aYOutsideTheWorldIsRefused() {
        try {
            WorldEditPlan.cuboid(0, -100, 0, 1, 0, 1, "stone", WorldEditPlan.Mode.FILL, null);
            fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("y must be"));
        }
    }

    @Test
    public void volumeCountsInclusiveCorners() {
        assertEquals(4L * 3L * 2L, WorldEditPlan.volume(0, 64, 0, 3, 66, 1));
    }
}
