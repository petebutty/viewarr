package io.github.petebutty.viewarr.ui.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaLibrary
import io.github.petebutty.viewarr.data.media.MediaRow
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.media.PosterCard
import io.github.petebutty.viewarr.ui.media.RowTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * A library as rows (2026-12-09), like the Movies and Shows pages: the highlighted title's name and story at the top,
 * rows under it. The rows are the server's own for that library (CatalogRepository.libraryRows); a tile of several
 * libraries (Shelf) puts rows of the same name together. Browse shows the library as the grid until you leave it
 * (LibraryView.browsing).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LibraryRowsPage(name: String, sources: String, members: List<Pair<MediaLibrary, MediaType>>, type: MediaType, cornerUp: Boolean,
                             movies: MediaViewModel, shows: MediaViewModel, onBack: () -> Unit) {
    val vm = if (type == MediaType.Show) shows else movies
    val context = androidx.compose.ui.platform.LocalContext.current
    val pageKey = remember(members) { members.joinToString("+") { it.first.key } }
    // (A library opened before shows its rows at once, from the last time (LibraryRowCache), and they're asked for again
    // behind: Plex works its rows out on each ask, which took seconds. 2026-12-09.)
    val rows by produceState(LibraryRowCache.rows[pageKey], pageKey) {
        // (Back from the rows comes here only to go up a level: nothing to ask for.)
        if (LibraryView.shownAsCatalog == pageKey && value != null) return@produceState
        // (Asked for apart from this page, which goes as the rows open: they reach the rows page in place, if it's still up.)
        val mvm = if (type == MediaType.Show) shows else movies
        val fresh = LibraryRowCache.load(pageKey) {
            coroutineScope {
                members.map { (lib, t) -> async { runCatching { (if (t == MediaType.Show) shows else movies).libraryRows(lib, t) }.getOrDefault(emptyList()) } }.awaitAll()
            }.let(::joinRows)
        }
        if (value == null) value = fresh.await()
        else LibraryRowCache.app.launch {
            val got = fresh.await()
            if (got.isNotEmpty() && mvm.currentRowSet.value == MediaViewModel.LIB_SET + name) LibRowEdit.show(context, mvm, name, pageKey, got)
        }
    }
    var order by remember(pageKey) { mutableStateOf(LibraryRowPrefs.order(context, pageKey)) }
    var hidden by remember(pageKey) { mutableStateOf(LibraryRowPrefs.hidden(context, pageKey)) }
    var menuFor by remember { mutableStateOf<MediaRow?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(onBack = onBack)
    // Shown as Movies / Shows' own page (2026-12-09: "the same as going into a catalog": its header, two rows on screen,
    // the same scrolling): the rows handed to that page as a set; Back from it comes here once, which goes up a level.
    LaunchedEffect(rows != null) {
        val got = rows ?: return@LaunchedEffect
        if (LibraryView.shownAsCatalog == pageKey) { LibraryView.shownAsCatalog = null; onBack(); return@LaunchedEffect }
        if (got.isEmpty()) return@LaunchedEffect
        LibraryView.shownAsCatalog = pageKey
        val show = type == MediaType.Show
        val mvm = if (show) shows else movies
        mvm.closeTitlePages(); mvm.openLibrary(null, type); mvm.jumpTo(null)
        LibRowEdit.show(context, mvm, name, pageKey, got)
        Launcher.open(if (show) Page.Shows else Page.Movies)
        LauncherLibrary.keep()
    }
    if (rows == null || rows!!.isNotEmpty()) {
        Box(Modifier.fillMaxSize()) { Text("Loading…", fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.align(Alignment.Center)) }
        return
    }
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    // (The page's corner artwork: the highlighted title's, once you've rested on it, as on the poster wall.)
    LaunchedEffect(focused?.key) { focused?.let { kotlinx.coroutines.delay(300); io.github.petebutty.viewarr.ui.theme.Wallpaper.title = it.backdrop } }
    val first = remember { FocusRequester() }
    val viewPill = remember { FocusRequester() }
    LaunchedEffect(rows != null) {
        if (rows == null) return@LaunchedEffect
        awaitFrame(); awaitFrame()
        if (runCatching { first.requestFocus() }.isFailure) runCatching { viewPill.requestFocus() }
    }
    fun open(item: MediaItem) {
        val show = item.type == MediaType.Show
        movies.closeTitlePages(); shows.closeTitlePages()
        (if (show) shows else movies).open(item)
        Launcher.openTitle(if (show) Page.Shows else Page.Movies)
        LauncherLibrary.keep()
    }
    Column(Modifier.fillMaxSize()) {
        PageHead(cornerUp) {
            Column(Modifier.padding(start = 48.dp, end = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, modifier = Modifier.padding(end = 12.dp))
                    AppPill(text = "Browse", selected = false, onClick = { LibraryView.browsing = pageKey }, modifier = Modifier.focusRequester(viewPill).padding(bottom = 2.dp), height = 30.dp)
                    Text(sources, fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 12.dp, bottom = 3.dp))
                }
            }
        }
        // The highlighted title: its logo (or name), what it is and its story.
        Box(Modifier.fillMaxWidth().height(150.dp).padding(start = 48.dp, top = 12.dp)) {
            focused?.let { item ->
                Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    io.github.petebutty.viewarr.ui.media.TitleLogo(item, vm::logoFor, height = 52.dp, maxWidth = 360.dp, fontSize = 28)
                    Text(listOfNotNull(item.subtitle, item.year?.toString(), item.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }, item.origin).joinToString("  ·  "),
                        fontSize = 13.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.overview.orEmpty(), fontSize = 13.sp, color = AppColors.TextPrimary.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val got = rows?.let { all ->
            val placed = order.withIndex().associate { it.value to it.index }
            // (A show once per row: two of its episodes, or the same show on two servers, came out as two cards.)
            all.map { r -> r.copy(items = r.items.distinctBy { i -> i.tmdbId?.let { "t$it" } ?: (i.title.lowercase() + "|" + i.year) }) }
                .filter { it.title.lowercase() !in hidden }.withIndex()
                .sortedWith(compareBy({ placed[it.value.title.lowercase()] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
        }
        /** [row] moved up (-1) or down (+1) past the row next to it. */
        fun move(row: MediaRow, by: Int) {
            val shown = got.orEmpty().map { it.title.lowercase() }
            val at = shown.indexOf(row.title.lowercase()); val to = at + by
            if (at < 0 || to !in shown.indices) return
            val list = shown.toMutableList(); list.add(to, list.removeAt(at))
            order = LibraryRowPrefs.setOrder(context, pageKey, list + order.filter { it !in list })
        }
        menuFor?.let { row ->
            io.github.petebutty.viewarr.ui.common.OptionsPopup(
                title = row.title,
                description = "This row in $name.",
                options = listOfNotNull(
                    io.github.petebutty.viewarr.ui.common.PopupOption("Hide this row") {
                        hidden = LibraryRowPrefs.setHidden(context, pageKey, row.title.lowercase(), true)
                        scope.launch { awaitFrame(); awaitFrame(); if (runCatching { first.requestFocus() }.isFailure) runCatching { viewPill.requestFocus() } }
                    },
                    if (hidden.isEmpty()) null else io.github.petebutty.viewarr.ui.common.PopupOption("Show hidden rows (${hidden.size})") {
                        hidden = LibraryRowPrefs.setHidden(context, pageKey, null, false)
                    },
                ),
                onClose = { menuFor = null },
            )
        }
        when {
            got == null -> Text("Loading…", fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 48.dp))
            got.isEmpty() && hidden.isNotEmpty() -> AppPill(text = "Show hidden rows (${hidden.size})", selected = false,
                onClick = { hidden = LibraryRowPrefs.setHidden(context, pageKey, null, false) }, modifier = Modifier.padding(start = 48.dp), height = 34.dp)
            got.isEmpty() -> Text("This server has no rows for this library. Browse, at the top, shows all of it.", fontSize = 14.sp,
                color = AppColors.TextSecondary, modifier = Modifier.padding(start = 48.dp))
            // (The row moved to sits at the top, its name above it (the card is what is brought into view, so its name is room above), the rows sliding under it: the highlight stays in one
            // place, as on the Movies and Shows pages. It had followed the highlight down the screen. 2026-12-09.)
            else -> { val titleRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
            val spec = remember(titleRoom) { atTop(titleRoom) }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 600.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                got.forEachIndexed { r, row ->
                    item(key = row.id) {
                        Column {
                            RowTitle(row.title, Modifier.padding(start = 48.dp))
                            // (Along a row: the ordinary end-of-view scrolling, not the rows' "to the top".)
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides alongRow) {
                            // (The row's two controls wait off its left edge, as on the home screen: Left from the first card is
                            // the gear (hide the row), Left again the move control (Up / Down move the row). Leaving the row puts
                            // them back out of sight.)
                            val rowState = androidx.compose.foundation.lazy.rememberLazyListState(2)
                            LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.onFocusChanged { if (!it.hasFocus && rowState.firstVisibleItemIndex < 2) scope.launch { rowState.scrollToItem(2) } }) {
                                // (Anything left of the row's start, the two controls until you go to them, isn't drawn: they peeked in.)
                                fun hidden(index: Int) = Modifier.graphicsLayer {
                                    val at = rowState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset
                                    alpha = if (at != null && at < 0) 0f else 1f
                                }
                                item(key = "ctl-move") {
                                    io.github.petebutty.viewarr.ui.common.RoundIconButton(null, "▲ ▼ move", {}, hidden(0).onPreviewKeyEvent { e ->
                                        if (e.key != androidx.compose.ui.input.key.Key.DirectionUp && e.key != androidx.compose.ui.input.key.Key.DirectionDown) return@onPreviewKeyEvent false
                                        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) move(row, if (e.key == androidx.compose.ui.input.key.Key.DirectionUp) -1 else 1)
                                        true
                                    }, width = 46.dp, columnWidth = 72.dp, face = { lit ->
                                        androidx.tv.material3.Icon(io.github.petebutty.viewarr.ui.common.AppIcons.Swap, contentDescription = null,
                                            tint = if (lit) AppColors.OnAccent else AppColors.TextPrimary,
                                            modifier = Modifier.align(Alignment.Center).size(24.dp).graphicsLayer { rotationZ = 90f })
                                    })
                                }
                                item(key = "ctl-gear") {
                                    io.github.petebutty.viewarr.ui.common.RoundIconButton(io.github.petebutty.viewarr.ui.common.AppIcons.Settings, "Options", { menuFor = row },
                                        hidden(1), width = 46.dp, columnWidth = 72.dp)
                                }
                                items(row.items, key = { it.key }) { item ->
                                    val m = Modifier
                                        .then(if (r == 0 && item === row.items.first()) Modifier.focusRequester(first) else Modifier)
                                        .onFocusChanged { if (it.isFocused) focused = item }
                                    PosterCard(item, m, onClick = { open(item) }, rowCards = true)
                                }
                            }
                            }
                        }
                    }
                }
            }
            } }
        }
    }
}

