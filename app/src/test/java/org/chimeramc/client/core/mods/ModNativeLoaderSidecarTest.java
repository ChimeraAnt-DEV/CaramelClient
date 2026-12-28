package org.chimeramc.client.core.mods;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.Test;

/**
 * Pins the non-ELF {@code .so} sidecar skip (item G-adjacent: Frida gadget bundles ship
 * {@code .config.so} / {@code .script.so} text files named {@code .so} so Android admits them into
 * {@code lib/}; {@code System.load} on them previously aborted the whole mod before the entry
 * library ever loaded).
 *
 * <p>{@link ModNativeLoader#gatherSiblings} and {@link ModNativeLoader#describeDependencyRefusal}
 * are pure rules over real files, so the tests build real minimal ELF images (the same layout
 * {@code ElfLibraryReaderTest} uses) beside text sidecars and assert the split, the dependency
 * order, and the wrong-ABI rejection without a device.
 */
public class ModNativeLoaderSidecarTest {

    private static final long EHDR_SIZE = 64;
    private static final long PHDR_SIZE = 56;
    private static final int PHNUM = 2;

    /** A valid 64-bit little-endian ELF with one PT_LOAD and one PT_DYNAMIC (DT_NEEDED/DT_SONAME). */
    private static byte[] elf64(String soname, List<String> needed) {
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        int sonameOff = -1;
        List<Integer> neededOffs = new ArrayList<>();
        strings.write(0);
        if (soname != null) {
            sonameOff = strings.size();
            writeCStr(strings, soname);
        }
        for (String name : needed) {
            neededOffs.add(strings.size());
            writeCStr(strings, name);
        }
        byte[] dynstr = strings.toByteArray();

        int dynEntryCount = needed.size() + (soname == null ? 0 : 1) + 2;
        long dynSize = (long) dynEntryCount * 16;

        long dynstrOffset = EHDR_SIZE + PHDR_SIZE * PHNUM;
        long dynstrVaddr = dynstrOffset;
        long dynamicOffset = dynstrOffset + dynstr.length;
        long total = dynamicOffset + dynSize;

        ByteBuffer b = ByteBuffer.allocate((int) total).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0x7f).put((byte) 'E').put((byte) 'L').put((byte) 'F');
        b.put((byte) 2);   // ELFCLASS64
        b.put((byte) 1);   // ELFDATA2LSB
        b.put((byte) 1);   // EI_VERSION
        b.put(new byte[9]);
        b.putShort((short) 3);          // e_type ET_DYN
        b.putShort((short) 183);        // e_machine EM_AARCH64
        b.putInt(1);                    // e_version
        b.putLong(0);                   // e_entry
        b.putLong(0);                   // e_phoff (patched below)
        b.putLong(0);                   // e_shoff
        b.putInt(0);                    // e_flags
        b.putShort((short) EHDR_SIZE);  // e_ehsize
        b.putShort((short) PHDR_SIZE);  // e_phentsize
        b.putShort((short) PHNUM);      // e_phnum
        b.putShort((short) 0);          // e_shentsize
        b.putShort((short) 0);          // e_shnum
        b.putShort((short) 0);          // e_shstrndx
        putPhdr64(b, 1, 0, 0, total, total);       // PT_LOAD
        putPhdr64(b, 2, dynamicOffset, dynamicOffset, dynSize, dynSize); // PT_DYNAMIC

        b.position((int) dynstrOffset);
        b.put(dynstr);
        b.position((int) dynamicOffset);
        for (int off : neededOffs) putDyn64(b, 1, off);   // DT_NEEDED
        if (sonameOff >= 0) putDyn64(b, 14, sonameOff);   // DT_SONAME
        putDyn64(b, 5, dynstrVaddr);                      // DT_STRTAB
        putDyn64(b, 0, 0);                                // DT_NULL

