package org.chimeramc.client.core.replay.format;

import java.io.IOException;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * The versioned container for a recorded replay (a {@code .crpl2} file).
 *
 * <p>This is the pure-Java definition of the on-disk format: a fixed header that names the format,
 * the codec and the Bedrock build the recording came from, then a stream of typed segments, each
 * carrying its own length and CRC, then a footer index. The per-segment CRC is what lets a recording
 * that was cut off (a crash, a killed process) be recovered up to its last complete segment instead
 * of being lost.
 *
 * <p>The layout is little-endian. Every segment record starts with {@link #SEGMENT_TAG} and the
 * footer starts with {@link #FOOTER_TAG}, so a reader never has to guess where the segment stream
 * ends - an unambiguous tag byte is cheaper and safer than a length the file could lie about.
 */
public final class Crpl2Format {

    /** File magic. */
    public static final byte[] MAGIC = {'C', 'R', 'P', '2'};

    /** Container version this code understands. */
    public static final int FORMAT_VERSION = 2;

    /** Payload codec version. */
    public static final int CODEC_VERSION = 1;

    /** First byte of every segment record. */
    public static final byte SEGMENT_TAG = (byte) 0xA5;

    /** First byte of the footer index. */
    public static final byte FOOTER_TAG = (byte) 0x5A;

    public static final int TYPE_TIMELINE = 1;
    public static final int TYPE_SNAPSHOT = 2;
    public static final int TYPE_CONFIG_EPOCH = 3;
    public static final int TYPE_ENVIRONMENT = 4;
    public static final int TYPE_CAMERA_TRACK = 5;
    public static final int TYPE_BOOKMARK = 6;
    public static final int TYPE_META = 7;
    public static final int TYPE_BLOCK_CHANGE = 8;

    /** A segment may not exceed this, so a corrupt length cannot make the reader allocate. */
    public static final int MAX_SEGMENT_BYTES = 256 * 1024 * 1024;

    private Crpl2Format() {
    }

    /** A readable name for a segment type; unknown types keep their numeric id. */
    public static String typeName(int type) {
        switch (type) {
            case TYPE_TIMELINE: return "timeline";
            case TYPE_SNAPSHOT: return "snapshot";
            case TYPE_CONFIG_EPOCH: return "config-epoch";
            case TYPE_ENVIRONMENT: return "environment";
            case TYPE_CAMERA_TRACK: return "camera-track";
            case TYPE_BOOKMARK: return "bookmark";
            case TYPE_META: return "meta";
            case TYPE_BLOCK_CHANGE: return "block-change";
            default: return "type-" + type;
        }
    }

    public static int crc32(byte[] data, int offset, int length) {
        CRC32 crc = new CRC32();
        crc.update(data, offset, length);
        return (int) crc.getValue();
    }

    /** What the recording is and the build it came from. */
    public static final class Header {
        public final long startUnixMillis;
        public final String buildId;
        public final int flags;

        public Header(long startUnixMillis, String buildId, int flags) {
            this.startUnixMillis = startUnixMillis;
            this.buildId = buildId == null ? "" : buildId;
            this.flags = flags;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Header)) {
                return false;
            }
            Header h = (Header) o;
            return startUnixMillis == h.startUnixMillis && flags == h.flags
                    && buildId.equals(h.buildId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(startUnixMillis, buildId, flags);
        }

        @Override
        public String toString() {
            return "Header{start=" + startUnixMillis + ", build='" + buildId
                    + "', flags=" + flags + "}";
        }
    }

    /** One decoded segment. */
    public static final class Segment {
        public final int type;
        public final byte[] payload;

        public Segment(int type, byte[] payload) {
            this.type = type;
            this.payload = payload == null ? new byte[0] : payload;
        }
    }

    /** Where a segment lives in the file, for seeking without decoding its payload. */
    public static final class SegmentInfo {
        public final long offset;
        public final int type;
        public final int length;

        public SegmentInfo(long offset, int type, int length) {
            this.offset = offset;
            this.type = type;
            this.length = length;
        }
    }

    /** A format or IO error with a message a reader can show. */
    public static final class FormatException extends IOException {
        public FormatException(String message) {
            super(message);
        }
    }
}
