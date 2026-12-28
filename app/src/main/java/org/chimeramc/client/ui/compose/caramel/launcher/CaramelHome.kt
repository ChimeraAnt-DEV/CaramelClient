package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import org.chimeramc.client.R
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelLayoutRule
import org.chimeramc.client.ui.compose.caramel.CaramelFriendRow
import org.chimeramc.client.ui.compose.caramel.CaramelNotice
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.CaramelNewsInfo
import org.chimeramc.client.ui.compose.caramel.CaramelSkeleton
import org.chimeramc.client.ui.compose.caramel.CaramelServerInfo
import org.chimeramc.client.ui.compose.caramel.CaramelPill
import org.chimeramc.client.ui.compose.caramel.caramelFocusRing
import org.chimeramc.client.ui.compose.caramel.DebugRecomposition
import org.chimeramc.client.ui.compose.caramel.caramelDebugBounds
import org.chimeramc.client.ui.compose.caramel.GlassButton
import org.chimeramc.client.ui.compose.caramel.GlassPanel
import org.chimeramc.client.ui.compose.caramel.PrimaryButton
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.TSize
import org.chimeramc.client.ui.compose.caramel.Tone
import org.chimeramc.client.ui.compose.caramel.caramelPrefs
import org.chimeramc.client.ui.compose.caramel.forHomeCard
import org.chimeramc.client.ui.compose.caramel.sp_

/**
 * The Home screen, ported from the pack's `launcher/Home.kt`.
 *
 * <p>The pack's hero, launch split button, latest-news row and friends card are here. The Caramel+
 * promo is not: a disabled purchase card on the first screen of a free client reads as unfinished,
 * so it stays in the store until payments work. The two cards whose content is data (news, the
 * version line) read [CaramelLauncherState]
 * rather than the pack's literals, so nothing drawn is a value the client did not measure.
 */
@Composable
fun CaramelHomeScreen(
    state: CaramelLauncherState,
    onLaunch: () -> Unit,
    onOpenScreenshots: () -> Unit,
    onRefreshFriends: () -> Unit,
    onResumeSafeMode: () -> Unit,
    onJoinServer: (CaramelServerInfo) -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthDp = maxWidth.value.toInt()
        val heightAvailable = maxHeight
        val gutter = CaramelLayoutRule.gutter(widthDp)
        if (CaramelLayoutRule.homeSplitsSideBySide(widthDp)) {
            // A landscape phone is wide and short: the cards keep their proportions, the column that
            // overflows scrolls rather than clipping the bottom of a news card, and the promo card is
            // dropped when the side column cannot hold it instead of being squashed to a sliver.
            val tallSideColumn = CaramelLayoutRule.showsSecondaryTile(heightAvailable.value.toInt())
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(gutter),
                ) {
                    SafeModeBanner(state, onResumeSafeMode)
                    Hero(
                        state,
                        onLaunch,
                        onOpenScreenshots,
                        Modifier.fillMaxWidth()
                            .height(CaramelLayoutRule.heroHeight(widthDp, heightAvailable.value.toInt())),
                    )
                    RecentRow(state, onLaunch, onJoinServer)
                    NewsHeader(state)
                    NewsStrip(state, CaramelLayoutRule.newsColumns(widthDp), Modifier.fillMaxWidth(), gutter)
                }
                Column(
                    Modifier.width(CaramelLayoutRule.sideColumnWidth(widthDp) ?: 374.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(gutter),
                ) {
                    FriendsCard(
                        state,
                        onRefreshFriends,
                        if (tallSideColumn) {
                            Modifier.fillMaxWidth().height(320.dp)
                        } else {
                            Modifier.fillMaxWidth().weight(1f)
                        },
                    )
                    if (tallSideColumn) {
                        TipsCard(Modifier.fillMaxWidth().height(196.dp))
                    }
                }
            }
        } else {
            // One column on a phone-held window: the same cards, in the order a reader expects them
            // (what am I launching, what happened, who is on) rather than a squeezed two-column row.
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(gutter),
            ) {
                SafeModeBanner(state, onResumeSafeMode)
                Hero(
                    state,
                    onLaunch,
                    onOpenScreenshots,
                    Modifier.fillMaxWidth()
                        .height(CaramelLayoutRule.heroHeight(widthDp, heightAvailable.value.toInt())),
                )
                RecentRow(state, onLaunch, onJoinServer)
                NewsHeader(state)
                NewsStrip(state, CaramelLayoutRule.newsColumns(widthDp), Modifier.fillMaxWidth(), gutter)
                FriendsCard(state, onRefreshFriends, Modifier.fillMaxWidth().height(320.dp))
                TipsCard(Modifier.fillMaxWidth().height(180.dp))
            }
        }
    }
}