/** Each library page's rows from the last time it was opened (this run of the app), and the list handed to the page. */
internal object LibraryRowCache {
    val app = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    val rows = HashMap<String, List<MediaRow>>()
    /** Asks for [key]'s rows (kept for next time when there are any), apart from any page. */
    fun load(key: String, ask: suspend () -> List<MediaRow>) = app.async {
        ask().also { if (it.isNotEmpty() || key !in rows) rows[key] = it }
    }
}

/** A show once per row: two of its episodes, or the same show on two servers, came out as two cards. */
private fun distinctShows(rows: List<MediaRow>) = rows.map { r -> r.copy(items = r.items.distinctBy { i -> i.tmdbId?.let { "t$it" } ?: (i.title.lowercase() + "|" + i.year) }) }

/**
 * A library's rows on the Movies / Shows page: moved or hidden from there (Left at the start of a row, as on the home
 * screen; 2026-12-09, lost when libraries moved onto that page). Keeps the rows as they came, to lay out again after
 * each change.
 */
internal object LibRowEdit {
    private var name: String? = null
    private var page: String? = null
    private var raw: List<MediaRow> = emptyList()
    var menuFor by mutableStateOf<MediaRow?>(null)

    /** A Discover page (its set) on show, not a library: its rows are Discover's, laid out there. */
    private var hub: String? = null

