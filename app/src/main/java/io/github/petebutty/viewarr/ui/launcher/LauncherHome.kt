package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.draw.drawBehind
import io.github.petebutty.viewarr.ui.player.liveVideoSlot
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaRow
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.profiles.Access
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.theme.Dates
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.home.MenuIcons
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.media.Discover
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.media.FadedTrailer
import io.github.petebutty.viewarr.ui.media.metaLine
import io.github.petebutty.viewarr.ui.player.RowSets
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.appBackground
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A tile in the top row: Live TV, Movies, TV Shows, Library, or a streaming service ([icon]: "svc:<name>"). */
internal data class Tile(val icon: String, val label: String, val about: String, val pin: HomeTiles.Pin? = null, val open: () -> Unit) {
    /** The background while it's highlighted: a picture of what it opens (LauncherHome sets it). */
    var art: () -> String? = { null }
    /** The films / shows its cinematic cover is made from (Customise home screen → Tile style; LauncherCovers). */
    var items: () -> List<MediaItem> = { emptyList() }
    /** A folder's tile (TileFolders): the tiles in it. */
    var members: List<Tile> = emptyList()
    /** The same tile doing [f] on OK (a folder's tiles close the folder first). */
    fun withOpen(f: () -> Unit) = copy(open = f).also { it.art = art; it.items = items; it.members = members }
}

