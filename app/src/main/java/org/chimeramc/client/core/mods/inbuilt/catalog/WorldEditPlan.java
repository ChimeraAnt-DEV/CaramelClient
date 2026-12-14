package org.chimeramc.client.core.mods.inbuilt.catalog;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a world-edit selection into the Bedrock commands that perform it.
 *
 * <p>Pure and Android-free so the command text, the block counts and the {@code /fill} chunking are
 * all unit-testable without a device. The caller types the result through the same chat-injection
 * path a player's own command uses, so this edits the world through the game's own command engine
 * rather than by writing memory: no offsets, no per-build drift, and the server still arbitrates
 * (which is why a session without cheats or operator simply refuses the commands).
 *
 * <p>Bedrock limits that shape the output: {@code /fill} refuses more than 32768 blocks per call,
 * so a large cuboid is split into slabs along its longest axis; there is no sphere primitive, so a
 * sphere is one {@code /setblock} per block and is capped at a radius whose command count stays
 * reasonable; and coordinates must stay inside the world border.
 */
public final class WorldEditPlan {

    /** Bedrock's per-command block limit for {@code /fill}. */
    public static final int FILL_LIMIT = 32768;

    /** The largest sphere radius this planner emits; a bigger one is thousands of commands. */
    public static final int MAX_SPHERE_RADIUS = 12;

    /** Bedrock's horizontal world limit (the world border sits at 30 million). */
    public static final int WORLD_LIMIT = 30_000_000;

    private WorldEditPlan() {
    }

    /** What {@code /fill} does with the volume. */
    public enum Mode {
        /** Replace every block in the volume. */
        FILL(""),
        /** Keep only the shell of the volume. */
        HOLLOW("hollow"),
        /** Keep only the outer layer of the volume. */
        OUTLINE("outline"),
        /** Replace only the matching block, leaving everything else. */
        REPLACE("replace"),
        /** Four vertical walls, built as four thin cuboids. */
        WALLS("");

        final String argument;

        Mode(String argument) {
            this.argument = argument;
        }
    }

    /**
     * The commands for a cuboid edit, already split to respect {@link #FILL_LIMIT}.
     *
     * @param block       the block to place, e.g. {@code minecraft:stone}
     * @param replacement the block to replace when {@code mode} is {@link Mode#REPLACE}; ignored
     *                    otherwise
     */
    public static List<String> cuboid(int x1, int y1, int z1, int x2, int y2, int z2,
                                      String block, Mode mode, String replacement) {
        String id = requireBlock(block);
        int minX = Math.min(x1, x2);
        int minY = Math.min(y1, y2);
        int minZ = Math.min(z1, z2);
        int maxX = Math.max(x1, x2);
        int maxY = Math.max(y1, y2);
        int maxZ = Math.max(z1, z2);
        checkBounds(minX, minY, minZ, maxX, maxY, maxZ);

        if (mode == Mode.WALLS) {
            List<String> commands = new ArrayList<>();
            commands.add(fill(minX, minY, minZ, maxX, maxY, minZ, id, Mode.FILL, null));
            if (maxZ != minZ) {
                commands.add(fill(minX, minY, maxZ, maxX, maxY, maxZ, id, Mode.FILL, null));
            }
            if (maxX != minX) {
                commands.add(fill(minX, minY, minZ + 1, minX, maxY, maxZ - 1, id, Mode.FILL, null));
                commands.add(fill(maxX, minY, minZ + 1, maxX, maxY, maxZ - 1, id, Mode.FILL, null));
            }
            return commands;
        }

        String replaceWith = mode == Mode.REPLACE ? requireBlock(replacement) : null;
        return split(minX, minY, minZ, maxX, maxY, maxZ, id, mode, replaceWith);
    }

