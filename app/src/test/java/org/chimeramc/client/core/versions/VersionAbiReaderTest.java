package org.chimeramc.client.core.versions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Pins the ELF header reading behind {@link VersionAbiReader}, which labels an installed version
 * with the ABI its own {@code libminecraftpe.so} declares.
 *
 * <p>The tests write real ELF headers rather than mocking the reader: the class exists to parse the
 * actual bytes, so a header with the real field offsets is what proves the mapping. A wrong answer
 * here is not cosmetic — the label feeds the launch preflight, which refuses to launch a version
 * whose ABI it believes the process cannot load.
 */
public class VersionAbiReaderTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static final int EM_386 = 3;
    private static final int EM_ARM = 40;
    private static final int EM_X86_64 = 62;
    private static final int EM_AARCH64 = 183;

    /** An ELF header, truncated at {@code length} bytes. */
    private static File elf(TemporaryFolder folder, int elfClass, int machine, int length)
            throws IOException {
        byte[] header = new byte[20];
        header[0] = 0x7F;
        header[1] = 'E';
        header[2] = 'L';
        header[3] = 'F';
        header[4] = (byte) elfClass;
        header[18] = (byte) (machine & 0xFF);
        header[19] = (byte) ((machine >> 8) & 0xFF);
        File file = folder.newFile();
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(header, 0, Math.min(length, header.length));
        }
        return file;
    }

    @Test
    public void thirtyTwoBitArmIsArmeabiV7a() throws IOException {
        assertEquals("armeabi-v7a", VersionAbiReader.detectElfAbi(elf(folder, 1, EM_ARM, 20)));
    }

    @Test
    public void thirtyTwoBitX86IsX86() throws IOException {
        assertEquals("x86", VersionAbiReader.detectElfAbi(elf(folder, 1, EM_386, 20)));
    }

    @Test
    public void sixtyFourBitArmIsArm64V8a() throws IOException {
        assertEquals("arm64-v8a", VersionAbiReader.detectElfAbi(elf(folder, 2, EM_AARCH64, 20)));
    }

    @Test
    public void sixtyFourBitX86IsX8664() throws IOException {
        assertEquals("x86_64", VersionAbiReader.detectElfAbi(elf(folder, 2, EM_X86_64, 20)));
    }

    @Test
    public void aHeaderTooShortForTheMachineFieldStillYieldsTheClass() throws IOException {
        // Five bytes carry the magic and EI_CLASS; the machine field needs twenty. The class is
        // enough for a usable answer, and "unknown" would mislabel a version that can run.
        assertEquals("armeabi-v7a", VersionAbiReader.detectElfAbi(elf(folder, 1, 0, 5)));
        assertEquals("arm64-v8a", VersionAbiReader.detectElfAbi(elf(folder, 2, 0, 5)));
    }

    @Test
    public void aFileThatIsNotAnElfHasNoAnswer() throws IOException {
        File notElf = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(notElf)) {
            out.write("MZ, a DOS executable, not an ELF".getBytes(StandardCharsets.US_ASCII));
        }
        assertNull(VersionAbiReader.detectElfAbi(notElf));
    }

    @Test
    public void aFileShorterThanTheMagicHasNoAnswer() throws IOException {
        File stub = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(stub)) {
            out.write(new byte[] {0x7F, 'E', 'L'});
        }
        assertNull(VersionAbiReader.detectElfAbi(stub));
    }

    @Test
    public void aMissingFileHasNoAnswer() {
        assertNull(VersionAbiReader.detectElfAbi(new File(folder.getRoot(), "absent.so")));
    }
}