/**
 * The launcher build's home screen (2026-11-24): a featured banner showing whatever is highlighted, a row of tiles
 * (Live TV, Movies, TV Shows, Library, the streaming services), then Play next, Recently added, Upcoming
 * episodes and a row for each service. Everything comes from the rows Viewarr already loads (Discover.rows) and its
 * Continue watching; picking something opens Viewarr's own screens on it (Launcher.open).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LauncherHome() {
    val movies: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    HomeStartEffects(movies, shows)
    // (Continue watching and Trakt's next episodes for Play next: Viewarr's pages asked for them, so before any had
    // opened Play next only had the new-episode cards.)
    LaunchedEffect(Unit) { movies.load(MediaType.Movie); shows.load(MediaType.Show); shows.loadContinueList(MediaType.Show) }
    val all by Discover.rows.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Back: "Press Back again to exit" first (one press closed the app straight away).
    var exitArmed by remember { mutableLongStateOf(0L) }
    // ---- What's on it ----
    // (The rows worked out once per change of what's loaded, not on every press: they were rebuilt as the highlight moved.)
    val both = remember(all) { all[MediaType.Movie].orEmpty() + all[MediaType.Show].orEmpty() }
    val services = remember(both) { both.mapNotNull { RowSets.name(it) }.distinct() }
    // The tiles' order: yours (hold OK on one to move it, Left / Right, OK to put it down), kept on this box.
    val tilePrefs = remember { context.getSharedPreferences("launcher", android.content.Context.MODE_PRIVATE) }
    val tileOrder = remember { androidx.compose.runtime.mutableStateListOf<String>().apply { addAll(tilePrefs.getString("tiles", "").orEmpty().split('|').filter { it.isNotEmpty() }) } }
    var carrying by remember { mutableStateOf<String?>(null) }
    // Hold OK on a tile: Move or Hide (hidden ones come back in Settings → Home screen tiles).
    var tileMenu by remember { mutableStateOf<Tile?>(null) }
    // Folders (TileFolders): the one open, the tile being put in one, and a folder being named.
    var openFolder by remember { mutableStateOf<String?>(null) }
    var folderFor by remember { mutableStateOf<Tile?>(null) }
    var naming by remember { mutableStateOf<Pair<Tile?, String?>?>(null) }
    // A title held on (OK held): its options (HomeCardMenu), and whether it's in Play next.
    var cardMenu by remember { mutableStateOf<Pair<MediaItem, Boolean>?>(null) }
    // The rows' own order and the hidden ones (Left at the start of a row: Move up / Move down / Hide).
    var rowOrder by remember { mutableStateOf(HomeTiles.rowOrder(context)) }
    var hiddenRows by remember { mutableStateOf(HomeTiles.hiddenRows(context)) }
    remember { HomeTiles.size(context, "tiles") } // (each row's size read once: HomeTiles.scale)
    /** The row whose menu is up: its key, its name, and the rows on show in their order. */
    var rowMenu by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) }
    // (Move picked from that menu: OK's already been let go there, so the next OK puts the tile down.)
    var okLetGoAfterMenu by remember { mutableStateOf(false) }
    var hiddenTiles by remember { mutableStateOf(HomeTiles.hidden(context)) }
    // Libraries pinned from the Library page (hold OK on one → Pin to home screen), after the services.
    var pins by remember { mutableStateOf(HomeTiles.pins(context)) }
    LaunchedEffect(Launcher.home, LauncherLibrary.open) { pins = HomeTiles.pins(context) }
    val musicOn by hiltViewModel<io.github.petebutty.viewarr.ui.music.MusicViewModel>().enabled.collectAsStateWithLifecycle()
    val seerrOn by movies.seerrOn.collectAsStateWithLifecycle()
    val arrOn by movies.arrOn.collectAsStateWithLifecycle()
    val radarrOn by movies.radarrOn.collectAsStateWithLifecycle()
    val sonarrOn by movies.sonarrOn.collectAsStateWithLifecycle()
    val naturalTiles = buildList {
        // Live TV: the TV guide (2026-11-25: it went straight into the last channel full screen; pick one there).
        if (Access.liveTv) add(Tile("Tv", "Live TV", "The TV guide: what's on now and next on every channel.") { Launcher.openLive() })
        // Discover Movies / Discover Shows (2026-12-15; they were Movies, TV Shows, Trending and What's new): what to
        // watch next, nothing from your own libraries (those are the Library tile and the libraries pinned here).
        add(Tile("Movies", "Discover Movies", "Films to watch next: trending, new on the streaming services, in cinemas, popular and top rated, and your watchlist.") { openHub(context, MediaType.Movie, movies) })
        add(Tile("Shows", "Discover Shows", "Shows to watch next: trending, new on the streaming services, on TV this week, popular and top rated, and your watchlist.") { openHub(context, MediaType.Show, shows) })
        // Requests, once Seerr is set up: what's been asked for and where each stands (2026-12-15).
        if (seerrOn || arrOn) add(Tile("Requests", "Requests", "What's been requested and what's downloading: where each stands, what's stuck and why. Approve, decline, cancel or search again from here.") { RequestsPage.show() })
        // Radarr and Sonarr, each once it's connected: its own page (ui/arr/ArrPage).
        if (radarrOn) add(Tile("Radarr", "Radarr", "Your films as Radarr has them: what's there, what's missing and what's downloading. Search again or choose a release from here.") { io.github.petebutty.viewarr.ui.arr.ArrPage.show(io.github.petebutty.viewarr.data.remote.services.ArrService.Kind.Radarr) })
        if (sonarrOn) add(Tile("Sonarr", "Sonarr", "Your shows as Sonarr has them: what's there, what's missing and what's downloading. Search again or choose a release from here.") { io.github.petebutty.viewarr.ui.arr.ArrPage.show(io.github.petebutty.viewarr.data.remote.services.ArrService.Kind.Sonarr) })
        add(Tile("Library", "Library", "Every library on your servers: go through everything in one, sorted and filtered your way.") { LauncherLibrary.show() })
        // Music, when it's set up (Navidrome, Plex or Jellyfin music: Viewarr's own Music page).
        if (musicOn) add(Tile("Music", "Music", "Your music: albums, artists, playlists and radio.") { Launcher.open(Page.Music) })
        // Sports: the fixtures for your teams and leagues and the channel showing each (Viewarr's Sports page).
        if (Access.liveTv) add(Tile("Sports", "Sports", "Fixtures for your teams and leagues, and the channel showing each.") {
            Launcher.open(Page.Tv, action = { hs -> hs.openSportsPage(true) }, readyWhen = { hs -> hs.sportsOpen })
        })
        // Recordings: recorded, recording now, scheduled and series recordings, as rows of cards (RecordingsWide).
        // Home: rooms, lights, scenes and the vacuum from Home Assistant (off to start with: Settings → Home Assistant → Home page).
        if (io.github.petebutty.viewarr.ui.homeassistant.HaHomeScreen.available) add(Tile("Home", "Home", "Your home from Home Assistant: rooms and lights, scenes and scripts, and the vacuum.") { io.github.petebutty.viewarr.ui.homeassistant.HaHomeScreen.show() })
        if (Access.liveTv) add(Tile("Recordings", "Recordings", "What you've recorded, what's recording now and what's coming up.") { Launcher.open(Page.Recordings) })
        services.forEach { name -> add(Tile("svc:$name", name, "New, originals, popular and top rated on $name.") { openServiceHere(name, movies, shows) }) }
        // YouTube, once Viewarr Tube (the add-on that talks to YouTube) is on the box: the YouTube page (YouTubePage).
        // (Labelled "native" so it's told apart from the YouTube app's own tile, which is also called YouTube.)
        if (io.github.petebutty.viewarr.data.youtube.YouTubeEngine.here) add(Tile("YouTube", "YouTube (native)", "YouTube's home, your subscriptions, history and playlists.") {
            io.github.petebutty.viewarr.ui.youtube.YouTubePage.show()
        })
        // What the plugins on the box add (SlotPlugins: Radio so far): a tile each, opening the plugin's page.
        io.github.petebutty.viewarr.data.plugins.SlotPlugins.here.forEach { p ->
            p.about?.let { a -> add(Tile("plugin:${a.id}", a.tileLabel, a.tileAbout) { io.github.petebutty.viewarr.ui.plugins.PluginPage.show(p) }) }
        }
        // Android apps added to the home screen (AppTiles): uninstalled ones just don't show.
        AppTiles.added(context).forEach { pkg ->
            AppTiles.label(context, pkg)?.let { label -> add(Tile("app:$pkg", label, "Opens the $label app.") { AppTiles.open(context, pkg) }) }
        }
        // A TV's inputs pinned from the quick settings' Source list (InputTiles): HDMI 1, HDMI 2…
        InputTiles.tiles(context).forEach { (id, label) -> add(Tile("input:$id", label, "Switches the TV to $label.") { InputTiles.open(context, id, label) }) }
        // Every app on the box (AllApps), after the ones put on the home screen themselves.
        add(Tile("Apps", "All apps", "Every app on this box: OK opens one, hold OK for more.") { AllApps.open = true })
        pins.forEach { p ->
            add(Tile(p.icon, p.name, "Your ${if (p.type == MediaType.Show) "shows" else "films"} library on ${p.sources}: everything in it, sorted and filtered your way.", p) { LauncherLibrary.openPinned(p.key) })
        }
    }
    // A film or episode in the mini player: a "Now playing" tile first, OK back to full screen (2026-11-25: from home
    // there was no way back to it).
    val vod = io.github.petebutty.viewarr.ui.media.VodHost
    // A live channel carries on in the corner here too (Back from the guide: home with it still playing; 2026-11-25).
    val playback: io.github.petebutty.viewarr.playback.PlaybackViewModel = hiltViewModel()
    val liveCh by playback.channel.collectAsStateWithLifecycle()
    val liveUp = liveCh != null && !vod.active
    // (No trailers while the channel's in the corner: TrailerPreview.)
    androidx.compose.runtime.SideEffect { io.github.petebutty.viewarr.ui.common.LiveBehind.cornerLive = liveUp }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { io.github.petebutty.viewarr.ui.common.LiveBehind.cornerLive = false } }
    // (A film started from here ends the channel: one picture in the corner.)
    LaunchedEffect(vod.active) { if (vod.active && playback.channel.value != null) playback.stop() }
    val nowItem = if (vod.active && vod.mini) vod.source?.item?.invoke() else null
    // (Something with no title of its own, a YouTube video: the player's own picture and name. 2026-12-18: "the now
    // playing tile is still black" with a video in the corner.)
    val nowStream = if (vod.active && vod.mini) vod.source?.playing?.value else null
    val nowArt = if (vod.active && vod.mini) vod.source?.art?.value else null
    val nowName = nowItem?.title ?: nowStream?.title?.takeIf { it.isNotBlank() }
    val playingTile = if (vod.active && vod.mini) Tile("playing", "Now playing", nowName?.let { "Back to full screen: $it" } ?: "Back to full screen") { vod.expand() }
        .also { t -> t.art = { nowItem?.backdrop ?: nowItem?.poster ?: nowArt?.backdrop }; t.items = { listOfNotNull(nowItem) } }
    else if (liveUp) Tile("playing", "Now playing", "Back to full screen: ${liveCh?.name.orEmpty()}") {
        Launcher.open(Page.Tv, action = { hs -> hs.fullscreen = true; hs.showBanner() }, readyWhen = { hs -> hs.fullscreen })
    }
    else null
    HomeFilmButtons(movies, shows)
    // (Every tile it could show, for Settings → Home screen tiles; the hidden ones left out here.)
    LaunchedEffect(naturalTiles.map { it.icon }) { HomeTiles.remember(context, naturalTiles.map { it.icon to it.label }) }
    LaunchedEffect(Launcher.home) { hiddenTiles = HomeTiles.hidden(context) }
    // Folders (TileFolders): their tiles come off the row, and the folder's tile goes on it.
    val folders = remember(TileFolders.version) { TileFolders.all(context) }
    val inFolders = folders.flatMap { it.members }.toSet()
    val folderTiles = folders.mapNotNull { f ->
        val members = f.members.mapNotNull { m -> naturalTiles.firstOrNull { it.icon == m } }.ifEmpty { return@mapNotNull null }
        Tile(f.icon, f.name, "${members.joinToString(", ") { it.label }}.") { openFolder = f.id }.also { it.members = members; it.art = { members.firstNotNullOfOrNull { m -> m.art() } } }
    }
    val rowTiles = naturalTiles.filter { it.icon !in inFolders } + folderTiles
    val tiles = listOfNotNull(playingTile) + rowTiles.filter { it.icon !in hiddenTiles }.sortedBy { t -> tileOrder.indexOf(t.icon).let { if (it < 0) Int.MAX_VALUE else it } }
    fun moveTile(icon: String, by: Int) {
        // (From the order as it is now, not as last drawn: a held button's quick repeats lost moves. And within the
        // whole saved order: tiles not showing just now (Music off, a service not loaded) keep their places.)
        fun rank(t: String) = tileOrder.indexOf(t).let { if (it < 0) Int.MAX_VALUE else it }
        // (Only the tiles you can see: next to a hidden one, a press swapped with it and seemed to do nothing.
        // 2026-11-25. Hidden ones keep their saved place in the full order below.)
        val visible = rowTiles.map { it.icon }.filter { it !in hiddenTiles }.sortedBy { rank(it) }
        val i = visible.indexOf(icon); val j = i + by
        if (i < 0 || j !in visible.indices) return
        val neighbour = visible[j]
        val full = (tileOrder.toList() + visible).distinct().toMutableList()
        full.remove(icon)
        val n = full.indexOf(neighbour)
        full.add(if (by < 0) n else n + 1, icon)
        tileOrder.clear(); tileOrder.addAll(full)
        // The moved tile kept in view. The row holds on to its first card by key as the order changes, so mostly it
        // already is; scrolling straight away went by the old order and left the tile off the left edge
        // (2026-11-25). Only once the row has been laid out again, and only if the tile isn't on screen.
        Launcher.rowStates["tiles"]?.let { st -> scope.launch {
            awaitFrame(); awaitFrame()
            val seen = st.layoutInfo.visibleItemsInfo.firstOrNull { it.key == icon }
            if (seen == null || seen.offset < 0 || seen.offset + seen.size > st.layoutInfo.viewportEndOffset) {
                // (Its place in the row as drawn: the Now playing tile, when there is one, comes first.)
                val at = (if (playingTile != null) 1 else 0) + rowTiles.map { it.icon }.filter { it !in hiddenTiles }.sortedBy { rank(it) }.indexOf(icon).coerceAtLeast(0)
                runCatching { st.scrollToItem(at) }
            }
        } }
    }
    fun dropTile() { carrying = null; tilePrefs.edit().putString("tiles", tileOrder.joinToString("|")).apply() }
    // Continue watching: one list, the same everywhere (ContinueList): part-watched and next episodes, by the latest
    // moment of each show; films too with Settings' switch on. (Was Play next, shows from several places mixed.)
    val cwShowList by shows.continueList.collectAsStateWithLifecycle()
    val cwFilmList by movies.continueList.collectAsStateWithLifecycle()
    val filmsOn = io.github.petebutty.viewarr.ui.media.ContinueList.filmsOn
    LaunchedEffect(filmsOn) { if (filmsOn) movies.loadContinueList(MediaType.Movie) }
    val playNext = remember(cwShowList, cwFilmList, filmsOn) { io.github.petebutty.viewarr.ui.media.ContinueList.together(cwShowList, cwFilmList).take(20) }
    val recent = remember(all) { Discover.pageRows(Discover.NEW, all).firstOrNull { it.id == "disc-new-lib" }?.items.orEmpty().distinctBy { it.key } }
    val upcoming = remember(all) { all[MediaType.Show].orEmpty().firstOrNull { it.id.startsWith("upcoming-") }?.items.orEmpty().distinctBy { it.key } }
    val serviceRows = remember(both, services) {
        services.map { name ->
            val rows = both.filter { RowSets.name(it) == name }
            name to interleave(rows).take(20)
        }.filter { it.second.isNotEmpty() }
    }

    // Each tile's background: a picture of something it opens. One of its first titles with artwork, a different one
    // each time the home screen comes up and for each tile (it was always the first: the same picture every time,
    // and the same one as the first card of the row underneath. 2026-12-01).
    dressTiles(tiles, all, recent, playNext, serviceRows, remember { kotlin.random.Random.nextInt(0, 10_000) })

    // ---- The banner: the highlighted title (or tile) ----
    // (Kept as state objects and read only where they're shown (the banner, its trailer, the wallpaper): read here,
    // every press rebuilt the whole home screen.)
    val featuredState = remember { mutableStateOf<MediaItem?>(null) }
    val featuredTileState = remember { mutableStateOf<Tile?>(tiles.firstOrNull()) }
    val firstTile = remember { FocusRequester() }
    // A tile gone from under the highlight (into a folder, taken off): the highlight to the first tile, once it's drawn.
    val toFirstTile: () -> Unit = remember { { scope.launch { awaitFrame(); awaitFrame(); runCatching { firstTile.requestFocus() } } } }
    // Back home: on the card you left from (the rows where you left them, Launcher.columnState / rowStates); else the first tile.
    val requesters = remember { HashMap<String, FocusRequester>() }
    // Each row's card keys in order (filled as the rows are laid out), for Back.
    val rowItems = remember { HashMap<String, List<String>>() }
    // Rows whose first title isn't their first card (a service's row starts with its tile): where "the front" is.
    val rowLead = remember { HashMap<String, Int>() }
    /** The rows on show, in their order (for a row's menu: what Move up / Move down move past). */
    var rowsShown: List<String> = remember { emptyList() }
    /** Every row the home screen can show, in its order, hidden ones included (the Home screen rows list). */
    val rowsAll = remember { mutableStateOf<List<HomeRowInfo>>(emptyList()) }
    /** A service row's own card where the top row has no tile for that service. */
    val extraLeads = remember { HashMap<String, Tile>() }
    // Back: in the middle of a row, to its first card; on a row's first card, up to the top (the first tile); on the
    // first tile, "Press Back again to exit" (2026-11-25, as Android TV launchers do).
    BackHandler {
        val fk = Launcher.lastFocus
        val row = fk?.substringBefore('|')
        val keys = row?.let { rowItems[it] }
        val at = keys?.indexOf(fk.substringAfter('|')) ?: -1
        val target: Pair<String, String>? = when {
            row != null && keys != null && at > 0 -> row to keys[0]
            row != null && row != "tiles" -> "tiles" to (rowItems["tiles"]?.firstOrNull() ?: "")
            row == "tiles" && at > 0 -> "tiles" to keys!![0]
            else -> null
        }
        if (target == null) {
            // (The box's home app: Back on its first tile does nothing; there's nowhere to go back to.)
            if (Launcher.isHome(context)) return@BackHandler
            if (System.currentTimeMillis() - exitArmed < 2_500) (context as? android.app.Activity)?.finish()
            else { exitArmed = System.currentTimeMillis(); android.widget.Toast.makeText(context, "Press Back again to exit", android.widget.Toast.LENGTH_SHORT).show() }
            return@BackHandler
        }
        scope.launch {
            if (target.first == "tiles" && row != "tiles") runCatching { Launcher.columnState.scrollToItem(0) }
            Launcher.rowStates[target.first]?.let { runCatching { it.scrollToItem(rowLead[target.first] ?: 0) } }
            awaitFrame(); awaitFrame()
            val r = requesters["${target.first}|${target.second}"] ?: (if (target.first == "tiles") firstTile else null)
            r?.let { runCatching { it.requestFocus() } }
        }
    }
    HomeFocusEffects(liveUp, rowItems, requesters, firstTile)
    fun focusKey(row: String, item: String) = "$row|$item"

    // The changing wallpaper (Customise home screen): on the tiles, a film or show from the chosen sources, every so often.
    val wallExtra = WallSources.extra(context) { movies.tmdbKey() }
    val wallPool = remember(all, recent, serviceRows, AppColors.palette, wallExtra) {
        (HomeLook.pool(all, recent, serviceRows.flatMap { it.second }) + wallExtra.titles).distinctBy { it.tmdbId?.let { id -> "${it.type}:$id" } ?: it.key }
    }
    // (The same pictures lent to the cover tiles that have none of their own.)
    val lendable = remember(wallPool) { wallPool.mapNotNull { it.backdrop }.distinct().take(36) }
    androidx.compose.runtime.SideEffect { if (LauncherCovers.lentPictures != lendable) LauncherCovers.lentPictures = lendable }
    val pickState = HomeLook.rotating(wallPool, wallExtra.photos) { item -> (if (item.type == MediaType.Show) shows else movies).publicArt(item)?.first }
    val rotState = remember { androidx.compose.runtime.derivedStateOf { pickState.value?.item } }
    // (The style packs kept on the box, for the tiles: TilePacks.)
    remember(context) { TilePacks.readAll(context) }
    // (Its page opened as a card's is.)
    val openTitle: (MediaItem) -> Unit = { item ->
        val show = item.type == MediaType.Show
        movies.closeTitlePages(); shows.closeTitlePages()
        (if (show) shows else movies).open(item)
        Launcher.openTitle(if (show) Page.Shows else Page.Movies)
    }
    // The rows under a film's info bar, for a film played from here (Viewarr's screens build them, but aren't up while
    // the home screen is: a film played from home had only Episodes. 2026-12-10).
    FilmRowsHome(movies, shows, openTitle)
    // The background: the highlighted title's artwork in the top-right corner, faded in (LauncherLook), once you've
    // stopped on it; a tile shows a picture of what it opens (or the changing wallpaper's).
    HomeWallpaper(featuredState, featuredTileState, tiles, movies, shows, pickState)
    // A film in the mini player over the home screen: hold Back closes it (a tap is Back as usual).
    val backHold = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    var backHeld by remember { mutableStateOf(false) }
    // The trailer's Full screen button (HeroTrailer): OK on it opens the highlighted title's trailer full screen.
    var fullTrailer by remember { mutableStateOf<MediaItem?>(null) }
    Box(Modifier.fillMaxSize().appBackground(titleArt = true).onPreviewKeyEvent { e ->
        // (Music or a radio station in the small bar: hold Back for Now Playing, as on Viewarr's pages.)
        if (io.github.petebutty.viewarr.ui.music.MusicKeys.handle(e)) return@onPreviewKeyEvent true
        if (fullTrailer == null) featuredState.value?.let { f ->
            val used = io.github.petebutty.viewarr.ui.media.HeroTrailer.key(e, full = { fullTrailer = f }, watch = {
                // (Its page opened on Viewarr's screens' view model, as a press does, then it plays; Back comes home.)
                val show = f.type == MediaType.Show
                movies.closeTitlePages(); shows.closeTitlePages()
                io.github.petebutty.viewarr.ui.media.watchNow(if (show) shows else movies, f)
                Launcher.openTitle(if (show) Page.Shows else Page.Movies)
            })
            if (used) return@onPreviewKeyEvent true
        }
        if (e.key != Key.Back) return@onPreviewKeyEvent false
        when {
            // (A fresh press is a new press: a hold's lost release mustn't swallow it.)
            backHeld && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { backHeld = false; false }
            backHeld -> { if (e.type == KeyEventType.KeyUp) backHeld = false; true }
            !(io.github.petebutty.viewarr.ui.media.VodHost.active && io.github.petebutty.viewarr.ui.media.VodHost.mini) && !liveUp -> false
            e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> {
                backHold[0]?.cancel()
                backHold[0] = scope.launch {
                    delay(500); backHeld = true
                    // (The rest of the press eaten app-wide too, MainActivity: the corner picture going took the focus
                    // with it, and its release then reached Back's handler, leaving Previewarr: the Home button
                    // service brought it straight back and the TV's picture broke. 2026-12-13.)
                    io.github.petebutty.viewarr.ui.media.VodHost.swallowBack = true
                    if (io.github.petebutty.viewarr.ui.media.VodHost.active) io.github.petebutty.viewarr.ui.media.VodHost.close() else playback.stop()
                }
                false
            }
            e.type == KeyEventType.KeyUp -> { backHold[0]?.cancel(); false }
            else -> false
        }
    }) {
        // The highlighted title's trailer, top right over its picture, once you've stopped on it (Settings →
        // Playback → Trailers, as Viewarr's pages), faded into the page at its left and lower edges.
        HomeTrailer(featuredState, carrying == null, movies)
        Banner(featuredState, featuredTileState, movies, beside = (vod.active && vod.mini) || liveUp,
            rotState = rotState.takeIf { AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.HOME_WALL_INFO) == 0 }, onOpen = openTitle)
        TopCorner(Modifier.align(Alignment.TopEnd))
        // Quick settings (the sliders button): a widget of live tiles under it.
        // (Over everything drawn after it here: with the tiles high on the screen, as when Home shows several rows,
        // they were drawn on top of it.)
        QuickSettings.Widget(Modifier.align(Alignment.TopEnd).zIndex(10f))
        // (Its sleep timer stops whatever's playing.)
        androidx.compose.runtime.SideEffect { QuickSettings.stopPlayback = { if (io.github.petebutty.viewarr.ui.media.VodHost.active) io.github.petebutty.viewarr.ui.media.VodHost.close(); playback.stop() } }
        // (A photo as the wallpaper, on the tiles: its name and who took it, small at the foot. WallSources.)
        PhotoCredit(featuredState, pickState, Modifier.align(Alignment.BottomEnd))
        WeatherForecast()
        if (liveUp) LiveCorner(playback, Modifier.padding(start = io.github.petebutty.viewarr.ui.theme.CornerPicture.inset.first, top = io.github.petebutty.viewarr.ui.theme.CornerPicture.inset.second))
        // (The pop-ups in pieces of their own: this function was past the size a method is kept under.)
        val topMenus: @Composable () -> Unit = {
            fullTrailer?.let { t ->
                io.github.petebutty.viewarr.ui.media.TrailerPlayer(t, (if (t.type == MediaType.Show) shows else movies).trailers, onClose = {
                    fullTrailer = null
                    Launcher.lastFocus?.let { k -> scope.launch { awaitFrame(); runCatching { requesters[k]?.requestFocus() } } }
                })
            }
            cardMenu?.let { (item, inList) ->
                HomeCardMenu(item, movies, shows, inList, onClose = {
                    cardMenu = null
                    // (The highlight back on the card it was opened from. Removed (Remove, Drop show): on its neighbour, or
                    // the first tile when its row went with it. The row is rebuilt off the main thread, so it's watched for
                    // about a second. 2026-12-08: nothing was highlighted after a Remove.)
                    Launcher.lastFocus?.let { k ->
                        val row = k.substringBefore('|'); val id = k.substringAfter('|')
                        val was = rowItems[row].orEmpty(); val at = was.indexOf(id)
                        scope.launch {
                            awaitFrame(); runCatching { requesters[k]?.requestFocus() }
                            repeat(60) {
                                val now = rowItems[row].orEmpty()
                                if (id !in now) {
                                    val next = (was.drop(at + 1) + was.take(at.coerceAtLeast(0)).reversed()).firstOrNull { it in now }
                                    awaitFrame()
                                    val r = next?.let { requesters["$row|$it"] }
                                    if (r == null || runCatching { r.requestFocus() }.isFailure) runCatching { firstTile.requestFocus() }
                                    return@launch
                                }
                                awaitFrame()
                            }
                            // (Its whole row went (the last card): the row's list isn't redrawn, so the card can't be asked
                            // for any more, and the first tile has it.)
                            if (runCatching { requesters[k]?.requestFocus() ?: error("none") }.isFailure) runCatching { firstTile.requestFocus() }
                        }
                    }
                })
            }
            tileMenu?.let { t ->
                val folder = folders.firstOrNull { it.icon == t.icon }
                if (folder != null) io.github.petebutty.viewarr.ui.common.OptionsPopup(
                    title = folder.name,
                    description = "A folder: " + t.members.joinToString(", ") { it.label } + ".",
                    options = listOf(
                        io.github.petebutty.viewarr.ui.common.PopupOption("Move") { carrying = t.icon; okLetGoAfterMenu = true },
                        io.github.petebutty.viewarr.ui.common.PopupOption("Rename folder") { naming = null to folder.id },
                        io.github.petebutty.viewarr.ui.common.PopupOption("Remove folder (its tiles back on the row)") {
                            TileFolders.remove(context, folder.id)
                            scope.launch { awaitFrame(); awaitFrame(); runCatching { firstTile.requestFocus() } }
                        },
                    ),
                    onClose = { tileMenu = null },
                ) else io.github.petebutty.viewarr.ui.common.OptionsPopup(
                    title = t.label,
                    options = listOf(
                        // Into a folder (TileFolders): one already made, or a new one.
                        io.github.petebutty.viewarr.ui.common.PopupOption("Add to folder…") { folderFor = t },
                        io.github.petebutty.viewarr.ui.common.PopupOption("Move") { carrying = t.icon; okLetGoAfterMenu = true },
                        // (A pinned library: Unpin, as on the Library page; the rest hide, and come back in Settings.)
                        io.github.petebutty.viewarr.ui.common.PopupOption(if (t.pin != null) "Unpin" else if (t.icon.startsWith("app:") || t.icon.startsWith("input:")) "Remove from home screen" else "Hide") {
                            if (t.pin != null) pins = HomeTiles.setPinned(context, t.pin, false)
                            else if (t.icon.startsWith("app:")) AppTiles.remove(context, t.icon.removePrefix("app:"))
                            else if (t.icon.startsWith("input:")) InputTiles.remove(context, t.icon.removePrefix("input:"))
                            else hiddenTiles = HomeTiles.setHidden(context, t.icon, true)
                            scope.launch { awaitFrame(); awaitFrame(); runCatching { firstTile.requestFocus() } }
                        },
                        // (Android apps as tiles: YouTube, SmartTube…)
                        io.github.petebutty.viewarr.ui.common.PopupOption("Add an app…") { AppTiles.picking = true },
                    ) + listOf(
                        // (Here too, in case every row has been hidden: there'd be no row left to ask from.)
                        io.github.petebutty.viewarr.ui.common.PopupOption("Home screen rows…") { rowMenu = Triple("", "", emptyList()) }),
                    onClose = { tileMenu = null },
                )
            }
        }
        topMenus()
        // Customise home screen (Settings → Appearance → Customise → Home screen): its panel over the home screen.
        if (io.github.petebutty.viewarr.ui.guide.HomeCustomise.open && Launcher.home && !Launcher.settingsOpen)
            SafetyLock.Gated(onCancel = { io.github.petebutty.viewarr.ui.guide.HomeCustomise.open = false }) { io.github.petebutty.viewarr.ui.guide.HomeCustomisePanel() }
        if (AppTiles.picking && Launcher.home && !Launcher.settingsOpen) AppTiles.Picker(onTookOff = toFirstTile)
        if (AllApps.open && Launcher.home && !Launcher.settingsOpen) AllApps.Page()
        if (BoxNotifications.open && Launcher.home && !Launcher.settingsOpen) BoxNotifications.Panel()
        // The (i) button's sign-in problems: Open Settings goes to Accounts & sources.
        if (Launcher.home && !Launcher.settingsOpen) io.github.petebutty.viewarr.data.accounts.AccountAlerts.Popup {
            io.github.petebutty.viewarr.ui.settings.SettingsPlace.menu = io.github.petebutty.viewarr.ui.settings.SettingsMap.ACCOUNTS
            Launcher.settingsOpen = true
        }
        HomeExtras(folders, folderTiles, movies, openFolder, { openFolder = null }, folderFor, { folderFor = null }, naming, { naming = it },
            wallPool.mapNotNull { it.backdrop } + wallExtra.photos.map { it.art }, nothingUp = !liveUp && !vod.active && tileMenu == null && rowMenu == null && cardMenu == null,
            toFirstTile = toFirstTile)
        val rowMenus: @Composable () -> Unit = {
            // A row's gear (Left from its first card): hide it, or bring the hidden ones back. (Moving it is the control
            // one more Left along: Up / Down there.)
            rowMenu?.let { (key, _, _) ->
                HomeRowsEditor(rowsAll.value, hiddenRows, startOn = key.ifEmpty { null },
                    onHide = { k, hide -> hiddenRows = HomeTiles.setRowHidden(context, k, hide) },
                    onShowAll = { hiddenRows = HomeTiles.setRowHidden(context, null, false) },
                    onOrder = { keys ->
                        // In the whole saved order, the rows on the home screen take [keys]' order in the places they
                        // have between them; hidden rows and ones not loaded just now keep theirs.
                        val all = (rowOrder + rowsAll.value.map { it.key }.filter { it !in rowOrder }).toMutableList()
                        val next = keys.iterator(); for (i in all.indices) if (all[i] in keys && next.hasNext()) all[i] = next.next()
                        rowOrder = HomeTiles.setRowOrder(context, all)
                    },
                    onClose = {
                        rowMenu = null
                        // (The row it was opened from has gone from under the highlight, or it was opened from a tile: back
                        // to the first tile. The page goes to its top first: down among the rows the tiles aren't drawn.)
                        if (key.isEmpty() || key in hiddenRows) scope.launch {
                            runCatching { Launcher.columnState.scrollToItem(0) }; Launcher.rowStates["tiles"]?.let { runCatching { it.scrollToItem(0) } }
                            awaitFrame(); awaitFrame(); runCatching { firstTile.requestFocus() }
                        }
                    })
            }
        }
        rowMenus()
        /** A row moved up (-1) or down (+1) past the row next to it (its move control: Up / Down). */
        fun moveRow(key: String, by: Int) {
            val shown = rowsShown
            val at = shown.indexOf(key)
            val past = shown.getOrNull(at + by) ?: return
            if (at < 0) return
            // In the whole order (every row placed so far, then the ones on show not placed yet): [key] goes to the
            // other side of the row it moves past. Rows not on show just now, hidden or with nothing in them yet, keep
            // their places (they were all sent to the end: Play next, still loading, landed under every service).
            val all = (rowOrder + shown.filter { it !in rowOrder }).toMutableList()
            // (The rows on show in the order they're drawn: a row placed out of step with the saved order is put right.)
            val drawn = shown.iterator(); for (i in all.indices) if (all[i] in shown) all[i] = drawn.next()
            all.remove(key)
            all.add(all.indexOf(past) + (if (by > 0) 1 else 0), key)
            rowOrder = HomeTiles.setRowOrder(context, all)
        }
        // (As Viewarr's rows: the row you're on comes up to the top place; the highlight keeps its place in each row
        // and the cards slide under it, RowSlide.)
        val rowTitleRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 36.dp.toPx() }
        // One row at a time (Customise home screen → Rows): only the highlighted row shows, at the foot of the screen, so the
        // home screen is mostly wallpaper. The others are there (Up / Down go to them) but not drawn; the list has room
        // above its first row so even that one can come down to the foot.
        val oneRow = HomeLook.oneRow
        // (The row's foot this far above the screen's bottom edge: 30 dp was too low, the tiles cut off on a TV. 2026-12-09.)
        val footGap = 64.dp
        // (One row: the list is moved here, not by the highlight's own bring-into-view, which with quick presses went by
        // the old row and the new one together: the rows crept up the screen going up, and off it going down. 2026-12-09.)
        val topRow = remember(rowTitleRoom, oneRow) { if (oneRow) io.github.petebutty.viewarr.ui.media.NoRowScroll else topRow(rowTitleRoom) }
        // (The rows in their order, as last laid out: the tiles, then each row's key and name. For the hint under a row
        // and for moving to a row.)
        val rowNames = remember { arrayOf<List<Pair<String, String>>>(emptyList()) }
        // Other apps' channels (AppChannels): read now and every 10 minutes while home is up.
        // (Viewarr Tube's YouTube rows are written first when the plugin is on the box, so the load after them shows them.)
        LaunchedEffect(Unit) { while (true) { if (io.github.petebutty.viewarr.data.youtube.YouTubeEngine.here) io.github.petebutty.viewarr.data.youtube.YouTubeEngine.publishChannels(context); AppChannels.load(context); io.github.petebutty.viewarr.ui.youtube.YouTubeFavourites.load(context); kotlinx.coroutines.delay(10 * 60_000L) } }
        val hintHeight = 22.dp
        val focusRow = remember { mutableStateOf("tiles") }
        // (The row moved to fades in as the one left fades out: switched in one go, the row above showed for a frame in
        // its old place before the list moved it down, and going up the rows felt jerky. 2026-12-09.)
        val heldRows = remember { booleanArrayOf(false) }
        val lastRowMove = remember { longArrayOf(0L) }
        @Composable fun Modifier.rowShown(key: String): Modifier {
            val shown = !oneRow || focusRow.value == key
            // (In over 220 ms; out at once: a 100 ms fade still left a ghost of the row sliding away. 2026-12-09.)
            // (Held Up / Down: in at once too, so each row shows as you pass it; fading in, none ever showed. 2026-12-09.)
            val a by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f,
                if (!oneRow || !shown || heldRows[0]) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220), label = "row")
            return onFocusChanged { if (it.hasFocus) focusRow.value = key }.graphicsLayer { alpha = if (shown) a else 0f }
        }
        OneRowFoot(focusRow, oneRow, rowNames, footGap, hintHeight)
        /** One row: under a row, the name of the one below it (so you know there's more), or room for it. */
        @Composable fun NextHint(key: String) {
            if (!oneRow) return
            val keys = listOf("tiles" to "") + rowNames[0]
            val next = keys.getOrNull(keys.indexOfFirst { it.first == key } + 1)?.second
            Box(Modifier.height(hintHeight).padding(start = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (next != null) Text("▾  $next", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary)
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides topRow) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(top = 240.dp)) {
        LazyColumn(
            state = Launcher.columnState,
            // One row at a time, Up / Down held: a row every 220 ms, so you see each go by (they flew past unseen).
            modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionUp && e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) { heldRows[0] = false; return@onPreviewKeyEvent false }
                if (!oneRow || e.type != KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount == 0) { heldRows[0] = false; lastRowMove[0] = android.os.SystemClock.uptimeMillis(); return@onPreviewKeyEvent false }
                heldRows[0] = true
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastRowMove[0] < 220) return@onPreviewKeyEvent true
                lastRowMove[0] = now
                false
            },
            // (One row: room above the tiles so they rest at the foot, [footGap] up, before anything's highlighted; the
            // tiles' row is 14 dp of space above the tile and the tile itself.)
            contentPadding = PaddingValues(top = if (oneRow) (maxHeight - footGap - 14.dp - 88.dp * HomeTiles.scale("tiles")).coerceAtLeast(0.dp) else 0.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "tiles") {
                // Moving a tile: Left / Right move it, OK (on release, so it doesn't open), Back, Up or Down put it down.
                // (The OK held to pick it up keeps sending presses until it's let go: those, and its release, are ignored;
                // only a fresh press of OK puts it down. It went straight back down, 2026-11-25.)
                var dropOnRelease by remember { mutableStateOf(false) }
                var okLetGo by remember { mutableStateOf(false) }
                LaunchedEffect(okLetGoAfterMenu) { if (okLetGoAfterMenu) { okLetGo = true; okLetGoAfterMenu = false } }
                Box(Modifier.rowShown("tiles").onPreviewKeyEvent { e ->
                    val c = carrying ?: return@onPreviewKeyEvent if (dropOnRelease && e.type == KeyEventType.KeyUp) { dropOnRelease = false; true } else false
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    // (The hold's own release goes on to the tile: it ends the tile's long press there, which otherwise
                    // swallowed the next OK on it. It doesn't open it: the tile ignores the release of a held OK.)
                    if (ok && e.type == KeyEventType.KeyUp) { val first = !okLetGo; okLetGo = true; return@onPreviewKeyEvent !first }
                    if (e.type == KeyEventType.KeyDown) when {
                        e.key == Key.DirectionLeft -> moveTile(c, -1)
                        e.key == Key.DirectionRight -> moveTile(c, 1)
                        ok -> if (okLetGo && e.nativeKeyEvent.repeatCount == 0) { dropTile(); okLetGo = false; dropOnRelease = true }
                        else -> { dropTile(); okLetGo = false }
                    }
                    true
                }) {
                rowItems["tiles"] = tiles.map { it.icon }
                Column {
                SlideRow("tiles", tiles, { it.icon }) { i, t, m ->
                    val fk = focusKey("tiles", t.icon)
                    TileCard(t, movies, lifted = carrying == t.icon, onLongClick = { if (t.icon != "playing") SafetyLock.guard { tileMenu = t } }, modifier = m.then(if (i == 0) Modifier.focusRequester(firstTile) else Modifier)
                        .focusRequester(requesters.getOrPut(fk) { FocusRequester() })
                        .onFocusChanged { if (it.isFocused) { featuredState.value = null; featuredTileState.value = t; Launcher.lastFocus = fk } })
                }
                NextHint("tiles")
                }
                }
            }
            // [lead]: a service's row starts with its own tile (its logo): the row's first card, where the highlight
            // lands coming into the row; OK opens the service.
            fun row(key: String, title: String, items: List<MediaItem>, lead: Tile? = null) {
                if (items.isEmpty()) return
                // (With the service's own card, its first: Back from along the row lands there, not on the first title.)
                rowItems[key] = listOfNotNull(lead?.let { "lead" }) + items.map { it.key }
                // (The row rests on its first card, after its two controls.)
                rowLead[key] = 2
                item(key = key) {
                    Column(Modifier.rowShown(key)) {
                        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary,
                            modifier = Modifier.padding(start = 48.dp))
                        // (A service's row starts on the service's own card, in view (2026-12-01): it started on the first title with the
                        // service's card out of sight to its left, which nobody found.)
                        // The row's own controls wait off its left edge, as on Android TV's home screen: Left from the first
                        // card is the gear (hide the row…), Left again the move control (Up / Down move the row).
                        SlideRow(key, listOf<Any>(RowControl.Move, RowControl.Gear) + listOfNotNull<Any>(lead) + items,
                            { when (it) { is RowControl -> "ctl-" + it.name; is Tile -> "lead"; else -> (it as MediaItem).key } }, start = 2) { _, entry, m ->
                            if (entry is RowControl) {
                                RowControlCard(entry, key, m, onGear = { SafetyLock.guard { rowMenu = Triple(key, title, rowsShown) } }, onMove = { by -> SafetyLock.guard { moveRow(key, by) } })
                                return@SlideRow
                            }
                            if (entry is Tile) {
                                val fk = focusKey(key, "lead")
                                LeadCard(entry, key, movies, m.focusRequester(requesters.getOrPut(fk) { FocusRequester() })
                                    .onFocusChanged { if (it.isFocused) { featuredState.value = null; featuredTileState.value = entry; Launcher.lastFocus = fk } })
                                return@SlideRow
                            }
                            val item = entry as MediaItem
                            val fk = focusKey(key, item.key)
                            // (A card from an app's channel: OK opens it in that app; it isn't a film or show of ours to feature.)
                            val fromApp = item.origin == AppChannels.ORIGIN || item.origin == io.github.petebutty.viewarr.ui.youtube.YouTubeFavourites.ORIGIN
                            TitleCard(item, key, if (item.type == MediaType.Show) shows else movies, m.focusRequester(requesters.getOrPut(fk) { FocusRequester() })
                                .onFocusChanged { if (it.isFocused) { featuredState.value = if (fromApp) null else item; featuredTileState.value = null; Launcher.lastFocus = fk } }
                                .then(with(io.github.petebutty.viewarr.ui.media.TrailerSpot) { Modifier.track() }),
                                onLongClick = if (fromApp) null else ({ cardMenu = item to (key == "next") })) {
                                if (item.origin == io.github.petebutty.viewarr.ui.youtube.YouTubeFavourites.ORIGIN) { io.github.petebutty.viewarr.ui.youtube.YouTubeFavourites.play(context, item); return@TitleCard }
                                if (fromApp) { AppChannels.open(context, item); return@TitleCard }
                                // (The title opened first, on the view model Viewarr's screens use, so its page is what
                                // they show at once; Back from it comes home.)
                                val show = item.type == MediaType.Show
                                movies.closeTitlePages(); shows.closeTitlePages()
                                (if (show) shows else movies).open(item)
                                Launcher.openTitle(if (show) Page.Shows else Page.Movies)
                            }
                        }
                        NextHint(key)
                    }
                }
            }
            // The rows as they come (Play next, Recently added, Upcoming episodes, then each service), put in your order and
            // without the ones you've hidden: Left at the start of a row.
            class RowSpec(val key: String, val title: String, val items: List<MediaItem>, val lead: Tile?)
            val specs = ArrayList<RowSpec>()
            if (!io.github.petebutty.viewarr.ui.settings.Privacy.on) specs += RowSpec("next", "Continue watching", playNext, null)
            specs += RowSpec("recent", "Recently added", recent, null)
            if (!io.github.petebutty.viewarr.ui.settings.Privacy.on) specs += RowSpec("upcoming", "Upcoming episodes", upcoming, null)
            // (Every service's row has its card: a service whose tile is hidden from the top row, or was never in it,
            // had none, and its row started on a title with nothing saying whose it was. 2026-12-01.)
            serviceRows.forEach { (name, items) ->
                val lead = tiles.firstOrNull { it.icon == "svc:$name" } ?: extraLeads.getOrPut(name) {
                    Tile("svc:$name", name, "New, originals, popular and top rated on $name.") { openServiceHere(name, movies, shows) }
                        .also { t -> t.art = { items.firstNotNullOfOrNull { it.backdrop } } }
                }
                specs += RowSpec("svc-$name", name, items, lead)
            }
            // Apps' channels switched on in Customise home screen → App channels.
            AppChannels.rows(context).forEach { (ch, items) -> specs += RowSpec(ch.rowKey, ch.title, items, null) }
            // YouTube channels added to the home screen (a channel's page: Add to home screen). YouTubeFavourites.
            io.github.petebutty.viewarr.ui.youtube.YouTubeFavourites.rows(context).forEach { (ch, items) -> specs += RowSpec(ch.rowKey, "YouTube · " + ch.name, items, null) }
            val placed = rowOrder.withIndex().associate { it.value to it.index }
            val shownRows = specs.filter { it.items.isNotEmpty() && it.key !in hiddenRows }
                .withIndex().sortedWith(compareBy({ placed[it.value.key] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
            specs.withIndex().sortedWith(compareBy({ placed[it.value.key] ?: Int.MAX_VALUE }, { it.index }))
                .map { HomeRowInfo(it.value.key, it.value.title, it.value.items.isNotEmpty()) }.let { if (rowsAll.value != it) rowsAll.value = it }
            rowsShown = shownRows.map { it.key }
            rowNames[0] = shownRows.map { it.key to it.title }
            shownRows.forEach { row(it.key, it.title, it.items, it.lead) }
        }
        }
        }
    }
}

