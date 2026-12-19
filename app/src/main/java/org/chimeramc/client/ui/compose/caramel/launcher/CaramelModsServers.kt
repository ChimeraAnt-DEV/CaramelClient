package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import org.chimeramc.client.R
import androidx.compose.ui.unit.dp
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.CaramelModal
import org.chimeramc.client.ui.compose.caramel.CaramelModInfo
import org.chimeramc.client.ui.compose.caramel.CaramelNotice
import org.chimeramc.client.ui.compose.caramel.CaramelServerInfo
import org.chimeramc.client.ui.compose.caramel.CaramelSkeleton
import org.chimeramc.client.ui.compose.caramel.CaramelPullRefresh
import org.chimeramc.client.ui.compose.caramel.caramelFocusRing
import org.chimeramc.client.ui.compose.caramel.CaramelTextField
import org.chimeramc.client.ui.compose.caramel.CaramelToggle
import org.chimeramc.client.ui.compose.caramel.FilterChip
import org.chimeramc.client.ui.compose.caramel.GlassButton
import org.chimeramc.client.ui.compose.caramel.GlassPanel
import org.chimeramc.client.ui.compose.caramel.PrimaryButton
import org.chimeramc.client.ui.compose.caramel.SearchField
import org.chimeramc.client.ui.compose.caramel.ServerIcon
import org.chimeramc.client.ui.compose.caramel.StatusLabel
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.TSize
import org.chimeramc.client.ui.compose.caramel.VersionLabel
import org.chimeramc.client.ui.compose.caramel.sp_

private val accents = listOf(C.Blue, C.Caramel, C.Green, Color(0xFF966EFF))

/**
 * The pack's `Page` header: a display title, a subtitle and optional trailing actions.
 *
 * <p>The actions are measured at their natural width, so on a phone-width page a single header
 * row left the title column a few dozen dp wide — the title wrapped one character per line and the
 * last action fell off the right edge (seen on the Mods tab at 420 dpi). Below [STACKED_HEADER]
 * the actions move to their own wrapping row under the title instead.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaramelPage(
    title: String,
    sub: String,
    actions: @Composable () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < STACKED_HEADER) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeaderText(title, sub)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { actions() }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HeaderText(title, sub, Modifier.weight(1f))
                    actions()
                }
            }
        }
        body()
    }
}

/** Page width below which the header actions wrap under the title rather than sit beside it. */
private val STACKED_HEADER = 900.dp

@Composable
private fun HeaderText(title: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = T.Display)
        Text(sub, style = T.Body.copy(fontSize = TSize.Small))
    }
}

@Composable
private fun IconTile(icon: ImageVector, color: Color, size: Int = 48) =
    Box(
        Modifier.size(size.dp).background(color.copy(0.2f), RoundedCornerShape(14.dp))
            .border(1.dp, color.copy(0.55f), RoundedCornerShape(14.dp)),
        Alignment.Center,
    ) { Icon(icon, null, Modifier.size((size / 2).dp), color) }

