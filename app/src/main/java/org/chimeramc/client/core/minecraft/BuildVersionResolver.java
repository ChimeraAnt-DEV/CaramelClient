package org.chimeramc.client.core.minecraft;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out which Bedrock build an instance is without depending on the APK manifest alone.
 *
 * <p>An imported instance used to take its version from {@code PackageManager.getPackageArchiveInfo}.
 * When that read failed, the importer fell back to the instance's directory name, which is a UUID.
 * Every version gate then compared a UUID against a build number, answered "no", and the launcher
 * silently dropped {@code libHttpClient.Android.so}, {@code libmaesdk.so} and
 * {@code libPlayFabMultiplayer.so} - the Microsoft sign-in and multiplayer stack - from the launch.
 *
 * <p>The manifest is still the best source, but it is not the only one. This class tries, in order:
 * the manifest version name, the APK's numeric {@code versionCode} (derived), and a dotted version
 * token in a file or folder name. It never returns a UUID or a bare folder name. Pure and
 * Android-free, so the chain is unit-tested without a device.
 */
public final class BuildVersionResolver {

    private BuildVersionResolver() {
    }

    /** {@code 26.62}, {@code 1.26.62}, {@code 1.26.62.01}, {@code 26.62.1}. */
    private static final Pattern DOTTED = Pattern.compile("\\d{2}(?:\\.\\d{1,3}){1,3}");
    private static final Pattern FULL = Pattern.compile("^(1\\.)?\\d{2}(?:\\.\\d{1,3}){1,3}$");

    /** The 9-digit 26.x version codes: 97 + YY + 0 + MM + BB. */
    private static final Pattern VERSION_CODE = Pattern.compile("^97(\\d{2})0(\\d{2})(\\d{2})$");

    /**
     * Whether {@code value} is a build string a version gate can use.
     *
     * <p>A channel suffix ({@code -beta}, {@code _RC3}) is ignored for the check. A UUID, a bare
     * folder name and {@code "unknown"} all fail, which is the point: none of them is a build.
     */
    public static boolean looksLikeVersion(String value) {
        String stripped = stripChannel(value);
        return stripped != null && FULL.matcher(stripped).matches();
    }

    /**
     * The canonical {@code 1.xx.yy[.zz]} form of a build string, or null when it is not one.
     *
     * <p>{@code 26.62} becomes {@code 1.26.62} so a gate compares it against {@code 1.26.60}
     * rather than against a two-component value whose first part is 26.
     */
    public static String normalize(String value) {
        String stripped = stripChannel(value);
        if (stripped == null || !FULL.matcher(stripped).matches()) return null;
        return stripped.startsWith("1.") ? stripped : "1." + stripped;
    }

    /** {@code 972606601} becomes {@code 1.26.66.01}; a code of another era returns null. */
    public static String fromVersionCode(long versionCode) {
        Matcher m = VERSION_CODE.matcher(Long.toString(versionCode));
        if (!m.matches()) return null;
        return "1." + m.group(1) + "." + m.group(2) + "." + m.group(3);
    }

    /**
     * The first dotted build token in a file or folder name.
     *
     * <p>{@code minecraft-26-62-arm64-v8a-xbox-26.62} yields {@code 1.26.62}. A UUID yields null:
     * it has no dotted numeric token, which is what keeps the old fallback from coming back.
     */
    public static String fromName(String name) {
        if (name == null) return null;
        Matcher m = DOTTED.matcher(name);
        while (m.find()) {
            String candidate = m.group();
            if (FULL.matcher(candidate).matches() || FULL.matcher("1." + candidate).matches()) {
                return normalize(candidate);
            }
        }
        return null;
    }

    /**
     * The resolved build, or null when nothing can settle it.
     *
     * <p>Order matters: a manifest name is authoritative and keeps its channel suffix; a derived
     * version code is next; the hints (a picked file name, a display name, a folder name) are last.
     */
    public static String resolve(String manifestName, Long versionCode, String... hints) {
        if (looksLikeVersion(manifestName)) return manifestName.trim();
        if (versionCode != null) {
            String derived = fromVersionCode(versionCode);
            if (derived != null) return derived;
        }
        if (hints != null) {
            for (String hint : hints) {
                String fromHint = fromName(hint);
                if (fromHint != null) return fromHint;
            }
        }
        return null;
    }

    private static String stripChannel(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        int dash = v.indexOf('-');
        int underscore = v.indexOf('_');
        int cut = -1;
        if (dash > 0) cut = dash;
        if (underscore > 0 && (cut < 0 || underscore < cut)) cut = underscore;
        if (cut > 0) v = v.substring(0, cut);
        return v.trim();
    }
}
