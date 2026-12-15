package org.chimeramc.client.ui.compose.caramel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * The launcher's plain-data shapes, ported from the pack's `data/Models.kt`.
 *
 * <p>The pack ships its own `Versions`, `ExampleMods` and `ExampleServers` here. Those are
 * stand-ins for a demo and are not carried over: the honesty rule forbids drawing a number or a
 * name the client has not actually measured or fetched, so every list this file describes is
 * filled by the activity from a real manager. What stays is the shape and the enumerations, so the
 * screens are a pure function of a small immutable value and can be tested on the JVM.
 */

/** A version's release channel, which is what the green/orange chip on a version row shows. */
enum class CaramelChannel(val label: String, val color: Color) {
    Release("Release", CaramelColors.Green),
    Beta("Beta", CaramelColors.Orange),
}

/**
 * One selectable game version. [beta] drives the channel chip.
 *
 * <p>[id] is the identity the host selects by (the version code, or the folder when that is empty);
 * [label] is what the player reads. They differ for an imported instance whose folder is a UUID:
 * showing [id] there put a UUID on a player row, so the row shows the resolved Minecraft version
 * instead.
 */
data class CaramelVersion(val id: String, val beta: Boolean, val label: String = id) {
    val channel: CaramelChannel get() = if (beta) CaramelChannel.Beta else CaramelChannel.Release
}

/**
 * The preloaders a game can be started with.
 *
 * <p>[Bedrock] is the shipped SweetLoader path. [Rust] is RustyLoader, built from the
 * `rustyloader` submodule as a second, independent library. Both export the same JNI surface, so
 * the launcher loads exactly the one selected here and never both in one process.
 *
 * <p>[Lightning] is named but unavailable: it has not been built, and offering it as a working
 * option would be a lie the launch could not keep. [Road] is still in development. Unlike the
 * unavailable choice it is clickable, because pressing it is how the user is told what is
 * happening: the tile shakes, its timer turns red and the launcher raises a notice naming the
 * development state.
 */
enum class CaramelLoader(
    val title: String,
    val available: Boolean,
    val inDevelopment: Boolean = false,
    /** The `System.loadLibrary` name this choice selects. */
    val library: String = "sweetloader",
) {
    Bedrock("SweetLoader", true),
    Rust("RustyLoader", true, library = "rustyloader"),
    Lightning("LightningLoader", false),
    Road("RoadLoader", false, inDevelopment = true);

    companion object {
        /** The tile for a saved `System.loadLibrary` name; SweetLoader when it is unknown. */
        @JvmStatic
        fun fromLibrary(library: String?): CaramelLoader =
            entries.firstOrNull { it.library == library } ?: Bedrock
    }
}

/** The instance profile mode: a shared "Open" profile or an isolated one. */
enum class CaramelProfileMode(val title: String, val desc: String, val label: String, val locked: Boolean) {
    Open("Open Instance Profile", "Shares worlds and settings", "Unlocked", false),
    Isolated("Isolated Instance Profile", "Separate files and mods", "Locked", true),
}

/** The launcher tabs the pack's sidebar carries, plus the CurseForge browser. */
enum class CaramelTab { Home, Mods, Servers, Cosmetics, Replay, News, Store, CurseForge, Settings }

/**
 * The Quick Play tiles: the starred servers first, then the rest in their saved order.
 *
 * <p>A star is the pin. Before this the row was simply the first eight servers in stored order, so
 * starring a server did nothing to where it appeared and a favourite could be pushed off the row
 * by servers the user never opens.
 */
object CaramelQuickPlay {
    const val SLOTS = 8

    fun order(servers: List<CaramelServerInfo>): List<CaramelServerInfo> =
        servers.sortedByDescending { it.favourite }.take(SLOTS)
}

/**
 * Applies the user's saved page order to the built-in list.
 *
 * <p>Kept as a pure function over names so it can be tested without a composition, and so a build
 * that adds a page does not need a migration: a saved name that no longer exists is dropped, and a
 * page the save has never heard of keeps its built-in position at the end.
 */
