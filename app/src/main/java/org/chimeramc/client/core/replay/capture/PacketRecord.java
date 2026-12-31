package org.chimeramc.client.core.replay.capture;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * One recorded packet: its tick, numeric id, stable name and body bytes.
 *
 * <p>The body is the packet's serialized bytes with no header - the id and name are stored beside it
 * so a player can rebuild the right packet class without guessing. This is the payload a
 * {@code .crpl2} segment carries; the segment's type is the {@link PacketLifecycle} decision.
 *
 * <p>Little-endian, so it matches the container and the native recorder:
 * {@code tick u64 | id u32 | nameLen u16 | name | payloadLen u32 | payload}.
 */
public final class PacketRecord {

    public final long tick;
    public final int packetId;
    public final String name;
    public final byte[] payload;

    public PacketRecord(long tick, int packetId, String name, byte[] payload) {
        this.tick = tick;
        this.packetId = packetId;
        this.name = name == null ? "" : name;
        this.payload = payload == null ? new byte[0] : payload;
    }

    public byte[] encode() {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(
                8 + 4 + 2 + nameBytes.length + 4 + payload.length);
        writeU64(out, tick);
        writeU32(out, packetId);
        writeU16(out, nameBytes.length);
        out.write(nameBytes, 0, nameBytes.length);
        writeU32(out, payload.length);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    public static PacketRecord decode(byte[] bytes) {
        if (bytes == null || bytes.length < 8 + 4 + 2 + 4) {
            throw new IllegalArgumentException("packet record is too short");
        }
        int[] cursor = {0};
        long tick = readU64(bytes, cursor);
        int id = readU32(bytes, cursor);
        int nameLength = readU16(bytes, cursor);
        if (nameLength > bytes.length - cursor[0]) {
            throw new IllegalArgumentException("packet record name runs past its bytes");
        }
        String name = new String(bytes, cursor[0], nameLength, StandardCharsets.UTF_8);
        cursor[0] += nameLength;
        int payloadLength = readU32(bytes, cursor);
        if (payloadLength < 0 || payloadLength > bytes.length - cursor[0]) {
            throw new IllegalArgumentException("packet record payload runs past its bytes");
        }
        byte[] payload = new byte[payloadLength];
        System.arraycopy(bytes, cursor[0], payload, 0, payloadLength);
        return new PacketRecord(tick, id, name, payload);
    }

    private static void writeU16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void writeU32(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private static void writeU64(ByteArrayOutputStream out, long value) {
        for (int i = 0; i < 8; i++) {
            out.write((int) ((value >>> (8 * i)) & 0xFF));
        }
    }

    private static int readU16(byte[] b, int[] cursor) {
        int v = (b[cursor[0]] & 0xFF) | ((b[cursor[0] + 1] & 0xFF) << 8);
        cursor[0] += 2;
        return v;
    }

    private static int readU32(byte[] b, int[] cursor) {
        int v = (b[cursor[0]] & 0xFF)
                | ((b[cursor[0] + 1] & 0xFF) << 8)
                | ((b[cursor[0] + 2] & 0xFF) << 16)
                | ((b[cursor[0] + 3] & 0xFF) << 24);
        cursor[0] += 4;
        return v;
    }

    private static long readU64(byte[] b, int[] cursor) {
        long v = 0L;
        for (int i = 0; i < 8; i++) {
            v |= (long) (b[cursor[0] + i] & 0xFF) << (8 * i);
        }
        cursor[0] += 8;
        return v;
    }
}
