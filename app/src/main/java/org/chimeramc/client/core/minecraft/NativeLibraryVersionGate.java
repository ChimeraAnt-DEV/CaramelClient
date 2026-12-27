package org.chimeramc.client.core.minecraft;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Which optional native libraries a Minecraft build ships, decided by its version code.
 *
 * <p>This rule used to live in two places — {@code GamePackageManager} (which decides what the
 * extracted cache must contain) and {@code MinecraftRuntimePreparer} (which decides what the loader
 * tries to {@code dlopen}) — each with its own copy of the version comparison. That is a launch
 * failure waiting to happen: if the two disagree, the cache considers a build complete without
 * {@code libHttpClient.Android.so} while the loader then tries to open it, and the launch dies with
 * a "library not found" that names a file the launcher deliberately did not extract. Neither copy
 * was covered by a test, because both classes load a native library during class initialisation and
 * cannot be asserted against from a JVM test.
 *
 * <p>So the rule is here: pure, Android-free, and the single source both callers read. Changing a
 * threshold changes both at once.
 *
 * <p>Each threshold has a beta form. A beta build's version code carries the pre-release number
 * ({@code 1.21.130.20}) which sorts *below* the release it precedes ({@code 1.21.130} would compare
 * as {@code 130.0.0}, so {@code 130.20} is in fact above it) — the explicit beta target is what
 * keeps a beta's library layout tied to the beta, not to the release. The beta target is chosen per
 * feature because the builds that introduced them were different betas.
 */
public final class NativeLibraryVersionGate {

    private NativeLibraryVersionGate() {
    }

    /** The {@code libHttpClient.Android.so} layout arrived in 1.21.130 (beta 1.21.130.20). */
    public static final String HTTP_CLIENT_RELEASE = "1.21.130";
    public static final String HTTP_CLIENT_BETA = "1.21.130.20";

    /** The {@code libmaesdk.so} bundle layout arrived in 1.21.110 (beta 1.21.110.22). */
    public static final String MAESDK_RELEASE = "1.21.110";
    public static final String MAESDK_BETA = "1.21.110.22";

    /** {@code libPlayFabMultiplayer.so} is required from the same build as the HTTP client. */
    public static final String PLAY_FAB_RELEASE = "1.21.130";
    public static final String PLAY_FAB_BETA = "1.21.130.20";

    /**
     * {@code libpairipcore.so} (PairIP anti-tamper) arrived in 1.26.60, where it is a
     * {@code DT_NEEDED} entry of {@code libminecraftpe.so} itself.
     *
     * <p>Because it is a direct dependency rather than something the game {@code dlopen}s later,
     * the loader has to open it before {@code libminecraftpe.so} or the game library fails with
     * {@code dlopen failed: library "libpairipcore.so" not found} on every launch of a 26.60 build.
     * Any 26.60 beta carries a build number ({@code 1.26.60.x}), which already sorts at or above
     * the release target, so the beta form is the release with a zero build number.
     */
    public static final String PAIRIP_RELEASE = "1.26.60";
    public static final String PAIRIP_BETA = "1.26.60.0";

    /**
     * {@code libMallocRedirect.so} is a {@code DT_NEEDED} entry of {@code libminecraftpe.so} from
     * 1.26.70, so it has to be resident before the game library opens.
     */
    public static final String MALLOC_REDIRECT_RELEASE = "1.26.70";
    public static final String MALLOC_REDIRECT_BETA = "1.26.70.0";

    /**
     * The libraries the launcher pins in its own {@code jniLibs}.
     *
     * <p>These are the only copies the loader opens. The game's own copies are never used, even
     * when they are present in the extracted cache: a build whose PlayFab/MAE pair does not match
     * the launcher's Java layer must not win by being on disk. See {@link #loadOrder}.
     */
    public static final List<String> BUNDLED_LIBRARIES = Collections.unmodifiableList(
            Arrays.asList("libPlayFabMultiplayer.so", "libmaesdk.so"));

    /** Whether the build ships and needs {@code libHttpClient.Android.so}. */
    public static boolean shouldLoadHttpClient(String versionCode) {
        return atLeast(versionCode, HTTP_CLIENT_RELEASE, HTTP_CLIENT_BETA);
    }

