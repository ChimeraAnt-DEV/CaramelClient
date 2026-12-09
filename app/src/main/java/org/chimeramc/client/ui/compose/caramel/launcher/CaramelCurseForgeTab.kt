package org.chimeramc.client.ui.compose.caramel.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.chimeramc.client.R
import org.chimeramc.client.ui.compose.caramel.CaramelAvatarLoader
import org.chimeramc.client.ui.compose.caramel.CurseForgeSection
import org.chimeramc.client.ui.compose.caramel.FilterChip
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelCurseForgeItem
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.GlassButton
import org.chimeramc.client.ui.compose.caramel.GlassPanel
import org.chimeramc.client.ui.compose.caramel.SearchField
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.Tone
import org.chimeramc.client.ui.compose.caramel.PrimaryButton
import org.chimeramc.client.ui.compose.caramel.sp_
import java.util.Locale

/**
 * The CurseForge tab: browse or search the public CurseForge catalogue and import what it returns.
 *
 * <p>CurseForge needs an API key, but not from the user: the client ships its own default key and
 * only exposes the key field under Developer mode.
 *
 * <p>The tab opens on a listing rather than on an empty page: an empty query is a browse, and the
 * section chips ([CurseForgeSection]) are the API's own Bedrock classes, so Add-ons and Texture
 * Packs each show their own catalogue instead of an unfiltered mixture. Results are ranked by
 * downloads, and the ranking is applied again on the client so a row can never read out of order.
 *
 * <p>A result is downloadable only when the API returned a file with a URL. The button is disabled
 * otherwise rather than downloading nothing.
 */