    fun show(c: android.content.Context, vm: MediaViewModel, name: String, page: String, rows: List<MediaRow>) {
        this.name = name; this.page = page; raw = rows; hub = null
        vm.showRowSet(MediaViewModel.LIB_SET + name, laidOut(c))
    }

    /** Discover Movies / Discover Shows ([set]) opened: its rows moved and hidden the same way. */
    fun showHub(c: android.content.Context, vm: MediaViewModel, set: String, name: String) {
        this.name = name; page = set; raw = emptyList(); hub = set
        apply(c, vm)
        vm.showRowSet(set)
    }

    /** The rows of [set] can be moved and hidden here: a library's, or a Discover page's. */
    fun editable(set: String?) = set != null && (set.startsWith(MediaViewModel.LIB_SET) || io.github.petebutty.viewarr.ui.media.Discover.isHub(set))

    /** After a row was moved, hidden or brought back: the page drawn again that way. */
    private fun apply(c: android.content.Context, vm: MediaViewModel) {
        val p = page ?: return; val n = name ?: return
        val h = hub
        if (h != null) io.github.petebutty.viewarr.ui.media.Discover.setLayout(h, LibraryRowPrefs.order(c, p), LibraryRowPrefs.hidden(c, p))
        else vm.showRowSet(MediaViewModel.LIB_SET + n, laidOut(c))
    }

