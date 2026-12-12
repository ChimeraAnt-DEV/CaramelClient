package org.chimeramc.client.core.minecraft;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The extraction estimate counts the native libraries, not the package.
 *
 * <p>A Bedrock package carries assets, dex and every ABI; charging the whole file for one ABI's
 * {@code lib/} entries refused imports on a device with room to spare.
 */
public class NativeLibrarySpaceTest {

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void onlyTheChosenAbiCounts() throws Exception {
        File apk = folder.newFile("minecraft.apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            writeEntry(zip, "lib/arm64-v8a/libminecraftpe.so", 4000);
            writeEntry(zip, "lib/x86_64/libminecraftpe.so", 9000);
            writeEntry(zip, "assets/big.pak", 300000);
            writeEntry(zip, "classes.dex", 20000);
        }
        assertEquals(4000 + ExtractionSpaceBudget.HEADROOM_BYTES,
                NativeLibrarySpace.neededBytes(Collections.singletonList(apk), "arm64-v8a"));
        assertEquals(9000 + ExtractionSpaceBudget.HEADROOM_BYTES,
                NativeLibrarySpace.neededBytes(Collections.singletonList(apk), "x86_64"));
    }

    @Test
    public void anUnreadablePackageContributesOnlyHeadroom() throws Exception {
        File missing = new File(folder.getRoot(), "not-there.apk");
        assertEquals(ExtractionSpaceBudget.HEADROOM_BYTES,
                NativeLibrarySpace.neededBytes(Collections.singletonList(missing), "arm64-v8a"));
    }

    private static void writeEntry(ZipOutputStream zip, String name, int bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(new byte[bytes]);
        zip.closeEntry();
    }
}