/** What the home screen does as it starts, and as links arrive while it is showing. */
@Composable
private fun HomeStartEffects(movies: MediaViewModel, shows: MediaViewModel) {
    // Settings → Live TV → App opens on: the guide or the last channel at start, instead of here (once per start).
    val startOpts: io.github.petebutty.viewarr.ui.settings.UiOptsViewModel = hiltViewModel()
    val startScope = androidx.compose.runtime.rememberCoroutineScope()
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> startScope.launch { Launcher.applyStart(startOpts.saved(io.github.petebutty.viewarr.ui.theme.UiOpts.LAUNCHER_START)) }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> Launcher.leftApp()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Previewarr's one remote preset, Classic, set on its first start (the buttons can each be changed after).
    val remoteVm: io.github.petebutty.viewarr.ui.settings.RemoteViewModel = hiltViewModel()
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("launcher", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("classic_set", false)) return@LaunchedEffect
        val s = remoteVm.settings.first { st -> st.loaded }
        if (s.presetBase != io.github.petebutty.viewarr.data.settings.ControlPreset.Classic) remoteVm.applyPreset(io.github.petebutty.viewarr.data.settings.ControlPreset.Classic)
        prefs.edit().putBoolean("classic_set", true).apply()
    }
    // Links that arrive while home is showing (a Play next card on the Android home screen, Home Assistant): a title
    // opens its page; a channel or a command opens Viewarr's screens, which carry it out.
    val linkTitle by io.github.petebutty.viewarr.data.media.DeepLink.pending.collectAsStateWithLifecycle()
    val linkChannel by io.github.petebutty.viewarr.data.media.DeepLink.pendingChannel.collectAsStateWithLifecycle()
    val linkCommand by io.github.petebutty.viewarr.data.media.DeepLink.pendingCommand.collectAsStateWithLifecycle()
    LaunchedEffect(linkTitle) {
        val item = linkTitle ?: return@LaunchedEffect
        io.github.petebutty.viewarr.data.media.DeepLink.pending.value = null
        val show = item.type == MediaType.Show
        movies.closeTitlePages(); shows.closeTitlePages()
        if (io.github.petebutty.viewarr.data.media.DeepLink.takePlay()) (if (show) shows else movies).openAndPlay(item, item.nextSeason, item.nextEpisode)
        else (if (show) shows else movies).open(item)
        Launcher.openTitle(if (show) Page.Shows else Page.Movies)
    }
    // (Not a search: LauncherVoice opens that over the home screen, so closing it comes back here.)
    val linkMultiView by io.github.petebutty.viewarr.data.media.DeepLink.pendingMultiView.collectAsStateWithLifecycle()
    LaunchedEffect(linkChannel, linkCommand, linkMultiView) { if (linkChannel != null || linkMultiView != null || (linkCommand != null && linkCommand?.kind != "search" && linkCommand?.kind != "voice")) Launcher.open(Page.Tv) }
}

