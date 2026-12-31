package org.chimeramc.client.core.replay.format;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

/**
 * The {@code .crpl2} container: a round trip preserves every byte, a corrupt segment is caught by
 * its CRC, and a cut-off file recovers everything before the cut. These run on the JVM because the
 * format is pure Java - the same code the app uses, with no native side.
 */
public class Crpl2CodecTest {

    private static final String BUILD = "1.26.60.28-arm64";
    private static final int HEADER_BYTES = 4 + 2 + 2 + 8 + 2 + BUILD.length() + 4;

    private static Crpl2Format.Header header() {
        return new Crpl2Format.Header(1_700_000_000_000L, BUILD, 0);
    }

    private static byte[] random(int size, long seed) {
        byte[] data = new byte[size];
        new Random(seed).nextBytes(data);
        return data;
    }

    private static byte[] build(Crpl2Format.Header header, int[] types, byte[][] payloads)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Crpl2Writer writer = Crpl2Writer.open(out, header)) {
            for (int i = 0; i < types.length; i++) {
                writer.writeSegment(types[i], payloads[i]);
            }
        }
        return out.toByteArray();
    }

    @Test
    public void roundTripPreservesHeaderSegmentsAndIndex() throws IOException {
        int[] types = {
                Crpl2Format.TYPE_TIMELINE, Crpl2Format.TYPE_SNAPSHOT,
                Crpl2Format.TYPE_CONFIG_EPOCH, Crpl2Format.TYPE_ENVIRONMENT,
                Crpl2Format.TYPE_CAMERA_TRACK, Crpl2Format.TYPE_BOOKMARK,
                Crpl2Format.TYPE_META
        };
        int[] sizes = {0, 1, 7, 1024, 65536, 3, 0};
        byte[][] payloads = new byte[types.length][];
        for (int i = 0; i < payloads.length; i++) {
            payloads[i] = random(sizes[i], 100 + i);
        }

        Crpl2Reader reader = Crpl2Reader.read(build(header(), types, payloads));

        assertTrue(reader.complete());
        assertFalse(reader.truncated());
        assertEquals(-1, reader.corruptIndex());
        assertEquals(header(), reader.header());
        assertEquals(types.length, reader.segments().size());
        assertEquals(types.length, reader.index().size());
        assertEquals(types.length, reader.declaredSegments());

        long previousOffset = -1L;
        for (int i = 0; i < types.length; i++) {
            assertEquals(types[i], reader.segments().get(i).type);
            assertArrayEquals(payloads[i], reader.segments().get(i).payload);
            assertEquals(sizes[i], reader.index().get(i).length);
            assertTrue(reader.index().get(i).offset > previousOffset);
            previousOffset = reader.index().get(i).offset;
        }
    }

    @Test
    public void emptyRecordingIsCompleteWithNoSegments() throws IOException {
        Crpl2Reader reader = Crpl2Reader.read(build(header(), new int[0], new byte[0][]));
        assertTrue(reader.complete());
        assertEquals(0, reader.segments().size());
        assertEquals(0L, reader.declaredSegments());
    }

    @Test
    public void corruptSegmentIsDetectedAndEarlierSegmentsRecover() throws IOException {
        int[] types = {
                Crpl2Format.TYPE_TIMELINE, Crpl2Format.TYPE_TIMELINE, Crpl2Format.TYPE_TIMELINE
        };
        byte[][] payloads = {random(10, 1), random(10, 2), random(10, 3)};
        byte[] data = build(header(), types, payloads);

        int secondSegmentPayload = HEADER_BYTES + (10 + 10) + 10;
        data[secondSegmentPayload] ^= 0xFF;

        Crpl2Reader reader = Crpl2Reader.read(data);

        assertFalse(reader.complete());
        assertEquals(1, reader.corruptIndex());
        assertEquals(1, reader.segments().size());
        assertArrayEquals(payloads[0], reader.segments().get(0).payload);
    }

    @Test
    public void truncatedRecordingRecoversCompletedSegments() throws IOException {
        int[] types = {1, 1, 1, 1};
        byte[][] payloads = {random(8, 4), random(8, 5), random(8, 6), random(8, 7)};
        byte[] data = build(header(), types, payloads);

        int recordBytes = 10 + 8;
        byte[] cut = Arrays.copyOf(data, HEADER_BYTES + recordBytes * 2 + 5);

        Crpl2Reader reader = Crpl2Reader.read(cut);

        assertTrue(reader.truncated());
        assertFalse(reader.complete());
        assertEquals(-1, reader.corruptIndex());
        assertEquals(2, reader.segments().size());
        assertArrayEquals(payloads[0], reader.segments().get(0).payload);
        assertArrayEquals(payloads[1], reader.segments().get(1).payload);
    }

    @Test
    public void fuzzRandomSegmentsRoundTrip() throws IOException {
        Random random = new Random(0xC0FFEEL);
        int count = 200;
        int[] types = new int[count];
        byte[][] payloads = new byte[count][];
        for (int i = 0; i < count; i++) {
            types[i] = 1 + random.nextInt(7);
            payloads[i] = new byte[random.nextInt(4097)];
            random.nextBytes(payloads[i]);
        }

        Crpl2Reader reader = Crpl2Reader.read(build(header(), types, payloads));

        assertTrue(reader.complete());
        assertEquals(count, reader.segments().size());
        for (int i = 0; i < count; i++) {
            assertEquals(types[i], reader.segments().get(i).type);
            assertArrayEquals(payloads[i], reader.segments().get(i).payload);
        }
    }

    @Test
    public void fileRoundTripMatchesStreamRoundTrip() throws IOException {
        int[] types = {Crpl2Format.TYPE_TIMELINE, Crpl2Format.TYPE_SNAPSHOT};
        byte[][] payloads = {random(32, 8), random(64, 9)};
        File file = File.createTempFile("crpl2-test", ".crpl2");
        try {
            try (Crpl2Writer writer = Crpl2Writer.open(file, header())) {
                writer.writeSegment(types[0], payloads[0]);
                writer.writeSegment(types[1], payloads[1]);
            }
            Crpl2Reader reader = Crpl2Reader.read(file);
            assertTrue(reader.complete());
            assertEquals(2, reader.segments().size());
            assertArrayEquals(payloads[1], reader.segments().get(1).payload);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Test
    public void rejectsBadMagic() throws IOException {
        byte[] data = build(header(), new int[] {Crpl2Format.TYPE_TIMELINE},
                new byte[][] {random(4, 10)});
        data[0] = 'X';
        try {
            Crpl2Reader.read(data);
            fail("a file with the wrong magic must be rejected");
        } catch (Crpl2Format.FormatException expected) {
            assertTrue(expected.getMessage().contains("magic"));
        }
    }

    @Test
    public void rejectsUnsupportedFormatVersion() throws IOException {
        byte[] data = build(header(), new int[] {Crpl2Format.TYPE_TIMELINE},
                new byte[][] {random(4, 11)});
        data[4] = 3;
        data[5] = 0;
        try {
            Crpl2Reader.read(data);
            fail("an unknown format version must be rejected");
        } catch (Crpl2Format.FormatException expected) {
            assertTrue(expected.getMessage().contains("version"));
        }
    }
}
