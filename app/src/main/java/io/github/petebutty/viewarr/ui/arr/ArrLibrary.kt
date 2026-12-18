package io.github.petebutty.viewarr.ui.arr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.launcher.Launcher
import io.github.petebutty.viewarr.ui.media.ArrChoose
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The library: one search box (mic first) that narrows the list as it's typed and, for what isn't there, looks it
 * up to add without leaving the list; Show, Sort and Jump to as pick-lists; then a line a film / show.
 * (What's listed and its order: ArrLibraryView.)
 */
@Composable
internal fun RowScope.ArrLibrary(kind: Kind, vm: ArrViewModel, movies: MediaViewModel, shows: MediaViewModel, library: List<ArrService.Item>?, firstLine: FocusRequester) {
    val view = ArrLibraryView
    val list = remember(library, view.show, view.sort, view.find, view.profile, view.folder, view.genre) { view.of(library.orEmpty()) }
    var menuFor by remember { mutableStateOf<ArrService.Item?>(null) }
    var adding by remember { mutableStateOf<ArrService.Found?>(null) }
    // (Back from a title's page opened from here: the list starts where it was, not at its top.)
    val listState = rememberLazyListState(if (view.back) view.keptAt else 0, if (view.back) view.keptOffset else 0)
    val scope = rememberCoroutineScope()
    val spot = remember(listState) { ArrSpot(listState, scope) }
    androidx.compose.runtime.DisposableEffect(listState) { onDispose { view.keptAt = listState.firstVisibleItemIndex; view.keptOffset = listState.firstVisibleItemScrollOffset } }
    // The highlight back on the line it was on, once the list is there (or its first line, if that one has gone).
    LaunchedEffect(library != null) {
        if (!view.back || library == null) return@LaunchedEffect
        val n = list.indexOfFirst { it.id == view.keptId }
        if (list.isEmpty()) view.back = false
        else { spot.go(if (n >= 0) n else view.keptAt.coerceAtMost(list.lastIndex), scrollTo = view.keptAt.coerceAtMost(list.lastIndex)); delay(400); view.back = false }
    }
    var inside by remember { mutableStateOf(false) }
    val deep by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 2 } }
    val want = view.find.trim()
    ArrLibraryEffects(kind, vm, library, list, listState, spot)
    // Back, part-way down the list: to its top first. Back with something looked for: the whole list again. Then Back leaves.
    BackHandler(enabled = inside && (deep || want.isNotEmpty())) {
        if (deep) spot.go(0) else { view.find = ""; view.land = true }
    }
    Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { inside = it.hasFocus }) {
        // (What's being done for a title, and how it ended: shown here as in every other section.)
        ArrJobStrip(kind, vm, Modifier.padding(start = 24.dp, end = 48.dp, bottom = 8.dp))
        ArrLibraryBar(kind, vm, library, list, spot, firstLine)
        val all = library
        if (all != null) {
            ArrLibraryCount(kind, vm, all.size, list.size)
            if (list.isEmpty() && want.isEmpty()) ArrLibraryNothing(kind, all.isEmpty())
            else ArrLibraryList(kind, vm, all, list, listState, spot, firstLine, onItem = { menuFor = it }, onFound = { f ->
                // (One it found that's here already, under another name perhaps: its menu, as from its own line.)
                val here = f.libraryId?.let { id -> all.firstOrNull { it.id == id } }
                if (here != null) menuFor = here else adding = f
            })
        }
    }
    ArrItemHost(kind, vm, movies, shows, menuFor) { menuFor = null }
    adding?.let { f -> ArrAddSheet(kind, vm, f, library) { adding = null } }
}

/** What the library does by itself: back to the top when the list changes, the highlight to what was asked for, the look-up when nothing here matches. */
@Composable
private fun ArrLibraryEffects(kind: Kind, vm: ArrViewModel, library: List<ArrService.Item>?, list: List<ArrService.Item>, listState: LazyListState, spot: ArrSpot) {
    val view = ArrLibraryView
    val want = view.find.trim()
    val looked = ArrAddState.term.value[kind] == want && !ArrAddState.busy
    val found = if (looked) ArrAddState.found.value[kind] else null
    // (Left for the other of the two, or closed: what narrowed the list isn't carried over.)
    DisposableEffect(kind) { onDispose { if (ArrPage.open != kind) view.clear() } }
    // (Not as the list comes back from under a title's page: it's put where it was then.)
    LaunchedEffect(view.show, view.sort, view.find, view.profile, view.folder, view.genre) { if (!view.back) runCatching { listState.scrollToItem(0) } }
    // Said, or sent with the keyboard's search key: onto the first line found; with none here, onto the first that can be added once the look-up answers.
    LaunchedEffect(view.land, list, looked, found) {
        if (!view.land) return@LaunchedEffect
        if (list.isNotEmpty()) { view.land = false; spot.go(0) }
        else if (want.length < 3 || library == null) { view.land = false }
        else if (looked) { view.land = false; if (!found.isNullOrEmpty()) spot.go(2, scrollTo = 0) }
    }
    // Nothing here by that name: looked up to add, by itself, once the typing has stopped a moment.
    LaunchedEffect(want, list.isEmpty(), library != null) {
        if (library != null && list.isEmpty() && want.length >= 3 && ArrAddState.term.value[kind] != want) {
            delay(1200)
            ArrAddState.look(vm, kind, want)
        }
    }
}