    /** The commands for a solid or hollow sphere, one {@code /setblock} per block. */
    public static List<String> sphere(int cx, int cy, int cz, int radius, String block,
                                      boolean hollow) {
        String id = requireBlock(block);
        if (radius < 0) throw new IllegalArgumentException("radius must not be negative");
        if (radius > MAX_SPHERE_RADIUS) {
            throw new IllegalArgumentException("radius above " + MAX_SPHERE_RADIUS
                    + " is thousands of commands; use a cuboid instead");
        }
        checkBounds(cx - radius, cy - radius, cz - radius,
                cx + radius, cy + radius, cz + radius);

        List<String> commands = new ArrayList<>();
        long r2 = (long) radius * radius;
        long inner = (long) (radius - 1) * (radius - 1);
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    long d = (long) x * x + (long) y * y + (long) z * z;
                    if (d > r2) continue;
                    if (hollow && radius > 0 && d <= inner) continue;
                    commands.add("setblock " + (cx + x) + " " + (cy + y) + " " + (cz + z)
                            + " " + id);
                }
            }
        }
        return commands;
    }

    /** The commands for a vertical cylinder, one {@code /setblock} per block. */
    public static List<String> cylinder(int cx, int y1, int cz, int radius, int height,
                                        String block, boolean hollow) {
        String id = requireBlock(block);
        if (radius < 0) throw new IllegalArgumentException("radius must not be negative");
        if (radius > MAX_SPHERE_RADIUS) {
            throw new IllegalArgumentException("radius above " + MAX_SPHERE_RADIUS
                    + " is thousands of commands; use a cuboid instead");
        }
        if (height < 1) throw new IllegalArgumentException("height must be positive");
        checkBounds(cx - radius, y1, cz - radius, cx + radius, y1 + height - 1, cz + radius);

        List<String> commands = new ArrayList<>();
        long r2 = (long) radius * radius;
        long inner = (long) (radius - 1) * (radius - 1);
        for (int y = 0; y < height; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    long d = (long) x * x + (long) z * z;
                    if (d > r2) continue;
                    if (hollow && radius > 0 && d <= inner) continue;
                    commands.add("setblock " + (cx + x) + " " + (y1 + y) + " " + (cz + z)
                            + " " + id);
                }
            }
        }
        return commands;
    }

    /** The command that copies a cuboid to a destination corner. */
    public static String clone(int x1, int y1, int z1, int x2, int y2, int z2,
                               int destX, int destY, int destZ) {
        int minX = Math.min(x1, x2);
        int minY = Math.min(y1, y2);
        int minZ = Math.min(z1, z2);
        int maxX = Math.max(x1, x2);
        int maxY = Math.max(y1, y2);
        int maxZ = Math.max(z1, z2);
        checkBounds(minX, minY, minZ, maxX, maxY, maxZ);
        checkBounds(destX, destY, destZ, destX, destY, destZ);
        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > FILL_LIMIT) {
            throw new IllegalArgumentException("clone volume " + volume + " exceeds "
                    + FILL_LIMIT + " blocks");
        }
        return "clone " + minX + " " + minY + " " + minZ + " " + maxX + " " + maxY + " " + maxZ
                + " " + destX + " " + destY + " " + destZ;
    }

    /** The block count of a cuboid, used to report progress before anything is typed. */
    public static long volume(int x1, int y1, int z1, int x2, int y2, int z2) {
        return ((long) Math.abs(x2 - x1) + 1) * ((long) Math.abs(y2 - y1) + 1)
                * ((long) Math.abs(z2 - z1) + 1);
    }

    private static List<String> split(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                                      String block, Mode mode, String replacement) {
        List<String> commands = new ArrayList<>();
        long dx = maxX - minX + 1L;
        long dy = maxY - minY + 1L;
        long dz = maxZ - minZ + 1L;
        long volume = dx * dy * dz;
        if (volume <= FILL_LIMIT) {
            commands.add(fill(minX, minY, minZ, maxX, maxY, maxZ, block, mode, replacement));
            return commands;
        }
        // Slab the longest axis so each /fill stays inside the limit.
        if (dx >= dy && dx >= dz) {
            long perSlab = Math.max(1, FILL_LIMIT / (dy * dz));
            for (long x = minX; x <= maxX; x += perSlab) {
                long end = Math.min(maxX, x + perSlab - 1);
                commands.add(fill((int) x, minY, minZ, (int) end, maxY, maxZ, block, mode,
                        replacement));
            }
        } else if (dy >= dz) {
            long perSlab = Math.max(1, FILL_LIMIT / (dx * dz));
            for (long y = minY; y <= maxY; y += perSlab) {
                long end = Math.min(maxY, y + perSlab - 1);
                commands.add(fill(minX, (int) y, minZ, maxX, (int) end, maxZ, block, mode,
                        replacement));
            }
        } else {
            long perSlab = Math.max(1, FILL_LIMIT / (dx * dy));
            for (long z = minZ; z <= maxZ; z += perSlab) {
                long end = Math.min(maxZ, z + perSlab - 1);
                commands.add(fill(minX, minY, (int) z, maxX, maxY, (int) end, block, mode,
                        replacement));
            }
        }
        return commands;
    }

    private static String fill(int x1, int y1, int z1, int x2, int y2, int z2, String block,
                               Mode mode, String replacement) {
        StringBuilder sb = new StringBuilder("fill ")
                .append(x1).append(' ').append(y1).append(' ').append(z1).append(' ')
                .append(x2).append(' ').append(y2).append(' ').append(z2).append(' ')
                .append(block);
        if (!mode.argument.isEmpty()) sb.append(' ').append(mode.argument);
        if (replacement != null) sb.append(' ').append(replacement);
        return sb.toString();
    }

    private static String requireBlock(String block) {
        if (block == null || block.trim().isEmpty()) {
            throw new IllegalArgumentException("a block id is required");
        }
        String id = block.trim();
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == ':' || c == '.' || c == '-';
            if (!ok) throw new IllegalArgumentException("invalid block id: " + id);
        }
        return id;
    }

    private static void checkBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (Math.abs(minX) > WORLD_LIMIT || Math.abs(maxX) > WORLD_LIMIT
                || Math.abs(minZ) > WORLD_LIMIT || Math.abs(maxZ) > WORLD_LIMIT) {
            throw new IllegalArgumentException("coordinates outside the world border");
        }
        if (minY < -64 || maxY > 320) {
            throw new IllegalArgumentException("y must be between -64 and 320");
        }
    }
}
