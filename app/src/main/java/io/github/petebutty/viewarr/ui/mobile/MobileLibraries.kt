package io.github.petebutty.viewarr.ui.mobile

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.media.LibKind
import io.github.petebutty.viewarr.data.media.LibraryQuery
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaLibrary
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.media.PROVIDER_LIBRARY
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.launcher.MergedList
import io.github.petebutty.viewarr.ui.launcher.MergedOrder
import io.github.petebutty.viewarr.ui.launcher.MergedQuery
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.launch

/*
 * Libraries on a phone or tablet (2026-11-29, as Previewarr has on the TV): a Libraries row at the top of Films and
 * Shows (your servers' libraries, and "All my films / shows": every library as one list, each title once), a library
 * page with search, sort, filters and an A–Z strip to drag along, and libraries pinned to Home as rows of their own.
 * The data is the TV's (MediaViewModel's library browsing, MergedList); only the screens are the phone's.
 */

/** Every library of a kind as one list, each title once (MergedList): its tile, page and pin use this key. */
internal const val ALL_LIBRARIES = "all"

internal fun allLibrariesTitle(type: MediaType) = if (type == MediaType.Movie) "All my films" else "All my shows"

/** Which "All my films / shows" page is open (null: none). */
internal object MobileLibraryNav {
    var merged by mutableStateOf<MediaType?>(null)
}

/**
 * Libraries pinned to this phone's Home (each device keeps its own). Prefs "mobile_pins", one per line:
 * type, library key ([ALL_LIBRARIES] for all of them), name.
 */
internal object MobilePins {
    data class Pin(val type: MediaType, val key: String, val title: String)
    /** Bumped on every change, for Home to read the list again. */
    var version by mutableIntStateOf(0)
        private set
    private fun prefs(c: Context) = c.getSharedPreferences("mobile_pins", Context.MODE_PRIVATE)
    fun pins(c: Context): List<Pin> = prefs(c).getString("pins", "").orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 3) null else runCatching { Pin(MediaType.valueOf(p[0]), p[1], p[2]) }.getOrNull()
    }
    fun isPinned(c: Context, type: MediaType, key: String) = pins(c).any { it.type == type && it.key == key }
    fun toggle(c: Context, pin: Pin) {
        val cur = pins(c)
        val same: (Pin) -> Boolean = { it.type == pin.type && it.key == pin.key }
        val next = if (cur.any(same)) cur.filterNot(same) else cur + pin
        prefs(c).edit().putString("pins", next.joinToString("\n") { "${it.type.name}\t${it.key}\t${it.title.replace('\t', ' ').replace('\n', ' ')}" }).apply()
        version++
    }
}

/** A library tile's picture and count, kept while the app runs (each tile asked its server every time the page opened). */
private object LibraryFacts {
    val known = HashMap<String, Pair<String?, Int>>()
}

/** The libraries a Films / Shows page lists (server libraries, not collections or playlists). */
@Composable
internal fun rememberLibraries(vm: MediaViewModel, type: MediaType): List<MediaLibrary> {
    LaunchedEffect(type) { vm.loadLibraries(type) }
    val libs by vm.libraries.collectAsStateWithLifecycle()
    return libs.orEmpty().filter { it.kind == LibKind.Library }
}

/** Films / Shows: the Libraries row at the top. A tap opens a library; a long press pins it to Home. */
@Composable
internal fun LibrariesRow(vm: MediaViewModel, type: MediaType) {
    val list = rememberLibraries(vm, type)
    if (list.isEmpty()) return
    var held by remember { mutableStateOf<Pair<String, String>?>(null) }
    held?.let { (key, title) -> PinSheet(type, key, title) { held = null } }
    Column(Modifier.padding(top = 10.dp)) {
        Text("Libraries", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.size > 1) item(key = ALL_LIBRARIES) {
                LibraryTile(allLibrariesTitle(type), "Every library, each title once", null, onLongPress = { held = ALL_LIBRARIES to allLibrariesTitle(type) }) {
                    MobileLibraryNav.merged = type
                }
            }
            items(list, key = { it.key }) { lib ->
                val facts by produceState(LibraryFacts.known[lib.key], lib.key) {
                    if (value == null) vm.libraryFacts(lib, type)?.let { LibraryFacts.known[lib.key] = it; value = it }
                }
                val count = facts?.second?.takeIf { it > 0 }?.let { "  ·  %,d".format(it) }.orEmpty()
                LibraryTile(lib.title, sourceName(lib) + count, facts?.first, onLongPress = { held = lib.key to lib.title }) { vm.openLibrary(lib, type) }
            }
        }
    }
}

private fun sourceName(lib: MediaLibrary) = if (lib.source == PROVIDER_LIBRARY) "IPTV" else lib.source

