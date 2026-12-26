package org.chimeramc.client.ui.compose.caramel.launcher

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.chimeramc.client.core.cosmetics.CosmeticStore
import org.chimeramc.client.core.cosmetics.PlayerSkinProvider
import org.chimeramc.client.core.cosmetics.ReactStageWebView
import org.chimeramc.client.core.cosmetics.SkinSync
import org.chimeramc.client.core.mods.inbuilt.overlay.CapePreviewView
import org.chimeramc.client.launcher.core.mods.inbuilt.overlay.LastWorldProvider
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState

/**
 * The Cosmetics tab's 3D skin slot.
 *
 * <p>When the built stage is packaged, this hosts the Rust + React WebGL stage
 * ([ReactStageWebView]): the player's skin, the equipped cape and the last-played world, with the
 * head-tap TNT reaction. When the stage assets are absent — a build that did not run the JS/web step —
 * it falls back to the patched Java software renderer ([CapePreviewView]), so the slot is never empty.
 *
 * <p>The equipped set is read from [CosmeticStore] rather than derived from the tile flags, so the
 * Optifine default cape is honoured exactly as it is at launch, and rebinding is skipped unless the
 * equipped set actually changed.
 */
@Composable
fun CaramelSkinPreview(state: CaramelLauncherState, modifier: Modifier = Modifier) {
    val equippedKey = state.cosmetics.filter { it.equipped }.joinToString("|") { it.id }
    val binder = remember { SkinPreviewBinder() }
    val context = LocalContext.current
    val profileId = state.version?.id

    // Watch the selected instance's synced skin. The stamp is a file timestamp, so checking it every
    // couple of seconds is cheap, and a skin changed in the game rebuilds the preview.
    var skinStamp by remember { mutableLongStateOf(0L) }
    LaunchedEffect(profileId) {
        while (true) {
            skinStamp = withContext(Dispatchers.IO) { SkinSync.selectedStamp(context) }
            delay(2000L)
        }
    }

    val stageAvailable = remember(context) { ReactStageWebView.isAvailable(context) }
    if (stageAvailable) {
        val store = remember(equippedKey) { CosmeticStore(context) }
        val equippedIds = remember(equippedKey) { store.equippedIds() }
        val cape = remember(equippedKey) { store.getEquippedCapeForDisplay() }
        var stageSkin by remember { mutableStateOf<Bitmap?>(null) }
        var world by remember { mutableStateOf<LastWorldProvider.Info?>(null) }

        LaunchedEffect(profileId, skinStamp) {
            stageSkin = withContext(Dispatchers.IO) {
                runCatching { PlayerSkinProvider.resolve(context).bitmap }.getOrNull()
            }
        }
        LaunchedEffect(profileId) {
            world = withContext(Dispatchers.IO) {
                profileId?.let { runCatching { LastWorldProvider.find(context, it) }.getOrNull() }
            }
        }

        AndroidView(
            modifier = modifier,
            factory = { ReactStageWebView(it) },
            update = { view -> view.setStage(stageSkin, cape, world, equippedIds) },
            onRelease = { it.release() },
        )
    } else {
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
