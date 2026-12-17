package org.chimeramc.client.core.versions;

import android.os.Build;

import org.chimeramc.client.core.minecraft.AbiBitness;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Which ABI an installed version actually ships, read from the version's own files.
 *
 * <p>Split out of {@code VersionManager}, which had grown past the file-size budget. The rules here
 * are about the installed files, not about the manager's state, so they are static.
 *
 * <p>The extraction folder is the last resort on purpose: it holds only the one ABI that was
 * extracted last, so trusting it alone mislabels a dual-ABI version as 32-bit forever after a single
 * 32-bit extraction, and the preflight then refuses to launch a version that could have run.
 */
final class VersionAbiReader {

    private VersionAbiReader() {
    }

    static String forVersion(GameVersion version, String nativeLibDir, File libDir) {
        if (version != null && !version.isInstalled) {
            // Read the version's own APK(s) first. The extraction folder below only ever
            // holds the one ABI that was extracted last, so using it alone mislabels a
            // dual-ABI version as 32-bit forever after a single 32-bit extraction, and the
            // preflight then refuses to launch a version that could have run.
            String fromApk = fromVersionApks(version);
            if (fromApk != null) return fromApk;

            File flatSo = new File(libDir, "libminecraftpe.so");
            if (flatSo.exists()) {
                String elfAbi = detectElfAbi(flatSo);
                if (elfAbi != null) return elfAbi;
                return "unknown";
            }
            String[] abiDirs = {"arm64", "arm", "x86_64", "x86"};
            for (String abiDir : abiDirs) {
                File soFile = new File(libDir, abiDir + "/libminecraftpe.so");
                if (soFile.exists()) {
                    String elfAbi = detectElfAbi(soFile);
                    if (elfAbi != null) return elfAbi;
                    return switch (abiDir) {
                        case "arm64" -> "arm64-v8a";
                        case "arm" -> "armeabi-v7a";
                        default -> abiDir;
                    };
                }
            }
            return "unknown";
        }
        if (nativeLibDir == null) return "unknown";
        if (nativeLibDir.contains("arm64")) return "arm64-v8a";
        if (nativeLibDir.contains("armeabi")) return "armeabi-v7a";
        if (nativeLibDir.contains("x86_64")) return "x86_64";
        if (nativeLibDir.contains("x86")) return "x86";
        return "unknown";
    }

    /**
     * The ABI to label this version with, read from the native libraries its APK(s) ship.
     *
     * Where a version ships more than one ABI, the one matching the running process is
     * reported, because that is the one a launch would actually extract and load.
     *
     * Returns null when no APK could be read, so callers can fall back to the extraction
     * folder rather than treating an unreadable archive as "no ABI".
     */
    private static String fromVersionApks(GameVersion version) {
        if (version == null || version.versionDir == null) return null;
        List<File> apks = new ArrayList<>();
        File base = new File(version.versionDir, "base.apk.chimera");
        if (base.isFile()) apks.add(base);
        File splits = new File(version.versionDir, "splits");
        File[] splitFiles = splits.listFiles();
        if (splitFiles != null) {
            for (File f : splitFiles) {
                if (f.isFile() && f.getName().endsWith(".apk.chimera")) apks.add(f);
            }
        }
        if (apks.isEmpty()) return null;

        List<String> shipped = AbiBitness.INSTANCE.abisInApks(apks);
        if (shipped.isEmpty()) return null;

        boolean processIs64Bit;
        try {
            processIs64Bit = android.os.Process.is64Bit();
        } catch (Throwable t) {
            processIs64Bit = Build.SUPPORTED_64_BIT_ABIS.length > 0;
        }
        String chosen = AbiBitness.INSTANCE.selectLaunchAbi(shipped, processIs64Bit);
        return chosen != null ? chosen : shipped.get(0);
    }

    static String detectElfAbi(File soFile) {
        try (FileInputStream fis = new FileInputStream(soFile)) {

            byte[] hdr = new byte[20];
            int n = fis.read(hdr);
            if (n < 5) return null;
            if (hdr[0] != 0x7F || hdr[1] != 'E' || hdr[2] != 'L' || hdr[3] != 'F') return null;
            int elfClass = hdr[4]; // 1 = ELFCLASS32 2 = ELFCLASS64
            if (n < 20) {
                return elfClass ==  1 ? "armeabi-v7a" : elfClass ==  2 ? "arm64-v8a" : null;
            }
            int machine = (hdr[18] & 0xFF) | ((hdr[19] & 0xFF) << 8);
            if (elfClass == 1) {
                return machine ==  3 ? "x86" : "armeabi-v7a";
            } else if (elfClass ==  2) {
                return machine ==  62 ? "x86_64" : "arm64-v8a";
            }
            return null;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }
}