/**
 * One tap back to what the user was doing: the selected instance, and the server they use most.
 *
 * <p>The hero already launches the instance, so this row exists for the server and for the case
 * where the hero is scrolled off. A world cannot appear here: the launcher never learns a world
 * name, and inventing one would be a lie.
 */
@Composable
private fun RecentRow(
    state: CaramelLauncherState,
    onLaunch: () -> Unit,
    onJoinServer: (CaramelServerInfo) -> Unit,
) {
    val instance = state.instanceName.takeIf { it.isNotBlank() }
    val server = state.servers.firstOrNull { it.favourite }
        ?: state.servers.firstOrNull { !it.featured }
    if (instance == null && server == null) return
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (instance != null) {
            RecentChip(Icons.Rounded.PlayArrow, stringResource(R.string.caramel_recent_instance, instance), onLaunch)
        }
        if (server != null) {
            RecentChip(Icons.Rounded.Public, stringResource(R.string.caramel_recent_server, server.name)) {
                onJoinServer(server)
            }
        }
    }
}

@Composable
private fun RecentChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    CaramelPill(onClick = onClick) {
        Icon(icon, null, Modifier.size(13.dp), C.Text2)
        Text(label, style = T.Label.copy(fontSize = TSize.Meta), maxLines = 1)
    }
}

/**
 * The tile that replaced the muted Caramel+ card.
 *
 * <p>The purchase card was hidden rather than left disabled, which left a hole in the side column.
 * A rotating tip uses the space and points at features people otherwise never find.
 */
@Composable
private fun TipsCard(modifier: Modifier) {
    DebugRecomposition("tips")
    val tips = listOf(
        R.string.caramel_tip_star_server,
        R.string.caramel_tip_safe_mode,
        R.string.caramel_tip_diagnostics,
        R.string.caramel_tip_favourites,
        R.string.caramel_tip_instance_note,
    )
    var index by remember { mutableIntStateOf(0) }
    GlassPanel(modifier, RoundedCornerShape(24.dp)) {
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Lightbulb, null, Modifier.size(16.dp), C.Caramel)
                    Text(stringResource(R.string.caramel_tips_title), style = T.Subtitle)
                }
                Text(stringResource(tips[index]), style = T.Body)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    stringResource(R.string.caramel_tip_next),
                    style = T.Label.copy(color = C.Blue),
                    modifier = Modifier
                        .clickable(remember { MutableInteractionSource() }, null) {
                            index = (index + 1) % tips.size
                        }
                        .padding(6.dp),
                )
            }
        }
    }
}

/**
 * The crash-loop banner: every mod is off because the last launch crashed.
 *
 * <p>Safe mode persisted silently before, so the mods simply looked gone. The banner names the
 * reason and gives the one action that reverses it.
 */
@Composable
private fun SafeModeBanner(state: CaramelLauncherState, onResume: () -> Unit) {
    if (!state.safeModeActive) return
    GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.WarningAmber, null, Modifier.size(20.dp), C.Caramel)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.caramel_safe_mode_title), style = T.Label)
                Text(stringResource(R.string.caramel_safe_mode_body), style = T.Body.copy(fontSize = 12.sp_))
            }
            GlassButton(stringResource(R.string.caramel_safe_mode_resume), onResume, height = 32)
        }
    }
}

