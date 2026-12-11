package org.chimeramc.client.core.packguard;

/**
 * The device budget and the pure decision rules.
 *
 * <p>The Rust core is the primary implementation. This Java copy exists so an emulator build or a
 * device where the cdylib did not load still gets the same conservative limits instead of silently
 * skipping PackGuard. The formulas mirror {@code rust/packguard-core/src/lib.rs}; a change to one
 * must be made to the other and pinned by the tests on both sides.
 */
public final class PackGuardPolicy {
    public static final long MIB = 1024L * 1024L;

    public static final class Limits {
        public final long maxExpandedBytes;
        public final long maxTextureBytes;
        public final long perPackTextureBytes;
        public final int maxTextureEdge;

        Limits(long maxExpandedBytes, long maxTextureBytes, long perPackTextureBytes,
                int maxTextureEdge) {
            this.maxExpandedBytes = maxExpandedBytes;
            this.maxTextureBytes = maxTextureBytes;
            this.perPackTextureBytes = perPackTextureBytes;
            this.maxTextureEdge = maxTextureEdge;
        }
    }

    private PackGuardPolicy() {
    }

    public static Limits forDevice(long ramBytes, long heapBytes) {
        long ram = Math.max(ramBytes, 512 * MIB);
        long heap = Math.max(heapBytes, 64 * MIB);
        long ramTexture = clamp(ram / 10, 64 * MIB, 512 * MIB);
        long heapTexture = clamp(heap / 2, 32 * MIB, 512 * MIB);
        return new Limits(
                clamp(ram / 3, 256 * MIB, 2048 * MIB),
                clamp(ram / 4, 128 * MIB, 1024 * MIB),
                Math.min(ramTexture, heapTexture),
                4096);
    }

    /**
     * Decides whether a pack may be applied.
     *
     * <p>A pack over the per-pack texture budget is only {@code reduce}: it is still usable, and
     * silently deleting a user's pack would be a worse outcome than a warning. A pack over the
     * device-wide texture budget, the expanded-size ceiling, or an unsafe archive is {@code block}.
     */
    public static String decide(Limits limits, long expandedBytes, long compressedBytes,
            int entries, long textureBytes, int largestTextureEdge, boolean unsafe) {
        if (unsafe) return PackGuardReport.VERDICT_BLOCK;
        if (entries > 100_000) return PackGuardReport.VERDICT_BLOCK;
        if (expandedBytes > limits.maxExpandedBytes) return PackGuardReport.VERDICT_BLOCK;
        if (textureBytes > limits.maxTextureBytes) return PackGuardReport.VERDICT_BLOCK;
        if (compressedBytes > 0 && expandedBytes > 128 * MIB
                && expandedBytes / Math.max(1, compressedBytes) > 500) {
            return PackGuardReport.VERDICT_BLOCK;
        }
        if (textureBytes > limits.perPackTextureBytes
                || largestTextureEdge > limits.maxTextureEdge) {
            return PackGuardReport.VERDICT_REDUCE;
        }
        return PackGuardReport.VERDICT_KEEP;
    }

    /** Decoded texture bytes with mipmaps, using four bytes per pixel as a conservative cost. */
    public static long textureBytes(int width, int height) {
        long pixels = (long) width * (long) height;
        return (pixels * 4L) * 4L / 3L;
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }
}