    /** The rows on the page now, in its order. */
    private fun shownNow(c: android.content.Context): List<MediaRow> =
        hub?.let { io.github.petebutty.viewarr.ui.media.Discover.run { pageRows(it, rows.value) } } ?: laidOut(c)

    private fun laidOut(c: android.content.Context): List<MediaRow> {
        val p = page ?: return emptyList()
        val order = LibraryRowPrefs.order(c, p); val hidden = LibraryRowPrefs.hidden(c, p)
        val placed = order.withIndex().associate { it.value to it.index }
        return distinctShows(raw).filter { it.title.lowercase() !in hidden }.withIndex()
            .sortedWith(compareBy({ placed[it.value.title.lowercase()] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    }

    /** The row whose controls are out (Left from its first poster), and whether one of them has the highlight. */
    var controlsFor by mutableStateOf<String?>(null)
    var controlsLit by mutableStateOf(false)

    /** [row] moved up (-1) or down (+1) past the row next to it. */
    fun move(c: android.content.Context, vm: MediaViewModel, row: MediaRow, by: Int) {
        val p = page ?: return
        val shown = shownNow(c).map { it.title.lowercase() }
        val at = shown.indexOf(row.title.lowercase()); val to = at + by
        if (at < 0 || to !in shown.indices) return
        val list = shown.toMutableList(); list.add(to, list.removeAt(at))
        LibraryRowPrefs.setOrder(c, p, list + LibraryRowPrefs.order(c, p).filter { it !in list })
        apply(c, vm)
    }

    /**
     * A row's own controls, as on the home screen: the move control (Up / Down move the row), then the gear (OK: hide
     * it, or bring hidden rows back). They come in at the row's start with Left from its first poster, the gear lit;
     * Right goes back to the posters, and they go away once neither has the highlight.
     */
    @Composable
    fun Controls(vm: MediaViewModel, row: MediaRow) {
        val c = androidx.compose.ui.platform.LocalContext.current
        val gear = remember { FocusRequester() }
        val arrows = remember { FocusRequester() }
        val fm = androidx.compose.ui.platform.LocalFocusManager.current
        val had = remember { booleanArrayOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        LaunchedEffect(Unit) { awaitFrame(); runCatching { gear.requestFocus() } }
        androidx.compose.foundation.layout.Row(
            Modifier.padding(start = 40.dp, end = 4.dp, bottom = 24.dp)
                .onFocusChanged { f ->
                    controlsLit = f.hasFocus
                    // (Gone only once the highlight has really left both: as it hops from the gear to the move control
                    // neither has it for an instant, and taking them away then left it nowhere to land; it fell to the
                    // page's Lists / Browse pill. 2026-12-16.)
                    if (f.hasFocus) had[0] = true else if (had[0]) scope.launch { awaitFrame(); awaitFrame(); if (!controlsLit && controlsFor == row.id) controlsFor = null }
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            // (Left from the gear: the move control, and Left there stays on it. Left from the gear went off to the
            // library's Browse button. 2026-12-10.)
            io.github.petebutty.viewarr.ui.common.RoundIconButton(null, "▲ ▼ move", {}, Modifier.focusRequester(arrows)
                .focusProperties { left = arrows }.onPreviewKeyEvent { e ->
                when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionUp, androidx.compose.ui.input.key.Key.DirectionDown -> {
                        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) move(c, vm, row, if (e.key == androidx.compose.ui.input.key.Key.DirectionUp) -1 else 1)
                        true
                    }
                    androidx.compose.ui.input.key.Key.Back -> { if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right); fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }; true }
                    // (Nothing further left: the press ends here, not at whatever else the page has up there.)
                    androidx.compose.ui.input.key.Key.DirectionLeft -> true
                    else -> false
                }
            }, width = 46.dp, columnWidth = 72.dp, face = { lit ->
                androidx.tv.material3.Icon(io.github.petebutty.viewarr.ui.common.AppIcons.Swap, contentDescription = null,
                    tint = if (lit) AppColors.OnAccent else AppColors.TextPrimary,
                    modifier = Modifier.align(Alignment.Center).size(24.dp).graphicsLayer { rotationZ = 90f })
            })
            io.github.petebutty.viewarr.ui.common.RoundIconButton(io.github.petebutty.viewarr.ui.common.AppIcons.Settings, "Options",
                { controlsFor = null; menuFor = row },
                Modifier.focusRequester(gear).focusProperties { left = arrows }.onPreviewKeyEvent { e ->
                    // Left: the move control, asked for by name; Up / Down do nothing here. Left to the focus system,
                    // these could end on the page's Lists (or Browse) pill above. 2026-12-16.
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionLeft -> { if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { arrows.requestFocus() }; return@onPreviewKeyEvent true }
                        androidx.compose.ui.input.key.Key.DirectionUp, androidx.compose.ui.input.key.Key.DirectionDown -> return@onPreviewKeyEvent true
                        else -> Unit
                    }
                    if (e.key != androidx.compose.ui.input.key.Key.Back) return@onPreviewKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                    true
                }, width = 46.dp, columnWidth = 72.dp)
        }
    }