@Composable
fun CaramelCurseForgeScreen(
    state: CaramelLauncherState,
    onBrowse: (CurseForgeSection, String) -> Unit,
    onDownload: (CaramelCurseForgeItem) -> Unit,
    onPage: (Int) -> Unit = {},
    /** Fetches a project's long description (HTML) by id; the callback gets null on failure. */
    onDescription: (Int, (String?) -> Unit) -> Unit = { _, done -> done(null) },
) {
    // The project whose detail page is open, or null for the listing.
    var selected by remember { mutableStateOf<CaramelCurseForgeItem?>(null) }
    // One list state for the listing, so a page change can return it to the top.
    val listState = rememberLazyListState()
    // Moving to another page replaces the rows. Without this the list kept its old scroll offset,
    // so "next page" landed in the middle of the new results and the first ones were off screen.
    // Keyed on the page and on the first row, so it also fires when a search swaps the rows.
    LaunchedEffect(state.curseForgePage, state.curseForgeResults.firstOrNull()?.id) {
        listState.scrollToItem(0)
    }
    // Keyed on the state value: a reset from the host must reach the field, and a bare remember
    // kept the first value forever.
    var query by remember(state.curseForgeQuery) { mutableStateOf(state.curseForgeQuery) }
    // The first visit shows the catalogue instead of an empty page; later visits keep whatever is
    // already on screen so switching tabs does not restart the listing.
    LaunchedEffect(state.curseForgeSection) {
        if (!state.curseForgeSearched && state.curseForgeResults.isEmpty() && !state.curseForgeBusy) {
            onBrowse(state.curseForgeSection, query.trim())
        }
    }
    CaramelPage(stringResource(R.string.caramel_curseforge_title), stringResource(R.string.caramel_curseforge_sub)) {
        val open = selected
        if (open != null) {
            CurseForgeDetail(
                item = open,
                downloading = state.curseForgeDownloadingId == open.id,
                enabled = !state.curseForgeBusy,
                onBack = { selected = null },
                onDownload = { onDownload(open) },
                onDescription = onDescription,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            return@CaramelPage
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            items(CurseForgeSection.entries, key = { it.name }) { section ->
                FilterChip(
                    section.label(),
                    state.curseForgeSection == section,
                    { if (state.curseForgeSection != section) onBrowse(section, query.trim()) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(query, { query = it }, stringResource(R.string.caramel_curseforge_search_hint), Modifier.width(360.dp))
            PrimaryButton(
                stringResource(R.string.caramel_curseforge_search),
                { onBrowse(state.curseForgeSection, query.trim()) },
                Modifier.width(150.dp),
                tone = Tone.Caramel,
                icon = Icons.Rounded.Download,
                height = 40,
                muted = state.curseForgeBusy,
            )
            if (state.curseForgeBusy) {
                CircularProgressIndicator(
                    color = C.Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (state.curseForgeStatus.isNotEmpty()) {
            Text(state.curseForgeStatus, style = T.Body.copy(color = if (state.curseForgeResults.isEmpty()) C.Text2 else C.Caption))
        }
        if (state.curseForgeResults.isEmpty()) {
            EmptyState(
                stringResource(
                    if (state.curseForgeSearched) R.string.caramel_curseforge_no_results_title
                    else R.string.caramel_curseforge_empty_title
                ),
                stringResource(
                    if (state.curseForgeSearched) R.string.caramel_curseforge_no_results_body
                    else R.string.caramel_curseforge_empty_body
                ),
                Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.curseForgeResults, key = { it.id }) { item ->
                    CurseForgeRow(
                        item,
                        downloading = state.curseForgeDownloadingId == item.id,
                        enabled = !state.curseForgeBusy,
                        onDownload = { onDownload(item) },
                        onOpen = { selected = item },
                    )
                }
            }
            if (state.curseForgePageCount > 1) {
                CurseForgePager(
                    page = state.curseForgePage,
                    pageCount = state.curseForgePageCount,
                    enabled = !state.curseForgeBusy,
                    onPage = onPage,
                )
            }
        }
    }
}

/**
 * The page numbers to draw, with -1 standing for a gap.
 *
 * <p>First and last are always shown so the end of the catalogue is one tap away; the window
 * around the current page keeps the row from growing with the result count. Pure, so the rule is
 * unit-tested without a composition.
 */
internal fun pageWindow(current: Int, count: Int, size: Int = 7): List<Int> {
    if (count <= 0) return emptyList()
    if (count <= size) return List(count) { it }
    val out = mutableListOf(0)
    val start = maxOf(1, current - 2)
    val end = minOf(count - 2, current + 2)
    if (start > 1) out.add(-1)
    for (p in start..end) out.add(p)
    if (end < count - 2) out.add(-1)
    out.add(count - 1)
    return out
}

/** The page strip at the bottom of the tab: arrows either side of the page numbers. */
@Composable
private fun CurseForgePager(page: Int, pageCount: Int, enabled: Boolean, onPage: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagerArrow(Icons.Rounded.KeyboardArrowLeft, enabled && page > 0) { onPage(page - 1) }
        pageWindow(page, pageCount).forEach { p ->
            if (p < 0) {
                Text("…", style = T.Label.copy(color = C.Text3), modifier = Modifier.padding(horizontal = 6.dp))
            } else {
                val selected = p == page
                Box(
                    Modifier.size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) C.Caramel.copy(0.28f) else Color.Transparent)
                        .clickable(enabled = enabled && !selected) { onPage(p) },
                    Alignment.Center,
                ) {
                    Text(
                        (p + 1).toString(),
                        style = T.Label.copy(
                            color = if (selected) C.Caramel else C.Text2,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                }
            }
        }
        PagerArrow(Icons.Rounded.KeyboardArrowRight, enabled && page + 1 < pageCount) { onPage(page + 1) }
    }
}

@Composable
private fun PagerArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) C.Text2 else C.Text3.copy(alpha = 0.4f))
    }
}

@Composable
private fun CurseForgeRow(
    item: CaramelCurseForgeItem,
    downloading: Boolean,
    enabled: Boolean,
    onDownload: () -> Unit,
    onOpen: () -> Unit = {},
) {
    GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), elevation = 6.dp) {
        Row(
            // The whole row opens the project's page; the Download button inside keeps its own
            // click, so downloading straight from the list still works.
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CurseForgeThumb(item.logoUrl)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        item.name,
                        style = T.Subtitle.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        stringResource(R.string.caramel_curseforge_downloads, formatCount(item.downloads)),
                        style = T.Caption,
                    )
                }
                Text(
                    if (item.author.isNotEmpty()) stringResource(R.string.caramel_mod_by, item.author) else "",
                    style = T.Caption,
                )
                Text(item.summary, style = T.Body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (downloading) {
                CircularProgressIndicator(
                    color = C.Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                GlassButton(
                    stringResource(R.string.caramel_curseforge_download),
                    onDownload,
                    icon = Icons.Rounded.Download,
                    active = item.downloadable,
                    enabled = enabled && item.downloadable,
                    height = 36,
                )
            }
        }
    }
}

/**
 * A project's own picture, with the CurseForge mark only as the fallback.
 *
 * <p>Every search result carries `logo.thumbnailUrl`; showing a generic mark in its place is what
 * made two different texture packs look identical. The image is fetched off the main thread through
 * the same bounded cache the account avatar uses, so scrolling a listing does not re-download.
 */
