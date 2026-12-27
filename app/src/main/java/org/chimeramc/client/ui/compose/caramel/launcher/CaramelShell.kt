package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.chimeramc.client.ui.compose.caramel.caramelTabLabel
import org.chimeramc.client.ui.compose.caramel.caramelPrefs
import org.chimeramc.client.ui.compose.caramel.CaramelTabOrder
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.chimeramc.client.R
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelAvatarPicture
import org.chimeramc.client.ui.compose.caramel.CaramelDebug
import org.chimeramc.client.ui.compose.caramel.caramelBackdropBlur
import org.chimeramc.client.ui.compose.caramel.CaramelBackdrop
import org.chimeramc.client.ui.compose.caramel.CaramelBackgroundImage
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.CaramelLayoutRule
import org.chimeramc.client.ui.compose.caramel.CaramelPill
import org.chimeramc.client.ui.compose.caramel.CaramelQuickPlay
import org.chimeramc.client.ui.compose.caramel.caramelFocusRing
import org.chimeramc.client.ui.compose.caramel.CaramelServerInfo
import org.chimeramc.client.ui.compose.caramel.CaramelTab
import org.chimeramc.client.ui.compose.caramel.GlassPanel
import org.chimeramc.client.ui.compose.caramel.ServerIcon
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.TSize
import org.chimeramc.client.ui.compose.caramel.rememberHaptics
import org.chimeramc.client.ui.compose.caramel.sp_

/**
 * The launcher frame, ported from the pack's `launcher/Shell.kt`.
 *
 * <p>The pack mounts its frame inside a desktop `Window` with a `WindowDraggableArea`. On Android
 * the window is the activity, so the drag area is dropped and the title bar is a plain row. The
 * backdrop, the glass title bar and the 56dp sidebar rail are the pack's.
 */
@Composable
fun CaramelLauncherFrame(
    state: CaramelLauncherState,
    onJoinServer: (CaramelServerInfo) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .background(C.Abyss)
            // The last tap, recorded at the root so every modal can grow from it. Pass.Initial so
            // the position is known before the click that opens the modal is handled.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val position = event.changes.firstOrNull()?.position ?: continue
                        if (size.width > 0 && size.height > 0) {
                            org.chimeramc.client.ui.compose.caramel.CaramelTapOrigin.x =
                                (position.x / size.width).coerceIn(0f, 1f)
                            org.chimeramc.client.ui.compose.caramel.CaramelTapOrigin.y =
                                (position.y / size.height).coerceIn(0f, 1f)
                        }
                    }
                }
            },
    ) {
        CaramelBackdrop()
        CaramelBackgroundImage()
        // A modal blurs the page under it on Android 12+, which is what the glass fills have been
        // imitating; below that the fills are the whole effect.
        Column(
            Modifier.fillMaxSize().caramelBackdropBlur(
                if (state.anyModalOpen) 14.dp else 0.dp,
            ),
        ) {
            CaramelTitleBar(state, onJoinServer)
            Row(
                Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CaramelSidebar(state)
                // A 1600dp window drawn full-bleed stretches every card; the rule caps the
                // content and centres it, so the design keeps its proportions.
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    val cap = CaramelLayoutRule.contentMaxWidth(maxWidth.value.toInt())
                    val widthModifier = if (cap == androidx.compose.ui.unit.Dp.Unspecified) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.fillMaxHeight().width(cap)
                    }
                    Box(widthModifier) { content(Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

@Composable
private fun CaramelTitleBar(state: CaramelLauncherState, onJoinServer: (CaramelServerInfo) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(painterResource(R.drawable.ic_caramel_logo), null, Modifier.size(30.dp))
        Text(stringResource(R.string.caramel_brand), style = T.Subtitle)
        val menuShape = RoundedCornerShape(8.dp)
        Box(
            Modifier.size(22.dp).clip(menuShape)
                .background(C.sheen(if (state.appMenu) 0.14f else 0.06f))
                .border(1.dp, C.sheen(0.18f), menuShape)
                .clickable(remember { MutableInteractionSource() }, null) { state.appMenu = !state.appMenu },
            Alignment.Center,
        ) {
            Icon(
                if (state.appMenu) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                null, Modifier.size(15.dp), C.Text2,
            )
        }
        CaramelPill {
            Icon(Icons.Rounded.RocketLaunch, null, Modifier.size(13.dp), C.Text2)
            Text(stringResource(R.string.caramel_launchpad), style = T.Label.copy(fontSize = TSize.Meta, color = C.Text2))
        }
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.caramel_quick_play), style = T.Caption)
        // Quick play tiles: one per saved/default server, capped so the row never overflows. Each
        // carries its server's own mark inside its own rounded square, and joins that server.
        CaramelQuickPlay.order(state.servers).forEachIndexed { i, s ->
            ServerIcon(
                quickPlayAccent(i),
                26,
                Modifier.clickable(remember { MutableInteractionSource() }, null) { onJoinServer(s) },
                iconKey = s.iconKey,
            )
            Spacer(Modifier.width(6.dp))
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(8.dp))
                .background(C.sheen(0.06f))
                .border(1.dp, C.sheen(0.18f), RoundedCornerShape(8.dp))
                .caramelFocusRing(RoundedCornerShape(8.dp))
                .clickable(remember { MutableInteractionSource() }, null) { state.searchOpen = true },
            Alignment.Center,
        ) {
            Icon(Icons.Rounded.Search, stringResource(R.string.caramel_search), Modifier.size(14.dp), C.Text2)
        }
        // The bar used to name only a count. The active instance and its build are what the next
        // launch will use, so they belong here; the count is the fallback before anything is picked.
        val active = state.instanceName.takeIf { it.isNotBlank() }?.let { name ->
            state.version?.label?.takeIf { it.isNotBlank() }?.let { "$name · $it" } ?: name
        } ?: stringResource(R.string.caramel_instances_running, state.instancesCount)
        Text(
            active,
            style = T.Caption,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        DebugChip()
        CaramelPill(onClick = { state.accountMenu = !state.accountMenu }) {
            if (state.signedIn) {
                CaramelAvatarPicture(state.accountAvatarUrl, 20, online = true)
                Text(state.accountName, style = T.Label.copy(fontSize = TSize.Meta))
            } else {
                Text(stringResource(R.string.sign_in), style = T.Label.copy(fontSize = TSize.Meta))
            }
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(14.dp), C.Caption)
        }
    }
}