object CaramelTabOrder {
    fun order(names: List<String>, saved: List<String>): List<String> {
        if (saved.isEmpty()) return names
        val known = names.toSet()
        val ordered = saved.filter { known.contains(it) }.distinct()
        return ordered + names.filterNot { ordered.contains(it) }
    }

    /** Moves one page up or down, returning the whole order. */
    fun move(names: List<String>, name: String, up: Boolean): List<String> {
        val index = names.indexOf(name)
        if (index < 0) return names
        val target = if (up) index - 1 else index + 1
        if (target < 0 || target >= names.size) return names
        val out = names.toMutableList()
        out.removeAt(index)
        out.add(target, name)
        return out
    }
}

/**
 * A transient in-app notice — the launcher's toast.
 *
 * <p>[text] is already-resolved display text (the caller reads the string resource), and [warning]
 * picks the leading mark: a red "!" in a rounded square for something that did not work, a blue
 * check for something that did. The notice clears itself, so a caller only ever raises one.
 */
data class CaramelNotice @JvmOverloads constructor(
    val text: String,
    val warning: Boolean = false,
)

/** One mod row: the fields the Mods grid and the instance-settings list draw. */
data class CaramelModInfo(
    val name: String,
    val author: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    /** The runtime label from [org.chimeramc.client.core.mods.ModRowPresentation.kindOf]. */
    val kind: String = "unknown",
    /**
     * Whether the mod's runtime is actually wired into the client. A `.universe` / `.singularity`
     * package is listed and toggleable but cannot run until the SweetLoader host table ships, so the
     * row shows "preview only" rather than a green "Enabled" that lies.
     */
    val runnable: Boolean = true,
    /** The manager's stable id. Toggling must use this, not the display name. */
    val id: String = name,
)

/** One saved server: what the Servers tab draws. [online] and [ping] are only set when measured. */
data class CaramelServerInfo(
    val name: String,
    val address: String,
    val port: Int,
    val online: Int?,
    val ping: Int?,
    /** The game version the server advertised, empty until a ping measured one. */
    val version: String,
    val favourite: Boolean,
    /** The icon key from [org.chimeramc.client.core.content.ServerIconCatalog], empty when none. */
    val iconKey: String,
    /** True for a shipped default server, false for one the user saved. */
    val featured: Boolean,
    /** True once a ping has been attempted, so the row can tell "checking" from "offline". */
    val checked: Boolean = false,
)

/** What kind of cosmetic a tile is, which is the Cosmetics screen's filter chip. */
enum class CaramelCosmeticKind(val chip: String) {
    Cape("Capes"),
    Wings("Wings"),
    Hat("Hats"),
    Pet("Pets"),
}

/** One cosmetic tile: the Cosmetics grid draws these from the real catalogue. */
data class CaramelCosmeticInfo(
    val id: String,
    val name: String,
    val kind: CaramelCosmeticKind,
    val equipped: Boolean,
    val owned: Boolean,
    val favourite: Boolean,
)

/** One news post: the News screen and the news modal both draw these. */
data class CaramelNewsInfo @JvmOverloads constructor(
    val title: String,
    val summary: String,
    val meta: String,
    val featured: Boolean,
    /**
     * An optional in-app action: the button's label, empty when the post has none.
     *
     * <p>A post with a label and a [actionUrl] draws a button that opens the page in the launcher's
     * own WebView, so a link never throws the user out to a browser.
     */
    val actionLabel: String = "",
    val actionUrl: String = "",
    /**
     * The post's banner drawable, or 0 when it has none.
     *
     * <p>A post with a banner paints it; a post without one keeps the generated gradient, so the
     * card never shows an empty hole where art is missing.
     */
    val imageRes: Int = 0,
    /**
     * The severity badge text ("Emergency" / "Urgent"), empty for an ordinary post.
     *
     * <p>Only the emergency-news channel sets this: a bundled changelog entry is never urgent, and
     * a badge on every card would stop meaning anything.
     */
    val severityLabel: String = "",
    /** Whether [severityLabel] is the emergency one, which draws red instead of amber. */
    val emergency: Boolean = false,
)