/** The search box, then Show, Sort, Jump to and Read again, above the list. */
@Composable
private fun ArrLibraryBar(kind: Kind, vm: ArrViewModel, library: List<ArrService.Item>?, list: List<ArrService.Item>, spot: ArrSpot, firstLine: FocusRequester) {
    val view = ArrLibraryView
    val scope = rememberCoroutineScope()
    val field = remember { FocusRequester() }
    var open by remember { mutableStateOf<String?>(null) }
    Row(Modifier.padding(start = 24.dp, end = 48.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ArrFindBar(value = view.find, onChange = { view.find = it }, placeholder = if (kind == Kind.Radarr) "Find a film" else "Find a show", field = field,
            modifier = Modifier.weight(1f), onHeard = { view.find = it; view.land = true }, onSearch = { view.land = true },
            down = { list.isNotEmpty() && runCatching { firstLine.requestFocus() }.isSuccess })
        AppPill("Show", selected = view.filtered, onClick = { open = "show" })
        AppPill("Sort", selected = view.sort != ArrLibraryView.Sort.Name, onClick = { open = "sort" })
        AppPill("Jump to", selected = false, onClick = { open = "jump" })
        AppPill("Read again", selected = false, onClick = { scope.launch { vm.loadLibrary(kind, force = true) } })
    }
    open?.let { which -> ArrLibraryPopups(kind, vm, which, library.orEmpty(), list, onOpen = { open = it }, onJump = { n -> open = null; spot.go(n) }) }
}

/** How many are listed, what narrows them and their order, under the bar. */
@Composable
private fun ArrLibraryCount(kind: Kind, vm: ArrViewModel, all: Int, shown: Int) {
    val view = ArrLibraryView
    val profiles by remember(kind) { vm.side(kind).profiles }.collectAsStateWithLifecycle()
    val count = if (shown == all) ArrPage.films(kind, all) else String.format(java.util.Locale.UK, "%,d", shown) + " of " + ArrPage.films(kind, all)
    val order = if (view.find.isNotBlank()) "best match first" else view.sort.label
    Text(listOfNotNull(count, view.words(profiles)?.let { "showing: $it" }, order).joinToString("  ·  "), fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 28.dp, end = 48.dp, bottom = 6.dp))
}

/** Nothing to list, and nothing looked for: an empty library, or Show hiding all of it. */
@Composable
private fun ArrLibraryNothing(kind: Kind, empty: Boolean) {
    Text(if (empty) "${kind.label} has nothing yet. Add new, on the left, is where to start." else "Nothing in ${kind.label} is like that.", fontSize = 14.sp, color = AppColors.TextSecondary,
        modifier = Modifier.padding(start = 28.dp, top = 12.dp))
    if (!empty && ArrLibraryView.filtered) AppPill("Show everything", selected = false, modifier = Modifier.padding(start = 24.dp, top = 10.dp), onClick = { ArrLibraryView.clear() })
}

