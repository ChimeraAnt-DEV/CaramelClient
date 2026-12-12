package org.chimeramc.client.core.minecraft;

import java.io.File;
import java.io.IOException;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.chimeramc.client.util.AppLog;

/**
 * The bytes an extraction of one ABI's native libraries will write.
 *
 * <p>The old check used the whole APK's size as the estimate, but extraction writes only the
 * {@code lib/<abi>/*.so} entries, uncompressed. A Bedrock package carries assets, dex, resources
 * and every ABI, so the whole-APK figure could be several times the real requirement and refused a
 * launch on a device that had plenty of room. Reading the zip central directory gives the exact
 * uncompressed size without decompressing anything.
 */
public final class NativeLibrarySpace {

    private static final String TAG = "NativeLibrarySpace";

    private NativeLibrarySpace() {
    }

    /**
     * The free space an extraction of {@code abi} from these packages needs, including headroom.
     *
     * <p>A missing or unreadable package contributes nothing rather than failing the check: the
     * extraction's own error reporting is the authority when a file cannot be read.
     */
    public static long neededBytes(List<File> apks, String abi) {
        long total = ExtractionSpaceBudget.HEADROOM_BYTES;
        if (apks == null || abi == null || abi.isEmpty()) return total;
        String prefix = "lib/" + abi + "/";
        for (File apk : apks) {
            if (apk == null || !apk.isFile()) continue;
            try (ZipFile zip = new ZipFile(apk)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if (!name.startsWith(prefix) || !name.endsWith(".so")) continue;
                    long size = entry.getSize();
                    if (size > 0L) total += size;
                }
            } catch (IOException t) {
                // The extraction path reports the real failure; a bad package must not block on
                // an estimate.
                AppLog.warnOnce(TAG, "estimate-native-bytes",
                        "Could not read the native library sizes from the package", t);
            }
        }
        return total;
    }
}