/**
 * One CurseForge project, as the CurseForge tab draws it.
 *
 * <p>[fileId] and [downloadUrl] are the newest file the API returned. A project with no file is
 * still listed (it exists) but its Download button is disabled rather than pretending there is
 * something to fetch.
 */
data class CaramelCurseForgeItem @JvmOverloads constructor(
    val id: Int,
    val name: String,
    val summary: String,
    val author: String,
    val downloads: Long,
    val logoUrl: String = "",
    val fileId: Int = 0,
    val fileName: String = "",
    val downloadUrl: String = "",
    val websiteUrl: String = "",
) {
    val downloadable: Boolean get() = downloadUrl.isNotEmpty()
}

/** One captured screenshot: the Screenshots modal draws these from the instance's folder. */
data class CaramelScreenshotInfo(
    val name: String,
    val path: String,
)

/** One group of release notes: a heading and the lines under it. */
data class CaramelReleaseSection(
    val title: String,
    val lines: List<String>,
)

/**
 * The current release's notes, shown by the Release notes popup.
 *
 * <p>Filled from the bundled `launcher/changelog.json` (the same document the first-run card reads)
 * and the running build's own version, so the popup describes the build the user is on rather than a
 * hard-coded list. [isEmpty] is true when the document carried nothing to show.
 */
data class CaramelReleaseNotes(
    val version: String,
    val headline: String,
    val summary: String,
    val dateLine: String,
    val sections: List<CaramelReleaseSection>,
) {
    val isEmpty: Boolean
        get() = headline.isEmpty() && summary.isEmpty() && sections.isEmpty()
}

/** One Xbox Live friend: the Friends card and modal draw these from PeopleHub. */
/**
 * How the signed-in account and this one relate on Xbox Live.
 *
 * <p>Xbox has no request object: a follow that is not returned is a request. Without this the three
 * cases drew identically, so a request - either direction - looked like a friend, and the requests
 * screen had nothing to be wrong about.
 */
enum class CaramelFriendRelation { FRIEND, REQUEST_RECEIVED, REQUEST_SENT }

data class CaramelFriendInfo(
    val xuid: String,
    val gamertag: String,
    val avatarUrl: String,
    val online: Boolean,
    val presence: String,
    /**
     * True when this account has been heard on a Caramel-only protocol, so the row may wear the
     * Caramel badge. False for an ordinary Xbox account, which is the honest answer: the badge is a
     * claim that the account runs CaramelClient, and only a Caramel channel is evidence of that.
     */
    val caramel: Boolean = false,
    /** Whether this account is a mutual friend or a request in either direction. */
    val relation: CaramelFriendRelation = CaramelFriendRelation.FRIEND,
)

/**
 * The launcher's whole mutable state, as the pack's `LauncherState` is.
 *
 * <p>Every list defaults to empty and every count to zero: the screens then draw their empty state
 * rather than a fabricated row. The activity fills them from the live managers.
 */
@androidx.compose.runtime.Stable
class CaramelLauncherState {
    var tab by mutableStateOf(CaramelTab.Home)

    var versions by mutableStateOf<List<CaramelVersion>>(emptyList())
    var version by mutableStateOf<CaramelVersion?>(null)
    var loader by mutableStateOf(CaramelLoader.Bedrock)
    var profile by mutableStateOf(CaramelProfileMode.Isolated)

    var instanceName by mutableStateOf("")
    /** The free-form note the user keeps on the selected instance, empty when none. */
    var instanceNotes by mutableStateOf("")
    /**
     * True when the last crash left the mods disabled and the user has not re-enabled them yet.
     *
     * <p>The Home screen shows a banner while this is set: without it, a launch with every mod off
     * looks like the mods silently vanished.
     */
    var safeModeActive by mutableStateOf(false)
    var accountName by mutableStateOf("")
    var signedIn by mutableStateOf(false)

