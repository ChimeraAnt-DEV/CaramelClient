package org.chimeramc.client.core.replay.format;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reads a {@code .crpl2} replay, recovering every complete segment even when the file was cut off.
 *
 * <p>The reader validates the header strictly (bad magic or an unsupported format version is an
 * error, not a guess) and then walks the segment stream. A segment whose CRC does not match, or a
 * stream that ends mid-segment, stops the walk but keeps every segment before it - so a crash during
 * recording costs at most the last segment, never the whole clip. {@link #complete()} reports
 * whether the footer index was reached; {@link #corruptIndex()} names the first bad segment.
 */
public final class Crpl2Reader {

    private static final int FIXED_HEADER = 4 + 2 + 2 + 8 + 2 + 4;

    private final Crpl2Format.Header header;
    private final List<Crpl2Format.Segment> segments;
    private final List<Crpl2Format.SegmentInfo> index;
    private final boolean complete;
    private final boolean truncated;
    private final int corruptIndex;
    private final long declaredSegments;

    private Crpl2Reader(Crpl2Format.Header header, List<Crpl2Format.Segment> segments,
            List<Crpl2Format.SegmentInfo> index, boolean complete, boolean truncated,
            int corruptIndex, long declaredSegments) {
        this.header = header;
        this.segments = Collections.unmodifiableList(segments);
        this.index = Collections.unmodifiableList(index);
        this.complete = complete;
        this.truncated = truncated;
        this.corruptIndex = corruptIndex;
        this.declaredSegments = declaredSegments;
    }

    public static Crpl2Reader read(byte[] data) throws IOException {
        return read(new ByteArrayInputStream(data));
    }

    public static Crpl2Reader read(File file) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            return read(in);
        }
    }

    public static Crpl2Reader read(InputStream in) throws IOException {
        byte[] magic = new byte[4];
        if (!readFully(in, magic, 0, 4)) {
            throw new Crpl2Format.FormatException("file is shorter than the magic");
        }
        for (int i = 0; i < magic.length; i++) {
            if (magic[i] != Crpl2Format.MAGIC[i]) {
                throw new Crpl2Format.FormatException("not a crpl2 file (bad magic)");
            }
        }
        int formatVersion = readU16(in);
        if (formatVersion != Crpl2Format.FORMAT_VERSION) {
            throw new Crpl2Format.FormatException(
                    "unsupported crpl2 format version " + formatVersion);
        }
        readU16(in); // codec version: recorded for the payload layer, not validated here
        long startUnixMillis = readU64(in);
        int buildIdLength = readU16(in);
        byte[] buildIdBytes = new byte[buildIdLength];
        if (!readFully(in, buildIdBytes, 0, buildIdLength)) {
            throw new Crpl2Format.FormatException("truncated header build id");
        }
        String buildId = new String(buildIdBytes, StandardCharsets.UTF_8);
        int flags = readU32(in);

        Crpl2Format.Header header = new Crpl2Format.Header(startUnixMillis, buildId, flags);

        List<Crpl2Format.Segment> segments = new ArrayList<>();
        List<Crpl2Format.SegmentInfo> index = new ArrayList<>();
        boolean complete = false;
        boolean truncated = false;
        int corruptIndex = -1;
        long declaredSegments = 0L;
        long position = FIXED_HEADER + buildIdLength;

        while (true) {
            long segmentStart = position;
            int tag = in.read();
            if (tag < 0) {
                truncated = true;
                break;
            }
            if (tag == (Crpl2Format.FOOTER_TAG & 0xFF)) {
                byte[] footer = new byte[11];
                if (!readFully(in, footer, 0, 11)) {
                    truncated = true;
                    break;
                }
                if (footer[0] != 'I' || footer[1] != 'D' || footer[2] != 'X') {
                    corruptIndex = segments.size();
                    break;
                }
                int count = getU32(footer, 3);
                int wantCrc = getU32(footer, 7);
                if (wantCrc != Crpl2Format.crc32(footer, 0, 7)) {
                    corruptIndex = segments.size();
                    break;
                }
                declaredSegments = count & 0xFFFFFFFFL;
                if (declaredSegments != segments.size()) {
                    corruptIndex = segments.size();
                    break;
                }
                complete = true;
                break;
            }
            if (tag != (Crpl2Format.SEGMENT_TAG & 0xFF)) {
                corruptIndex = segments.size();
                break;
            }
            int type = in.read();
            if (type < 0) {
                truncated = true;
                break;
            }
            byte[] head = new byte[8];
            if (!readFully(in, head, 0, 8)) {
                truncated = true;
                break;
            }
            int length = getU32(head, 0);
            int wantCrc = getU32(head, 4);
            if (length < 0 || length > Crpl2Format.MAX_SEGMENT_BYTES) {
                corruptIndex = segments.size();
                break;
            }
            byte[] payload = new byte[length];
            if (!readFully(in, payload, 0, length)) {
                truncated = true;
                break;
            }
            if (Crpl2Format.crc32(payload, 0, length) != wantCrc) {
                corruptIndex = segments.size();
                break;
            }
            segments.add(new Crpl2Format.Segment(type, payload));
            index.add(new Crpl2Format.SegmentInfo(segmentStart, type, length));
            position = segmentStart + 1 + 1 + 8 + length;
        }

        return new Crpl2Reader(header, segments, index, complete, truncated, corruptIndex,
                declaredSegments);
    }

    public Crpl2Format.Header header() {
        return header;
    }

    public List<Crpl2Format.Segment> segments() {
        return segments;
    }

    public List<Crpl2Format.SegmentInfo> index() {
        return index;
    }

    /** True when the footer index was reached and validated. */
    public boolean complete() {
        return complete;
    }

    /** True when the file ended before the footer (a cut-off recording). */
    public boolean truncated() {
        return truncated;
    }

    /** The first segment that failed its CRC or the stream structure, or -1 when none did. */
    public int corruptIndex() {
        return corruptIndex;
    }

    /** The segment count the footer declared (0 when the file was not complete). */
    public long declaredSegments() {
        return declaredSegments;
    }

    private static boolean readFully(InputStream in, byte[] target, int offset, int length)
            throws IOException {
        int read = 0;
        while (read < length) {
            int n = in.read(target, offset + read, length - read);
            if (n < 0) {
                return false;
            }
            read += n;
        }
        return true;
    }

    private static int readU16(InputStream in) throws IOException {
        byte[] b = new byte[2];
        if (!readFully(in, b, 0, 2)) {
            throw new Crpl2Format.FormatException("truncated header");
        }
        return (b[0] & 0xFF) | ((b[1] & 0xFF) << 8);
    }

    private static int readU32(InputStream in) throws IOException {
        byte[] b = new byte[4];
        if (!readFully(in, b, 0, 4)) {
            throw new Crpl2Format.FormatException("truncated header");
        }
        return getU32(b, 0);
    }

    private static long readU64(InputStream in) throws IOException {
        byte[] b = new byte[8];
        if (!readFully(in, b, 0, 8)) {
            throw new Crpl2Format.FormatException("truncated header");
        }
        long value = 0L;
        for (int i = 0; i < 8; i++) {
            value |= (long) (b[i] & 0xFF) << (8 * i);
        }
        return value;
    }

    private static int getU32(byte[] b, int offset) {
        return (b[offset] & 0xFF)
                | ((b[offset + 1] & 0xFF) << 8)
                | ((b[offset + 2] & 0xFF) << 16)
                | ((b[offset + 3] & 0xFF) << 24);
    }
}
