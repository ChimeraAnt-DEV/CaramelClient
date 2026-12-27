package org.chimeramc.client.core.minecraft;

import android.util.Log;

import org.chimeramc.client.preloader.NativeMapper;

import java.io.File;

/**
 * Opens one extracted game library, mapping any dependency the launcher cannot open itself.
 *
 * <p>The official 1.26.60 {@code libminecraftpe.so} names {@code libpairipcore.so} in
 * {@code DT_NEEDED}. That file cannot be opened as a library in its own right: its
 * {@code JNI_OnLoad} aborts outside the game's own process ("Bad JNI version"), and
 * {@code System.load} always runs that hook. It is therefore mapped with a raw {@code dlopen} first,
 * so the game library finds it as a dependency. A repack can drop both the edge and the file, so
 * the file's presence decides whether it is mapped.
 */
public final class GameLibraryOpener {

    private static final String TAG = "GamePackageManager";
    private static final String PAIRIP_LIBRARY = "libpairipcore.so";
    private static final String MCFIX_LIBRARY = "libmcfix.so";
    private static final String MALLOC_LIBRARY = "libMallocRedirect.so";

    /**
     * The dependencies already mapped into the process, by file name.
     *
     * <p>Mapping is a process-wide `dlopen` of a dependency every library in the bundle needs, so
     * doing it before each {@link System#load} took the linker lock for every library without
     * changing anything. The path (not a boolean) is remembered so a launch from a different
     * extracted directory still maps its own copy.
     */
    private static final java.util.Map<String, String> mappedDependencies = new java.util.HashMap<>();

    private GameLibraryOpener() {
    }

    /**
     * Loads {@code library} into the process.
     *
     * @param library     the extracted library file
     * @param nativeDir   the directory the game's libraries were extracted to
     */
    public static void open(File library, File nativeDir) {
        // Every library in the bundle is PairIP-protected, and the bundle is opened in list order,
        // so mapping only when the game library came round was too late: fmod is opened first and
        // its JNI_OnLoad then returned a version the VM rejects ("Bad JNI version ... : 28"). It
        // must be mapped before the first open; once it is in the global namespace, later opens
        // find it without another dlopen.
        // The file being on disk is the truth; the version string is only a hint. A package whose
        // manifest could not be read used to report "unknown", the gate then said no, and the
        // library was never mapped even when it was sitting in the same directory. A repack that
        // dropped PairIP has no file, and mapping a missing dependency would abort the whole
        // bundle before the game library is opened.
        File pairIp = new File(nativeDir, PAIRIP_LIBRARY);
        if (pairIp.isFile()) {
            mapDependencyOnce(pairIp);
        }
        // 1.26.60/1.26.70 bundle a native fix-up library and a malloc redirect. Opening them with
        // System.load runs their JNI_OnLoad and can leave the game's first frame white; mapping
        // them as plain dependencies puts them in the global namespace for libminecraftpe without
        // calling that hook. The malloc redirect must not be mapped while loading c++_shared,
        // because c++_shared is the first library opened and the redirect is not present on every
        // build.
        mapIfPresent(new File(nativeDir, MCFIX_LIBRARY));
        final String name = library.getName();
        if (!"libc++_shared.so".equals(name)) {
            mapIfPresent(new File(nativeDir, MALLOC_LIBRARY));
        }
        // Dependency-only libraries (PairIP, mcfix, MallocRedirect) must never have System.load
        // called on them directly: their JNI_OnLoad leaves 1.26.70+ with a white crash screen.
        if (PAIRIP_LIBRARY.equals(name) || MCFIX_LIBRARY.equals(name) || MALLOC_LIBRARY.equals(name)) {
            Log.i(TAG, "Skipping System.load for mapped dependency " + name);
            return;
        }
        System.load(library.getAbsolutePath());
    }

    private static void mapIfPresent(File dependency) {
        if (dependency.isFile() && dependency.length() > 0L) {
            mapDependencyOnce(dependency);
        }
    }

    private static void mapDependencyOnce(File dependency) {
        String path;
        try {
            path = dependency.getCanonicalPath();
        } catch (java.io.IOException e) {
            path = dependency.getAbsolutePath();
        }
        synchronized (GameLibraryOpener.class) {
            String name = dependency.getName();
            if (path.equals(mappedDependencies.get(name))) {
                return;
            }
            mapDependency(dependency);
            mappedDependencies.put(name, path);
        }
    }

    private static void mapDependency(File dependency) {
        if (!dependency.isFile() || dependency.length() <= 0L) {
            throw new IllegalStateException(dependency.getName() + " missing from "
                    + dependency.getParent());
        }
        String error = NativeMapper.dlopenGlobal(dependency.getAbsolutePath());
        if (error != null) {
            throw new IllegalStateException("Failed to map " + dependency.getName() + ": " + error);
        }
        Log.i(TAG, "Mapped " + dependency.getName() + " before the bundle");
    }
}