    /** The menu for [menuFor], over the Movies / Shows page (MediaScreen). */
    @Composable
    fun Menu(vm: MediaViewModel) {
        val row = menuFor ?: return
        val c = androidx.compose.ui.platform.LocalContext.current
        val p = page ?: return
        val n = name ?: return
        val shown = shownNow(c).map { it.title.lowercase() }
        val hidden = LibraryRowPrefs.hidden(c, p)
        io.github.petebutty.viewarr.ui.common.OptionsPopup(
            title = row.title,
            description = "This row in $n.",
            options = listOfNotNull(
                if (shown.size > 1) io.github.petebutty.viewarr.ui.common.PopupOption("Hide this row") {
                    LibraryRowPrefs.setHidden(c, p, row.title.lowercase(), true)
                    apply(c, vm)
                } else null,
                if (hidden.isEmpty()) null else io.github.petebutty.viewarr.ui.common.PopupOption("Show hidden rows (${hidden.size})") {
                    LibraryRowPrefs.setHidden(c, p, null, false)
                    apply(c, vm)
                },
            ),
            onClose = { menuFor = null },
        )
    }
}

/** Library rows moved or hidden, per library page (its libraries' keys); rows known by their names (lower case). */
internal object LibraryRowPrefs {
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("library_rows", android.content.Context.MODE_PRIVATE)
    fun order(c: android.content.Context, page: String): List<String> = prefs(c).getString("order:$page", "").orEmpty().split('\n').filter { it.isNotEmpty() }
    fun setOrder(c: android.content.Context, page: String, keys: List<String>): List<String> { prefs(c).edit().putString("order:$page", keys.joinToString("\n")).apply(); return keys }
    fun hidden(c: android.content.Context, page: String): Set<String> = prefs(c).getStringSet("hidden:$page", emptySet()).orEmpty()
    fun setHidden(c: android.content.Context, page: String, key: String?, hide: Boolean): Set<String> {
        // (key null: every hidden row back.)
        val now = if (key == null) emptySet() else hidden(c, page).toMutableSet().apply { if (hide) add(key) else remove(key) }
        prefs(c).edit().putStringSet("hidden:$page", now).apply()
        return now
    }
}

