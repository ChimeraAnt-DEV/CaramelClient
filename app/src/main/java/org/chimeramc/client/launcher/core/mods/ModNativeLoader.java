package org.chimeramc.client.core.mods;

import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.chimeramc.client.core.mods.ModHash;
import org.chimeramc.client.core.minecraft.ElfHeaderValidator;
import org.chimeramc.client.core.minecraft.ElfLibraryReader;
import org.chimeramc.client.core.minecraft.NativeLibraryLoadOrder;

public class ModNativeLoader {
    private static final String TAG = "ModNativeLoader";
    private static final int CACHE_MANIFEST_VERSION = 4;
    private static final String DATA_DIRECTORY_NAME = "data";
    private static final String CONFIG_DIRECTORY_NAME = "config";

    private static final class CachedModEntry {
        final File sourceDirectory;
        final File targetFile;

        CachedModEntry(File sourceDirectory, File targetFile) {
            this.sourceDirectory = sourceDirectory;
            this.targetFile = targetFile;
        }
    }

    public static void loadEnabledSoMods(ModManager modManager, File cacheDir) {
        loadEnabledSoMods(modManager, cacheDir, null);
    }

    public interface LoadListener {
        void onScanStarted(int totalEnabled);
        void onModLoadStarted(Mod mod, int index, int total);
        void onModLoadFinished(Mod mod);
        void onModLoadSkipped(Mod mod, String minecraftVersion);
        void onModLoadFailed(Mod mod, Throwable error);
        void onMessage(String message);
    }

