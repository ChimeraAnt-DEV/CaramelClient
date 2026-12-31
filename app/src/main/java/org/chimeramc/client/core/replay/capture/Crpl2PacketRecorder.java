package org.chimeramc.client.core.replay.capture;

import org.chimeramc.client.core.replay.format.Crpl2Format;
import org.chimeramc.client.core.replay.format.Crpl2Writer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Turns the packet capture into {@code .crpl2} segments.
 *
 * <p>Each packet is classified by {@link PacketLifecycle} and written under the matching segment type:
 * the handshake as {@code CONFIG_EPOCH}, registry/state as {@code SNAPSHOT}, everything else as
 * {@code TIMELINE}, and the noise is dropped. Block changes and environment samples get their own
 * segment types, so playback can apply them without decoding them out of a packet.
 *
 * <p>Segments are written as they arrive, not buffered to the end: a recording killed mid-session
 * keeps every segment written so far, which is the whole point of the per-segment CRC.
 */
public final class Crpl2PacketRecorder implements PacketSink {

    /** A write failure, surfaced unchecked so a sink caller does not have to handle IO per packet. */
    public static final class CaptureException extends RuntimeException {
        public CaptureException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final Crpl2Writer writer;
    private long packetsRecorded;
    private long packetsIgnored;
    private long blockChanges;
    private long environmentSamples;
    private boolean finished;

    public Crpl2PacketRecorder(Crpl2Writer writer) {
        if (writer == null) {
            throw new IllegalArgumentException("writer is null");
        }
        this.writer = writer;
    }

    @Override
    public void onPacket(long tick, int packetId, String packetName, byte[] payload) {
        ensureOpen();
        PacketLifecycle.Kind kind = PacketLifecycle.classify(packetName);
        if (kind == PacketLifecycle.Kind.IGNORE) {
            packetsIgnored++;
            return;
        }
        int type;
        switch (kind) {
            case PRE_WORLD_HANDSHAKE:
                type = Crpl2Format.TYPE_CONFIG_EPOCH;
                break;
            case SNAPSHOT_LATEST:
            case SNAPSHOT_SEQUENCE:
                type = Crpl2Format.TYPE_SNAPSHOT;
                break;
            default:
                type = Crpl2Format.TYPE_TIMELINE;
                break;
        }
        write(type, new PacketRecord(tick, packetId, packetName, payload).encode());
        packetsRecorded++;
    }

    @Override
    public void onBlockChange(long tick, int x, int y, int z, int layer, int blockHash, int flags) {
        ensureOpen();
        ByteBuffer buffer = ByteBuffer.allocate(8 + 4 + 4 + 4 + 1 + 4 + 1)
                .order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(tick).putInt(x).putInt(y).putInt(z)
                .put((byte) layer).putInt(blockHash).put((byte) flags);
        write(Crpl2Format.TYPE_BLOCK_CHANGE, buffer.array());
        blockChanges++;
    }

    @Override
    public void onEnvironment(long tick, int worldTime, float rainLevel, float rainTarget,
            float lightningLevel, float lightningTarget) {
        ensureOpen();
        ByteBuffer buffer = ByteBuffer.allocate(8 + 4 + 4 * 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(tick).putInt(worldTime).putFloat(rainLevel).putFloat(rainTarget)
                .putFloat(lightningLevel).putFloat(lightningTarget);
        write(Crpl2Format.TYPE_ENVIRONMENT, buffer.array());
        environmentSamples++;
    }

    /** Writes the footer. Safe to call once; later calls do nothing. */
    public void finish() {
        if (finished) {
            return;
        }
        try {
            writer.finish();
        } catch (IOException e) {
            throw new CaptureException("could not finish the replay footer", e);
        }
        finished = true;
    }

    public long packetsRecorded() {
        return packetsRecorded;
    }

    public long packetsIgnored() {
        return packetsIgnored;
    }

    public long blockChanges() {
        return blockChanges;
    }

    public long environmentSamples() {
        return environmentSamples;
    }

    public boolean isFinished() {
        return finished;
    }

    private void write(int type, byte[] payload) {
        try {
            writer.writeSegment(type, payload);
        } catch (IOException e) {
            throw new CaptureException("could not write a replay segment", e);
        }
    }

    private void ensureOpen() {
        if (finished) {
            throw new IllegalStateException("recorder is finished");
        }
    }
}