/** The Mods screen: search, category chips and a card grid. Tapping a card opens the detail modal. */
@Composable
fun CaramelModsScreen(
    state: CaramelLauncherState,
    onToggle: (CaramelModInfo, Boolean) -> Unit,
    onOpenFolder: () -> Unit,
    onImport: () -> Unit = {},
) {
    var q by remember { mutableStateOf("") }
    var chip by remember { mutableStateOf(0) }
    CaramelPage(
        stringResource(R.string.mods_section_title),
        stringResource(R.string.caramel_mods_sub),
        {
            SearchField(q, { q = it }, stringResource(R.string.caramel_search_mods), Modifier.width(300.dp))
            Spacer(Modifier.width(10.dp))
            GlassButton(
                stringResource(R.string.caramel_mod_catalog),
                { state.modCatalogOpen = true },
                icon = Icons.Rounded.Extension,
                height = 38,
            )
            Spacer(Modifier.width(8.dp))
            PrimaryButton(
                stringResource(R.string.caramel_import_mod),
                onImport,
                icon = Icons.Rounded.Add,
                height = 38,
            )
            Spacer(Modifier.width(8.dp))
            // Icon-only: the header row is already at the screen width, so the label was clipped
            // and its measured width overlapped the neighbouring button.
            GlassButton(null, onOpenFolder, icon = Icons.Rounded.Folder, height = 38)
        },
    ) {
        // The chips filter on the runtime kind the catalogue actually carries. The old
        // Performance/Visual/Utility/Fun labels matched no field on a mod, so selecting one changed
        // nothing — the state was written and never read by the filter.
        val kinds = remember(state.mods) { state.mods.map { it.kind }.distinct().filter { it.isNotBlank() } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(stringResource(R.string.caramel_filter_all), chip == 0, { chip = 0 })
            kinds.forEachIndexed { i, kind ->
                FilterChip(kind.replaceFirstChar { it.uppercaseChar() }, chip == i + 1, { chip = i + 1 })
            }
        }
        val selectedKind = kinds.getOrNull(chip - 1)
        val list = remember(q, chip, state.mods) {
            state.mods.filter {
                (selectedKind == null || it.kind == selectedKind) &&
                    (q.trim().isEmpty() || it.name.contains(q.trim(), ignoreCase = true))
            }
        }
        if (list.isEmpty()) {
            EmptyState(stringResource(R.string.caramel_no_mods_title), stringResource(R.string.caramel_no_mods_body), Modifier.fillMaxSize())
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(270.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // No key: two mods may share a display name, and a duplicate key crashes the grid.
                items(list) { m ->
                    GlassPanel(
                        Modifier.fillMaxWidth().height(218.dp)
                            .caramelFocusRing(RoundedCornerShape(20.dp))
                            .clickable(remember { MutableInteractionSource() }, null) { state.selectedMod = m },
                        RoundedCornerShape(20.dp),
                        elevation = 8.dp,
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconTile(modIcon(m), accents[modIconIndex(m)], 48)
                                Column {
                                    Text(m.name, style = T.Subtitle)
                                    Text(stringResource(R.string.caramel_mod_by, m.author), style = T.Body)
                                }
                            }
                            Text(m.description, style = T.Body, maxLines = 3)
                            if (!m.runnable) {
                                StatusLabel(stringResource(R.string.caramel_state_preview_only), C.Orange)
                            } else {
                                StatusLabel(stringResource(if (m.enabled) R.string.caramel_state_enabled else R.string.caramel_state_disabled), if (m.enabled) C.Green else C.Text2)
                            }
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.caramel_mod_version, m.version), style = T.Caption, modifier = Modifier.weight(1f))
                                CaramelToggle(m.enabled, { onToggle(m, it) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The mod catalogue: the columned, CurseForge-shaped landing page the Mods tab links to.
 *
 * <p>The catalogue is not shipped, so this is deliberately a preview rather than a fake store: the
 * cards are the real categories the instance's mods already carry, each counted from the live list,
 * and the badge says "Coming soon" instead of pretending a download exists.
 */
@Composable
fun CaramelModCatalogModal(state: CaramelLauncherState) {
    CaramelModal(state.modCatalogOpen, { state.modCatalogOpen = false }, Modifier.size(980.dp, 680.dp)) {
        Column(Modifier.fillMaxSize()) {
            CaramelModalHeader(
                stringResource(R.string.caramel_mod_catalog_title),
                stringResource(R.string.caramel_mod_catalog_sub),
                { state.modCatalogOpen = false },
            ) {
                GlassButton(
                    stringResource(R.string.caramel_mod_catalog_soon),
                    {},
                    icon = Icons.Rounded.Extension,
                    height = 32,
                    enabled = false,
                )
            }
            CaramelRule()
            Column(
                Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GlassPanel(Modifier.fillMaxWidth().height(112.dp), RoundedCornerShape(22.dp)) {
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.horizontalGradient(listOf(C.Caramel.copy(0.26f), C.Blue.copy(0.10f))),
                        ),
                    )
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 26.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        IconTile(Icons.Rounded.Extension, C.Caramel, 56)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.caramel_mod_catalog_soon), style = T.Title)
                            Text(
                                stringResource(R.string.caramel_mod_catalog_body),
                                style = T.Body.copy(fontSize = TSize.Small),
                            )
                        }
                    }
                }
                val kinds = remember(state.mods) {
                    state.mods.map { it.kind }.filter { it.isNotBlank() }.distinct()
                        .ifEmpty { listOf("Performance", "Visual", "Utility", "PvP", "Cosmetics", "HUD") }
                }
                LazyVerticalGrid(
                    GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(kinds) { kind ->
                        val count = state.mods.count { it.kind.equals(kind, ignoreCase = true) }
                        // Content-sized rather than a fixed 158 dp: on a phone in landscape the
                        // grid is only ~90 dp tall, so a fixed card was always cut mid-badge.
                        GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    IconTile(Icons.Rounded.Extension, accents[kind.hashCode().and(0x7fffffff) % accents.size], 42)
                                    Column(Modifier.weight(1f)) {
                                        Text(kind.replaceFirstChar { it.uppercaseChar() }, style = T.Subtitle)
                                        Text(
                                            stringResource(R.string.caramel_mod_catalog_category_count, count),
                                            style = T.Caption,
                                        )
                                    }
                                }
                                StatusLabel(stringResource(R.string.caramel_mod_catalog_soon), C.Orange)
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.caramel_mod_catalog_footer),
                    style = T.Caption,
                    color = C.Text3,
                )
            }
        }
    }
}

