package org.chimeramc.client.core.minecraft

import org.chimeramc.client.preloader.PreloaderLibrary

/**
 * Which activity class starts the game for the preloader this process has loaded.
 *
 * <p>The AGDK game activity loads its native library from the {@code android.app.lib_name}
 * meta-data on the activity, and meta-data is fixed at build time. With a single activity that
 * value was always {@code sweetloader}, so choosing RustyLoader in the launcher still started the
 * game on SweetLoader: the choice looked inert, and the process ended up with both preloaders
 * mapped, which is how a launch turns into a black screen. One activity per preloader makes the
 * selection real.
 *
 * <p>Always resolve through [forCurrentProcess] after the library is loaded: the class must match
 * the library that is actually mapped, not the saved preference, or the game activity loads a
 * second copy of the other preloader.
 */
object MinecraftGameActivity {

    /** The activity class for a preloader library name (see [PreloaderLibrary]). */
    @JvmStatic
    fun classFor(library: String?): Class<out MinecraftActivity> =
        if (PreloaderLibrary.RUSTYLOADER == library) RustyMinecraftActivity::class.java
        else MinecraftActivity::class.java

    /** The activity class for the library this process has loaded, or will load. */
    @JvmStatic
    fun forCurrentProcess(): Class<out MinecraftActivity> = classFor(PreloaderLibrary.active())
}
