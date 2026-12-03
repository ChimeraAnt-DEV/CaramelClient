package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.CaramelModal
import org.chimeramc.client.ui.compose.caramel.CaramelSettingsProvider
import org.chimeramc.client.ui.compose.caramel.CaramelTab
import org.chimeramc.client.ui.compose.caramel.CaramelToast
import org.chimeramc.client.ui.compose.caramel.caramelMotionMs
import org.chimeramc.client.ui.compose.caramel.caramelPrefs

/**
 * The whole Caramel launcher, ported from the pack's `CaramelApp` in `launcher/Shell.kt`.
 *
 * <p>The frame (backdrop, title bar, sidebar) hosts the active tab, and the overlays and modals sit
 * above it. This is the single composable the activity mounts through [CaramelLauncherHost].
 */
@Composable
fun CaramelLauncherScreen(
    state: CaramelLauncherState,
    actions: CaramelLauncherHost.Actions,
    skinViewer: (@Composable (Modifier) -> Unit)? = null,
    settings: CaramelSettingsProvider? = null,
) {
    val cosmeticsSkinViewer = skinViewer ?: { m: Modifier -> CaramelSkinPreview(state, m) }
    // Read the motion settings here: transitionSpec is not a composable context.
    val reduceMotion = caramelPrefs.motionScale <= 0f
    val tabMotionMs = caramelMotionMs(180)
    Box(Modifier.fillMaxSize()) {
        CaramelLauncherFrame(state, actions::joinServer) { contentModifier ->
            Box(contentModifier) {
                // A bare `when` made a tab change a hard cut. A short fade and a 1/20-height
                // travel read as a page change without looking like a slide deck; reduce-motion
                // swaps instantly.
                AnimatedContent(
                    targetState = state.tab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (reduceMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(tween(tabMotionMs)) + slideInVertically(tween(tabMotionMs)) { it / 20 }) togetherWith
                                (fadeOut(tween(tabMotionMs)) + slideOutVertically(tween(tabMotionMs)) { -it / 20 })
                        }
                    },
                    label = "tab",
                ) { tab ->
                    when (tab) {
                        CaramelTab.Home -> CaramelHomeScreen(state, actions::launch, actions::openScreenshots, actions::refreshFriends)
                        CaramelTab.Mods -> CaramelModsScreen(
                            state,
                            onToggle = actions::toggleMod,
                            onOpenFolder = actions::openModsFolder,
                        )
                        CaramelTab.Servers -> CaramelServersScreen(
                            state,
                            onJoin = actions::joinServer,
                            onFavourite = actions::toggleServerFavourite,
                            onAddServer = actions::addServer,
                            onDeleteServer = actions::deleteServer,
                        )
                        CaramelTab.Cosmetics -> CaramelCosmeticsScreen(
                            state,
                            onToggleFavourite = actions::toggleFavourite,
                            onEquip = actions::equipCosmetic,
                            onResetView = {},
                            skinViewer = cosmeticsSkinViewer,
                        )
                        CaramelTab.News -> CaramelNewsScreen(state)
                        CaramelTab.CurseForge -> CaramelCurseForgeScreen(
                            state,
                            onBrowse = { section, query -> actions.searchCurseForge(query, section.classId) },
                            onDownload = actions::downloadCurseForge,
                        )
                        CaramelTab.Store -> CaramelStoreScreen(state)
                        CaramelTab.Settings -> CaramelSettingsTabScreen(settings)
                    }
                }
            }
        }
        CaramelLaunchMenuOverlay(
            state,
            actions::launch,
            onSelectVersion = actions::selectVersion,
            onImportInstance = actions::importInstance,
        )
        CaramelModDetailModal(state, actions::toggleMod)
        CaramelAppMenu(state, actions)
        CaramelAccountMenu(state, actions)
        CaramelScreenshotsModal(state, actions)
        CaramelNewsModal(state, actions)
        CaramelReleaseNotesModal(state)
        CaramelAboutModal(state)
        CaramelFriendsModal(state, actions)
        CaramelAddAccountModal(state, actions)
        CaramelAccountSettingsModal(state, actions)
        CaramelAddFriendModal(state, actions)
        CaramelModsFolderModal(state, actions)
        CaramelAddServerModal(state, actions)
        CaramelInstanceSettingsModal(state, actions)
        CaramelWebModal(state)
        CaramelImportProgressModal(state)
        CaramelToast(state)
    }
}