    public static void loadEnabledSoMods(ModManager modManager, File cacheDir, LoadListener listener) {
        if (modManager.getCurrentVersion() == null || modManager.getCurrentVersion().modsDir == null) {
            notifyMessage(listener, "Native mod directory is not configured");
            return;
        }
        if (cacheDir == null) {
            notifyMessage(listener, "Native mod working directory is not configured");
            return;
        }

        List<Mod> mods = modManager.getMods();
        String minecraftVersion = modManager.getCurrentVersion().versionCode;
        int totalEnabled = countNativeEnabled(mods);
        if (listener != null) {
            listener.onScanStarted(totalEnabled);
        }

        File cacheModsDir = new File(cacheDir, "mods");
        if (!cacheModsDir.exists() && !cacheModsDir.mkdirs()) {
            Log.e(TAG, "Failed to prepare native mod working directory: " + cacheModsDir.getAbsolutePath());
            notifyMessage(listener, "Failed to prepare native mod working directory: " + cacheModsDir.getAbsolutePath());
            return;
        }

        Set<String> installedModIds = new HashSet<>();
        for (Mod mod : mods) installedModIds.add(mod.getId());
        int currentIndex = 0;
        for (Mod mod : mods) {
            if (!mod.isEnabled()) {
                continue;
            }
            if (ModPackageFormat.fromFileName(mod.getEntryPath()) != ModPackageFormat.NATIVE_SO) {
                // A `.universe` / `.singularity` package is not a native library: the Rust engine
                // validates and extracts it, and loading its archive with the linker would fail with
                // a confusing "not a valid ELF" instead of being quietly skipped here.
                Log.i(TAG, "Skipping non-native package in the native loader: "
                        + mod.getDisplayName());
                continue;
            }
            currentIndex++;
            if (listener != null) {
                listener.onModLoadStarted(mod, currentIndex, totalEnabled);
            }

            if (!isCompatibleWithMinecraftVersion(mod, minecraftVersion)) {
                Log.w(TAG, "Skipping incompatible mod " + mod.getDisplayName()
                        + " for Minecraft " + minecraftVersion);
                notifySkipped(listener, mod, minecraftVersion);
                continue;
            }

            // Item G12: a mod whose manifest pins a hash is refused the moment its on-disk library
            // stops matching it, before any copy reaches the loader. An unpinned mod loads as
            // before, and a pinned-but-correct mod passes through without an extra digest pass
            // (the discovery-time check already passed; this guard is defence in depth against a
            // file changed between discovery and load).
            if (!mayLoad(mod)) {
                IOException error = new IOException("refusing to load: entry does not match the "
                        + "pinned checksum in the mod manifest");
                Log.e(TAG, "Refusing to load " + mod.getDisplayName() + ": " + error.getMessage());
                notifyFailure(listener, mod, error);
                continue;
            }

            try {
                CachedModEntry cachedEntry = prepareCachedEntry(modManager, cacheModsDir, mod);
                File targetFile = cachedEntry.targetFile;
                if (targetFile == null || !targetFile.isFile()) {
                    IOException error = new IOException("Entry not found after copy: " + (targetFile == null ? "<null>" : targetFile.getAbsolutePath()));
                    Log.e(TAG, error.getMessage());
                    notifyFailure(listener, mod, error);
                    continue;
                }

                ensureReadOnly(targetFile);

                // Item G3: the entry library's ABI is checked against the process before it reaches
                // dlopen, so a 32-bit module on this arm64-only build is named and refused here
                // rather than surfacing as a bare "is 32-bit instead of 64-bit" from the linker.
                String abiMismatch = ElfHeaderValidator.describeMismatch(
                        targetFile, Build.SUPPORTED_64_BIT_ABIS.length > 0);
                if (abiMismatch != null) {
                    IOException error = new IOException("refusing to load: " + abiMismatch);
                    Log.e(TAG, "Refusing " + mod.getDisplayName() + ": " + abiMismatch);
                    notifyFailure(listener, mod, error);
                    continue;
                }

                // Item G3: a package may ship several .so files, and the entry may depend on a
                // sibling by soname. Android resolves DT_NEEDED against the loaded set and the
                // platform path, not the package directory, so the siblings are loaded first in
                // dependency order. A package with a single library is unaffected.
                try {
                    loadLibraryDependencies(packageRootOf(targetFile, mod.getEntryPath()), targetFile,
                            mod, cacheModsDir);
                } catch (IOException dependencyError) {
                    Log.e(TAG, "Can't load dependencies of " + mod.getDisplayName() + ": "
                            + dependencyError.getMessage(), dependencyError);
                    notifyFailure(listener, mod, dependencyError);
                    continue;
                }

                // A native library is loaded with the launcher's own privileges, so the
                // path it comes from is a security boundary. The entry was copied into the app's
                // private cache above; prove it is still inside that root before it reaches the
                // linker, so a symlink or a shared path cannot smuggle a library in.
                String refusal = NativeLoadPolicy.describeRefusal(targetFile, cacheModsDir);
                if (refusal != null) {
                    Log.e(TAG, "Refusing " + mod.getDisplayName() + ": " + refusal);
                    notifyFailure(listener, mod, new IOException("refusing to load: " + refusal));
                    continue;
                }

                System.load(targetFile.getAbsolutePath());

                if (ModManager.ensureSweetLoaderLoaded()) {
                    if (!ModManager.initializeLoadedMod(
                            targetFile.getAbsolutePath(),
                            cachedEntry.sourceDirectory.getAbsolutePath(),
                            mod)) {
                        Log.e(TAG, "Failed to finish native initialization for " + mod.getDisplayName());
                        notifyFailure(listener, mod, new UnsatisfiedLinkError("Failed to finish native initialization"));
                        continue;
                    }
                }
                if (listener != null) {
                    listener.onModLoadFinished(mod);
                }
            } catch (Throwable e) {
                // Anything a mod can throw while loading must cost only that mod. The previous
                // IOException|UnsatisfiedLinkError filter let a RuntimeException or an
                // ExceptionInInitializerError escape the loop and abort the whole launch with a
                // frozen screen. The mod is recorded as failed and the next one is tried.
                Log.e(TAG, "Can't load " + mod.getDisplayName() + ": " + e.getMessage(), e);
                notifyFailure(listener, mod, e);
            }
        }

        pruneStaleCachedMods(cacheModsDir, installedModIds);
    }

    public static boolean isCompatibleWithMinecraftVersion(Mod mod, String minecraftVersion) {
        if (mod == null) {
            return true;
        }
        return isCompatibleWithMinecraftVersion(mod.getMinecraftVersions(), minecraftVersion);
    }