    /** Whether the build uses the bundled library layout that includes {@code libmaesdk.so}. */
    public static boolean shouldLoadMaesdk(String versionCode) {
        return atLeast(versionCode, MAESDK_RELEASE, MAESDK_BETA);
    }

    /** Whether the build needs {@code libPlayFabMultiplayer.so}. */
    public static boolean shouldLoadPlayFab(String versionCode) {
        return atLeast(versionCode, PLAY_FAB_RELEASE, PLAY_FAB_BETA);
    }

    /** Whether the build links against {@code libMallocRedirect.so} (1.26.70+). */
    public static boolean shouldLoadMallocRedirect(String versionCode) {
        return atLeast(versionCode, MALLOC_REDIRECT_RELEASE, MALLOC_REDIRECT_BETA);
    }

    /** Whether the launcher supplies this library from its own {@code jniLibs}. */
    public static boolean isBundled(String fileName) {
        return BUNDLED_LIBRARIES.contains(fileName);
    }

    /**
     * Whether the build links against {@code libpairipcore.so}.
     *
     * <p>1.26.60 is the first build whose {@code libminecraftpe.so} names it in {@code DT_NEEDED},
     * so a loader that does not open it first cannot open the game library at all.
     */
    public static boolean shouldLoadPairIp(String versionCode) {
        return atLeast(versionCode, PAIRIP_RELEASE, PAIRIP_BETA);
    }

    /**
     * Every library the loader opens from the extracted cache because of a version gate, in load
     * order. The cache's completeness check and the loader both derive from this one list, so the
     * cache can never call itself complete while the loader is still going to open one of these.
     */
    public static List<String> gatedLibraries(String versionCode) {
        List<String> libs = new ArrayList<>(5);
        if (shouldLoadPairIp(versionCode)) libs.add("libpairipcore.so");
        if (shouldLoadHttpClient(versionCode)) libs.add("libHttpClient.Android.so");
        if (shouldLoadMaesdk(versionCode)) libs.add("libmaesdk.so");
        if (shouldLoadPlayFab(versionCode)) libs.add("libPlayFabMultiplayer.so");
        if (shouldLoadMallocRedirect(versionCode)) libs.add("libMallocRedirect.so");
        return libs;
    }

    /**
     * Every library a version gate can name, whether or not this build's gate is open.
     *
     * <p>Callers use it to ask "is this file in the cache?" for each candidate, so a library that
     * is present but not predicted by the build number is still loaded.
     */
    public static List<String> allGatedLibraries() {
        return Collections.unmodifiableList(Arrays.asList(
                "libpairipcore.so",
                "libHttpClient.Android.so",
                "libmaesdk.so",
                "libPlayFabMultiplayer.so",
                "libMallocRedirect.so"
        ));
    }

    /** True when {@code dir} holds a non-empty {@code fileName}. */
    public static boolean isPresent(File dir, String fileName) {
        File file = new File(dir, fileName);
        return file.isFile() && file.length() > 0L;
    }

    /** Gated libraries present in {@code dir}, even when the version gate did not predict them. */
    public static List<String> presentGated(File dir) {
        List<String> present = new ArrayList<>();
        for (String lib : allGatedLibraries()) {
            if (isPresent(dir, lib)) present.add(lib);
        }
        return present;
    }

    /**
     * Every library the loader opens, in the order it opens them.
     *
     * <p>The version-gated libraries come first, and {@code libpairipcore.so} is not in the list at
     * all: it refuses {@code System.load} (its {@code JNI_OnLoad} returns -1), so
     * {@code GameLibraryOpener} maps it with {@code dlopen(RTLD_GLOBAL)} instead.
     *
     * <p>The order matters because a library that appears in {@code libminecraftpe.so}'s
     * {@code DT_NEEDED} is bound to whichever copy is loaded when the game library opens. The
     * launcher's bundled {@code libPlayFabMultiplayer.so} and {@code libmaesdk.so} are opened
     * before the game library, and before any copy the game shipped, so the soname is already
     * satisfied by the launcher's pinned pair.
     *
     * <p>{@code libc++_shared.so} comes first: the bundled libraries link against it, and opening
     * one before the STL would pull in the launcher's copy and leave the game's copy to be loaded
     * again as a second, incompatible STL in the same process.
     */
    public static List<String> loadOrder(String versionCode) {
        return loadOrder(versionCode, Collections.<String>emptyList());
    }