/** The buttons of a film playing over the home screen. */
@Composable
private fun HomeFilmButtons(movies: MediaViewModel, shows: MediaViewModel) {
    val vod = io.github.petebutty.viewarr.ui.media.VodHost
    val context = androidx.compose.ui.platform.LocalContext.current
    // A film made full screen from the Now playing tile plays over the home screen: its buttons (Settings, search, the
    // guide, Movies / Shows / Recordings) do the launcher's thing here; Viewarr's screens set their own when they're up.
    // (They pointed at Viewarr's screens that were gone: Settings stopped the film, the rest only shrank it.)
    androidx.compose.runtime.SideEffect {
        val pb = io.github.petebutty.viewarr.ui.player.PlayerBridge
        fun shrink() { vod.behind = false; vod.minimise() }
        vod.openMenu = {}
        vod.openSearch = { shrink(); Launcher.openSearch() }
        vod.afterStop = {}
        pb.openSettings = { shrink(); Launcher.settingsOpen = true }
        pb.openGuide = { shrink(); Launcher.open(Page.Tv) }
        pb.openMenuOnLiveTv = {}
        pb.openPage = { name ->
            shrink()
            when (name) {
                "Movies" -> openHub(context, MediaType.Movie, movies)
                "Shows" -> openHub(context, MediaType.Show, shows)
                else -> Launcher.open(Page.Recordings)
            }
        }
    }
}