    public static boolean isCompatibleWithMinecraftVersion(List<String> patterns, String minecraftVersion) {
        if (patterns == null || patterns.isEmpty()) {
            return true;
        }
        if (isUnknownMinecraftVersion(minecraftVersion)) {
            // The instance did not record its build (a custom package with no version.txt, or a
            // failed probe). Reporting every pattern as incompatible in that case is a lie: the
            // check could not run at all, so let the mod try and let a real load failure speak.
            return true;
        }

        boolean hasValidPattern = false;
        for (String pattern : patterns) {
            if (pattern == null) {
                continue;
            }

            String normalizedPattern = pattern.trim();
            if (normalizedPattern.isEmpty()) {
                continue;
            }

            hasValidPattern = true;
            if (matchesMinecraftVersionPattern(normalizedPattern, minecraftVersion)) {
                return true;
            }
        }
        return !hasValidPattern;
    }

    private static boolean isUnknownMinecraftVersion(String minecraftVersion) {
        if (minecraftVersion == null) {
            return true;
        }
        String trimmed = minecraftVersion.trim();
        return trimmed.isEmpty()
                || "unknown".equalsIgnoreCase(trimmed)
                || "undefined".equalsIgnoreCase(trimmed);
    }

    public static boolean matchesMinecraftVersionPattern(String pattern, String minecraftVersion) {
        if (pattern == null || minecraftVersion == null) {
            return false;
        }

        String normalizedPattern = stripVersionPrefix(pattern.trim());
        String normalizedVersion = stripVersionPrefix(minecraftVersion.trim());
        if (normalizedPattern.isEmpty() || normalizedVersion.isEmpty()) {
            return false;
        }
        if (matchesNormalizedPattern(normalizedPattern, normalizedVersion)) {
            return true;
        }
        // A few manifests name the build without the leading `1.` (`26.60.4`) while the engine
        // reports `1.26.60.4`, and vice versa. Retry both directions so a package is not refused
        // over a notation the same build is written with in different places.
        String patternWithoutEpoch = stripMinecraftEpoch(normalizedPattern);
        String versionWithoutEpoch = stripMinecraftEpoch(normalizedVersion);
        if (!patternWithoutEpoch.equals(normalizedPattern)
                && matchesNormalizedPattern(patternWithoutEpoch, normalizedVersion)) {
            return true;
        }
        return !versionWithoutEpoch.equals(normalizedVersion)
                && matchesNormalizedPattern(normalizedPattern, versionWithoutEpoch);
    }

