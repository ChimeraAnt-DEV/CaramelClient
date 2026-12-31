package org.chimeramc.client.core.replay.format;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Writes a {@code .crpl2} replay: header, then typed segments, then the footer index.
 *
 * <p>The footer is written only on {@link #finish()}. A recording that is killed before that keeps
 * every complete segment, because each segment carries its own CRC - which is exactly what
 * {@link Crpl2Reader} recovers.
 */
public final class Crpl2Writer implements Closeable {

    private final OutputStream out;
    private int segmentCount;
    private boolean finished;
    private boolean closed;

    private Crpl2Writer(OutputStream out, Crpl2Format.Header header) throws IOException {
        this.out = out;
        writeHeader(header);
    }

    public static Crpl2Writer open(File file, Crpl2Format.Header header) throws IOException {
        return new Crpl2Writer(new BufferedOutputStream(new FileOutputStream(file)), header);
    }

    public static Crpl2Writer open(OutputStream out, Crpl2Format.Header header) throws IOException {
        return new Crpl2Writer(new BufferedOutputStream(out), header);
    }

    private void writeHeader(Crpl2Format.Header header) throws IOException {
        out.write(Crpl2Format.MAGIC);
        writeU16(Crpl2Format.FORMAT_VERSION);
        writeU16(Crpl2Format.CODEC_VERSION);
        writeU64(header.startUnixMillis);
        byte[] buildId = header.buildId.getBytes(StandardCharsets.UTF_8);
        if (buildId.length > 0xFFFF) {
            throw new Crpl2Format.FormatException("build id too long: " + buildId.length);
        }
        writeU16(buildId.length);
        out.write(buildId);
        writeU32(header.flags);
    }

    /**
     * Appends one typed segment. The payload is copied to the stream immediately, so the caller may
     * reuse its buffer; the CRC is computed over exactly the bytes written.
     */
    public void writeSegment(int type, byte[] payload) throws IOException {
        if (closed) {
            throw new IOException("writer is closed");
        }
        if (finished) {
            throw new IOException("writer is finished");
        }
        if (type < 0 || type > 0xFF) {
            throw new IllegalArgumentException("segment type out of range: " + type);
        }
        byte[] body = payload == null ? new byte[0] : payload;
        if (body.length > Crpl2Format.MAX_SEGMENT_BYTES) {
            throw new Crpl2Format.FormatException("segment too large: " + body.length);
        }
        out.write(Crpl2Format.SEGMENT_TAG);
        out.write(type & 0xFF);
        writeU32(body.length);
        writeU32(Crpl2Format.crc32(body, 0, body.length));
        out.write(body);
        segmentCount++;
    }

    public int segmentCount() {
        return segmentCount;
    }

    /** Writes the footer index. Safe to call more than once; only the first call writes it. */
    public void finish() throws IOException {
        if (closed || finished) {
            return;
        }
        byte[] footer = new byte[4 + 4 + 4];
        footer[0] = Crpl2Format.FOOTER_TAG;
        footer[1] = 'I';
        footer[2] = 'D';
        footer[3] = 'X';
        putU32(footer, 4, segmentCount);
        putU32(footer, 8, Crpl2Format.crc32(footer, 1, 7));
        out.write(footer);
        out.flush();
        finished = true;
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            finish();
        } finally {
            closed = true;
            out.close();
        }
    }

    private void writeU16(int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private void writeU32(int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    private void writeU64(long value) throws IOException {
        for (int i = 0; i < 8; i++) {
            out.write((int) ((value >>> (8 * i)) & 0xFF));
        }
    }

    private static void putU32(byte[] target, int offset, int value) {
        target[offset] = (byte) (value & 0xFF);
        target[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        target[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        target[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }
}