/** The lines: the library's own, then what the look-up found that could be added. */
@Composable
private fun ArrLibraryList(
    kind: Kind, vm: ArrViewModel, library: List<ArrService.Item>, list: List<ArrService.Item>, listState: LazyListState, spot: ArrSpot, firstLine: FocusRequester,
    onItem: (ArrService.Item) -> Unit, onFound: (ArrService.Found) -> Unit,
) {
    val view = ArrLibraryView
    val profiles by remember(kind) { vm.side(kind).profiles }.collectAsStateWithLifecycle()
    val want = view.find.trim()
    val mine = ArrAddState.term.value[kind] == want
    val busy = mine && ArrAddState.busy
    val answer = if (mine) ArrAddState.found.value[kind] else null
    // (Not the ones already in the lines above.)
    val found = remember(answer, list) { answer?.filter { f -> f.libraryId == null || list.none { it.id == f.libraryId } } }
    // (Show hiding what was looked for: said, with one press to see them.)
    val hidden = remember(library, view.find, list.isEmpty()) { if (list.isEmpty() && view.filtered) view.of(library, filters = false).size else 0 }
    val firstFound = (if (list.isEmpty()) 1 else list.size) + 1
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 4.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (list.isEmpty()) item(key = "none") { ArrLibraryNoMatch(kind, want, hidden) }
        itemsIndexed(list, key = { _, i -> i.id }) { n, i ->
            ArrLibraryLine(kind, vm, i, i.profileId?.let { profiles[it] },
                (if (n == 0) Modifier.focusRequester(firstLine) else Modifier).then(if (n == spot.at) Modifier.focusRequester(spot.focus) else Modifier)
                    .onFocusChanged { if (it.isFocused) view.keptId = i.id }) { onItem(i) }
        }
        if (want.length >= 2) {
            item(key = "look") { ArrLookHead(kind, want, mine, busy, found) { ArrAddState.look(vm, kind, want, force = true) } }
            if (mine && !busy) itemsIndexed(found.orEmpty(), key = { n, _ -> "found$n" }) { n, f ->
                ArrFoundLine(kind, f, if (firstFound + n == spot.at) Modifier.focusRequester(spot.focus) else Modifier) { onFound(f) }
            }
        }
    }
}

/** One film / show of the library. */
@Composable
private fun ArrLibraryLine(kind: Kind, vm: ArrViewModel, i: ArrService.Item, profile: String?, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val side = remember(kind) { vm.side(kind) }
    val (word, colour) = itemState(i)
    // (A show's cover is Sonarr's own small one, asked with its key in a header; a film's is TMDB's.)
    val picture: Any? = if (kind == Kind.Radarr) i.poster else side.auth?.let { a ->
        remember(i.id) { coil.request.ImageRequest.Builder(context).data(vm.cover(kind, i.id)).addHeader("X-Api-Key", a.apiKey).size(160, 240).build() }
    }
    ArrLine(picture, i.title, i.year?.toString(), word, colour, itemFacts(i), profile, modifier) { onClick() }
}

/** Looked for and not in the list. [hidden]: how many there are that Show is keeping out. */
@Composable
private fun ArrLibraryNoMatch(kind: Kind, want: String, hidden: Int) {
    Column {
        Text("Nothing in ${kind.label} is called \"$want\"" + (if (hidden > 0) " with Show as it's set." else "."), fontSize = 14.sp, color = AppColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp))
        if (hidden > 0) AppPill(if (hidden == 1) "Show the one that is" else "Show the $hidden that are", selected = false, modifier = Modifier.padding(top = 4.dp), onClick = { ArrLibraryView.clear() })
    }
}