/** Each tile's picture and the titles its cover is made from ([artTurn]: a different pick each time home comes up). */
private fun dressTiles(tiles: List<Tile>, all: Map<MediaType, List<MediaRow>>, recent: List<MediaItem>, playNext: List<MediaItem>,
                       serviceRows: List<Pair<String, List<MediaItem>>>, artTurn: Int) {
    fun artOf(items: List<MediaItem>?, salt: Int = 0): String? {
        val pictures = items.orEmpty().mapNotNull { it.backdrop }.distinct().take(16)
        return if (pictures.isEmpty()) null else pictures[Math.floorMod(artTurn + salt, pictures.size)]
    }
    fun firstArt(rows: List<MediaRow>?, salt: Int = 0) = artOf(rows.orEmpty().flatMap { it.items.take(8) }, salt)
    // (A cover's pictures: a dozen of its titles with artwork, in a different order for each tile and each visit.)
    fun coverOf(items: List<MediaItem>?, salt: Int) = items.orEmpty().filter { it.backdrop != null }.distinctBy { it.key }.take(40)
        .shuffled(kotlin.random.Random(artTurn + salt)).take(12)
    fun coverRows(rows: List<MediaRow>?, salt: Int) = coverOf(rows.orEmpty().flatMap { it.items.take(10) }, salt)
    tiles.forEach { t ->
        t.items = when {
            t.icon == "Movies" -> ({ coverRows(Discover.pageRows(Discover.HUB_MOVIES, all), 1) })
            t.icon == "Shows" -> ({ coverRows(Discover.pageRows(Discover.HUB_SHOWS, all), 2) })
            t.icon == "Library" -> ({ coverOf(recent + playNext, 3) })
            t.icon == Discover.TRENDING_ENTRY -> ({ coverRows(Discover.pageRows(Discover.TRENDING, all), 4) })
            t.icon == Discover.NEW_ENTRY -> ({ coverRows(Discover.pageRows(Discover.NEW, all), 5) })
            t.icon.startsWith("svc:") -> ({ coverOf(serviceRows.firstOrNull { it.first == t.icon.removePrefix("svc:") }?.second, t.icon.hashCode()) })
            else -> ({ emptyList() })
        }
    }
    tiles.forEach { t ->
        t.art = when {
            // (Live TV: its own picture, a wall of screens with a LIVE badge, tools/launcher/livetv_art.py; a
            // programme on the last channel was a random one.)
            t.icon == "Tv" -> ({ "file:///android_asset/launcher/live_tv.jpg" })
            t.icon == "Movies" -> ({ firstArt(Discover.pageRows(Discover.HUB_MOVIES, all), 1) })
            t.icon == "Shows" -> ({ firstArt(Discover.pageRows(Discover.HUB_SHOWS, all), 2) })
            t.icon == "Library" -> ({ artOf(recent, 3) ?: artOf(playNext, 3) })
            t.icon == Discover.TRENDING_ENTRY -> ({ firstArt(Discover.pageRows(Discover.TRENDING, all), 4) })
            t.icon == Discover.NEW_ENTRY -> ({ firstArt(Discover.pageRows(Discover.NEW, all), 5) })
            t.icon.startsWith("svc:") -> ({ artOf(serviceRows.firstOrNull { it.first == t.icon.removePrefix("svc:") }?.second, t.icon.hashCode()) })
            t.pin != null -> ({ t.pin.members.firstNotNullOfOrNull { LauncherLibrary.facts[it]?.first } })
            else -> ({ null })
        }
    }
}

/** Where the highlight goes as home comes up, and as a Now playing tile comes and goes. */
@Composable
private fun HomeFocusEffects(liveUp: Boolean, rowItems: Map<String, List<String>>, requesters: Map<String, FocusRequester>, firstTile: FocusRequester) {
    val vod = io.github.petebutty.viewarr.ui.media.VodHost
    // The remote's Home button: the highlight on the Now playing tile when something is in the corner, else the first
    // tile. Put there once the window has the remote again: asked for while Android was still bringing Previewarr to
    // the front, it went to the tile without showing, and the first press only brought it up.
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val liveNow by androidx.compose.runtime.rememberUpdatedState(liveUp)
    LaunchedEffect(Launcher.homePresses) {
        if (Launcher.homePresses == Launcher.homeHandled) return@LaunchedEffect
        Launcher.homeHandled = Launcher.homePresses
        androidx.compose.runtime.snapshotFlow { window.isWindowFocused }.first { it }
        awaitFrame(); awaitFrame()
        val nowUp = (vod.active && vod.mini) || liveNow
        if (nowUp || Launcher.lastFocus == null) {
            runCatching { Launcher.columnState.scrollToItem(0) }
            Launcher.rowStates["tiles"]?.let { runCatching { it.scrollToItem(0) } }
            awaitFrame()
            runCatching { firstTile.requestFocus() }
        }
    }
    LaunchedEffect(Unit) {
        awaitFrame(); awaitFrame()
        // (A film in the mini player or a live channel in the corner: its Now playing tile, first; but back from a page
        // opened from one of the tiles (Music, Recordings…), on that tile again. 2026-11-28: it went to Now playing.)
        val nowUp = (vod.active && vod.mini) || liveUp
        // (Back from the TV guide with a film or show in the mini player: its Now playing tile, not Live TV again: the
        // Now playing tile coming in at the front left the highlight nowhere. 2026-12-17.)
        val fromTile = Launcher.lastFocus?.startsWith("tiles|") == true && !(vod.active && vod.mini && Launcher.lastFocus == "tiles|Tv")
        // (A tile further along the row isn't laid out yet when home comes back: the row is moved to it first, so
        // there's a tile to put the highlight on.)
        if (fromTile) {
            val i = rowItems["tiles"]?.indexOf(Launcher.lastFocus!!.substringAfter('|')) ?: -1
            if (i >= 0 && requesters[Launcher.lastFocus!!] == null) {
                runCatching { Launcher.columnState.scrollToItem(0) }
                Launcher.rowStates["tiles"]?.let { runCatching { it.scrollToItem(i) } }
                awaitFrame(); awaitFrame()
            }
        }
        val back = if (nowUp && !fromTile) null else Launcher.lastFocus?.let { requesters[it] }
        if (back == null && nowUp) { runCatching { Launcher.columnState.scrollToItem(0) }; Launcher.rowStates["tiles"]?.let { runCatching { it.scrollToItem(0) } }; awaitFrame() }
        if (back == null || runCatching { back.requestFocus() }.isFailure) runCatching { firstTile.requestFocus() }
    }
    // The film coming back to the mini player (from full screen) puts the highlight on its Now playing tile; the tile
    // going (the film closed or ended) moves it to the first tile, rather than leaving nothing highlighted.
    // (The live channel's Now playing tile as the film's: 2026-11-25, stopping it left nothing highlighted.)
    var filmWas by remember { mutableStateOf((vod.active && vod.mini) || liveUp) }
    LaunchedEffect(vod.active, vod.mini, liveUp) {
        val mini = (vod.active && vod.mini) || liveUp
        if (mini == filmWas) return@LaunchedEffect
        filmWas = mini
        awaitFrame(); awaitFrame()
        if (mini) { Launcher.rowStates["tiles"]?.let { runCatching { it.scrollToItem(0) } }; awaitFrame(); runCatching { firstTile.requestFocus() } }
        // (Not while the film is full screen over the home screen: the highlight is the player's then.)
        else if (!vod.active && (Launcher.lastFocus == "tiles|playing" || Launcher.lastFocus == null)) { Launcher.lastFocus = null; runCatching { firstTile.requestFocus() } }
    }
}