    /** The signed-in account's profile picture URL (Xbox), empty when unknown or signed out. */
    var accountAvatarUrl by mutableStateOf("")
    /**
     * How many instances the launcher knows about — installed plus imported custom ones.
     *
     * <p>This is the number the title bar shows. It used to be a running-game flag, so it read
     * "0 instances" for every user who was not mid-game, which is everyone almost all of the time.
     */
    var instancesCount by mutableStateOf(0)
    var launchEnabled by mutableStateOf(false)
    /**
     * The measured launch record — attempts, success rate and average time to first frame — as one
     * short line, empty when no launch has been recorded yet.
     */
    var launchStatsLine by mutableStateOf("")
    /**
     * Why the Play button is off, in the user's words; empty when it is on.
     *
     * <p>A greyed-out button with no sentence beside it reads as a bug. The preflight already
     * knows the exact reason, so the hero says it instead of leaving the user to guess.
     */
    var launchBlockReason by mutableStateOf("")
    var launching by mutableStateOf(false)

    var mods by mutableStateOf<List<CaramelModInfo>>(emptyList())

    /** The selected instance's resource-pack folder entries, as display names. */
    var resourcePacks by mutableStateOf<List<String>>(emptyList())
    var servers by mutableStateOf<List<CaramelServerInfo>>(emptyList())
    var cosmetics by mutableStateOf<List<CaramelCosmeticInfo>>(emptyList())
    var news by mutableStateOf<List<CaramelNewsInfo>>(emptyList())
    var screenshots by mutableStateOf<List<CaramelScreenshotInfo>>(emptyList())
    var friends by mutableStateOf<List<CaramelFriendInfo>>(emptyList())

    /** A status line for the friends list: "loading", an error reason, or empty when loaded. */
    var friendsStatus by mutableStateOf("")

    /** True when [friendsStatus] is a failure the user can retry, not a loading line. */
    var friendsFailed by mutableStateOf(false)

    /** True while the PeopleHub read is in flight, so the card can draw placeholders. */
    var friendsLoading by mutableStateOf(false)

    /** True while a pull-to-refresh ping sweep is in flight. */
    var serversRefreshing by mutableStateOf(false)

    /**
     * True while a modal is over the page.
     *
     * <p>The dropdowns ([appMenu], [accountMenu]) are not modals: they float beside their button and
     * the page under them must stay sharp. Everything here covers the page, so the page blurs.
     */
    val anyModalOpen: Boolean
        get() = launchMenu || instanceSettings || launcherSettings || screenshotsModal || friendsAll ||
            newsAll || aboutOpen || releaseNotesOpen || addFriend || addAccount || accountSettings ||
            modsFolderOpen || modCatalogOpen || signInWebOpen || webUrl.isNotEmpty() || searchOpen

    var launchMenu by mutableStateOf(false)
    var instanceSettings by mutableStateOf(false)
    var accountMenu by mutableStateOf(false)
    var addFriend by mutableStateOf(false)
    var launcherSettings by mutableStateOf(false)
    var appMenu by mutableStateOf(false)
    var screenshotsModal by mutableStateOf(false)

    /** Whether the search palette is open, and what has been typed into it. */
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var friendsAll by mutableStateOf(false)

    /** Whether the "View all news" modal is open. */
    var newsAll by mutableStateOf(false)

    /** The post the News screen shows in its featured slot; empty means "the newest featured". */
    var featuredNewsTitle by mutableStateOf("")

    /**
     * The current release's notes, shown by the Release notes popup.
     *
     * <p>Read once from the bundled changelog when the launcher mounts, so the menu item is a
     * property of the build rather than something re-read on every open.
     */
    var releaseNotes by mutableStateOf(CaramelReleaseNotes("", "", "", "", emptyList()))

    /** Whether the Release notes popup is open. */
    var releaseNotesOpen by mutableStateOf(false)

    /** Whether the About modal is open. */
    var aboutOpen by mutableStateOf(false)

    /**
     * The page the in-app browser is showing, empty when it is closed.
     *
     * <p>A news post's link opens here rather than in the system browser, so the user stays in the
     * launcher. The host fills [webTitle] with the page's own name.
     */
    var webUrl by mutableStateOf("")

    /** The title shown on the in-app browser's header, empty falls back to the URL. */
    var webTitle by mutableStateOf("")
    var addAccount by mutableStateOf(false)
    var accountSettings by mutableStateOf(false)

    /** The three account-privacy switches, loaded from settings and saved by the host. */
    var accountShowOnline by mutableStateOf(true)
    var accountAllowRequests by mutableStateOf(true)
    var accountShareActivity by mutableStateOf(false)

