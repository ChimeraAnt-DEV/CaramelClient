package org.chimeramc.client.core.versions;

import java.util.regex.Pattern;

/**
 * Builds the player-facing label for a version profile.
 *
 * <p>An imported profile with no display name fell back to its UUID folder and rendered as
 * {@code b7f47a37-... (1.26.60)}; a picked file name that already carried the version was then
 * repeated as {@code Minecraft_1.26.60 (1.26.60)}. Both read as internal data on a player row.
 *
 * <p>A picked package name is not a label. {@code minecraft-26-62-arm64-v8a-xbox-26.62} is the
 * file the player chose, not the instance they meant, so it becomes {@code Minecraft 1.26.62}. A
 * name the player typed ("PvP test") is left alone.
 */
final class ProfileDisplayNames {

    private static final Pattern UUID = Pattern.compile(
            "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern PACKAGE_EXT = Pattern.compile(
            "(?i)\\.(apk|apks|xapk|zip|apk\\.chimera)$");
    private static final Pattern ABI_OR_TAG = Pattern.compile(
            "(?i)(arm64-v8a|armeabi-v7a|x86_64|\\bx86\\b|\\bxbox\\b)");
    private static final Pattern BUILD_TOKEN = Pattern.compile("\\d{2}(?:[._-]\\d{1,3}){1,3}");

    private ProfileDisplayNames() {
    }

    static String of(String baseName, String versionName, String fallback) {
        String base = baseName == null ? "" : baseName.trim();
        String version = versionName == null ? "" : versionName.trim();
        if (base.isEmpty() || base.equals(fallback) || isRawPackageName(base)) {
            return version.isEmpty() ? "Minecraft" : "Minecraft " + version;
        }
        if (version.isEmpty() || base.contains(version)) return base;
        return base + " (" + version + ")";
    }

    /**
     * Whether a name is a picked package file name rather than a label the player chose.
     *
     * <p>A package name carries a package extension or a UUID, or both an ABI/tag word and a build
     * token. A player label ("Xbox PvP") carries neither pair, so it is not mistaken for one.
     */
    static boolean isRawPackageName(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (PACKAGE_EXT.matcher(n).find() || UUID.matcher(n).find()) return true;
        return ABI_OR_TAG.matcher(n).find() && BUILD_TOKEN.matcher(n).find();
    }
}