/** The overlay's numbers, in the title bar where they are always in view. Tapping clears them. */
@Composable
private fun DebugChip() {
    if (!CaramelDebug.enabled) return
    val entries = CaramelDebug.snapshot()
    Text(
        entries.joinToString(" ") { "${it.first} ${it.second}" }.ifEmpty { "dbg" },
        style = T.Caption.copy(color = C.Orange),
        maxLines = 1,
        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { CaramelDebug.reset() },
    )
}

/** The eight quick-play accents, in order, so a tile keeps its colour as servers are added. */
private fun quickPlayAccent(i: Int): Color = listOf(
    C.Caramel, C.Blue, C.Green, C.Red,
    Color(0xFF966EFF), Color(0xFF4AC8E6), Color(0xFFFF8C3C), Color(0xFF7882FF),
)[i % 8]

private val nav = listOf(
    CaramelTab.Home to Icons.Rounded.SportsEsports,
    CaramelTab.Mods to Icons.Rounded.Extension,
    CaramelTab.Servers to Icons.Rounded.Public,
    CaramelTab.Cosmetics to Icons.Rounded.ViewInAr,
    CaramelTab.Replay to Icons.Rounded.Videocam,
    CaramelTab.News to Icons.Rounded.Article,
    CaramelTab.CurseForge to Icons.Rounded.Extension,
    CaramelTab.Store to Icons.Rounded.ShoppingCart,
)

