package org.chimeramc.client.core.minecraft;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.chimeramc.client.util.AppLog;

import java.io.File;

/**
 * Reads an imported package's build from the APK itself, independent of the manifest version name.
 *
 * <p>An APK whose manifest cannot be read used to give the importer nothing, so it fell back to the
 * instance's UUID folder name. Every version gate then compared a UUID against a build number,
 * answered "no", and the launcher dropped the Microsoft sign-in and multiplayer libraries. This
 * class supplies the two readable facts - the manifest version name and the numeric
 * {@code versionCode} - from every layout an import can leave behind, and hands them to
 * {@link BuildVersionResolver}, which never returns a UUID.
 */
public final class ApkBuildResolver {

    private static final String TAG = "ApkBuildResolver";
    private static final String[] LAYOUTS = {"base.apk.chimera", "apk/base.apk", "base.apk"};

    private final Context context;

    public ApkBuildResolver(Context context) {
        this.context = context.getApplicationContext();
    }

    /** The version name recorded in an APK's manifest, or null when it cannot be read. */
    public String versionNameOf(File apkFile) {
        if (apkFile == null || !apkFile.isFile()) return null;
        try {
            PackageInfo pi = context.getPackageManager()
                    .getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
            if (pi != null && pi.versionName != null && !pi.versionName.trim().isEmpty()) {
                return pi.versionName;
            }
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "apk-version-name", "Reading a version name from an APK failed", e);
        }
        return null;
    }

    /** The version name from every layout an import can leave behind. */
    public String versionNameIn(File versionDir) {
        for (String name : LAYOUTS) {
            String versionName = versionNameOf(new File(versionDir, name));
            if (versionName != null) return versionName;
        }
        return null;
    }

    /** The numeric Android {@code versionCode} of an APK, or null when it cannot be read. */
    public Long versionCodeOf(File apkFile) {
        if (apkFile == null || !apkFile.isFile()) return null;
        try {
            PackageInfo pi = context.getPackageManager()
                    .getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
            if (pi != null && pi.versionCode > 0) return (long) pi.versionCode;
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "apk-version-code", "Reading a version code from an APK failed", e);
        }
        return null;
    }

    /** The {@code versionCode} from every layout an import can leave behind. */
    public Long versionCodeIn(File versionDir) {
        for (String name : LAYOUTS) {
            Long code = versionCodeOf(new File(versionDir, name));
            if (code != null) return code;
        }
        return null;
    }

    /** Resolves a build for a version directory: manifest, version code, then the hints. */
    public String resolve(File versionDir, String... hints) {
        return BuildVersionResolver.resolve(
                versionNameIn(versionDir), versionCodeIn(versionDir), hints);
    }

    /** Resolves a build for one APK file plus the hints the import recorded. */
    public String resolveApk(File apkFile, String... hints) {
        return BuildVersionResolver.resolve(
                versionNameOf(apkFile), versionCodeOf(apkFile), hints);
    }
}