private fun modIcon(m: CaramelModInfo): ImageVector = listOf(
    Icons.Rounded.Extension, Icons.Rounded.Bolt, Icons.Rounded.Place, Icons.Rounded.Dashboard,
)[modIconIndex(m)]

private fun modIconIndex(m: CaramelModInfo): Int = (m.name.hashCode() and 0x7fffffff) % 4

/** The Servers screen: a featured banner over the saved-server rows. */
@Composable
fun CaramelServersScreen(
    state: CaramelLauncherState,
    onJoin: (CaramelServerInfo) -> Unit,
    onFavourite: (CaramelServerInfo) -> Unit,
    onAddServer: () -> Unit,
    onDeleteServer: (CaramelServerInfo) -> Unit,
    onRefresh: () -> Unit = {},
) {
    val saved = state.servers.filter { !it.featured }
    val defaults = state.servers.filter { it.featured }
    // Sharing an address is the one server action that has nowhere else to live: the row already
    // holds join, favourite and delete, and copying is how players invite each other.
    val clipboard = LocalClipboardManager.current
    val copied = stringResource(R.string.caramel_server_address_copied)
    val copy: (CaramelServerInfo) -> Unit = { s ->
        clipboard.setText(AnnotatedString("${s.address}:${s.port}"))
        state.notice = CaramelNotice(copied)
    }
    CaramelPage(
        stringResource(R.string.servers_category),
        stringResource(R.string.caramel_servers_sub),
        {
            PrimaryButton(
                stringResource(R.string.caramel_add_server),
                onAddServer,
                icon = Icons.Rounded.Add,
                height = 38,
            )
        },
    ) {
        val featured = saved.firstOrNull() ?: defaults.firstOrNull()
        if (featured != null) {
            GlassPanel(Modifier.fillMaxWidth().height(180.dp), RoundedCornerShape(24.dp)) {
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(C.Blue.copy(0.28f), C.Caramel.copy(0.16f)))))
                Row(Modifier.fillMaxSize().padding(36.dp), verticalAlignment = Alignment.CenterVertically) {
                    ServerIcon(accents[0], 74, iconKey = featured.iconKey)
                    Spacer(Modifier.width(22.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(featured.name, style = T.Display.copy(fontSize = TSize.Hero))
                        Text(featured.address, style = T.Body.copy(fontSize = TSize.Base))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (featured.featured) StatusLabel(stringResource(R.string.caramel_featured), C.Caramel)
                            featured.online?.let { StatusLabel(stringResource(R.string.caramel_players_online, it), C.Green) }
                            VersionLabel(featured.version)
                        }
                    }
                    PrimaryButton(stringResource(R.string.caramel_join_server), { onJoin(featured) }, Modifier.width(176.dp), icon = Icons.Rounded.PlayArrow)
                }
            }
        }
        if (state.servers.isEmpty()) {
            EmptyState(stringResource(R.string.caramel_no_servers_title), stringResource(R.string.caramel_no_servers_body), Modifier.fillMaxWidth().weight(1f))
        } else {
            CaramelPullRefresh(
                refreshing = state.serversRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (saved.isNotEmpty()) {
                        item { ServerSectionHeader(stringResource(R.string.caramel_saved_servers), saved.size) }
                        items(saved, key = { it.address + ":" + it.port + ":saved" }) { s ->
                            ServerRow(s, accents[0], onJoin, onFavourite, onDeleteServer, copy, Modifier.animateItem())
                        }
                    }
                    if (defaults.isNotEmpty()) {
                        item { ServerSectionHeader(stringResource(R.string.caramel_default_servers), defaults.size) }
                        items(defaults, key = { it.address + ":" + it.port + ":default" }) { s ->
                            ServerRow(s, accents[1], onJoin, onFavourite, onDeleteServer, copy, Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

/** A section title with its server count, so "saved" and "default" never blur together. */
@Composable
private fun ServerSectionHeader(title: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = T.Subtitle.copy(fontSize = 14.sp_))
        Text("$count", style = T.Caption)
    }
}

/** One server row: its mark, name, address, the status labels, a star and the join action. */
@Composable
private fun ServerRow(
    s: CaramelServerInfo,
    accent: Color,
    onJoin: (CaramelServerInfo) -> Unit,
    onFavourite: (CaramelServerInfo) -> Unit,
    onDelete: (CaramelServerInfo) -> Unit,
    onCopy: (CaramelServerInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassPanel(modifier.fillMaxWidth().height(80.dp), RoundedCornerShape(20.dp), elevation = 6.dp) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ServerIcon(accent, 52, iconKey = s.iconKey)
            Column(Modifier.weight(1f)) {
                Text(s.name, style = T.Subtitle.copy(fontSize = TSize.Title))
                Row(
                    Modifier.clickable(remember { MutableInteractionSource() }, null) { onCopy(s) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.address, style = T.Body)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(12.dp), C.Caption)
                }
            }
            if (s.featured) StatusLabel(stringResource(R.string.caramel_default), C.Caramel)
            s.online?.let { Text(stringResource(R.string.caramel_players_online, it), style = T.Label) }
            if (s.online != null) {
                Icon(Icons.Rounded.Wifi, null, Modifier.size(18.dp), C.Green)
            } else if (!s.checked) {
                // A real wait: the RakNet sweep is in flight, so a shimmer is honest here where a
                // static "Checking…" label reads as a stuck row.
                CaramelSkeleton(Modifier.width(58.dp), height = 12.dp)
            } else {
                Text(stringResource(R.string.server_ping_offline), style = T.Caption)
            }
            s.ping?.let { Text(stringResource(R.string.caramel_ping_ms, it), style = T.Body) }
            VersionLabel(s.version)
            GlassButton(
                null,
                { onFavourite(s) },
                icon = if (s.favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                active = s.favourite,
                height = 36,
                description = stringResource(
                    if (s.favourite) R.string.server_unfavourite else R.string.server_favourite,
                    s.name,
                ),
            )
            if (!s.featured) {
                GlassButton(
                    null,
                    { onDelete(s) },
                    icon = Icons.Rounded.DeleteOutline,
                    danger = true,
                    height = 36,
                    description = stringResource(R.string.delete),
                )
            }
            GlassButton(stringResource(R.string.caramel_join), { onJoin(s) }, icon = Icons.Rounded.PlayArrow, height = 36)
        }
    }
}

/**
 * The add-server modal.
 *
 * <p>There was no launcher-side editor at all: "add server" opened the game's data folder and asked
 * the user to hand-edit {@code external_servers.txt}. This collects the name, address and port and
 * writes them through [org.chimeramc.client.core.content.ServerManager], the same file the game
 * reads, and reports which of added / duplicate / failed actually happened.
 */
@Composable
fun CaramelAddServerModal(state: CaramelLauncherState, actions: CaramelLauncherHost.Actions) {
    CaramelModal(state.addServer, { state.addServer = false; actions.resetAddServer() }, Modifier.size(460.dp, 470.dp)) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.caramel_add_server_title), style = T.Title.copy(fontSize = 18.sp_))
                    Text(stringResource(R.string.caramel_add_server_sub), style = T.Body)
                }
                GlassButton(null, { state.addServer = false; actions.resetAddServer() }, icon = Icons.Rounded.Close, height = 32, description = stringResource(R.string.close))
            }
            CaramelField(stringResource(R.string.server_name_hint)) {
                CaramelTextField(state.serverDraftName, { state.serverDraftName = it }, Modifier.fillMaxWidth(), stringResource(R.string.server_name_hint), Icons.Rounded.Dns)
            }
            CaramelField(stringResource(R.string.server_ip_hint)) {
                CaramelTextField(state.serverDraftAddress, { state.serverDraftAddress = it }, Modifier.fillMaxWidth(), stringResource(R.string.server_ip_hint), Icons.Rounded.Public)
            }
            CaramelField(stringResource(R.string.server_port_hint)) {
                CaramelTextField(state.serverDraftPort, { state.serverDraftPort = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), "19132", Icons.Rounded.Numbers)
            }
            if (state.addServerError.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Red.copy(0.11f))
                        .border(1.dp, C.Red.copy(0.4f), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Close, null, Modifier.size(15.dp), C.Red)
                    Text(state.addServerError, style = T.Label.copy(fontWeight = FontWeight.Medium, fontSize = TSize.Small))
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassButton(stringResource(R.string.cancel), { state.addServer = false; actions.resetAddServer() }, Modifier.width(140.dp), height = 38)
                PrimaryButton(
                    stringResource(if (state.addServerRunning) R.string.adding_server else R.string.caramel_add),
                    { actions.submitAddServer() },
                    Modifier.weight(1f),
                    height = 38,
                    icon = Icons.Rounded.Add,
                )
            }
        }
    }
}

/**
 * The shared empty state: an icon, one sentence and at most one action.
 *
 * <p>Every screen used to draw its own variant, so "nothing here" looked like a different product
 * on each tab. The optional action is what turns a dead end into a next step.
 */
@Composable
internal fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    GlassPanel(modifier, RoundedCornerShape(20.dp), elevation = 6.dp) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(30.dp), C.Caption)
                Spacer(Modifier.height(10.dp))
            }
            Text(title, style = T.Subtitle, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(body, style = T.Body, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                GlassButton(actionLabel, onAction, height = 36)
            }
        }
    }
}