/** "Latest news" and the link to the full list, shared by both layouts. */
@Composable
private fun NewsHeader(state: CaramelLauncherState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.caramel_latest_news), style = T.Title, modifier = Modifier.weight(1f))
        Text(
            stringResource(R.string.caramel_view_all_news),
            style = T.Label.copy(color = C.Text2, fontSize = TSize.Meta),
            modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { state.newsAll = true },
        )
    }
}

/**
 * The latest posts, [columns] to a row.
 *
 * <p>A row of three cards is the design at tablet width; at phone width three equal weights leave a
 * 90dp card that truncates its own title, so the rule drops to one or two and the cards keep their
 * proportions.
 */
@Composable
private fun NewsStrip(state: CaramelLauncherState, columns: Int, modifier: Modifier, gutter: androidx.compose.ui.unit.Dp) {
    val cards = state.news.take(3)
    if (cards.isEmpty()) {
        EmptyState(
            stringResource(R.string.caramel_no_news_title),
            stringResource(R.string.caramel_no_news_body),
            modifier,
            icon = Icons.Rounded.Article,
        )
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gutter)) {
        cards.withIndex().chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                row.forEach { (i, n) -> NewsCard(state, n, newsArt(i), Modifier.weight(1f)) }
                // A short last row must not stretch its cards across the full width.
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The three news-card art gradients, matching the pack's amber / blue / pink rotation. */
private fun newsArt(i: Int): List<Color> = when (i % 3) {
    0 -> listOf(Color(0xFF5A2818), Color(0xFFF5963C))
    1 -> listOf(Color(0xFF182660), Color(0xFF4A5ABE))
    else -> listOf(Color(0xFF541C4C), Color(0xFFF06EA0))
}

@Composable
private fun Hero(state: CaramelLauncherState, onLaunch: () -> Unit, onOpenScreenshots: () -> Unit, modifier: Modifier) {
    DebugRecomposition("hero")
    // A still glow reads as a painted image. A slow breath keeps the hero alive without drawing
    // attention, and it is skipped entirely when the user turned motion off.
    val idle = if (caramelPrefs.motionScale <= 0f) null
        else rememberInfiniteTransition(label = "hero-idle")
    val glow = idle?.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.32f,
        animationSpec = infiniteRepeatable(
            tween(4800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "hero-glow",
    )
    GlassPanel(modifier, RoundedCornerShape(24.dp)) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(
                Brush.radialGradient(
                    listOf(C.Blue.copy(glow?.value ?: 0.28f), Color.Transparent),
                    Offset(size.width * 0.25f, size.height * 0.5f),
                    size.width * 0.5f,
                ),
                center = Offset(size.width * 0.25f, size.height * 0.5f),
                radius = size.width * 0.5f,
            )
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The composition is the design's at full width and compact when the hero is squeezed by a
            // narrow column or a short window: the art is dropped, the launch button takes the width it
            // has, and the action buttons wrap instead of running off the right edge.
            val compact = maxWidth < 560.dp || maxHeight < 240.dp
            val logoSize = if (maxWidth < 680.dp) 156.dp else 196.dp
            Row(
                Modifier.fillMaxSize().padding(
                    horizontal = if (compact) 16.dp else 24.dp,
                    vertical = 10.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 20.dp),
            ) {
                if (!compact) {
                    // The art and the column are siblings in one Row, so the column starts after the
                    // logo instead of being padded to a guessed offset that the centred button could
                    // then overrun (the button used to sit on top of the apple on wide heroes).
                    Image(
                        painterResource(R.drawable.ic_caramel_logo),
                        contentDescription = null,
                        modifier = Modifier.size(logoSize),
                    )
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp, Alignment.CenterVertically),
                ) {
                    state.version?.label?.let { label ->
                        CaramelPill {
                            Box(Modifier.size(6.dp).background(C.Caramel, CircleShape))
                            Text(label, style = T.Label, color = C.Text)
                        }
                    }
                    Text(stringResource(R.string.caramel_ready), style = T.Body)
                    LaunchSplitButton(state, onLaunch, Modifier.fillMaxWidth().widthIn(max = 340.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GlassButton(stringResource(R.string.caramel_profiles), { state.launchMenu = true }, icon = Icons.Rounded.Folder, height = 32)
                        GlassButton(stringResource(R.string.caramel_instances), { state.instanceSettings = true }, icon = Icons.Rounded.Tune, height = 32)
                        GlassButton(stringResource(R.string.caramel_screenshots_title), onOpenScreenshots, icon = Icons.Rounded.PhotoCamera, height = 32)
                    }
                    val line = state.instanceName.ifEmpty { stringResource(R.string.caramel_no_instance) }
                    Text(line, style = T.Caption)
                    if (state.launchBlockReason.isNotEmpty()) {
                        Text(state.launchBlockReason, style = T.Caption.copy(color = C.Caramel))
                    }
                    if (state.launchStatsLine.isNotEmpty()) {
                        Text(state.launchStatsLine, style = T.Caption.copy(fontSize = TSize.Meta))
                    }
                }
            }
        }
    }
}

