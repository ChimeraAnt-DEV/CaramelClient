package org.chimeramc.client.core.minecraft;

/**
 * The JNI bridge to {@code libcaramel_rusty.so}.
 *
 * <p>The library is optional by design: a build without the Rust toolchain, a 32-bit device or a
 * failed load must not take the launcher down. {@link #isAvailable()} reports the truth, and the
 * caller falls back to the Java mirror in {@link RustyModePlan}. Nothing here throws.
 */
public final class RustyModeNative {

    private static final String TAG = "RustyModeNative";

    private static volatile boolean attempted;
    private static volatile boolean loaded;

    private RustyModeNative() {
    }

    /** Loads the library once and reports whether it is usable. */
    public static boolean isAvailable() {
        if (!attempted) {
            synchronized (RustyModeNative.class) {
                if (!attempted) {
                    try {
                        System.loadLibrary("caramel_rusty");
                        loaded = true;
                    } catch (Throwable t) {
                        loaded = false;
                        org.chimeramc.client.util.AppLog.warnOnce(TAG, "load",
                                "libcaramel_rusty.so is not available; using the Java planner", t);
                    }
                    attempted = true;
                }
            }
        }
        return loaded;
    }

    /**
     * Asks the Rust planner for a profile, or returns null when the library is absent or the call
     * fails. The caller then uses {@link RustyModePlan#compute}.
     */
    public static String plan(String input) {
        if (!isAvailable() || input == null) return null;
        try {
            return nativePlan(input);
        } catch (Throwable t) {
            org.chimeramc.client.util.AppLog.warnOnce(TAG, "plan",
                    "The Rust planner failed; using the Java planner", t);
            return null;
        }
    }

    /**
     * One step of the live governor, or null when the library is absent or the call fails. The
     * caller then uses {@link RustyGovernor#step}.
     */
    public static String govern(String input) {
        if (!isAvailable() || input == null) return null;
        try {
            return nativeGovern(input);
        } catch (Throwable t) {
            org.chimeramc.client.util.AppLog.warnOnce(TAG, "govern",
                    "The Rust governor failed; using the Java governor", t);
            return null;
        }
    }

    /** The crate version, for the diagnostics screen, or null when the library is absent. */
    public static String version() {
        if (!isAvailable()) return null;
        try {
            return nativeVersion();
        } catch (Throwable t) {
            org.chimeramc.client.util.AppLog.warnOnce(TAG, "version",
                    "The Rust planner version could not be read", t);
            return null;
        }
    }

    private static native String nativePlan(String input);

    private static native String nativeGovern(String input);

    private static native String nativeVersion();
}