/** Above what the look-up found: one press looks [want] up (again), and beside it how that went. */
@Composable
private fun ArrLookHead(kind: Kind, want: String, mine: Boolean, busy: Boolean, found: List<ArrService.Found>?, onLook: () -> Unit) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppPill(if (mine) "Look for \"$want\" again" else "Not here? Look for \"$want\" to add", selected = false, onClick = onLook)
        val said = when {
            !mine -> null
            busy -> "${kind.label} is looking it up…"
            found == null -> "${kind.label} didn't answer the look-up."
            found.isEmpty() -> "Nothing more found to add."
            else -> "${found.size} found. OK on one to add it."
        }
        if (said != null) Text(said, fontSize = 13.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The pop-up a pill of the bar opened ([which]), or the one that opened from it. [onOpen]: another, or null to close. */
@Composable
private fun ArrLibraryPopups(kind: Kind, vm: ArrViewModel, which: String, library: List<ArrService.Item>, list: List<ArrService.Item>, onOpen: (String?) -> Unit, onJump: (Int) -> Unit) {
    val view = ArrLibraryView
    val profiles by remember(kind) { vm.side(kind).profiles }.collectAsStateWithLifecycle()
    val close: () -> Unit = { onOpen(null) }
    val back: () -> Unit = { onOpen("show") }
    when (which) {
        "show" -> ArrShowPopup(kind, library, profiles, onOpen)
        "sort" -> ArrPick("Sort", ArrLibraryView.Sort.entries.filter { it.only == null || it.only == kind }.map { it to it.label.replaceFirstChar { c -> c.uppercase() } }, view.sort,
            onPick = { view.sort = it; close() }, onClose = close, subtitle = if (view.find.isNotBlank()) "While something is looked for, the best match comes first." else null)
        "jump" -> ArrJump(view.marks(list), (list.size - 1).coerceAtLeast(0), ArrPage.films(kind, list.size) + ", " + (if (view.find.isNotBlank()) "best match first" else view.sort.label) + ".",
            onPick = onJump, onClose = close)
        "profile" -> ArrPick("Quality profile", profileChoices(library, profiles), view.profile, onPick = { view.profile = it; close() }, onClose = back)
        "folder" -> ArrPick("Folder", folderChoices(library), view.folder, onPick = { view.folder = it; close() }, onClose = back)
        "genre" -> ArrPick("Genre", genreChoices(library), view.genre, onPick = { view.genre = it; close() }, onClose = back)
    }
}

private fun counted(name: String, n: Int) = name + "  (" + String.format(java.util.Locale.UK, "%,d", n) + ")"

/** Any, then each quality profile with how many of the library have it. */
private fun profileChoices(library: List<ArrService.Item>, profiles: Map<Int, String>): List<Pair<Int?, String>> {
    val out = ArrayList<Pair<Int?, String>>()
    out.add(Pair<Int?, String>(null, "Any"))
    for (e in profiles.entries.sortedBy { it.value.lowercase() }) out.add(Pair<Int?, String>(e.key, counted(e.value, library.count { it.profileId == e.key })))
    return out
}

private fun folderChoices(library: List<ArrService.Item>): List<Pair<String?, String>> {
    val out = ArrayList<Pair<String?, String>>()
    out.add(Pair<String?, String>(null, "Any"))
    val each = library.mapNotNull { it.folder?.trimEnd('/') }.groupingBy { it }.eachCount()
    for (e in each.entries.sortedBy { it.key }) out.add(Pair<String?, String>(e.key, counted(e.key, e.value)))
    return out
}

private fun genreChoices(library: List<ArrService.Item>): List<Pair<String?, String>> {
    val out = ArrayList<Pair<String?, String>>()
    out.add(Pair<String?, String>(null, "Any"))
    val each = library.flatMap { it.genres }.groupingBy { it }.eachCount()
    for (e in each.entries.sortedBy { it.key }) out.add(Pair<String?, String>(e.key, counted(e.key, e.value)))
    return out
}

/** Show: which of the library is listed. One of its states (how many each has beside it), and a quality profile, a folder and a genre to narrow it further. */
@Composable
private fun ArrShowPopup(kind: Kind, library: List<ArrService.Item>, profiles: Map<Int, String>, onOpen: (String?) -> Unit) {
    val view = ArrLibraryView
    val start = remember { FocusRequester() }
    val states = remember(kind) { ArrLibraryView.Show.entries.filter { it.only == null || it.only == kind } }
    val counts = remember(library) { states.associateWith { s -> library.count { view.passes(it, s) } } }
    val folders = remember(library) { library.mapNotNull { it.folder?.trimEnd('/') }.distinct().size }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { start.requestFocus() } }
    PopupPanel(onClose = { onOpen(null) }) {
        PopupTitle("Show", if (kind == Kind.Radarr) "Which films are listed." else "Which shows are listed.")
        states.forEach { s ->
            val on = s == view.show
            MenuItem(text = s.label.replaceFirstChar { c -> c.uppercase() }, selected = on, compact = true,
                trailing = (if (on) "✓  " else "") + String.format(java.util.Locale.UK, "%,d", counts[s] ?: 0),
                modifier = if (on) Modifier.focusRequester(start) else Modifier, onClick = { view.show = s; onOpen(null) })
        }
        MenuItem(text = "Quality profile", selected = view.profile != null, compact = true, trailing = view.profile?.let { profiles[it] } ?: "any", onClick = { onOpen("profile") })
        if (folders > 1) MenuItem(text = "Folder", selected = view.folder != null, compact = true, trailing = view.folder ?: "any", onClick = { onOpen("folder") })
        MenuItem(text = "Genre", selected = view.genre != null, compact = true, trailing = view.genre ?: "any", onClick = { onOpen("genre") })
        if (view.filtered) MenuItem(text = "Show everything", selected = false, compact = true, onClick = { view.clear(); onOpen(null) })
        MenuItem(text = "Cancel", selected = false, compact = true, onClick = { onOpen(null) })
    }
}

