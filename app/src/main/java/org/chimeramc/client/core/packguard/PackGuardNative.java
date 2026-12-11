package org.chimeramc.client.core.packguard;

import org.chimeramc.client.util.AppLog;

/** The JNI surface of {@code libcaramel_packguard.so}. */
final class PackGuardNative {
    private static final String TAG = "PackGuard";
    private static final boolean AVAILABLE;

    static {
        boolean available = false;
        try {
            System.loadLibrary("caramel_packguard");
            available = true;
        } catch (Throwable t) {
            AppLog.warn(TAG, "libcaramel_packguard.so is not available; using the Java inspector", t);
        }
        AVAILABLE = available;
    }

    private PackGuardNative() {
    }

    static boolean isAvailable() {
        return AVAILABLE;
    }

    static native String nativeInspectPath(String path, long ramBytes, long heapBytes);

    static native String nativeVersion();

    static String inspectPath(String path, long ramBytes, long heapBytes) {
        return nativeInspectPath(path, ramBytes, heapBytes);
    }
}