/** One row at a time: the row you are on kept at the foot of the screen. */
@Composable
private fun OneRowFoot(focusRow: androidx.compose.runtime.State<String>, oneRow: Boolean, rowNames: Array<List<Pair<String, String>>>,
                       footGap: androidx.compose.ui.unit.Dp, hintHeight: androidx.compose.ui.unit.Dp) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    // (Switched on with the highlight on the tiles (or in the Customise panel): the tiles brought to their place at once.)
    LaunchedEffect(oneRow) { if (focusRow.value == "tiles") runCatching { Launcher.columnState.scrollToItem(0) } }
    // One row: the row you're on put at the foot, its cards [footGap] above the bottom edge, the hint under them.
    // Worked out afresh from where the rows are now on each move, so quick presses can't add up.
    LaunchedEffect(focusRow.value, oneRow) {
        if (!oneRow) return@LaunchedEffect
        val key = focusRow.value
        val st = Launcher.columnState
        var info = st.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (info == null) {
            val at = (listOf("tiles") + rowNames[0].map { it.first }).indexOf(key)
            if (at < 0) return@LaunchedEffect
            runCatching { st.scrollToItem(at) }; awaitFrame()
            info = st.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@LaunchedEffect
        }
        // (A row's foot: its cards, the 14 dp under them, then the hint.)
        val target = st.layoutInfo.viewportEndOffset - with(density) { (footGap - 14.dp - hintHeight).toPx() }
        val by = info.offset + info.size - target
        if (kotlin.math.abs(by) < 1f) return@LaunchedEffect
        runCatching {
            if (io.github.petebutty.viewarr.ui.common.ListScroll.instant) st.scrollBy(by)
            else st.animateScrollBy(by, androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        }
    }
}

/** The row being moved to sits at the top of the rows, its name showing above it ([titleRoom]). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun topRow(titleRoom: Float) = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    // (As Viewarr's own rows: Settings → Appearance → List scrolling, Instant by default, the list in the same frame as
    // the highlight; a slow eased slide here felt floaty. Smooth: a short quick slide.)
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
        get() = if (io.github.petebutty.viewarr.ui.common.ListScroll.instant) androidx.compose.animation.core.snap()
            else androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.LinearOutSlowInEasing)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - titleRoom
}

/** A row that moves as Viewarr's poster rows do: the highlight stays at the start, the cards slide under it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun <T> SlideRow(rowKey: String, items: List<T>, key: (T) -> Any, start: Int = 0,
                         /** Left on the row's first card: the row's own menu (move it, hide it). */
                         onLeftAtStart: (() -> Unit)? = null,
                         card: @Composable (Int, T, Modifier) -> Unit) {
    // ([start]: the card it starts on.)
    val state = remember(rowKey) { Launcher.rowStates.getOrPut(rowKey) { androidx.compose.foundation.lazy.LazyListState(start) } }
    val slide = io.github.petebutty.viewarr.ui.media.rememberRowSlide(state) { items.size }
    val firstCard = remember { FocusRequester() }
    val hadFocus = remember { booleanArrayOf(false) }
    // A row whose cards change while it hasn't the highlight (Play next: Trakt's shows arrive after the servers' and
    // sort in ahead of them) goes back to its start: the row keeps its first card in view as the list changes, so it
    // had slid along and coming down into it landed on the third card (2026-11-25).
    val firstKey = items.getOrNull(start)?.let(key)
    LaunchedEffect(firstKey) {
        // (Not the row the highlight is coming back to: home returning from a title far along a row slid the row back to
        // its start first, the card to land on was gone, and nothing was highlighted.)
        if (Launcher.lastFocus?.startsWith("$rowKey|") == true) return@LaunchedEffect
        if (!hadFocus[0] && (state.firstVisibleItemIndex != start || state.firstVisibleItemScrollOffset != 0)) runCatching { state.scrollToItem(start) }
    }
    val rowScope = androidx.compose.runtime.rememberCoroutineScope()
    // (The highlighted card followed by its key: a tile moved along the row keeps the highlight but not its place.)
    val focusedKey = remember { arrayOfNulls<Any>(1) }
    androidx.compose.runtime.SideEffect {
        if (slide.focused >= 0) focusedKey[0]?.let { k -> items.indexOfFirst { key(it) == k }.takeIf { it >= 0 }?.let { slide.focused = it } }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides io.github.petebutty.viewarr.ui.media.NoRowScroll) {
        LazyRow(
            state = state,
            // (Room above and below for the highlighted card's grown size and ring: it was cut off at the top.)
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            // (Nothing drawn left of the first card's place but its glow: a service's tile waits there, out of sight.)
            // Every row begins at its first card (2026-11-25): coming down or up into it lands there, and leaving it
            // slides it back to its start ([start]: a service's row starts on its first title, its tile just off the
            // left). (The tiles too, unless one is being moved.)
            modifier = Modifier
                .onPreviewKeyEvent { e ->
                    // (Right on the row's last card stays there: with nothing further along, the highlight jumped up
                    // to the buttons by the clock. 2026-12-15.)
                    if (e.key == Key.DirectionRight && slide.focused >= items.lastIndex && slide.focused >= 0) return@onPreviewKeyEvent true
                    if (onLeftAtStart == null || e.key != Key.DirectionLeft || slide.focused > 0) return@onPreviewKeyEvent false
                    // (A fresh press only: holding Left along the row stops at its first card.)
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onLeftAtStart()
                    true
                }
                .focusProperties { enter = { if (state.layoutInfo.visibleItemsInfo.any { it.index == start }) firstCard else androidx.compose.ui.focus.FocusRequester.Default } }
                .onFocusChanged {
                    // (Only on leaving: the first call, as the row is laid out, isn't one. It slid the row back before
                    // coming home could put the highlight back on the card you'd opened, which then wasn't there.)
                    if (it.hasFocus) hadFocus[0] = true
                    else if (hadFocus[0]) {
                        hadFocus[0] = false
                        slide.focused = -1
                        if (state.firstVisibleItemIndex != start || state.firstVisibleItemScrollOffset != 0) rowScope.launch { runCatching { state.scrollToItem(start) } }
                    }
                }
                // (No line cut at the row's start: the cards left of it are hidden whole, slide.item. It cut the
                // highlighted card's grown edge and glow off straight. 2026-12-02.)
                .then(slide.modifier),
        ) {
            itemsIndexed(items, key = { _, it -> key(it) }) { i, it ->
                card(i, it, Modifier.then(slide.itemOnScreen(i)).then(if (i == start) Modifier.focusRequester(firstCard) else Modifier)
                    .onFocusChanged { f -> if (f.isFocused) { slide.focused = i; focusedKey[0] = key(it) } })
            }
            // (Blank room after the last card, so a short row can still rest on [start] with its controls off the left
            // edge: with only two cards the row couldn't scroll that far, and the gear and arrows always showed. 2026-12-11.)
            if (start > 0) item(key = "end-room") { Spacer(Modifier.fillParentMaxWidth()) }
        }
    }
}

// (Each page set up on the view models Viewarr's screens use before they come up, so they open straight on it:
// opening Movies first and switching after showed the Movies page for a moment. As HomeState.openService /
// openMyLibrary do it.)
private fun openServiceHere(name: String, movies: MediaViewModel, shows: MediaViewModel) {
    val key = "name:$name"
    val show = shows.menuRows.value.rows.any { RowSets.matches(key, it) }
    val type = if (show) MediaType.Show else MediaType.Movie
    val mvm = if (show) shows else movies
    if (mvm.currentRowSet.value != key) { mvm.openLibrary(null, type); mvm.jumpTo(null) }
    mvm.closeTitlePages()
    val (other, otherHidden) = (if (show) movies else shows).orderedRows.value
    val extra = other.filter { RowSets.matches(key, it) && it.id !in otherHidden }
        .map { it.copy(title = it.title + if (show) " (films)" else " (shows)") }
    mvm.showRowSet(key, extra)
    Launcher.open(if (show) Page.Shows else Page.Movies)
}

// Discover Movies / Discover Shows: Discover's page of that kind ([vm]: that kind's), on the Movies / Shows page.
private fun openHub(c: android.content.Context, type: MediaType, vm: MediaViewModel) {
    val set = Discover.hub(type)
    if (vm.currentRowSet.value != set) { vm.openLibrary(null, type); vm.jumpTo(null) }
    vm.closeTitlePages()
    // (A list switched on or off from the other Discover page meanwhile: this one's rows asked for again.)
    vm.load(type, force = io.github.petebutty.viewarr.data.media.DiscoverLists.takeStale(type))
    // (Its rows as moved and hidden on the page: Left from a row's first poster, as on a library's rows.)
    LibRowEdit.showHub(c, vm, set, Discover.entryOf(set).orEmpty())
    Launcher.open(if (type == MediaType.Show) Page.Shows else Page.Movies)
}

/** Several rows as one: their titles in turn, each once. */
private fun interleave(rows: List<MediaRow>): List<MediaItem> {
    val all = ArrayList<MediaItem>()
    val longest = rows.maxOfOrNull { it.items.size } ?: 0
    for (i in 0 until longest) for (r in rows) r.items.getOrNull(i)?.let { all += it }
    return io.github.petebutty.viewarr.data.media.sameTitleOnce(all)
}

/**
 * The background: the highlighted title's artwork in the top-right corner, faded in (LauncherLook), once you've
 * stopped on it; a tile shows a picture of what it opens (looked up from the current tiles, so a tile's picture that
 * arrives after you've stopped on it still shows).
 */
@Composable
private fun HomeWallpaper(itemState: androidx.compose.runtime.State<MediaItem?>, tileState: androidx.compose.runtime.State<Tile?>, tiles: List<Tile>, movies: MediaViewModel, shows: MediaViewModel,
    pickState: androidx.compose.runtime.State<HomeLook.Pick?>) {
    val f = itemState.value
    val icon = tileState.value?.icon
    val rot = pickState.value
    // (A service's card standing in for a tile hidden from the top row isn't among the tiles: its own picture. The
    // changing wallpaper, when it's on, in place of the tiles' own pictures.)
    val tileArt = if (f == null && icon != null) rot?.art ?: (tiles.firstOrNull { it.icon == icon } ?: tileState.value)?.art?.invoke() else null
    LaunchedEffect(f?.key, icon, tileArt) {
        if (f == null && icon == null) return@LaunchedEffect
        // (Nothing to show for it, e.g. Now playing or a title with no artwork: no picture, not the last one's.)
        val art = f?.let { it.backdrop ?: it.poster }
            ?: f?.let { runCatching { (if (it.type == MediaType.Show) shows else movies).publicArt(it)?.first }.getOrNull() }
            ?: tileArt
        delay(300); io.github.petebutty.viewarr.ui.theme.Wallpaper.title = art
    }
}