/** A library's tile: a wide picture from something added lately, its name and where it is over the foot. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun LibraryTile(title: String, line: String, art: String?, onLongPress: () -> Unit, onTap: () -> Unit) {
    Box(Modifier.width(190.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(AppColors.Panel)
        .combinedClickable(onClick = onTap, onLongClick = onLongPress)) {
        if (art != null) AsyncImage(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Long press on a library (or the pin button on its page): pin it to Home, or take it off. */
@Composable
internal fun PinSheet(type: MediaType, key: String, title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val pinned = MobilePins.isPinned(context, type, key)
    Sheet(title, listOf(PlayRow(if (pinned) "Remove from Home" else "Pin to Home", null) {
        MobilePins.toggle(context, MobilePins.Pin(type, key, title)); onClose()
    }), null, onClose)
}

/** A pill: tap to choose (filled while on). */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Pill(text: String, on: Boolean = false, onTap: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) AppColors.Accent else Color.Transparent)
        .border(1.dp, if (on) AppColors.Accent else MobileColors.Line, RoundedCornerShape(20.dp))
        .combinedClickable(onClick = onTap).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, color = if (on) AppColors.OnAccent else Color.White, fontSize = 14.sp, maxLines = 1)
    }
}

/**
 * A library's page tools, above its posters: search, Sort, Filter, its on / off choices (Unwatched…), and a pill for
 * each filter in force (tap to take it off).
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun LibraryTools(vm: MediaViewModel, b: MediaViewModel.LibraryBrowse) {
    val o = b.options
    var sorting by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf<String?>(null) }
    SearchBox(b.query.query, { vm.setLibraryQuery(it) }, "Search this library")
    if (o == null) return
    val sort = o.sorts.firstOrNull { it.id == b.query.sort }
    val choices = o.filters.filter { !it.toggle }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Sort: " + (sort?.label ?: "–") + if (o.directions) (if (b.query.desc) "  ↓" else "  ↑") else "") { sorting = true }
        if (choices.isNotEmpty()) Pill("Filter" + b.query.filters.values.sumOf { it.size }.takeIf { it > 0 }?.let { " ($it)" }.orEmpty()) { group = null; filtering = true }
        o.filters.filter { it.toggle }.forEach { g -> Pill(g.label, g.id in b.query.toggles) { vm.toggleFlag(g.id) } }
        b.query.filters.forEach { (g, values) -> values.forEach { v -> Pill(v.label + "  ✕", true) { vm.toggleFilterValue(g, v) } } }
    }
    if (sorting) Sheet("Sort by", o.sorts.map { s ->
        PlayRow(s.label, if (s.id == b.query.sort) (if (!o.directions) "✓" else if (b.query.desc) "↓  (tap to turn round)" else "↑  (tap to turn round)") else null) {
            vm.setLibrarySort(s.id); sorting = false
        }
    }, null) { sorting = false }
    if (filtering) {
        val g = choices.firstOrNull { it.id == group }
        if (g == null) {
            Sheet("Filter", choices.map { c ->
                val n = b.query.filters[c.id].orEmpty().size
                PlayRow(c.label, if (n > 0) "$n chosen" else null) { group = c.id; vm.loadFilterValues(c.id) }
            } + (if (b.query.active > 0) listOf(PlayRow("Clear all filters", null, dim = true) { vm.clearFilters(); filtering = false }) else emptyList()),
                null) { filtering = false }
        } else {
            val values = b.values[g.id]
            val chosen = b.query.filters[g.id].orEmpty()
            Sheet(g.label, listOf(PlayRow("‹  All filters", null, dim = true) { group = null }) + values.orEmpty().map { v ->
                PlayRow(v.label, if (chosen.any { it.id == v.id }) "✓" else null) { vm.toggleFilterValue(g.id, v); if (!g.multi) filtering = false }
            }, if (values == null) "Loading…" else if (values.isEmpty()) "Nothing to choose from." else null) { filtering = false }
        }
    }
}

/**
 * The A–Z strip down the right edge: drag your thumb along it (the letter shows big as you go) and let go to jump
 * there, or tap a letter. [letters]: where each starts, when known (others greyed).
 */