/** LAUNCH GAME with a split chevron that opens the launch menu, from the pack's `LaunchSplitButton`. */
@Composable
private fun LaunchSplitButton(state: CaramelLauncherState, onLaunch: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.height(72.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(C.GreenLight, C.GreenDark)))
            .background(Brush.verticalGradient(listOf(Color.White.copy(0.22f), Color.Transparent, Color.Transparent)))
            .border(1.dp, Color.White.copy(0.3f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .caramelFocusRing(RoundedCornerShape(18.dp)),
            Alignment.Center,
        ) {
            // A press sinks the button a fraction and springs back on release, so the CTA answers
            // the finger instead of sitting flat while the game is already on its way.
            val launchInteraction = remember { MutableInteractionSource() }
            val pressed by launchInteraction.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                if (pressed && state.launchEnabled && !state.launching) 0.96f else 1f,
                animationSpec = tween(90),
                label = "launch-press",
            )
            Box(
                Modifier.matchParentSize().scale(pressScale)
                    .clickable(
                        interactionSource = launchInteraction,
                        indication = null,
                        enabled = state.launchEnabled && !state.launching,
                        onClick = onLaunch,
                    ),
                Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (state.launching) {
                        CircularProgressIndicator(color = C.OnGreen, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        Text(stringResource(R.string.caramel_launch_game), style = T.Display.copy(fontSize = 19.sp_, color = C.OnGreen))
                        val sub = state.version?.label?.let { stringResource(R.string.caramel_instance_launch_sub, it) } ?: stringResource(R.string.caramel_no_version_installed)
                        Text(sub, style = T.Chip.copy(color = C.OnGreen.copy(0.85f)))
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).height(48.dp).background(C.OnGreen.copy(0.3f)))
        Box(
            Modifier.width(52.dp).fillMaxHeight()
                .clickable(remember { MutableInteractionSource() }, null) { state.launchMenu = !state.launchMenu },
            Alignment.Center,
        ) {
            Icon(
                if (state.launchMenu) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                null, Modifier.size(24.dp), C.OnGreen,
            )
        }
    }
}

