package org.chimeramc.client.core.minecraft

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.chimeramc.client.core.versions.GameVersion
import java.io.File

/**
 * The ABI questions the extraction path asks, kept out of [GamePackageManager].
 *
 * They are pure functions of the APK list and the process bitness, so they live here rather than in
 * the manager, whose size budget is what keeps the extraction flow readable.
 */
internal object GameAbiSupport {

    fun is64BitProcess(): Boolean = try {
        android.os.Process.is64Bit()
    } catch (_: Throwable) {
        // is64Bit is API 23+. Falling back to the primary ABI is accurate enough for a
        // preflight message and never throws.
        Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && Build.SUPPORTED_32_BIT_ABIS.isEmpty()
    }

    /**
     * The ABI a dual-ABI APK should launch with, or null when no APK can be read.
     *
     * The version's label is only a hint about what was extracted last, so a dual-ABI APK must be
     * allowed to serve a 64-bit process even if the label previously settled on the 32-bit half.
     */
    fun resolveFromApks(apkFiles: List<File>): String? {
        val shipped = AbiBitness.abisInApks(apkFiles)
        if (shipped.isEmpty()) return null
        return AbiBitness.selectLaunchAbi(shipped, is64BitProcess())
    }

    /**
     * The ABI the extractor will target for [version], from [apkFiles].
     *
     * The one implementation, shared by the extraction path, the repair path's manifest and the
     * diagnostics screen. It has to be shared, not copied: the manifest records this value, and the
     * reuse decision compares the recorded manifest against a freshly built one, so any drift
     * between the two builders silently turns a repaired cache back into a cache miss.
     *
     * The APK is the authority: it is what actually decides which libraries exist to load. The
     * version's label is a record of a previous extraction, so it is consulted only when no APK
     * could be inspected.
     */
    fun resolveDeviceAbi(version: GameVersion?, apkFiles: List<File>): String {
        val fromApk = try {
            resolveFromApks(apkFiles)
        } catch (_: Throwable) {
            null
        }
        if (fromApk != null) return fromApk
        if (version != null && "armeabi-v7a" == version.abiList) {
            return if (Build.SUPPORTED_32_BIT_ABIS.contains("armeabi-v7a")) {
                "armeabi-v7a"
            } else {
                device64BitAbi() ?: device32BitAbi() ?: fallbackAbi()
            }
        }
        return device64BitAbi() ?: device32BitAbi() ?: fallbackAbi()
    }

    private fun device64BitAbi(): String? = Build.SUPPORTED_64_BIT_ABIS.firstOrNull {
        it.contains("arm64-v8a") || it.contains("x86_64")
    }

    private fun device32BitAbi(): String? = Build.SUPPORTED_32_BIT_ABIS.firstOrNull {
        it.contains("armeabi-v7a") || it.contains("x86")
    }

    private fun fallbackAbi(): String = Build.SUPPORTED_ABIS.firstOrNull() ?: "armeabi-v7a"

    /** Whether a version shipping [shipped] can load here; an unknown ABI is allowed to try. */
    fun canLoad(shipped: List<String>): Boolean =
        shipped.isEmpty() || AbiBitness.hasLoadableAbi(shipped, is64BitProcess())

    /** The named refusal for a version whose libraries this process cannot load, or null. */
    fun mismatchMessage(shipped: List<String>, version: GameVersion?, incompatible: Boolean): String? {
        val declared = shipped.firstOrNull() ?: version?.abiList
        if (declared.isNullOrBlank()) return null
        if (!incompatible) return null
        return buildString {
            append("This Minecraft version ships only $declared libraries, but CaramelClient ")
            append("runs as a 64-bit process, and a 64-bit process cannot load 32-bit native code.")
            append(" Use a 64-bit build of this version.")
        }
    }

    /** The package whose APK this launch reads, or null when nothing is installed. */
    fun detectPackage(version: GameVersion?, importedPackage: String, known: Array<String>,
                      installed: (String) -> Boolean): String? =
        // An imported instance carries its own APK(s); requiring the Play Store package refused it.
        if (version != null && !version.isInstalled) importedPackage
        else known.firstOrNull { installed(it) }

    fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
