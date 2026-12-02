package org.chimeramc.client.core.versions;

/**
 * Builds the player-facing label for a version profile.
 *
 * <p>An imported profile with no display name fell back to its UUID folder and rendered as
 * {@code b7f47a37-... (1.26.60)}; a picked file name that already carried the version was then
 * repeated as {@code Minecraft_1.26.60 (1.26.60)}. Both read as internal data on a player row.
 */
final class ProfileDisplayNames {

    private ProfileDisplayNames() {
    }

    static String of(String baseName, String versionName, String fallback) {
        String base = baseName == null ? "" : baseName.trim();
        String version = versionName == null ? "" : versionName.trim();
        if (base.isEmpty() || base.equals(fallback)) {
            return version.isEmpty() ? fallback : "Minecraft " + version;
        }
        if (version.isEmpty() || base.contains(version)) return base;
        return base + " (" + version + ")";
    }
}