    private static boolean matchesNormalizedPattern(String pattern, String version) {
        int wildcardIndex = pattern.indexOf('*');
        if (wildcardIndex < 0) {
            return equalVersionNumbers(pattern, version);
        }

        String prefix = pattern.substring(0, wildcardIndex);
        if (prefix.isEmpty()) {
            return true;
        }
        if (version.startsWith(prefix)) {
            return true;
        }
        // A wildcard after a complete version (1.26.60.4*) should still match the same build
        // written with a leading zero (1.26.60.04). Only apply this when the prefix is a whole
        // numeric version, so a mid-segment wildcard (1.26.2*) keeps its documented prefix rule.
        if (prefix.endsWith(".")) {
            return false;
        }
        String[] prefixSegments = prefix.split("\\.", -1);
        String[] versionSegments = version.split("\\.", -1);
        if (prefixSegments.length > versionSegments.length) {
            return false;
        }
        for (int i = 0; i < prefixSegments.length; i++) {
            if (!equalVersionSegment(prefixSegments[i], versionSegments[i])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares two dotted version strings segment by segment, treating leading zeroes as equal.
     *
     * <p>A shorter pinned version is a prefix of the running one: a mod that declares
     * {@code 1.26.60} is compatible with the {@code 1.26.60.4} build. Bedrock writes the same
     * build as {@code 1.26.60.04} in one place and {@code 1.26.60.4} in another, so both the
     * leading-zero and the missing-build-component cases are treated as equal here.
     */
    private static boolean equalVersionNumbers(String left, String right) {
        String[] leftSegments = left.split("\\.", -1);
        String[] rightSegments = right.split("\\.", -1);
        int count = Math.min(leftSegments.length, rightSegments.length);
        if (count == 0) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            if (!equalVersionSegment(leftSegments[i], rightSegments[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean equalVersionSegment(String left, String right) {
        if (left.equals(right)) {
            return true;
        }
        if (!isDigits(left) || !isDigits(right)) {
            return false;
        }
        return stripLeadingZeroes(left).equals(stripLeadingZeroes(right));
    }

    private static boolean isDigits(String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static String stripLeadingZeroes(String value) {
        int first = 0;
        while (first < value.length() - 1 && value.charAt(first) == '0') {
            first++;
        }
        return value.substring(first);
    }

    private static String stripVersionPrefix(String version) {
        if (!version.isEmpty() && (version.charAt(0) == 'v' || version.charAt(0) == 'V')) {
            return version.substring(1).trim();
        }
        return version;
    }

    /** Drops the leading {@code 1.} of a Bedrock version, so {@code 26.60.4} and {@code 1.26.60.4} can meet. */
    private static String stripMinecraftEpoch(String version) {
        if (version.startsWith("1.") && version.length() > 2) {
            String remainder = version.substring(2);
            if (!remainder.isEmpty() && Character.isDigit(remainder.charAt(0))) {
                return remainder;
            }
        }
        return version;
    }

    private static void notifySkipped(LoadListener listener, Mod mod, String minecraftVersion) {
        if (listener != null) {
            listener.onModLoadSkipped(mod, minecraftVersion);
        }
    }

    private static void notifyFailure(LoadListener listener, Mod mod, Throwable error) {
        if (listener != null) {
            listener.onModLoadFailed(mod, error);
        }
    }

    /**
     * Hash-pinning gate (item G12): a mod whose manifest pins a SHA-256 loads only while the
     * on-disk entry still matches the pin. Unpinned mods always load; the discovery-time
     * verification already passed for pinned-and-correct mods, so they are never re-hashed here.
     */
    static boolean mayLoad(Mod mod) {
        return mod.getDeclaredSha256().isEmpty() || mod.isVerified();
    }

    /**
     * How many enabled mods this loader will actually hand to the linker.
     *
     * <p>Enabled {@code .universe}/{@code .singularity} packages are skipped in the loop below, so
     * counting them left the progress bar short of its total on every such install.
     */
    static int countNativeEnabled(List<Mod> mods) {
        int count = 0;
        if (mods == null) return count;
        for (Mod mod : mods) {
            if (mod.isEnabled()
                    && ModPackageFormat.fromFileName(mod.getEntryPath()) == ModPackageFormat.NATIVE_SO) {
                count++;
            }
        }
        return count;
    }

    private static void notifyMessage(LoadListener listener, String message) {
        if (listener != null) {
            listener.onMessage(message);
        }
    }

    /**
     * Loads a package's other shared libraries before the entry library, in dependency order
     * (item G3).
     *
     * <p>Android's linker resolves a library's {@code DT_NEEDED} entries by soname against the
     * already-loaded set and the platform search path, not against the directory the file sits in.
     * A mod that ships {@code libentry.so} plus {@code libhelper.so} therefore fails at
     * {@code dlopen} with a bare "library not found" even though the file is present, unless the
     * helper is loaded first. This reads each sibling's {@code DT_SONAME}/{@code DT_NEEDED} and
     * loads them dependencies-first; the entry itself is excluded (the caller loads it).
     *
     * <p>A single-library package collects one file and returns without loading anything, so the
     * ordinary case is untouched. A sibling whose name ends in {@code .so} but that is not a
     * readable ELF — a Frida gadget's {@code .config.so}/{@code .script.so} text sidecars, for
     * example, which are named {@code .so} only so Android admits them into {@code lib/} — is
     * skipped: handing it to {@code System.load} aborts the whole mod before the entry ever loads.
     * The sidecars are still copied into the cache (the gadget reads them from disk next to
     * {@code libgadget.so}), only the load step skips them.
     */
    private static void loadLibraryDependencies(File targetDirectory, File entryFile, Mod mod,
                                                File allowedRoot)
            throws IOException {
        PackageSiblings siblings = gatherSiblings(targetDirectory, entryFile);
        if (siblings.loadOrder.isEmpty() && siblings.skippedSidecars.isEmpty()) {
            return;
        }
        for (String sidecar : siblings.skippedSidecars) {
            Log.i(TAG, "Skipping non-ELF sidecar " + sidecar + " for " + mod.getDisplayName());
        }
        for (File library : siblings.loadOrder) {
            String refusal = describeDependencyRefusal(
                    library, Build.SUPPORTED_64_BIT_ABIS.length > 0, allowedRoot);
            if (refusal != null) {
                throw new IOException("dependency of " + mod.getDisplayName()
                        + " cannot be loaded here: " + refusal);
            }
            try {
                System.load(library.getAbsolutePath());
            } catch (UnsatisfiedLinkError e) {
                throw new IOException("failed to load dependency " + library.getName() + " of "
                        + mod.getDisplayName() + ": " + e.getMessage(), e);
            }
        }
    }

    /**
     * The siblings of one package sorted into load order, with the non-ELF sidecars set aside.
     *
     * <p>Pure JVM apart from the files themselves, so the non-ELF skip and the ELF dependency
     * ordering are unit-tested without a device. The entry library is excluded (the caller loads
     * it); every other {@code .so} either lands in {@link PackageSiblings#loadOrder} (a readable
     * ELF, ordered so dependencies come first) or in {@link PackageSiblings#skippedSidecars} (a
     * file that is not an ELF at all and must never reach {@code System.load}).
     */
    static PackageSiblings gatherSiblings(File targetDirectory, File entryFile) throws IOException {
        List<File> libraries = new ArrayList<>();
        collectSharedLibraries(targetDirectory, libraries);

        String entryPath = entryFile.getAbsolutePath();
        List<NativeLibraryLoadOrder.Entry> entries = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (File library : libraries) {
            if (library.getAbsolutePath().equals(entryPath)) {
                continue;
            }
            String name = library.getName();
            // A non-ELF `.so` (a gadget `.config.so` / `.script.so` text sidecar) is copied into
            // the cache but never handed to the linker: `System.load` on it aborts the mod. The
            // strict ABI check below still applies to real ELF siblings.
            if (!ElfHeaderValidator.isElf(library)) {
                skipped.add(name);
                continue;
            }
            ElfLibraryReader.DynamicInfo info = ElfLibraryReader.read(library);
            entries.add(new NativeLibraryLoadOrder.Entry(name,
                    info == null ? null : info.getSoname(),
                    info == null ? Collections.<String>emptyList() : info.getNeeded()));
        }

        List<File> loadOrder = new ArrayList<>();
        for (String fileName : NativeLibraryLoadOrder.order(entries)) {
            File library = findByFileName(libraries, fileName);
            if (library != null) {
                loadOrder.add(library);
            }
        }
        return new PackageSiblings(loadOrder, skipped);
    }

    /**
     * The reason a sibling cannot be loaded by this process, or null when it may proceed.
     *
     * <p>Two checks share this path: a recognised ELF whose ABI does not match the process (a
     * 32-bit library in a 64-bit process) and a dependency that escapes the package's private root.
     * Both are pure rules, so the wrong-ABI rejection is unit-tested without a device.
     */
    static String describeDependencyRefusal(File library, boolean processIs64Bit, File allowedRoot) {
        // Strict for real ELF files: describes a wrong-class/machine header. Non-ELF files are
        // filtered out of the load order before this runs, so they are not "compatible" here.
        String mismatch = ElfHeaderValidator.describeMismatch(library, processIs64Bit);
        if (mismatch != null) {
            return mismatch;
        }
        // A dependency is loaded from the same private root as the entry; a sibling that escaped it
        // (a symlink out of the package) is refused before the linker sees it.
        return NativeLoadPolicy.describeRefusal(library, allowedRoot);
    }

    private static File findByFileName(List<File> libraries, String fileName) {
        for (File library : libraries) {
            if (library.getName().equals(fileName)) {
                return library;
            }
        }
        return null;
    }

    /** What {@link #gatherSiblings} found: the ordered ELF siblings and the skipped sidecars. */
    static final class PackageSiblings {
        /** ELF siblings to load, dependencies first; never contains the entry library. */
        final List<File> loadOrder;
        /** Non-ELF {@code .so} file names that are skipped instead of being handed to the linker. */
        final List<String> skippedSidecars;

        PackageSiblings(List<File> loadOrder, List<String> skippedSidecars) {
            this.loadOrder = loadOrder;
            this.skippedSidecars = skippedSidecars;
        }
    }

    /**
     * The package root of the entry library: the target file's directory with the entry's own
     * relative directory removed, so a mod whose entry sits in a subdirectory still has its
     * siblings found at the package root rather than only beside the entry.
     */
    private static File packageRootOf(File entryFile, String entryPath) {
        File directory = entryFile.getParentFile();
        if (directory == null || entryPath == null) {
            return directory;
        }
        String normalized = entryPath.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        int depth = 0;
        for (int i = 0; i < (lastSlash < 0 ? 0 : lastSlash); i++) {
            if (normalized.charAt(i) == '/') {
                depth++;
            }
        }
        File root = directory;
        for (int i = 0; i < depth && root != null; i++) {
            root = root.getParentFile();
        }
        return root == null ? directory : root;
    }

    /** Every {@code .so} in the package, sorted by relative path so the order is deterministic. */
    private static void collectSharedLibraries(File root, List<File> out) throws IOException {
        List<File> files = new ArrayList<>();
        collectFiles(root, files);
        files.sort(Comparator.comparing(file -> relativePath(root, file)));
        for (File file : files) {
            if (file.getName().endsWith(".so")) {
                out.add(file);
            }
        }
    }

    private static CachedModEntry prepareCachedEntry(ModManager modManager, File cacheModsDir, Mod mod) throws IOException {
        File sourceDirectory = new File(modManager.getCurrentVersion().modsDir, mod.getId());
        if (!sourceDirectory.isDirectory()) {
            throw new IOException("Mod package directory does not exist: " + sourceDirectory.getAbsolutePath());
        }

        File targetDirectory = new File(cacheModsDir, mod.getId());
        String sourceFingerprint = buildManifest(sourceDirectory, mod);
        File manifestFile = new File(targetDirectory, ".mod_cache_manifest");
        if (targetDirectory.isDirectory() && manifestFile.isFile()) {
            String cached = readFile(manifestFile);
            File targetFile = new File(targetDirectory, mod.getEntryPath());
            if (sourceFingerprint.equals(cached) && targetFile.isFile() && targetFile.length() > 0) {
                ensureReadOnly(targetFile);
                return new CachedModEntry(sourceDirectory, targetFile);
            }
        }

        File tempDirectory = new File(cacheModsDir, mod.getId() + ".tmp");
        if (tempDirectory.exists() && !deleteRecursively(tempDirectory)) {
            throw new IOException("Failed to clear temporary mod directory: " + tempDirectory.getAbsolutePath());
        }
        copyPackageDirectory(sourceDirectory, tempDirectory);
        writeManifest(new File(tempDirectory, ".mod_cache_manifest"), sourceFingerprint);

        if (targetDirectory.exists() && !deleteRecursively(targetDirectory)) {
            deleteRecursively(tempDirectory);
            throw new IOException("Failed to prepare native mod directory: " + targetDirectory.getAbsolutePath());
        }
        if (!tempDirectory.renameTo(targetDirectory)) {
            deleteRecursively(tempDirectory);
            throw new IOException("Failed to prepare native mod directory: " + targetDirectory.getAbsolutePath());
        }

        File targetFile = new File(targetDirectory, mod.getEntryPath());
        ensureReadOnly(targetFile);
        return new CachedModEntry(sourceDirectory, targetFile);
    }

    private static String readFile(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void writeManifest(File file, String data) throws IOException {
        ensureParentDirectory(file);
        try (FileWriter writer = new FileWriter(file)) {
            writer.write(data);
        }
    }

    private static String buildManifest(File sourceDirectory, Mod mod) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("loader=").append(CACHE_MANIFEST_VERSION).append('\n');
        sb.append("id=").append(mod.getId()).append('\n');
        sb.append("entry=").append(mod.getEntryPath()).append('\n');

        List<File> files = new ArrayList<>();
        collectFiles(sourceDirectory, files);
        files.sort(Comparator.comparing(file -> relativePath(sourceDirectory, file)));
        for (File file : files) {
            sb.append("file=")
                    .append(relativePath(sourceDirectory, file))
                    .append('|')
                    .append(file.length())
                    .append('|')
                    .append(file.lastModified())
                    .append('\n');
        }
        return sb.toString();
    }

    private static void collectFiles(File root, List<File> files) throws IOException {
        File[] children = root.listFiles();
        if (children == null) {
            throw new IOException("Failed to list mod directory: " + root.getAbsolutePath());
        }

        for (File child : children) {
            if (isRuntimeDirectory(root, child)) {
                continue;
            }
            if (child.isDirectory()) {
                collectFiles(child, files);
            } else if (child.isFile()) {
                files.add(child);
            }
        }
    }

    private static String relativePath(File root, File file) {
        String rootPath = root.getAbsolutePath();
        String filePath = file.getAbsolutePath();
        String relative = filePath.startsWith(rootPath)
                ? filePath.substring(rootPath.length())
                : file.getName();
        while (relative.startsWith(File.separator)) {
            relative = relative.substring(1);
        }
        return relative.replace(File.separatorChar, '/');
    }

    private static void copyFile(File src, File dst) throws IOException {
        ensureParentDirectory(dst);
        if (dst.exists() && !dst.delete()) {
            throw new IOException("Failed to replace existing file: " + dst.getAbsolutePath());
        }

        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[262144];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }

        ensureReadOnly(dst);
    }

    static void copyPackageDirectory(File src, File dst) throws IOException {
        copyDirectory(src, dst, src);
    }

    private static void copyDirectory(File src, File dst, File root) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw new IOException("Failed to create directory: " + dst.getAbsolutePath());
            }

            File[] children = src.listFiles();
            if (children == null) {
                return;
            }

            for (File child : children) {
                if (isRuntimeDirectory(root, child)) {
                    continue;
                }
                copyDirectory(child, new File(dst, child.getName()), root);
            }
            return;
        }

        copyFile(src, dst);
    }

    private static boolean isRuntimeDirectory(File root, File file) {
        if (!file.isDirectory()) {
            return false;
        }

        File parent = file.getParentFile();
        if (parent == null || !parent.equals(root)) {
            return false;
        }

        String name = file.getName();
        return DATA_DIRECTORY_NAME.equals(name) || CONFIG_DIRECTORY_NAME.equals(name);
    }

    private static void ensureParentDirectory(File file) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create parent directory: " + parent.getAbsolutePath());
        }
    }

    private static void ensureReadOnly(File file) throws IOException {
        if (!file.isFile()) {
            throw new IOException("Expected regular file: " + file.getAbsolutePath());
        }

        if (!file.canRead() && !file.setReadable(true, true)) {
            throw new IOException("Failed to mark file readable: " + file.getAbsolutePath());
        }

        if (file.canWrite() && !file.setReadOnly()) {
            throw new IOException("Failed to keep file read-only: " + file.getAbsolutePath());
        }
    }

    private static void pruneStaleCachedMods(File cacheModsDir, Set<String> installedModIds) {
        File[] cachedEntries = cacheModsDir.listFiles(File::isDirectory);
        if (cachedEntries == null) {
            return;
        }

        for (File cachedEntry : cachedEntries) {
            if (installedModIds.contains(cachedEntry.getName())) {
                continue;
            }
            if (cachedEntry.getName().endsWith(".tmp")) {
                deleteRecursively(cachedEntry);
                continue;
            }

            deleteRecursively(cachedEntry);
        }
    }

    private static boolean deleteRecursively(File file) {
        if (!file.exists()) {
            return true;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursively(child)) {
                        return false;
                    }
                }
            }
        }
        return file.delete();
    }
}