/** The highlighted title's trailer, top right over its picture, once you've stopped on it (Settings → Playback →
 *  Trailers, as Viewarr's pages), faded into the page at its left and lower edges. */
@Composable
private fun HomeTrailer(itemState: androidx.compose.runtime.State<MediaItem?>, allowed: Boolean, vm: MediaViewModel) {
    val item = itemState.value
    // (In the corner picture's place, the still fading away under it; down to the tiles: FadedTrailer.)
    Box(Modifier.fillMaxWidth()) {
        // (All rows showing: the row you're on covers the trailer's foot, so its buttons sit just above the card with the
        // highlight, level with the row's name (which is at the left; the buttons at the right), measured from the card
        // itself. One row at a time: the rows are at the screen's foot, and the buttons at the trailer's.)
        FadedTrailer(item, active = item != null && allowed, trailers = vm.trailers, onShowing = io.github.petebutty.viewarr.ui.media.HeroTrailer::shown,
            buttonsAboveCard = !HomeLook.oneRow)
    }
}

/** The top of the screen: the highlighted title's picture faded into the background, its name, facts and story. */
@Composable
private fun Banner(itemState: androidx.compose.runtime.State<MediaItem?>, tileState: androidx.compose.runtime.State<Tile?>, vm: MediaViewModel, beside: Boolean = false,
    rotState: androidx.compose.runtime.State<MediaItem?>? = null, onOpen: (MediaItem) -> Unit = {}) {
    // (On the tiles with the changing wallpaper: its film or show, with a More info button (Up from the tiles).)
    val rot = if (itemState.value == null) rotState?.value else null
    val item = itemState.value ?: rot
    val tile = tileState.value
    // (As Viewarr's own banner: the details slide in from the left, easing to a stop, once you've settled on something;
    // the picture fades from one to the next.)
    val anim = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(item?.key ?: tile?.label) {
        anim.snapTo(0f); delay(120)
        anim.animateTo(1f, androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    // A soft patch of the page's colour behind the details, fading out all round: they sit over the picture and the
    // trailer's left edge, and were hard to read on bright ones. (2026-12-02 only [beside], the details further right
    // over the picture's bright middle; always since 2026-12-17, the picture filling the whole page.)
    val shade = AppColors.palette.main
    Box(Modifier.fillMaxWidth().height(300.dp).drawBehind {
        val centre = androidx.compose.ui.geometry.Offset(((if (beside) io.github.petebutty.viewarr.ui.theme.Tokens.BesideWindowStart else 48.dp) + 230.dp).toPx(), 150.dp.toPx())
        val r = 420.dp.toPx()
        withTransform({ scale(1f, 0.5f, centre) }) {
            drawCircle(Brush.radialGradient(0f to shade.copy(alpha = 0.78f), 0.6f to shade.copy(alpha = 0.6f), 1f to Color.Transparent, center = centre, radius = r), r, centre)
        }
    }) {
        // (The picture itself is the page's background, appBackground: the same corner artwork as every page.)
        // ([beside]: a channel or film in the corner window: the details start right of it, not underneath it.
        // 2026-11-28.)
        Column(Modifier.padding(start = if (beside) io.github.petebutty.viewarr.ui.theme.Tokens.BesideWindowStart else 48.dp, top = if (rot != null) 40.dp else 54.dp).width(460.dp).graphicsLayer {
            val t = anim.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = (t * 2.5f).coerceAtMost(1f)
            translationX = -(1f - t) * 48.dp.toPx()
        }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (item != null) (if (item.type == MediaType.Show) "Show" else "Film") else "Previewarr", fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, color = AppColors.Accent)
            // A title's own logo where it has one (Viewarr's TitleLogo), else its name.
            if (item != null) io.github.petebutty.viewarr.ui.media.TitleLogo(item, vm::logoFor, height = 64.dp, maxWidth = 380.dp, fontSize = 32)
            // A service: its wordmark (LauncherBrands) rather than its name written out.
            else {
                val svc = tile != null && tile.icon.startsWith("svc:")
                // (Any other tile whose logo the app has: YouTube's own tile, the YouTube Music app's.)
                val marked = if (svc) LauncherBrands.BannerMark(tile!!.label, vm, 64.dp)
                    else if (tile != null && LauncherUkLogos.has(tile.label)) { Box(Modifier.padding(vertical = 6.dp)) { LauncherUkLogos.Mark(tile.label, 48.dp) }; true } else false
                if (!marked) Text(tile?.label ?: "", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item != null) Text(listOfNotNull(item.subtitle, metaLine(item)).joinToString("  ·  "), fontSize = 13.sp,
                color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // (Two lines when the More info button is under it: three pushed the button down under the tiles. 2026-12-09.)
            // (A soft shadow under the words as well, for bright pictures. 2026-12-17.)
            Text(item?.overview ?: tile?.about ?: "", fontSize = 14.sp, color = AppColors.TextPrimary.copy(alpha = 0.92f),
                maxLines = if (rot != null) 2 else 3, overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.8f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)))
            if (rot != null) FocusCard(onClick = { onOpen(rot) }, modifier = Modifier.padding(top = 4.dp).height(30.dp), shape = RoundedCornerShape(50),
                containerColor = Color.White.copy(alpha = 0.12f)) {
                Text("More info", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp))
            }
        }
    }
}

/** The wallpaper photo's name and credit (Wikimedia's need their author and licence shown), while it's on the tiles. */
@Composable
private fun PhotoCredit(itemState: androidx.compose.runtime.State<MediaItem?>, pickState: androidx.compose.runtime.State<HomeLook.Pick?>, modifier: Modifier) {
    val photo = pickState.value?.photo ?: return
    if (itemState.value != null) return
    val line = listOfNotNull(photo.title, photo.credit).joinToString("  ·  ").takeIf { it.isNotBlank() } ?: return
    Text(line, fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(end = 40.dp, bottom = 10.dp).widthIn(max = 520.dp)
            .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** Voice search, search, Settings and the clock, top right. */
@Composable
private fun TopCorner(modifier: Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = System.currentTimeMillis() } }
    Row(modifier.padding(top = 18.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(AppIcons.Mic) { VoiceBar.ask() }
        RoundIcon(AppIcons.Search) { Launcher.openSearch() }
        RoundIcon(AppIcons.Settings) { Launcher.settingsOpen = true }
        // The box's own notifications (BoxNotifications): a bell while there are any.
        val boxNotes by BoxNotifications.notes.collectAsStateWithLifecycle()
        if (boxNotes.isNotEmpty()) RoundIcon(AppIcons.Bell, tint = AppColors.Accent) { BoxNotifications.open = true }
        // (i): a sign-in that stopped working (AccountAlerts), in amber, until it's acknowledged or works again.
        if (io.github.petebutty.viewarr.data.accounts.AccountAlerts.active.isNotEmpty())
            RoundIcon(AppIcons.Info, tint = Color(0xFFFFB300)) { io.github.petebutty.viewarr.data.accounts.AccountAlerts.open = true }
        // A plugin on this TV has a newer version out: a button in the accent colour, straight to Install plugins.
        io.github.petebutty.viewarr.ui.settings.PluginUpdateButton { tint, open -> RoundIcon(AppIcons.Download, tint = tint, onClick = open) }
        // (The box's own Android settings, as a launcher has: Wi-Fi, display, sound, apps. Only with Previewarr as the
        // launcher (Home button service on): used as an app, the home screen is as it was. Looked at again on coming back.)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val asLauncher = remember(Launcher.home, Launcher.settingsOpen) { Launcher.isHome(ctx) }
        // (Quick settings, 2026-12-11: the box's settings people go to most, and All settings. Shown always.)
        @Suppress("UNUSED_VARIABLE") val unused = asLauncher
        RoundIcon(AppIcons.Tune, modifier = Modifier.focusRequester(QuickSettings.button)) { QuickSettings.toggle() }
        // (The weather beside the clock: Customise home screen → Temperature by the clock.)
        val w = HomeLook.now
        // (The temperature and clock on a dark pill of their own, readable on any wallpaper.)
        @Composable fun pill(lit: Boolean) = Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (HomeLook.showTemp && w != null) Text("${w.temp}°  ${HomeLook.word(w.code)}", fontSize = 15.sp, color = if (lit) Color.Black.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.85f))
            Text(Dates.time(now), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (lit) Color.Black else Color.White)
        }
        // (With the weather showing: OK on it opens the forecast, WeatherForecast. 2026-12-10.)
        if (HomeLook.showTemp && w != null) {
            var lit by remember { mutableStateOf(false) }
            FocusCard(onClick = { HomeLook.forecastOpen = true }, modifier = Modifier.height(32.dp).onFocusChanged { lit = it.isFocused }, shape = RoundedCornerShape(50),
                containerColor = Color.Black.copy(alpha = 0.45f), focusedContainerColor = Color.White, focusedScale = 1.08f, smoothScale = true) {
                Box(Modifier.align(Alignment.Center)) { pill(lit) }
            }
        } else Box(Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))) { pill(false) }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // (A dark round behind each, as behind the clock: a faint white one was lost on bright wallpapers. 2026-12-09.)
    // (Highlighted: filled white with a dark icon, and a little bigger: the glow alone was lost on bright wallpapers.)
    var lit by remember { mutableStateOf(false) }
    FocusCard(onClick = onClick, modifier = modifier.size(36.dp).onFocusChanged { lit = it.isFocused }, shape = RoundedCornerShape(50),
        containerColor = Color.Black.copy(alpha = 0.45f), focusedContainerColor = Color.White, focusedScale = 1.18f, smoothScale = true) {
        androidx.compose.material3.Icon(icon, null, tint = if (lit) Color.Black else tint ?: AppColors.TextPrimary, modifier = Modifier.align(Alignment.Center).size(18.dp))
    }
}

/** A launcher tile: its icon (a service's own logo) and name on a tinted card. */
@Composable
internal fun TileCard(t: Tile, vm: MediaViewModel, lifted: Boolean, onLongClick: () -> Unit, modifier: Modifier) {
    // (The highlight: the rotating glow ring every card has, FocusCard / GlowHighlight.)
    var lit by remember { mutableStateOf(false) }
    Box {
    // (Picked up to move: raised a little, with arrows either side.)
    Box(Modifier.graphicsLayer { translationY = if (lifted) -10.dp.toPx() else 0f }) {
    FocusCard(onClick = t.open, onLongClick = onLongClick, modifier = modifier.width(156.dp * HomeTiles.scale("tiles")).height(88.dp * HomeTiles.scale("tiles")).onFocusChanged { lit = it.isFocused }, shape = RoundedCornerShape(12.dp),
        containerColor = AppColors.Panel, focusedScale = AppColors.palette.posterZoom) {
        TileFace(t, vm, lit)
        // (Animations on: every tile but Now playing (the film's own picture) plays the app's own over its logo; an
        // app's over its icon; Live TV, Discover, Music, Sports, the libraries and the rest over their icon and name.
        // 2026-12-17: only services and apps did; Live TV and the others showed nothing.)
        if (TileAnimations.on && t.icon != "playing" && TilePacks.entryFor(t)?.focus == null)
            TileAnimations.Overlay(t.label, lit, LauncherBrands.coverMark(t.label, if (t.icon.startsWith("svc:")) vm else null)
                ?: if (t.icon.startsWith("app:")) AppTiles.iconMark(t.icon.removePrefix("app:")) else { w, h -> TileMark(t, vm, w, h) },
                LauncherCovers.colourFor(t.label))
    }
    if (lifted) {
        Text("‹", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, modifier = Modifier.align(Alignment.CenterStart).offset(x = (-16).dp))
        Text("›", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, modifier = Modifier.align(Alignment.CenterEnd).offset(x = 16.dp))
    }
    }
    }
}

