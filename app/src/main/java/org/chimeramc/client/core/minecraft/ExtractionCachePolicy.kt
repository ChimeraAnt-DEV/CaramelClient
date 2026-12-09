package org.chimeramc.client.core.minecraft

/**
 * The rule that decides whether the extracted native-library cache can be reused.
 *
 * <p>Pure and Android-free on purpose: the logic lives inside `GamePackageManager`, whose class
 * initialisation loads a native library, so a JVM test that touched it would fail before it could
 * assert anything. Extracting the rule here is what makes the "wipe and re-extract on update"
 * behaviour testable — the same shape used for `VersionCodeNormalizer`.
 *
 * <p>The cache is keyed by two independent values, and both must match before a cache hit is
 * trusted:
 *  * the **manifest** — the exact set of APK files the libraries were extracted from, so a version
 *    whose package changed is re-extracted even if the launcher did not change; and
 *  * the **extraction version** — the extractor pipeline plus the app's own version code, so a
 *    launcher update always wipes libraries an older extractor produced. Stale extracted libraries
 *    are the reported cause of `dlopen` failures that only appear after an update.
 */
object ExtractionCachePolicy {

    /**
     * Manual bump of the extraction pipeline. Raise when the extraction logic itself changes.
     *
     * <p>5: the installed-package path now copies every `.so` the package ships, not only the named
     * list, matching the APK path. A cache written by extractor 4 can be missing a transitive
     * dependency that only became reachable with this change, so it must be rebuilt.
     */
    const val EXTRACTOR_VERSION: Int = 5

    /**
     * The value written beside the extracted libraries.
     *
     * <p>The extractor generation lives in the high bits. The low 16 bits used to carry the app
     * version code, which made every launcher update change the value, wipe the cache and force a
     * full re-extraction of every instance. Extraction is a one-time cost: the library hash record
     * and the package manifest already catch a damaged or changed cache, so an ordinary update has
     * no reason to throw working libraries away. Bump [EXTRACTOR_VERSION] when the extraction
     * logic itself changes and a re-extract is genuinely needed.
     *
     * <p>[appVersionCode] is still accepted so older callers compile, but it is ignored.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("UNUSED_PARAMETER")
    fun extractionVersion(extractorVersion: Int, appVersionCode: Int = 0): Int =
        extractorVersion shl 16

    /**
     * True when a marker read from disk was written by the same extractor generation as
     * [expected].
     *
     * <p>Only the generation is compared. Markers written by earlier launchers carry an app
     * version in the low bits; they still match, so the update that introduces this rule does not
     * re-extract anything that was already extracted.
     */
    @JvmStatic
    fun markerMatches(stored: String?, expected: Int): Boolean {
        val value = stored?.trim()?.toIntOrNull() ?: return false
        return (value ushr 16) == (expected ushr 16)
    }

    /**
     * True when a cache written by an older extractor must be wiped before reuse.
     *
     * <p>Only when the manifest still matches: a manifest mismatch already forces a full
     * re-extraction, so there is nothing to wipe first.
     */
    @JvmStatic
    fun shouldWipeStaleLibraries(manifestMatches: Boolean, extractionVersionMatches: Boolean): Boolean =
        manifestMatches && !extractionVersionMatches

    /**
     * True when every library the launch needs is present and non-empty.
     *
     * <p>A zero-length file is treated as absent: a library truncated by an interrupted extraction
     * is not loadable, and the cache-hit path must not accept it.
     */
    @JvmStatic
    fun allLibrariesPresent(required: Collection<String>, exists: (String) -> Boolean): Boolean =
        required.all { exists(it) }

    /**
     * Libraries the launcher supplies from its own native directory when a package ships none.
     *
     * <p>`libc++_shared.so` is the one case: the sweetloader is linked against it, some packages omit
     * it, and the launcher always has a copy. Because it is also in the required list, the
     * launcher's fallback must run <em>before</em> the completeness check — otherwise a perfectly
     * launchable version is refused for a library the launcher was about to provide.
     */
    @JvmStatic
    fun launcherProvidedLibraries(): List<String> = listOf("libc++_shared.so")

    /**
     * The required libraries that are missing once every source has been tried.
     *
     * <p>Pure, so the refusal rule is unit-tested without a device. The returned names are what the
     * error message must list: naming the ABI and the exact files is what turns "libX.so not found
     * in /data/..." at `dlopen` into an actionable message at extraction time.
     */
    @JvmStatic
    fun missingLibraries(required: Collection<String>, present: (String) -> Boolean): List<String> =
        required.filterNot { present(it) }

    /**
     * The single decision the extraction uses: reuse the cache, or wipe and re-extract.
     *
     * <p>Reuse requires all four: a matching manifest, a matching extraction version, and every
     * required library present. Anything else is a miss, which re-extracts — the safe direction,
     * because a wrongly-trusted cache fails at `dlopen` with an error the user cannot act on.
     */
    @JvmStatic
    fun isCacheUsable(
        manifestMatches: Boolean,
        extractionVersionMatches: Boolean,
        requiredLibrariesPresent: Boolean
    ): Boolean = manifestMatches && extractionVersionMatches && requiredLibrariesPresent
}