@Composable
private fun NewsCard(state: CaramelLauncherState, post: CaramelNewsInfo, art: List<Color>, modifier: Modifier) {
    // Tapping the card opens the News tab with this post featured: the three cards used to be
    // static, so two of the three announcements could not be read at all.
    GlassPanel(
        modifier.clickable(remember { MutableInteractionSource() }, null) {
            state.featuredNewsTitle = post.title
            state.tab = org.chimeramc.client.ui.compose.caramel.CaramelTab.News
        },
        RoundedCornerShape(18.dp),
        elevation = 10.dp,
    ) {
        Column(Modifier.padding(6.dp)) {
            Box(
                Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(13.dp))
                    .background(Brush.verticalGradient(art)),
            ) {
                if (post.imageRes != 0) {
                    Image(
                        painterResource(post.imageRes),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (post.imageRes == 0) {
                    Canvas(Modifier.fillMaxSize()) {
                        val u = 12.dp.toPx()
                        var x = 0f
                        var i = 0
                        while (x < size.width) {
                            val h = size.height * 0.36f + (kotlin.math.sin(i * 0.5) * 18.dp.toPx()).toFloat()
                            drawRect(Color.Black.copy(0.45f), Offset(x, size.height - h), androidx.compose.ui.geometry.Size(u, h))
                            drawRect(Color.White.copy(0.25f), Offset(x, size.height - h), androidx.compose.ui.geometry.Size(u, 3.dp.toPx()))
                            x += u
                            i++
                        }
                    }
                }
            }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(post.title, style = T.Subtitle.copy(fontSize = 13.5.sp_), maxLines = 2)
                if (post.severityLabel.isNotEmpty()) {
                    // A service warning looks like a warning on Home too, not only in the News tab.
                    Text(
                        post.severityLabel,
                        style = T.Label.copy(color = if (post.emergency) C.Red else Color(0xFFFFB300)),
                    )
                }
                Text(post.meta, style = T.Body, maxLines = 2)
                if (post.actionLabel.isNotEmpty() && post.actionUrl.isNotEmpty()) {
                    // The card's own action, so the announcement is one tap from Home too. Same
                    // tone and icon as the News modal's button, so the one announcement wears one
                    // style wherever it appears.
                    val label = post.actionLabel
                    PrimaryButton(
                        label,
                        { state.webTitle = post.title; state.webUrl = post.actionUrl },
                        tone = Tone.Blue,
                        icon = Icons.Rounded.OpenInNew,
                        height = 32,
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendsCard(state: CaramelLauncherState, onRefresh: () -> Unit, modifier: Modifier) {
    DebugRecomposition("friends")
    GlassPanel(modifier.caramelDebugBounds(), RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxSize().padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.caramel_friends), style = T.Title, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.caramel_view_all),
                    style = T.Label.copy(color = C.Text2, fontSize = TSize.Meta),
                    modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { state.friendsAll = true },
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.friendsLoading && state.friends.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(3) { CaramelSkeleton(Modifier.fillMaxWidth()) }
                    }
                } else if (state.friends.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Friends first (online before offline), then the requests, so the card is
                        // not filled by people who have not accepted yet.
                        val shown = state.friends.forHomeCard()
                        shown.forEach { friend ->
                            CaramelFriendRow(friend)
                        }
                        val hidden = state.friends.size - shown.size
                        if (hidden > 0) {
                            Text(
                                "+$hidden",
                                style = T.Label.copy(color = C.Text2, fontSize = TSize.Meta),
                                modifier = Modifier.clickable(
                                    remember { MutableInteractionSource() },
                                    null,
                                ) { state.friendsAll = true },
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier.size(60.dp).clip(CircleShape).background(C.sheen(0.07f))
                            .border(1.dp, C.sheen(0.17f), CircleShape),
                        Alignment.Center,
                    ) { Icon(Icons.Rounded.Group, null, Modifier.size(28.dp), C.Text2) }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        // A load in progress, an expired token or a network error is the reason the
                        // card is empty, so show that reason instead of the "add your first friend"
                        // copy, which reads as "this account has no friends".
                        state.friendsStatus.ifEmpty { stringResource(R.string.caramel_friends_sub) },
                        style = T.Body.copy(fontSize = TSize.Small, textAlign = TextAlign.Center),
                        modifier = Modifier.width(200.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    if (state.friendsFailed) {
                        GlassButton(stringResource(R.string.retry), onRefresh, icon = Icons.Rounded.Refresh)
                    } else {
                        GlassButton(stringResource(R.string.caramel_add_first_friend), { state.addFriend = true }, icon = Icons.Rounded.Add)
                    }
                }
            }
        }
    }
}