/** The row moved to: its top at the list's top (less [titleRoom]), wherever it was. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun atTop(titleRoom: Float) = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
        get() = if (io.github.petebutty.viewarr.ui.common.ListScroll.instant) androidx.compose.animation.core.snap()
            else androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.LinearOutSlowInEasing)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - titleRoom
}

/** Along a row: only as far as needed to bring the card in (the standard behaviour). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val alongRow = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0f && end <= containerSize -> 0f
            offset < 0f && end > containerSize -> 0f
            offset < 0f -> offset
            else -> end - containerSize
        }
    }
}

/** Several libraries' rows as one page: rows of the same name put together (their titles in turn, each once), in the order first seen. */
private fun joinRows(lists: List<List<MediaRow>>): List<MediaRow> {
    if (lists.size == 1) return lists[0]
    val byName = LinkedHashMap<String, MutableList<MediaRow>>()
    lists.forEach { l -> l.forEach { r -> byName.getOrPut(r.title.lowercase()) { ArrayList() } += r } }
    return byName.values.map { group ->
        val out = ArrayList<MediaItem>(); val seen = HashSet<String>()
        val longest = group.maxOf { it.items.size }
        for (i in 0 until longest) for (r in group) r.items.getOrNull(i)?.let { if (seen.add(it.key)) out += it }
        group[0].copy(id = "librows-" + group[0].id, items = out)
    }
}

/**
 * Browse, top left over a library shown as rows (2026-12-09): the whole library as the grid (sort, filters, A–Z) for
 * now; leaving it for the list of libraries puts rows back. (Wide or posters: Row cards, the one setting for every page.)
 */
@Composable
internal fun LibraryBrowseButton(enabled: Boolean = true) {
    // ([enabled]: off under a title's page, as DiscoverListsMenu.Button.)
    AppPill(text = "Browse", selected = false, enabled = enabled, onClick = {
        LibraryView.browsing = LibraryView.shownAsCatalog
        LibraryView.shownAsCatalog = null
        Launcher.goHome(); LauncherLibrary.keep()
    }, modifier = Modifier.focusRequester(LibraryView.browseFocus).onFocusChanged { LibraryView.browseLit = it.isFocused }, height = 28.dp)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { LibraryView.browseLit = false } }
}