/** A tile with no logo of its own, for its logo animation: its icon over its name, in white. */
@Composable
private fun TileMark(t: Tile, vm: MediaViewModel, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MenuIcons.Entry(if (t.pin != null) "Library" else t.icon, vm, size = minOf(w, h) * 0.62f, tint = Color.White)
        Text(t.label.substringBefore(" · ").uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = 1.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = w))
    }
}

/** What a tile shows ([small]: in a folder's tile, its name left off). */
@Composable
internal fun TileFace(t: Tile, vm: MediaViewModel, lit: Boolean, small: Boolean = false) {
        @Composable fun iconAndName(iconSize: androidx.compose.ui.unit.Dp) =
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                MenuIcons.Entry(t.icon, vm, size = if (small) iconSize * 0.6f else iconSize, tint = AppColors.TextPrimary)
                if (!small) Text(t.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        if (t.icon.startsWith("folder:")) { FolderFace(t.label, t.members, vm); return }
        // A style pack chosen (Customise home screen → Style pack): its picture for this tile, before any style.
        TilePacks.entryFor(t)?.let { TilePacks.Face(it, t.label, lit); return }
        // A streaming service: its own colours and wordmark filling the tile (LauncherBrands); else its app icon, big.
        // (A cover style on (Customise home screen → Tile style): the services and apps get it too, in their own colour.)
        if (LauncherCovers.style > 0 && t.icon.startsWith("svc:"))
            LauncherCovers.Face(LauncherCovers.style, t.label, LauncherCovers.colourFor(t.label), t.items(), null, lit, logo = LauncherBrands.coverMark(t.label, vm))
        else if (LauncherCovers.style > 0 && t.icon.startsWith("app:")) AppTiles.CoverFace(t.icon.removePrefix("app:"), t.label, lit)
        else if (t.icon.startsWith("svc:")) LauncherBrands.TileFace(t.label, vm) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MenuIcons.Entry(t.icon, vm, size = 54.dp, tint = AppColors.TextPrimary) }
        } else if (t.icon == "playing") NowPlayingFace(t.art(), t.items().firstOrNull(), t.about.removePrefix("Back to full screen").removePrefix(": ").ifBlank { null }, vm)
        // (A cover style on: pinned libraries and TV inputs follow it as every other tile does; they kept their own face.
        // 2026-12-17.)
        else if (LauncherCovers.style > 0 && t.pin != null) PinnedLibraryCover(t.pin, lit)
        else if (LauncherCovers.style > 0 && t.icon.startsWith("input:"))
            LauncherCovers.Face(LauncherCovers.style, t.label, LauncherCovers.colourFor(t.label), emptyList(), null, lit)
        else if (t.pin != null) PinnedLibraryFace(t.pin)
        else if (t.icon.startsWith("app:")) AppTiles.Face(t.icon.removePrefix("app:"), t.label)
        else LauncherTiles.Face(t.icon, t.label, t.items, t.art, lit) { iconAndName(28.dp) }
}

/** A pinned library in the cover style that's on: its own picture and colour, its name lettered. */
@Composable
private fun PinnedLibraryCover(p: HomeTiles.Pin, lit: Boolean) {
    val art = p.members.firstNotNullOfOrNull { LauncherLibrary.facts[it]?.first }
    val name = io.github.petebutty.viewarr.ui.settings.Privacy.library(p.name)
    LauncherCovers.Face(LauncherCovers.style, name, LibraryTiles.styleOf(p.name, p.type).from, emptyList(), art, lit)
}

/** A pinned library: the face it has on the Library page (LibraryTiles), its picture and count as looked up there. */
@Composable
private fun PinnedLibraryFace(p: HomeTiles.Pin) {
    val facts = p.members.map { LauncherLibrary.facts[it] }
    val count = if (facts.all { it != null }) facts.sumOf { it?.second?.coerceAtLeast(0) ?: 0 } else null
    LibraryTiles.Face(p.name, p.sources, p.type, facts.firstNotNullOfOrNull { it?.first }, count)
}

/** The "Now playing" tile: the film's picture, darkened, with a play mark, NOW PLAYING and what's playing. A film with no
 *  picture of its own gets one from TMDB, as the cards do (2026-12-17: the tile was plain black). */
@Composable
private fun NowPlayingFace(own: String?, item: MediaItem?, name: String?, vm: MediaViewModel) {
    val art by androidx.compose.runtime.produceState(own, own, item?.key) {
        if (own != null || item == null) return@produceState
        value = runCatching { vm.publicArt(item)?.first }.getOrNull()
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        art?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
            androidx.compose.material3.Icon(io.github.petebutty.viewarr.ui.common.AppIcons.Play, null, tint = Color.White, modifier = Modifier.size(22.dp))
            Text("NOW PLAYING", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = 1.sp)
            name?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f))) }
        }
    }
}

/** A home card's size: the same as the pages' wide cards (Settings → Row cards → Wide), so home fits as many rows; times
 *  [row]'s own size (Settings → Home screen). */
@Composable
private fun cardWidth(row: String): androidx.compose.ui.unit.Dp = AppColors.palette.rowPosterWidth.dp * 16f / 9f * 1.05f * HomeTiles.scale(row)

/** A service's tile at the start of its row: card sized, its logo filling it (LauncherBrands); OK opens it. */
@Composable
private fun LeadCard(t: Tile, row: String, vm: MediaViewModel, modifier: Modifier) {
    val w = cardWidth(row)
    FocusCard(onClick = t.open, modifier = modifier.width(w).height(w * 9f / 16f),
        shape = RoundedCornerShape(10.dp), containerColor = AppColors.Panel, focusedScale = AppColors.palette.posterZoom) {
        LauncherBrands.TileFace(t.label, vm) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MenuIcons.Entry(t.icon, vm, size = 56.dp, tint = AppColors.TextPrimary) }
        }
    }
}

/**
 * A title: its wide picture with its name (and episode) across the foot on a soft shade, and for something
 * part-watched, how far through; the pages' wide card (2026-11-25: names under the cards took the height of a row).
 */
/** A home row's own controls, off its left edge until Left brings them in. */
private enum class RowControl { Move, Gear }

/**
 * One of a row's controls, a round button as tall as the row's cards are: the gear (OK: the row's options), or the
 * move control (Up / Down move the row past the one above or below; nothing else to press).
 */
@Composable
private fun RowControlCard(c: RowControl, row: String, modifier: Modifier, onGear: () -> Unit, onMove: (Int) -> Unit) {
    val w = cardWidth(row)
    // (On a control with a trailer still playing: Up / Down move the row, they don't go to the trailer's buttons.)
    var lit by remember { mutableStateOf(false) }
    @Suppress("NAME_SHADOWING") val modifier = modifier.onFocusChanged { io.github.petebutty.viewarr.ui.media.HeroTrailer.offCard = it.isFocused; lit = it.isFocused }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (lit) io.github.petebutty.viewarr.ui.media.HeroTrailer.offCard = false } }
    Box(Modifier.width(72.dp).height(w * 9f / 16f), contentAlignment = Alignment.Center) {
        if (c == RowControl.Gear) io.github.petebutty.viewarr.ui.common.RoundIconButton(AppIcons.Settings, "Options", onGear, modifier, width = 46.dp, columnWidth = 72.dp)
        else io.github.petebutty.viewarr.ui.common.RoundIconButton(null, "▲ ▼ move", {}, modifier.onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionUp && e.key != Key.DirectionDown) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) onMove(if (e.key == Key.DirectionUp) -1 else 1)
            true
        }, width = 46.dp, columnWidth = 72.dp, face = { lit ->
            androidx.tv.material3.Icon(AppIcons.Swap, contentDescription = null, tint = if (lit) AppColors.OnAccent else AppColors.TextPrimary,
                modifier = Modifier.align(Alignment.Center).size(24.dp).graphicsLayer { rotationZ = 90f })
        })
    }
}

@Composable
private fun TitleCard(item: MediaItem, row: String, vm: MediaViewModel, modifier: Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    // No picture of its own (a new-episode card): the show's from TMDB.
    val ownArt = item.backdrop ?: item.poster
    // (Not found the first time, e.g. the network isn't up yet just after the box starts: asked again a few times,
    // further apart. 2026-12-15: cards stayed blank after a reboot.)
    val art by androidx.compose.runtime.produceState(ownArt, item.key) {
        if (ownArt != null) return@produceState
        for (wait in listOf(0L, 4_000L, 10_000L, 25_000L, 60_000L, 120_000L)) {
            delay(wait)
            value = runCatching { vm.publicArt(item)?.first }.getOrNull()
            if (value != null) break
        }
    }
    val w = cardWidth(row)
    FocusCard(onClick = onClick, onLongClick = onLongClick, modifier = modifier.width(w).height(w * 9f / 16f), shape = RoundedCornerShape(10.dp),
        containerColor = AppColors.Panel, focusedScale = AppColors.palette.posterZoom) {
        Box(Modifier.fillMaxSize()) {
            // (A picture that didn't load, e.g. just after the box starts: tried again, up to 4 times, further apart.)
            var again by androidx.compose.runtime.remember(art) { androidx.compose.runtime.mutableIntStateOf(0) }
            var failed by androidx.compose.runtime.remember(art) { androidx.compose.runtime.mutableStateOf(false) }
            LaunchedEffect(failed, again) { if (failed && again < 4) { delay(5_000L * (again + 1)); failed = false; again++ } }
            art?.let { androidx.compose.runtime.key(again) { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { failed = true }) } }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                // (Taller and darker, and a shadow under the words: white names were hard to read on bright pictures. 2026-12-17.)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.9f)))
                .padding(start = 8.dp, end = 8.dp, top = 28.dp, bottom = if (item.progress != null) 10.dp else 6.dp)) {
                Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)))
                item.subtitle?.let { Text(it, fontSize = 10.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f))) }
            }
            // (Not out at home yet: In cinemas / Out 9 Jan / Coming 19 Mar.)
            with(io.github.petebutty.viewarr.ui.media.ReleaseBadge) { Pill(item) }
            item.progress?.takeIf { it > 0f }?.let { p ->
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(AppColors.Accent))
            }
        }
    }
}

/**
 * The live channel in the corner over the home screen, where films' mini player sits (CornerPicture): the same player
 * live TV uses, which carries on by itself, shown here. (A channel mpv took over isn't shown here; its sound goes on.)
 */
@Composable
internal fun LiveCorner(playback: io.github.petebutty.viewarr.playback.PlaybackViewModel, modifier: Modifier) {
    val version by playback.playerVersion.collectAsStateWithLifecycle()
    val (w, h) = io.github.petebutty.viewarr.ui.theme.CornerPicture.size()
    // The app's one live video view shows here (LiveVideo.kt), rounded like the guide's window (the same 8 dp): no
    // second view, so coming home from the guide doesn't stop the picture while it's handed over.
    if (io.github.petebutty.viewarr.ui.player.LiveVideo.hosted) {
        Box(modifier.size(w, h).liveVideoSlot(8.dp))
        return
    }
    Box(modifier.size(w, h).graphicsLayer { clip = true; shape = RoundedCornerShape(8.dp) }.background(Color.Black)) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                androidx.media3.ui.PlayerView(ctx).apply {
                    useController = false
                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                    isFocusable = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = { view ->
                @Suppress("UNUSED_EXPRESSION") version
                if (view.player !== playback.player) view.player = playback.player
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

