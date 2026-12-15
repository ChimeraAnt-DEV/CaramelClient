package org.chimeramc.client.core.replay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * The Java header reader against files built by the same layout the native writer uses.
 *
 * <p>The bytes here are constructed, not produced by the recorder: the point is to pin the layout
 * the two implementations share, so a change to one that forgets the other fails here instead of on
 * a phone with a list of zero recordings.
 */
public class PacketReplayFileTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File write(String world, String levelId, long records, long ticks) throws IOException {
        final ByteBuffer buffer = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(new byte[] {'C', 'R', 'P', 'L'});
        buffer.putShort((short) PacketReplayFile.VERSION);
        buffer.putShort((short) 0);
        buffer.putLong(1_700_000_000_000L);
        buffer.putLong(records);
        buffer.putLong(ticks);
        for (String field : new String[] {world, levelId}) {
            final byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            buffer.putInt(bytes.length);
            buffer.put(bytes);
        }
        final byte[] header = new byte[buffer.position()];
        buffer.flip();
        buffer.get(header);

        final File file = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(header);
            out.write(new byte[16]); // stand-in for records and the footer
        }
        return file;
    }

    @Test
    public void readsTheHeaderOfARecording() throws IOException {
        final File file = write("Survival", "level-42", 1200, 600);

        final PacketReplayFile.Summary summary = PacketReplayFile.readHeader(file);

        assertEquals(1200, summary.recordCount);
        assertEquals(600, summary.tickCount);
        assertEquals(1_700_000_000_000L, summary.startUnixMillis);
        assertEquals("Survival", summary.worldName);
        assertEquals("level-42", summary.levelId);
        assertEquals(file.length(), summary.fileBytes);
        assertEquals("600 ticks is thirty seconds", 30_000L, summary.durationMillis());
    }

    @Test
    public void anEmptyWorldNameStillReads() throws IOException {
        final PacketReplayFile.Summary summary = write("", "", 0, 0) == null ? null : null;
        final File file = write("", "", 0, 0);
        final PacketReplayFile.Summary read = PacketReplayFile.readHeader(file);
        assertEquals("", read.worldName);
        assertEquals(0, read.durationMillis());
    }

    @Test
    public void aForeignFileIsRefusedWithAReason() throws IOException {
        final File file = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[64]);
        }
        try {
            PacketReplayFile.readHeader(file);
            fail("a file without the magic must be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("magic"));
        }
    }

    @Test
    public void aTruncatedFileIsRefusedWithAReason() throws IOException {
        final File file = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[] {'C', 'R', 'P', 'L', 1, 0, 0, 0});
        }
        try {
            PacketReplayFile.readHeader(file);
            fail("a header cut short must be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("truncated"));
        }
    }

    @Test
    public void anUnknownVersionIsNamed() throws IOException {
        final File file = folder.newFile();
        final ByteBuffer buffer = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(new byte[] {'C', 'R', 'P', 'L'});
        buffer.putShort((short) 9);
        buffer.putShort((short) 0);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(buffer.array());
        }
        try {
            PacketReplayFile.readHeader(file);
            fail("an unknown version must be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("version 9"));
        }
    }
}