/** Where a film / show stands, in a word and its colour. */
private fun itemState(i: ArrService.Item): Pair<String, Color> = when {
    !i.monitored -> (if (i.hasFile) "Not watched for" else "Not watched for, nothing here") to Color(0xFF94A3B8)
    i.kind == Kind.Radarr && !i.hasFile -> (if (i.available) "Missing" else "Not out yet") to (if (i.available) Color(0xFFF59E0B) else Color(0xFF818CF8))
    i.kind == Kind.Sonarr && i.episodesHave < i.episodes -> "Missing ${i.episodes - i.episodesHave}" to Color(0xFFF59E0B)
    else -> "In your library" to Color(0xFF22C55E)
}

/** What the list is in order of, when a line doesn't say it already. */
private fun sortFact(i: ArrService.Item): String? = when (ArrLibraryView.sort) {
    ArrLibraryView.Sort.Newest, ArrLibraryView.Sort.Oldest -> ArrPage.day(i.added)?.let { "added $it" }
    ArrLibraryView.Sort.Rated -> arrStars(i.rating)
    ArrLibraryView.Sort.Longest -> arrMinutes(i.runtime)
    else -> null
}

private fun itemFacts(i: ArrService.Item): String? = if (i.kind == Kind.Radarr) listOfNotNull(i.quality, ArrPage.gb(i.bytes), sortFact(i), i.studio).joinToString("  ·  ").ifBlank { null }
    else listOfNotNull(if (i.episodes > 0 || i.episodesHave > 0) "${i.episodesHave} of ${i.episodes} episodes" else "no episodes yet", ArrPage.gb(i.bytes),
        ArrPage.day(i.nextAiring)?.let { "next episode $it" }, sortFact(i), i.studio).joinToString("  ·  ")

/**
 * A film's / show's menu and whatever it opens next (releases to choose from, its seasons, another profile or
 * folder), for [item]; nothing while that's null. One place for it, so a line of the library and a look-up's answer
 * that's already here both open the same thing.
 */
@Composable
internal fun ArrItemHost(kind: Kind, vm: ArrViewModel, movies: MediaViewModel, shows: MediaViewModel, item: ArrService.Item?, onClose: () -> Unit) {
    if (item == null) return
    val i: ArrService.Item = item
    val side = remember(kind) { vm.side(kind) }
    val profiles by side.profiles.collectAsStateWithLifecycle()
    val folders by side.folders.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // (The view model's own scope: what's started carries on once its pop-up has closed.)
    val scope = vm.viewModelScope
    var step by remember(i.id) { mutableStateOf("menu") }
    when (step) {
        "choose" -> ArrChoose(movies, kind, i.id, i.title) { onClose() }
        "show" -> ArrShow(i, vm, movies) { onClose(); scope.launch { vm.reread(kind, i.id) } }
        "profile" -> OptionsPopup(title = i.title, subtitle = "Quality profile: what ${kind.label} fetches for it, and when it stops looking for better.", onClose = onClose,
            options = profiles.entries.sortedBy { it.value.lowercase() }.map { (id, name) ->
                PopupOption(if (id == i.profileId) "✓  $name" else name) { ArrPage.tell(scope, context, { vm.reread(kind, i.id) }) { vm.setProfile(i, id, name) } }
            })
        "move" -> OptionsPopup(title = i.title, subtitle = "Move to another folder. It's in ${i.folder ?: "an unknown folder"} now.", onClose = onClose,
            options = folders.filter { it.path.trimEnd('/') != i.folder?.trimEnd('/') }.map { f ->
                PopupOption(f.path + (ArrPage.gb(f.free)?.let { "  ·  $it free" } ?: ""), destructive = true, confirmTitle = "Move it to ${f.path}?",
                    confirm = "${kind.label} moves its files there. That can take a while, and it can't be played until it's done.") {
                    ArrPage.tell(scope, context, { vm.reread(kind, i.id) }) { vm.move(i, f.path) }
                }
            })
        // (Its history: Back from it is its menu again.)
        "history" -> ArrTitleHistory(kind, vm, i.id, i.title) { step = "menu" }
        else -> ArrItemMenu(i, vm, movies, shows, profiles[i.profileId], folders.size > 1) { what -> if (what == null) onClose() else step = what }
    }
}

/** What can be done to a film / show in the library ([ArrTitleMenu]). [go]: closes the menu; with a word, for what opens next. */
@Composable
private fun ArrItemMenu(i: ArrService.Item, vm: ArrViewModel, movies: MediaViewModel, shows: MediaViewModel, profile: String?, canMove: Boolean, go: (String?) -> Unit) =
    ArrTitleMenu(i, vm, movies, shows, profile, canMove, itemFacts(i), go)