    /** The load order for the libraries that actually exist in {@code libDir}. */
    public static List<String> loadOrder(String versionCode, File libDir) {
        return loadOrder(versionCode, presentGated(libDir));
    }

    /**
     * The load order, plus libraries that are present on disk but that the version gate did not
     * predict.
     *
     * <p>The gate is a hint, not the truth: an instance whose build could not be resolved, or a
     * package that ships a library its build number does not imply, still has the file in the
     * extracted cache. Loading by presence as well as by gate is what stops a valid
     * {@code libHttpClient.Android.so} from being ignored and the game from losing sign-in.
     *
     * @param extraLibraries library file names confirmed to exist in the extracted cache
     */
    public static List<String> loadOrder(String versionCode, Collection<String> extraLibraries) {
        List<String> gated = new ArrayList<>(gatedLibraries(versionCode));
        if (extraLibraries != null) {
            for (String lib : extraLibraries) {
                if (lib != null && !gated.contains(lib)) gated.add(lib);
            }
        }
        List<String> libs = new ArrayList<>(11);
        libs.add("libc++_shared.so");
        for (String lib : gated) {
            if ("libpairipcore.so".equals(lib)) continue;
            if (!libs.contains(lib)) libs.add(lib);
        }
        for (String lib : RequiredNativeLibraries.BASE) {
            if (!libs.contains(lib)) libs.add(lib);
        }
        for (String lib : BUNDLED_LIBRARIES) {
            if (!libs.contains(lib)) libs.add(lib);
        }
        return libs;
    }

    /** Compares against the release target, or the beta target when the code is a beta. */
    private static boolean atLeast(String versionCode, String releaseTarget, String betaTarget) {
        if (versionCode == null) return false;
        String target = isBeta(versionCode) ? betaTarget : releaseTarget;
        return isVersionAtLeast(versionCode, target);
    }

    /** A beta version code names its channel, e.g. {@code 1.21.130.20-beta}. */
    public static boolean isBeta(String versionCode) {
        return versionCode != null
                && versionCode.toLowerCase(java.util.Locale.ROOT).contains("beta");
    }

    /** Normalizes year-based Bedrock versions (e.g. {@code 26.70.26} -> {@code 1.26.70.26}). */
    private static String normalizeVersion(String version) {
        if (version == null) return "";
        String cleaned = version.replaceAll("[^0-9.]", "").replaceAll("^\\.+|\\.+$", "");
        String[] parts = cleaned.split("\\.");
        if (parts.length > 0 && !parts[0].isEmpty()) {
            int major = part(parts, 0);
            if (major >= 26 && major < 100) {
                return "1." + cleaned;
            }
        }
        return cleaned;
    }

    /**
     * Component-wise "is {@code current} at least {@code target}".
     *
     * <p>Non-numeric characters are dropped from the current code (so {@code 1.21.130.20-beta}
     * compares as {@code 1.21.130.20}), a missing component reads as zero (so {@code 1.21.130}
     * equals {@code 1.21.130.0}), and an unparseable input is not "at least" anything — the
     * fail-closed answer for a gate that decides whether a library is required.
     */
    public static boolean isVersionAtLeast(String currentVersion, String targetVersion) {
        if (currentVersion == null || targetVersion == null) return false;
        try {
            String[] current = normalizeVersion(currentVersion).split("\\.");
            String[] target = normalizeVersion(targetVersion).split("\\.");
            int maxLength = Math.max(current.length, target.length);
            for (int i = 0; i < maxLength; i++) {
                int currentPart = part(current, i);
                int targetPart = part(target, i);
                if (currentPart > targetPart) return true;
                if (currentPart < targetPart) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static int part(String[] parts, int index) {
        if (index >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[index].trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