@Composable
private fun CaramelSidebar(state: CaramelLauncherState) {
    // An icon-only rail is the right shape for a phone, where the rail would otherwise eat a
    // quarter of the width. On a tablet the same rail has room for the words, and a first-time
    // user should not have to learn seven glyphs to find Settings.
    val labels = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
    val savedOrder = caramelPrefs.tabOrder
    val navOrder = remember(savedOrder) {
        CaramelTabOrder.order(nav.map { it.first.name }, savedOrder)
    }
    GlassPanel(
        Modifier.width(if (labels) 148.dp else 56.dp).fillMaxHeight(),
        RoundedCornerShape(18.dp),
        elevation = 12.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val slot = 44.dp
            val gap = 10.dp
            val navIndex = navOrder.indexOfFirst { it == state.tab.name }
            val topPad = 14.dp
            // Include the Column's 14.dp vertical padding so the indicator bar centers on every tab.
            val target = if (navIndex >= 0) {
                topPad + (slot + gap) * navIndex + (slot - 22.dp) / 2
            } else {
                maxHeight - topPad - slot + (slot - 22.dp) / 2
            }
            val y by androidx.compose.animation.core.animateDpAsState(
                target,
                androidx.compose.animation.core.tween(220),
                label = "nav-indicator",
            )
            val accent by androidx.compose.animation.animateColorAsState(
                if (state.tab == CaramelTab.CurseForge) C.Orange else C.Caramel,
                label = "nav-accent",
            )
            Column(
                Modifier.fillMaxSize().padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                navOrder.forEach { name ->
                    val (tab, icon) = nav.first { it.first.name == name }
                    val label = if (labels) caramelTabLabel(tab) else null
                    if (tab == CaramelTab.CurseForge) {
                        CaramelCurseForgeNavItem(state.tab == tab, label) { state.tab = tab }
                    } else {
                        CaramelNavItem(icon, state.tab == tab, label) { state.tab = tab }
                    }
                }
                Spacer(Modifier.weight(1f))
                CaramelNavItem(
                    Icons.Rounded.Settings,
                    state.tab == CaramelTab.Settings,
                    if (labels) caramelTabLabel(CaramelTab.Settings) else null,
                ) { state.tab = CaramelTab.Settings }
            }
            Box(
                Modifier.align(Alignment.TopStart).offset(y = y).size(3.dp, 22.dp)
                    .background(accent, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun CaramelNavItem(icon: ImageVector, active: Boolean, label: String?, onClick: () -> Unit) {
    CaramelNavSlot(active, label, onClick) { tint ->
        Icon(icon, null, Modifier.size(22.dp), tint)
    }
}

/**
 * The CurseForge rail item: the real forge mark, orange while the tab is open.
 *
 * <p>The mark swings and its colour travels from forge orange to red as it swings — the hammer is
 * "struck", which is what makes the tab read as live rather than as another static glyph. The
 * accent bar under it is orange, the tab's own colour.
 */
@Composable
private fun CaramelCurseForgeNavItem(active: Boolean, label: String?, onClick: () -> Unit) {
    // Only run the infinite swing animation while CurseForge is active to avoid pinning 60/120Hz.
    val swing = if (active) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "curseforge")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(1800, easing = androidx.compose.animation.core.LinearEasing),
            ),
            label = "curseforge-swing",
        )
        kotlin.math.sin(phase * 2.0 * kotlin.math.PI).toFloat()
    } else {
        0f
    }
    val tint = when {
        !active -> C.Caption
        else -> androidx.compose.ui.graphics.lerp(C.Orange, C.Red, (swing + 1f) / 2f)
    }
    CaramelNavSlot(active, label, onClick) {
        Image(
            painterResource(R.drawable.ic_brand_curseforge),
            contentDescription = null,
            modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = if (active) swing * 11f else 0f },
            colorFilter = ColorFilter.tint(tint),
        )
    }
}

/** The shared rail slot: the hit area, the active fill and the accent bar. */
@Composable
private fun CaramelNavSlot(
    active: Boolean,
    label: String?,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    val haptic = rememberHaptics()
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    Box(Modifier.height(44.dp).then(if (label == null) Modifier.width(44.dp) else Modifier.fillMaxWidth()), Alignment.Center) {
        Box(
            Modifier.height(44.dp)
                .then(if (label == null) Modifier.width(44.dp) else Modifier.fillMaxWidth().padding(horizontal = 6.dp))
                .clip(RoundedCornerShape(13.dp))
                .background(if (active) C.sheen(0.12f) else Color.Transparent)
                .then(
                    if (focused) Modifier.border(2.dp, C.FocusRing, RoundedCornerShape(13.dp))
                    else if (active) Modifier.border(1.dp, C.sheen(0.2f), RoundedCornerShape(13.dp))
                    else Modifier,
                )
                .clickable(src, null) {
                    haptic()
                    onClick()
                },
            Alignment.Center,
        ) {
            val tint = if (active) C.Text else C.Caption
            if (label == null) {
                content(tint)
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content(tint)
                    Text(label, style = T.Label.copy(color = tint), maxLines = 1)
                }
            }
        }
    }
}
