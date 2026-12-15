package org.chimeramc.client.ui.compose.caramel.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.chimeramc.client.R
import org.chimeramc.client.ui.compose.caramel.C
import org.chimeramc.client.ui.compose.caramel.CaramelLauncherState
import org.chimeramc.client.ui.compose.caramel.CaramelModal
import org.chimeramc.client.ui.compose.caramel.CaramelTab
import org.chimeramc.client.ui.compose.caramel.CaramelTextField
import org.chimeramc.client.ui.compose.caramel.T
import org.chimeramc.client.ui.compose.caramel.TSize
import org.chimeramc.client.ui.compose.caramel.caramelFocusRing

/** One row of the search results: what it is called, what it is, and what picking it does. */
private class SearchHit(
    val section: String,
    val title: String,
    val sub: String,
    val icon: ImageVector,
    val run: () -> Unit,
)

/**
 * The launcher's search: one field over the pages, the instances, the mods and the servers.
 *
 * <p>It is a jump list as much as a search — with an empty query it lists the pages, so opening it
 * and pressing the first row is a two-tap way to reach a tab that otherwise lives behind the rail.
 * Picking a row runs its action and closes, which is what makes it a command palette rather than a
 * results page.
 */
@Composable
internal fun CaramelSearchModal(state: CaramelLauncherState, actions: CaramelLauncherHost.Actions) {
    val pages = listOf(
        Triple(CaramelTab.Home, stringResource(R.string.caramel_tab_home), Icons.Rounded.SportsEsports),
        Triple(CaramelTab.Mods, stringResource(R.string.caramel_tab_mods), Icons.Rounded.Extension),
        Triple(CaramelTab.Servers, stringResource(R.string.caramel_tab_servers), Icons.Rounded.Public),
        Triple(CaramelTab.Cosmetics, stringResource(R.string.caramel_tab_cosmetics), Icons.Rounded.ViewInAr),
        Triple(CaramelTab.Replay, stringResource(R.string.caramel_tab_replay), Icons.Rounded.Videocam),
        Triple(CaramelTab.News, stringResource(R.string.caramel_tab_news), Icons.Rounded.Article),
        Triple(CaramelTab.Store, stringResource(R.string.caramel_tab_store), Icons.Rounded.ShoppingCart),
        Triple(CaramelTab.CurseForge, stringResource(R.string.caramel_tab_curseforge), Icons.Rounded.Extension),
        Triple(CaramelTab.Settings, stringResource(R.string.caramel_tab_settings), Icons.Rounded.Settings),
    )
    val sectionPages = stringResource(R.string.caramel_search_section_pages)
    val sectionInstances = stringResource(R.string.caramel_search_section_instances)
    val sectionMods = stringResource(R.string.caramel_search_section_mods)
    val sectionServers = stringResource(R.string.caramel_search_section_servers)
    val empty = stringResource(R.string.caramel_search_empty, state.searchQuery)

    CaramelModal(
        state.searchOpen,
        {
            state.searchOpen = false
            state.searchQuery = ""
        },
        Modifier.size(560.dp, 540.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            CaramelModalHeader(stringResource(R.string.caramel_search), null, {
                state.searchOpen = false
                state.searchQuery = ""
            })
            CaramelTextField(
                state.searchQuery,
                { state.searchQuery = it },
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                placeholder = stringResource(R.string.caramel_search_hint),
                leading = Icons.Rounded.Search,
            )
            Spacer(Modifier.height(12.dp))
            val query = state.searchQuery.trim()
            val hits = remember(query, pages, state.versions, state.mods, state.servers) {
                buildList {
                    val matches = { text: String -> query.isEmpty() || text.contains(query, ignoreCase = true) }
                    pages.filter { matches(it.second) }.forEach { (tab, label, icon) ->
                        add(SearchHit(sectionPages, label, "", icon) { state.tab = tab })
                    }
                    if (query.isNotEmpty()) {
                        state.versions.filter { matches(it.id) }.take(6).forEach { version ->
                            add(
                                SearchHit(sectionInstances, version.id, "", Icons.Rounded.SportsEsports) {
                                    actions.selectVersion(version.id)
                                    state.tab = CaramelTab.Home
                                },
                            )
                        }
                        state.mods.filter { matches(it.name) || matches(it.author) }.take(8).forEach { mod ->
                            add(
                                SearchHit(sectionMods, mod.name, mod.author, Icons.Rounded.Extension) {
                                    state.tab = CaramelTab.Mods
                                    state.selectedMod = mod
                                },
                            )
                        }
                        state.servers.filter { matches(it.name) || matches(it.address) }.take(8).forEach { server ->
                            add(
                                SearchHit(sectionServers, server.name, server.address, Icons.Rounded.Public) {
                                    actions.joinServer(server)
                                },
                            )
                        }
                    }
                }
            }
            if (hits.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(empty, style = T.Body)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(hits.size) { index ->
                        val hit = hits[index]
                        if (index == 0 || hits[index - 1].section != hit.section) {
                            Text(
                                hit.section,
                                style = T.Caption.copy(fontSize = TSize.Meta),
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().height(40.dp)
                                .caramelFocusRing(RoundedCornerShape(10.dp))
                                .background(C.sheen(0f))
                                .clickable(remember { MutableInteractionSource() }, null) {
                                    hit.run()
                                    state.searchOpen = false
                                    state.searchQuery = ""
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(hit.icon, null, Modifier.size(16.dp), C.Caption)
                            Text(hit.title, style = T.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (hit.sub.isNotEmpty()) {
                                Text(
                                    hit.sub,
                                    style = T.Caption,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
