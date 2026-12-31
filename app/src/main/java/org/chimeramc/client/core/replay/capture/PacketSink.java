package org.chimeramc.client.core.replay.capture;

/**
 * The seam the packet capture feeds: what the recorder is told, tick by tick.
 *
 * <p>This is the boundary between the game and the container. The native capture already has the
 * packet id and the serialized body; it calls these methods, and {@link Crpl2PacketRecorder} decides
 * what to write. Keeping it an interface means the recorder is testable with a fake feed and the
 * native side has one small surface to call.
 */
public interface PacketSink {

    /** A client packet. {@code payload} is the serialized body, without the id. */
    void onPacket(long tick, int packetId, String packetName, byte[] payload);

    /** One block changed in the world, as a delta over the snapshot. */
    void onBlockChange(long tick, int x, int y, int z, int layer, int blockHash, int flags);

    /** The world time and weather, which are not carried by packets. */
    void onEnvironment(long tick, int worldTime, float rainLevel, float rainTarget,
            float lightningLevel, float lightningTarget);
}