@Composable
internal fun LetterStrip(letters: Map<Char, Int>?, modifier: Modifier = Modifier, onLetter: (Char) -> Unit) {
    val all = remember { listOf('#') + ('A'..'Z') }
    var height by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf<Char?>(null) }
    fun at(y: Float) = all[((y / height) * all.size).toInt().coerceIn(0, all.lastIndex)]
    Box(modifier) {
        Column(
            Modifier.width(26.dp).fillMaxHeight().onSizeChanged { height = it.height.coerceAtLeast(1) }
                .pointerInput(Unit) { detectTapGestures { p -> onLetter(at(p.y)) } }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { p -> dragging = at(p.y) },
                        onDragEnd = { dragging?.let(onLetter); dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = at(change.position.y) }
                },
            verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            all.forEach { c ->
                Text(c.toString(), color = if (letters == null || c in letters) AppColors.TextSecondary else AppColors.TextSecondary.copy(alpha = 0.3f), fontSize = 10.sp)
            }
        }
        dragging?.let { c ->
            Box(Modifier.align(Alignment.Center).padding(end = 70.dp).size(64.dp).clip(RoundedCornerShape(16.dp)).background(AppColors.Accent), contentAlignment = Alignment.Center) {
                Text(c.toString(), color = AppColors.OnAccent, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** "All my films / shows": every library of that kind as one list, each title once, with search, order and A–Z. */
@Composable
internal fun MobileMergedPage(vm: MediaViewModel, type: MediaType, modifier: Modifier) {
    val libs = rememberLibraries(vm, type)
    val back = { MobileLibraryNav.merged = null }
    androidx.activity.compose.BackHandler(onBack = back)
    val list = remember(libs) { if (libs.isEmpty()) null else MergedList(ALL_LIBRARIES + type.name, libs.map { it to type }, vm) }
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var ordering by remember { mutableStateOf(false) }
    var pinning by remember { mutableStateOf(false) }
    if (pinning) PinSheet(type, ALL_LIBRARIES, allLibrariesTitle(type)) { pinning = false }
    val grid = rememberLazyGridState()
    LaunchedEffect(list) { list?.more(60) }
    LaunchedEffect(text, list) { kotlinx.coroutines.delay(450); list?.let { it.narrow(it.query.copy(text = text.trim())); it.more(60) } }
    LaunchedEffect(list?.version) { grid.scrollToItem(0) }
    // More as you near the end of what's held.
    LaunchedEffect(grid, list) {
        val l = list ?: return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (!l.done && last >= l.items.size - 30) l.more(l.items.size + 60) }
    }
    Column(modifier) {
        BrandBar(allLibrariesTitle(type), onBack = back) { TopBarIcon(AppIcons.Bookmark, "Pin to Home") { pinning = true } }
        SearchBox(text, { text = it }, "Search all your " + if (type == MediaType.Movie) "films" else "shows")
        if (list == null) { Text("Loading…", color = AppColors.TextSecondary, fontSize = 16.sp, modifier = Modifier.padding(32.dp)); return@Column }
        val label = when (list.order) { MergedOrder.AZ -> "A to Z"; MergedOrder.Added -> "Recently added"; MergedOrder.Rated -> "Highest rated" }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Pill("Order: $label") { ordering = true } }
        if (ordering) Sheet("Order", listOf(MergedOrder.AZ to "A to Z", MergedOrder.Added to "Recently added", MergedOrder.Rated to "Highest rated").map { (o, l) ->
            PlayRow(l, if (o == list.order) "✓" else null) { ordering = false; scope.launch { list.reorder(o); list.more(60) } }
        }, null) { ordering = false }
        PosterGrid(grid, list.items.size, { list.items.getOrNull(it) }, if (list.items.isEmpty() && list.done) "Nothing matches." else null,
            letters = if (list.order == MergedOrder.AZ && text.isBlank()) emptyMap<Char, Int>() else null,
            onLetter = { c -> scope.launch { list.startAt(c); list.more(60) } }) { item -> openTitle(vm, item, type) }
    }
}

/**
 * Posters in a grid sized to the screen (three or so across a phone, more on a tablet), with the A–Z strip when
 * [letters] isn't null (an empty map: every letter usable). [empty]: what to say when there's nothing.
 */
@Composable
internal fun PosterGrid(grid: LazyGridState, count: Int, item: (Int) -> MediaItem?, empty: String?, letters: Map<Char, Int>?,
                        onLetter: (Char) -> Unit, onOpen: (MediaItem) -> Unit) {
    if (count == 0) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text(empty ?: "Loading…", color = AppColors.TextSecondary, fontSize = 16.sp) }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val strip = letters != null
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = if (strip) 34.dp else 16.dp, top = 4.dp, bottom = 110.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(count) { i ->
                val it0 = item(i)
                if (it0 == null) Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(MobileColors.Card))
                else PosterTile(it0, androidx.compose.ui.unit.Dp.Unspecified) { onOpen(it0) }
            }
        }
        if (strip) LetterStrip(letters?.takeIf { it.isNotEmpty() }, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 8.dp, bottom = 120.dp, end = 4.dp), onLetter)
    }
}

/** A pinned library's newest titles, for its row on Home (null: couldn't ask). */
internal suspend fun pinnedRow(vm: MediaViewModel, lib: MediaLibrary, type: MediaType): List<MediaItem>? {
    val sort = when { lib.source == PROVIDER_LIBRARY -> "Added"; lib.server != null -> "addedAt"; else -> "DateCreated" }
    return vm.libraryStretch(lib, type, LibraryQuery(sort, true), 0, 20)?.first
}