    /** The selected mod row, or null when the detail modal is closed. */
    var selectedMod by mutableStateOf<CaramelModInfo?>(null)

    /** The selected screenshot row, or null when the Screenshots modal is closed. */
    var selectedScreenshot by mutableStateOf<CaramelScreenshotInfo?>(null)

    /** Whether the instance's files can be repaired or deleted; false for the built-in version. */
    var instanceEditable by mutableStateOf(false)

    /** A status line shown while a long action (sign-in, repair) is running; empty when idle. */
    var busyMessage by mutableStateOf("")

    /** Import progress, 0-100, or -1 when no instance import is running. */
    var importProgress by mutableStateOf(-1)

    /** The Microsoft device code shown in the add-account modal, empty when no sign-in is running. */
    var deviceCode by mutableStateOf("")

    /** The page the code is entered on, with the code pre-filled; empty until a code is issued. */
    var deviceCodeUrl by mutableStateOf("")

    /** Whether a sign-in is in flight, so the modal can show progress rather than a dead button. */
    var signInRunning by mutableStateOf(false)

    /** Why the last sign-in attempt failed, empty when it has not failed. */
    var signInError by mutableStateOf("")

    /**
     * True while the sign-in modal is showing the in-app Microsoft page.
     *
     * <p>The device-code flow used to hand the user to the system browser the moment Microsoft
     * issued a code, so they left the launcher to finish signing in. The launcher already hosts its
     * own WebView for news links; the sign-in page opens in that same in-app surface instead, and
     * this flag is what makes the modal swap from the code panel to the page.
     */
    var signInWebOpen by mutableStateOf(false)

    /** The gamertag typed into the Add friend modal. */
    var friendQuery by mutableStateOf("")

    /** Whether a gamertag lookup is in flight, so the modal can show progress. */
    var friendSearchRunning by mutableStateOf(false)

    /** The account the last lookup resolved, or null when nothing has matched yet. */
    var friendFound by mutableStateOf<CaramelFoundUser?>(null)

    /** Whether the found account is a confirmed Caramel user, so the badge is honest. */
    var friendFoundIsCaramel by mutableStateOf(false)

    /** Why the last lookup found nothing, empty when it has not failed. */
    var friendSearchError by mutableStateOf("")

    /** Whether the follow request for [friendFound] is in flight. */
    var friendRequestRunning by mutableStateOf(false)

    /** The result line shown after a follow attempt, empty when idle. */
    var friendRequestResult by mutableStateOf("")

    /** Whether the follow request succeeded, so the result line can be tinted. */
    var friendRequestSucceeded by mutableStateOf(false)

    /** Whether the in-app mods-folder browser is open. */
    var modsFolderOpen by mutableStateOf(false)

    /** Whether the mod-catalogue modal is open. The catalogue itself is not shipped yet. */
    var modCatalogOpen by mutableStateOf(false)

    /** Whether the Add server modal is open. */
    var addServer by mutableStateOf(false)

    /**
     * The in-app notice currently on screen, or null when none is.
     *
     * <p>This is the launcher's toast: a transient line that appears over the frame and clears
     * itself. It is deliberately part of the state so a host action can raise one from anywhere.
     */
    var notice by mutableStateOf<CaramelNotice?>(null)

    /** The name typed into the Add server modal. */
    var serverDraftName by mutableStateOf("")

    /** The address typed into the Add server modal. */
    var serverDraftAddress by mutableStateOf("")

    /** The port typed into the Add server modal, as text so the field can be cleared. */
    var serverDraftPort by mutableStateOf("")

    /** Whether an add-server write is in flight, so the button shows progress. */
    var addServerRunning by mutableStateOf(false)

    /** Why the last add-server attempt failed, empty when it has not failed. */
    var addServerError by mutableStateOf("")

    /** The folder the browser is currently showing, as a path relative to the mods root. */
    var modsFolderPath by mutableStateOf("/")

    /** The entries in the folder the browser is showing. */
    var modsFolderEntries by mutableStateOf<List<CaramelFileEntry>>(emptyList())

