package org.chimeramc.client.core.replay.capture;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.List;

import org.chimeramc.client.core.replay.format.Crpl2Format;
import org.chimeramc.client.core.replay.format.Crpl2Reader;
import org.chimeramc.client.core.replay.format.Crpl2Writer;
import org.junit.Test;

/**
 * The capture recorder: a mixed feed becomes typed segments, the noise is dropped, the counters agree
 * with what was written, and a finished recording reads back through the container.
 */
public class Crpl2PacketRecorderTest {

    private static Crpl2Format.Header header() {
        return new Crpl2Format.Header(1_700_000_000_000L, "1.26.60.28-arm64", 0);
    }

    @Test
    public void recordsAndClassifiesSegments() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Crpl2Writer writer = Crpl2Writer.open(out, header());
        Crpl2PacketRecorder recorder = new Crpl2PacketRecorder(writer);

        recorder.onPacket(10L, 1, "StartGame", new byte[] {1, 2});
        recorder.onPacket(11L, 2, "BiomeDefinitionList", new byte[] {3});
        recorder.onPacket(12L, 3, "PlayerAuthInput", new byte[] {4, 5, 6});
        recorder.onPacket(13L, 4, "MovePlayer", new byte[] {9});
        recorder.onBlockChange(14L, 1, 2, 3, 0, 42, 1);
        recorder.onEnvironment(15L, 6000, 0f, 1f, 0f, 0f);
        recorder.finish();

        Crpl2Reader reader = Crpl2Reader.read(out.toByteArray());
        assertTrue(reader.complete());

        List<Crpl2Format.Segment> segments = reader.segments();
        assertEquals(5, segments.size());
        assertEquals(Crpl2Format.TYPE_CONFIG_EPOCH, segments.get(0).type);
        assertEquals(Crpl2Format.TYPE_SNAPSHOT, segments.get(1).type);
        assertEquals(Crpl2Format.TYPE_TIMELINE, segments.get(2).type);
        assertEquals(Crpl2Format.TYPE_BLOCK_CHANGE, segments.get(3).type);
        assertEquals(Crpl2Format.TYPE_ENVIRONMENT, segments.get(4).type);

        assertEquals(3L, recorder.packetsRecorded());
        assertEquals(1L, recorder.packetsIgnored());
        assertEquals(1L, recorder.blockChanges());
        assertEquals(1L, recorder.environmentSamples());

        PacketRecord first = PacketRecord.decode(segments.get(0).payload);
        assertEquals(10L, first.tick);
        assertEquals(1, first.packetId);
        assertEquals("StartGame", first.name);
        assertArrayEquals(new byte[] {1, 2}, first.payload);
    }

    @Test
    public void writeAfterFinishIsRejected() throws Exception {
        Crpl2Writer writer = Crpl2Writer.open(new ByteArrayOutputStream(), header());
        Crpl2PacketRecorder recorder = new Crpl2PacketRecorder(writer);
        recorder.finish();
        try {
            recorder.onPacket(1L, 1, "StartGame", new byte[] {1});
            fail("a finished recorder must refuse more packets");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test
    public void disabledCaptureIsNullNotASilentWriter() throws Exception {
        assertNull(Crpl2Capture.start(false, new File("unused.crpl2"), header()));
    }

    @Test
    public void enabledCaptureWritesACompleteFile() throws Exception {
        File file = File.createTempFile("crpl2-capture", ".crpl2");
        try {
            try (Crpl2Capture capture = Crpl2Capture.start(true, file, header())) {
                capture.sink().onPacket(1L, 7, "StartGame", new byte[] {1});
            }
            Crpl2Reader reader = Crpl2Reader.read(file);
            assertTrue(reader.complete());
            assertEquals(1, reader.segments().size());
            assertEquals(Crpl2Format.TYPE_CONFIG_EPOCH, reader.segments().get(0).type);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
