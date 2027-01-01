package org.chimeramc.client.core.minecraft

/**
 * The game activity for a RustyLoader session.
 *
 * <p>Identical to [MinecraftActivity] except for the {@code android.app.lib_name} meta-data in the
 * manifest, which names {@code rustyloader}. The game activity loads exactly that library, so the
 * preloader the player chose is the one the game runs on. See [MinecraftGameActivity].
 */
class RustyMinecraftActivity : MinecraftActivity()