    /** Whether the browser can go up a level (false at the mods root). */
    var modsFolderCanGoUp by mutableStateOf(false)

    /**
     * The instance's performance settings, keyed by [org.chimeramc.client.core.minecraft.PerfFeatureCatalog]
     * feature id. A missing entry means the instance's options file has no such key yet, so the tab
     * draws the feature's own default rather than a fabricated reading.
     */
    var perfValues by mutableStateOf<Map<String, String>>(emptyMap())

    /** A status line for the last performance write; empty when idle. */
    var perfStatus by mutableStateOf("")

    /** Whether this instance runs the MB shader loader (the mtbinloader2 compatibility fixer). */
    var instanceShaderCompat by mutableStateOf(false)

    /**
     * Whether this device can run the deferred (Vibrant Visuals) pipeline. When false, the
     * Performance tab does not offer the Vibrant Visuals option, so a mode the GPU cannot render is
     * never advertised as if it were available.
     */
    var deferredRenderSupported by mutableStateOf(false)

    /** Whether this instance keeps its own game data rather than the shared root. */
    var instanceIsolation by mutableStateOf(false)

    /** Whether this instance launches in portrait. */
    var instanceLaunchVertical by mutableStateOf(false)

    /** Whether this instance exposes the in-game resource-pack changer. */
    var instancePackChanger by mutableStateOf(false)

    /** Whether Rusty mode optimizes this instance's settings on launch. */
    var instanceRustyMode by mutableStateOf(true)

    /** Whether the game activity keeps the screen awake for this instance. */
    var instanceKeepScreenOn by mutableStateOf(false)

    /** Whether this instance applies the Performance preset before it launches. */
    var instanceApplyPreset by mutableStateOf(false)

    // --- CurseForge browser ---------------------------------------------------------------

    /** The text in the CurseForge search box, as typed. */
    var curseForgeQuery by mutableStateOf("")

    /** The projects the last CurseForge search returned. */
    var curseForgeResults by mutableStateOf<List<CaramelCurseForgeItem>>(emptyList())

    /** A status line under the search box: "Searching", an error, or the result count. */
    var curseForgeStatus by mutableStateOf("")

    /** True while a search or a download is in flight, so the screen can show progress. */
    var curseForgeBusy by mutableStateOf(false)

    /** The project id being downloaded, or 0 when nothing is downloading. */
    var curseForgeDownloadingId by mutableStateOf(0)

    /** True once a search has run, so the empty state can tell "not searched" from "no matches". */
    var curseForgeSearched by mutableStateOf(false)

    /** The catalogue section the tab is browsing; [CurseForgeSection.ALL] until one is picked. */
    var curseForgeSection by mutableStateOf(CurseForgeSection.ALL)

    /** The zero-based page the tab is showing, and how many pages the last search found. */
    var curseForgePage by mutableStateOf(0)
    var curseForgePageCount by mutableStateOf(0)

    /** The total number of matching projects the API reported for the current search. */
    var curseForgeTotal by mutableStateOf(0L)

    /** The query and section the current page belongs to, so a page change re-runs that search. */
    var curseForgeQueryActive by mutableStateOf("")
    var curseForgeClassIdActive by mutableStateOf(0)

    // --- Update check ---------------------------------------------------------------------
}

/** One row in the mods-folder browser: a file or a sub-directory. */
data class CaramelFileEntry(
    val name: String,
    val path: String,
    val directory: Boolean,
    val sizeLabel: String,
)

/**
 * The rows the Home friends card shows: accepted friends first, online before offline, then
 * pending requests, capped at [limit]. A request must not push an online friend off a four-row
 * preview, and the cap is what keeps the card from scrolling on a phone.
 */
fun List<CaramelFriendInfo>.forHomeCard(limit: Int = 4): List<CaramelFriendInfo> {
    val (friends, requests) = partition { it.relation == CaramelFriendRelation.FRIEND }
    return (friends.sortedByDescending { it.online } + requests).take(limit)
}

/** One account the Add friend modal resolved from a typed gamertag. */
data class CaramelFoundUser(
    val xuid: String,
    val gamertag: String,
    val avatarUrl: String,
)