        b.putLong(32, EHDR_SIZE); // e_phoff
        return b.array();
    }

    /** A valid 32-bit little-endian ELF header (enough for the ABI check to name it). */
    private static byte[] elf32Header() {
        ByteBuffer b = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0x7f).put((byte) 'E').put((byte) 'L').put((byte) 'F');
        b.put((byte) 1);   // ELFCLASS32
        b.put((byte) 1);   // ELFDATA2LSB
        b.put((byte) 1);   // EI_VERSION
        b.put(new byte[9]);
        b.putShort((short) 3);     // e_type ET_DYN
        b.putShort((short) 40);    // e_machine EM_ARM
        return b.array();
    }

    private static void putPhdr64(ByteBuffer b, int type, long offset, long vaddr, long filesz,
                                  long memsz) {
        b.putInt(type);
        b.putInt(4);
        b.putLong(offset);
        b.putLong(vaddr);
        b.putLong(vaddr);
        b.putLong(filesz);
        b.putLong(memsz);
        b.putLong(8);
    }

    private static void putDyn64(ByteBuffer b, long tag, long value) {
        b.putLong(tag);
        b.putLong(value);
    }

    private static void writeCStr(ByteArrayOutputStream out, String s) {
        for (int i = 0; i < s.length(); i++) out.write(s.charAt(i));
        out.write(0);
    }

    private static File write(File dir, String name, byte[] content) throws IOException {
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content);
        }
        return file;
    }

    /** A package: an entry that needs a helper that needs a second helper, plus two text sidecars. */
    private static File packageDir() throws IOException {
        File dir = Files.createTempDirectory("modpkg").toFile();
        write(dir, "libentry.so", elf64("libentry.so", Arrays.asList("libhelper.so")));
        write(dir, "libhelper.so", elf64("libhelper.so", Arrays.asList("libhelper2.so")));
        write(dir, "libhelper2.so", elf64("libhelper2.so", new ArrayList<>()));
        write(dir, "libgadget.config.so", "null".getBytes("UTF-8"));
        write(dir, "libgadget.script.so", "var x = 1;".getBytes("UTF-8"));
        return dir;
    }

    @Test
    public void nonElfSidecarsAreSkippedAndElfOrderIsPreserved() throws Exception {
        File root = packageDir();
        File entry = new File(root, "libentry.so");

        ModNativeLoader.PackageSiblings siblings = ModNativeLoader.gatherSiblings(root, entry);

        assertEquals("the two text sidecars are set aside",
                Arrays.asList("libgadget.config.so", "libgadget.script.so"),
                siblings.skippedSidecars);

        List<String> loadOrder = siblings.loadOrder.stream()
                .map(File::getName)
                .collect(Collectors.toList());
        assertEquals("only ELF siblings, dependencies first, never the entry",
                Arrays.asList("libhelper2.so", "libhelper.so"), loadOrder);
    }

    @Test
    public void aPackageOfOnlySidecarsHasNothingToLoadButSkipsThemCleanly() throws Exception {
        File root = Files.createTempDirectory("modsidecar").toFile();
        File entry = write(root, "libentry.so", "entry stub".getBytes("UTF-8"));
        write(root, "libgadget.config.so", "config".getBytes("UTF-8"));
        write(root, "libgadget.script.so", "script".getBytes("UTF-8"));

        ModNativeLoader.PackageSiblings siblings = ModNativeLoader.gatherSiblings(root, entry);

        assertTrue("no ELF sibling to load, so System.load is never reached",
                siblings.loadOrder.isEmpty());
        assertEquals(Arrays.asList("libgadget.config.so", "libgadget.script.so"),
                siblings.skippedSidecars);
    }

    @Test
    public void aWrongAbiElfSiblingIsStillRejected() throws Exception {
        File root = Files.createTempDirectory("modabi").toFile();
        File lib32 = write(root, "libwrongabi.so", elf32Header());
        File lib64 = write(root, "libok.so", elf64("libok.so", new ArrayList<>()));

        String refusal = ModNativeLoader.describeDependencyRefusal(lib32, true, root);
        assertNotNull("a 32-bit sibling is named and refused for a 64-bit process", refusal);
        assertTrue("the refusal identifies the actual bitness, " + refusal,
                refusal.contains("32-bit"));

        assertNull("a matching 64-bit sibling inside the allowed root is not refused",
                ModNativeLoader.describeDependencyRefusal(lib64, true, root));
    }

    @Test
    public void sidecarsAreStillCopiedIntoTheCache() throws Exception {
        File source = packageDir();
        File target = Files.createTempDirectory("modcache").toFile();

        ModNativeLoader.copyPackageDirectory(source, target);

        assertTrue("the gadget needs its config text file next to libgadget.so",
                new File(target, "libgadget.config.so").isFile());
        assertTrue("the gadget needs its script text file next to libgadget.so",
                new File(target, "libgadget.script.so").isFile());
        assertTrue(new File(target, "libentry.so").isFile());
        assertTrue(new File(target, "libhelper.so").isFile());
    }
}