package org.chimeramc.client.core.replay;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Reads the header of a recorded packet replay (a `.crpl` file) without loading its packets.
 *
 * <p>The container is written by the native recorder, so this is a second implementation of the same
 * format rather than a call into it. That is deliberate: the launcher lists recordings on the main
 * thread, and a listing that has to reach the native side for every file is a listing that can
 * deadlock behind the recorder. The format is small and fixed, and the reader refuses anything it
 * does not fully understand instead of guessing.
 *
 * <p>Layout, little-endian: magic `CRPL`, u16 version, u16 reserved, u64 start millis, u64 record
 * count, u64 tick count, then two length-prefixed UTF-8 strings (world name, level id).
 */
public final class PacketReplayFile {

    /** Ticks per second the recorder stamps records with. */
    public static final int TICKS_PER_SECOND = 20;

    /** The only container version this reader understands. */
    public static final int VERSION = 1;

    private static final byte[] MAGIC = {'C', 'R', 'P', 'L'};
    private static final int FIXED_HEADER = 4 + 2 + 2 + 8 + 8 + 8;

    private PacketReplayFile() {
    }

    /** What the list shows. */
    public static final class Summary {
        public final long recordCount;
        public final long tickCount;
        public final long startUnixMillis;
        public final String worldName;
        public final String levelId;
        public final long fileBytes;

        Summary(long recordCount, long tickCount, long startUnixMillis, String worldName,
                String levelId, long fileBytes) {
            this.recordCount = recordCount;
            this.tickCount = tickCount;
            this.startUnixMillis = startUnixMillis;
            this.worldName = worldName;
            this.levelId = levelId;
            this.fileBytes = fileBytes;
        }

        /** How long the recording runs, from its tick span. */
        public long durationMillis() {
            return tickCount * 1000L / TICKS_PER_SECOND;
        }
    }

    /**
     * Reads the header of @p file.
     *
     * @throws IOException when the file is not a replay this build understands, with a message that
     *     names what is wrong rather than "invalid file".
     */
    public static Summary readHeader(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] fixed = readFully(in, FIXED_HEADER);
            final ByteBuffer buffer = ByteBuffer.wrap(fixed).order(ByteOrder.LITTLE_ENDIAN);
            for (byte expected : MAGIC) {
                if (buffer.get() != expected) {
                    throw new IOException("not a replay file (bad magic)");
                }
            }
            final int version = Short.toUnsignedInt(buffer.getShort());
            buffer.getShort(); // reserved
            if (version != VERSION) {
                throw new IOException("unsupported replay version " + version);
            }
            final long startMillis = buffer.getLong();
            final long recordCount = buffer.getLong();
            final long tickCount = buffer.getLong();
            if (recordCount < 0 || tickCount < 0) {
                throw new IOException("replay header declares a negative count");
            }
            final String worldName = readString(in);
            final String levelId = readString(in);
            return new Summary(recordCount, tickCount, startMillis, worldName, levelId, file.length());
        }
    }

    private static String readString(InputStream in) throws IOException {
        final byte[] lengthBytes = readFully(in, 4);
        final long length = Integer.toUnsignedLong(
                ByteBuffer.wrap(lengthBytes).order(ByteOrder.LITTLE_ENDIAN).getInt());
        if (length > 4096) {
            throw new IOException("replay header string is implausibly long (" + length + " bytes)");
        }
        return new String(readFully(in, (int) length), StandardCharsets.UTF_8);
    }

    private static byte[] readFully(InputStream in, int count) throws IOException {
        final byte[] out = new byte[count];
        int read = 0;
        while (read < count) {
            final int step = in.read(out, read, count - read);
            if (step < 0) {
                throw new IOException("replay header is truncated");
            }
            read += step;
        }
        return out;
    }
}
