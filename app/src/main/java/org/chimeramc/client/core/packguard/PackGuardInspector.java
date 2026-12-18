package org.chimeramc.client.core.packguard;

import android.app.ActivityManager;
import android.content.Context;

import org.chimeramc.client.util.AppLog;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Inspects a pack directory or archive, using the Rust core when it is loaded.
 *
 * <p>The Java path is a deliberate fallback, not a second source of truth: it exists so the
 * emulator build (which has no arm64 preloader) and a device where {@code libcaramel_packguard.so}
 * failed to load still get a budget decision. The native path is preferred because it parses ZIP
 * central directories without inflating entries and never allocates a pack-sized buffer.
 */
public final class PackGuardInspector {
    private static final String TAG = "PackGuard";
    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a
    };

    private PackGuardInspector() {
    }

    /** The device's total RAM and the process heap ceiling. */
    public static final class DeviceBudget {
        public final long ramBytes;
        public final long heapBytes;

        DeviceBudget(long ramBytes, long heapBytes) {
            this.ramBytes = ramBytes;
            this.heapBytes = heapBytes;
        }

        public static DeviceBudget from(Context context) {
            long heap = Runtime.getRuntime().maxMemory();
            long ram = 0;
            try {
                if (context == null) throw new IllegalStateException("no context");
                ActivityManager manager = (ActivityManager)
                        context.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
                if (manager != null) {
                    ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                    manager.getMemoryInfo(info);
                    ram = info.totalMem;
                }
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "device-memory", "Could not read total device memory", t);
            }
            if (ram <= 0) ram = heap * 4L;
            return new DeviceBudget(ram, heap);
        }
    }

    public static PackGuardReport inspect(File path, DeviceBudget budget) {
        if (path == null || !path.exists()) {
            return null;
        }
        if (PackGuardNative.isAvailable()) {
            try {
                String json = PackGuardNative.inspectPath(
                        path.getAbsolutePath(), budget.ramBytes, budget.heapBytes);
                if (json != null && !json.isEmpty()) {
                    PackGuardReport report = PackGuardReport.fromJson(new JSONObject(json));
                    if (report != null) return report;
                }
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "native-inspect", "Native PackGuard inspection failed", t);
            }
        }
        return inspectJava(path, budget);
    }

    private static PackGuardReport inspectJava(File path, DeviceBudget budget) {
        PackGuardPolicy.Limits limits = PackGuardPolicy.forDevice(budget.ramBytes, budget.heapBytes);
        if (path.isDirectory()) {
            return inspectDirectory(path, limits);
        }
        return inspectArchive(path, limits);
    }

    private static PackGuardReport inspectDirectory(File root, PackGuardPolicy.Limits limits) {
        Stats stats = new Stats();
        walk(root, root, stats);
        String verdict = PackGuardPolicy.decide(limits, stats.expandedBytes, 0, stats.entries,
                stats.textureBytes, stats.largestEdge, stats.unsafe);
        return report(root, "directory", limits, stats, verdict);
    }

    private static PackGuardReport inspectArchive(File path, PackGuardPolicy.Limits limits) {
        Stats stats = new Stats();
        Set<String> names = new HashSet<>();
        try (ZipFile zip = new ZipFile(path)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().replace('\\', '/');
                stats.entries++;
                if (!safeRelativePath(name)) {
                    stats.unsafe = true;
                    stats.reasons.add("unsafe archive path: " + name);
                }
                if (!names.add(name.toLowerCase(java.util.Locale.ROOT))) {
                    stats.unsafe = true;
                    stats.reasons.add("duplicate archive path: " + name);
                }
                long size = Math.max(0L, entry.getSize());
                long compressed = Math.max(0L, entry.getCompressedSize());
                stats.expandedBytes += size;
                stats.compressedBytes += compressed;
                if (!entry.isDirectory() && name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                    try (InputStream input = zip.getInputStream(entry)) {
                        readPng(input, name, stats);
                    }
                }
            }
        } catch (Throwable t) {
            stats.reasons.add("could not read archive: " + t.getMessage());
            stats.unsafe = true;
        }
        String verdict = PackGuardPolicy.decide(limits, stats.expandedBytes, stats.compressedBytes,
                stats.entries, stats.textureBytes, stats.largestEdge, stats.unsafe);
        return report(path, "archive", limits, stats, verdict);
    }

    private static void walk(File root, File file, Stats stats) {
        try {
            if (Files.isSymbolicLink(file.toPath())) {
                stats.reasons.add("skipped symlink " + file.getName());
                return;
            }
        } catch (Throwable error) {
            // A file system without symlink support is fine; the entry is still a normal file.
            AppLog.warnOnce(TAG, "symlink", "Could not read a symlink attribute", error);
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) walk(root, child, stats);
            }
            return;
        }
        stats.entries++;
        stats.expandedBytes += Math.max(0L, file.length());
        if (file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            try (InputStream input = new FileInputStream(file)) {
                String relative = root.toURI().relativize(file.toURI()).getPath();
                readPng(input, relative, stats);
            } catch (Throwable t) {
                stats.reasons.add("could not read " + file.getName() + ": " + t.getMessage());
            }
        }
    }

    private static void readPng(InputStream input, String name, Stats stats) {
        try {
            byte[] header = new byte[24];
            DataInputStream data = new DataInputStream(input);
            data.readFully(header);
            for (int i = 0; i < PNG_SIGNATURE.length; i++) {
                if (header[i] != PNG_SIGNATURE[i]) return;
            }
            if (header[12] != 'I' || header[13] != 'H' || header[14] != 'D' || header[15] != 'R') {
                return;
            }
            int width = readInt(header, 16);
            int height = readInt(header, 20);
            if (width <= 0 || height <= 0) return;
            long bytes = PackGuardPolicy.textureBytes(width, height);
            stats.textureCount++;
            stats.textureBytes += bytes;
            stats.largestTextureBytes = Math.max(stats.largestTextureBytes, bytes);
            stats.largestEdge = Math.max(stats.largestEdge, Math.max(width, height));
        } catch (Throwable error) {
            // A short or non-PNG file is not a texture; the entry still counts toward the archive.
            AppLog.warnOnce(TAG, "png-header", "Could not read a PNG header", error);
        }
    }

    private static int readInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xff) << 24)
                | ((bytes[offset + 1] & 0xff) << 16)
                | ((bytes[offset + 2] & 0xff) << 8)
                | (bytes[offset + 3] & 0xff);
    }

    private static boolean safeRelativePath(String name) {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.startsWith("\\")
                || name.indexOf('\0') >= 0) {
            return false;
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) return false;
        }
        return true;
    }

    private static PackGuardReport report(File path, String kind, PackGuardPolicy.Limits limits,
            Stats stats, String verdict) {
        List<String> reasons = new ArrayList<>(stats.reasons);
        if (PackGuardReport.VERDICT_BLOCK.equals(verdict)) {
            reasons.add("blocked by the PackGuard safety budget");
        } else if (PackGuardReport.VERDICT_REDUCE.equals(verdict)) {
            reasons.add("above the comfortable texture budget; kept but reported");
        }
        return new PackGuardReport(path.getAbsolutePath(), kind, verdict, reasons, stats.entries,
                stats.compressedBytes, stats.expandedBytes, stats.textureCount, stats.textureBytes,
                stats.largestTextureBytes, stats.largestEdge, limits.maxExpandedBytes,
                limits.maxTextureBytes, limits.perPackTextureBytes,
                PackGuardReport.ENGINE_JAVA);
    }

    private static final class Stats {
        int entries;
        long compressedBytes;
        long expandedBytes;
        int textureCount;
        long textureBytes;
        long largestTextureBytes;
        int largestEdge;
        boolean unsafe;
        final List<String> reasons = new ArrayList<>();
    }
}