@Composable
private fun CurseForgeThumb(url: String, size: Dp = 52.dp) {
    val context = LocalContext.current
    val bitmap = produceState<Bitmap?>(initialValue = null, url) {
        value = if (CaramelAvatarLoader.isLoadable(url)) {
            withContext(Dispatchers.IO) { CaramelAvatarLoader.load(context, url) }
        } else null
    }.value
    Box(
        Modifier.size(size).clip(RoundedCornerShape(13.dp))
            .background(C.Orange.copy(0.16f))
            .border(1.dp, C.Orange.copy(0.5f), RoundedCornerShape(13.dp)),
        Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(size).clip(RoundedCornerShape(13.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Image(
                painterResource(R.drawable.ic_brand_curseforge),
                contentDescription = null,
                modifier = Modifier.size(size * 0.54f),
            )
        }
    }
}

/**
 * One project's page: the picture, the facts the listing already carried, the long description
 * fetched on demand, and the two actions a person wants (download it, or read more on the site).
 *
 * <p>The description is a separate request so opening a page is instant and a failed fetch leaves
 * everything else usable.
 */
@Composable
private fun CurseForgeDetail(
    item: CaramelCurseForgeItem,
    downloading: Boolean,
    enabled: Boolean,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onDescription: (Int, (String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var description by remember(item.id) { mutableStateOf<String?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }
    var loading by remember(item.id) { mutableStateOf(true) }
    LaunchedEffect(item.id) {
        loading = true
        failed = false
        onDescription(item.id) { html ->
            // May arrive on a network thread; snapshot state writes are safe from any thread.
            if (html == null) failed = true else description = htmlToPlainText(html)
            loading = false
        }
    }
    val uriHandler = LocalUriHandler.current
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassButton(
            stringResource(R.string.caramel_curseforge_back),
            onBack,
            icon = Icons.Rounded.KeyboardArrowLeft,
            height = 36,
        )
        GlassPanel(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), elevation = 6.dp) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CurseForgeThumb(item.logoUrl, 84.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.name, style = T.Subtitle.copy(fontWeight = FontWeight.SemiBold))
                        if (item.author.isNotEmpty()) {
                            Text(stringResource(R.string.caramel_mod_by, item.author), style = T.Caption)
                        }
                        Text(
                            stringResource(R.string.caramel_curseforge_downloads, formatCount(item.downloads)),
                            style = T.Caption,
                        )
                        if (item.fileName.isNotEmpty()) {
                            Text(stringResource(R.string.caramel_curseforge_file, item.fileName), style = T.Caption)
                        }
                    }
                }
                Text(item.summary, style = T.Body)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (downloading) {
                        CircularProgressIndicator(color = C.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        PrimaryButton(
                            stringResource(R.string.caramel_curseforge_download),
                            onDownload,
                            Modifier.width(170.dp),
                            tone = Tone.Caramel,
                            icon = Icons.Rounded.Download,
                            height = 40,
                            muted = !(enabled && item.downloadable),
                        )
                    }
                    if (item.websiteUrl.isNotEmpty()) {
                        GlassButton(
                            stringResource(R.string.caramel_curseforge_open_site),
                            { runCatching { uriHandler.openUri(item.websiteUrl) } },
                            height = 40,
                        )
                    }
                }
            }
        }
        Text(stringResource(R.string.caramel_curseforge_description), style = T.Subtitle)
        when {
            loading -> CircularProgressIndicator(color = C.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            failed || description.isNullOrBlank() -> Text(
                stringResource(R.string.caramel_curseforge_description_failed),
                style = T.Body.copy(color = C.Text2),
            )
            else -> Text(description.orEmpty(), style = T.Body)
        }
    }
}

/**
 * A readable plain-text version of the HTML CurseForge returns for a description.
 *
 * <p>Not a renderer: it turns block ends into line breaks, drops every tag, decodes the handful of
 * entities these pages use and caps the length so a huge page cannot stall the composition. Pure,
 * so it is unit-tested.
 */
internal fun htmlToPlainText(html: String, maxChars: Int = 6000): String {
    var text = html
        .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</(p|div|li|h[1-6]|tr|ul|ol)>"), "\n")
        .replace(Regex("(?i)<li[^>]*>"), "• ")
        .replace(Regex("<[^>]+>"), "")
    text = text
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&rsquo;", "’")
    text = text.lines().joinToString("\n") { it.trim() }.replace(Regex("\\n{3,}"), "\n\n").trim()
    return if (text.length > maxChars) text.substring(0, maxChars).trimEnd() + "…" else text
}


/** "1.2M", "34.5k", "912": a download count a person can read at a glance. */
private fun formatCount(value: Long): String {
    if (value >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000.0)
    if (value >= 1_000L) return String.format(Locale.ROOT, "%.1fk", value / 1_000.0)
    return value.toString()
}
