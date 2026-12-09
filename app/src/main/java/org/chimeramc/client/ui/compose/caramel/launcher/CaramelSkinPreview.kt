package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.chimeramc.client.core.cosmetics.SkinSync
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.chimeramc.client.core.cosmetics.CosmeticStore
import org.chimeramc.client.core.mods.inbuilt.overlay.CapePreviewView
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState

/**
 * The Cosmetics tab's 3D skin slot: the player's own character, rendered by [CapePreviewView].
 *
 * <p>The slot used to show [EmptySkinSlot] — a white square with a label — because the real
 * software renderer is a plain Android [android.view.View] and nothing bridged it into Compose. This
 * hosts it through [AndroidView], so the character the player sees is the same textured, animated
 * render the launch hero and the radial wheel use, wearing whatever is equipped.
 *
 * <p>The equipped set is read from [CosmeticStore] rather than derived from the tile flags, so the
 * Optifine default cape is honoured exactly as it is at launch. Rebinding is skipped unless the
 * equipped set actually changed, so an unrelated recomposition does not rebuild the scene or reload
 * the cape atlas.
 */
@Composable
fun CaramelSkinPreview(state: CaramelLauncherState, modifier: Modifier = Modifier) {
    val equippedKey = state.cosmetics.filter { it.equipped }.joinToString("|") { it.id }
    val binder = remember { SkinPreviewBinder() }
    // Watch the selected instance's synced skin. The stamp is a file timestamp, so checking it every
    // couple of seconds is cheap, and a skin changed in the game (or a different instance being
    // selected) rebuilds the preview without anything else prompting it.
    val context = LocalContext.current
    var skinStamp by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.version?.id) {
        while (true) {
            skinStamp = withContext(Dispatchers.IO) { SkinSync.selectedStamp(context) }
            delay(2000L)
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            CapePreviewView(context).apply {
                setAlwaysAnimate(true)
                startPreview()
            }
        },
        update = { view -> binder.bind(view, equippedKey, skinStamp) },
        onRelease = { it.release() },
    )
}

/** Binds the equipped cosmetics into a [CapePreviewView] once per distinct equipped set. */
private class SkinPreviewBinder {
    private var boundKey: String? = null
    private var boundSkinStamp: Long = -1L

    fun bind(view: CapePreviewView, key: String, skinStamp: Long) {
        // The skin is re-resolved on its own whenever its stamp moves, even if the equipped
        // cosmetics did not change.
        if (skinStamp != boundSkinStamp) {
            boundSkinStamp = skinStamp
            view.refreshSkin()
        }
        if (key == boundKey) return
        boundKey = key
        val store = CosmeticStore(view.context)
        view.setCape(store.getEquippedCapeForDisplay())
        view.setAccessory(store.getEquippedAccessory())
        view.setPet(store.getEquippedPet())
    }
}
