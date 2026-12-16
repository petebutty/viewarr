package io.github.petebutty.viewarr.ui.arr

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The last look-up of each, kept while the app runs (so coming back to the section shows it still). The library's
 * own search box uses it too, for what it's asked that isn't in the library: one look-up, shown in both places.
 */
internal object ArrAddState {
    /** What was last looked up, and what came back (null: no answer). */
    val term = mutableStateOf(mapOf<Kind, String>())
    val found = mutableStateOf(mapOf<Kind, List<ArrService.Found>?>())
    var busy by mutableStateOf(false)
    /** What's in Add new's box, which runs a little ahead of [term] while it's being typed. */
    val typed = mutableStateOf(mapOf<Kind, String>())
    /** Asked for by voice, the keyboard's search key or an earlier search: the highlight goes to the first answer once it's there. */
    var land by mutableStateOf(false)
    /** Only the latest look-up's answer is shown (an earlier, slower one doesn't write over it). */
    private var asked = 0

    val watchShow = listOf("all" to "all episodes", "future" to "new episodes only", "missing" to "missing episodes", "existing" to "episodes already on the disk",
        "firstSeason" to "the first season", "lastSeason" to "the latest season", "pilot" to "the pilot only", "none" to "nothing")
    val watchFilm = listOf("movieOnly" to "yes", "none" to "no")
    val out = listOf("released" to "once it's released", "inCinemas" to "once it's in cinemas", "announced" to "as soon as it's announced")
    val types = listOf("standard" to "standard", "daily" to "daily (dated episodes)", "anime" to "anime")

    /**
     * Looks [text] up at Radarr / Sonarr (it carries on if the page is left meanwhile). What's already been looked up
     * isn't asked for twice, unless [force]. [land]: the highlight is to go to the first answer.
     */
    fun look(vm: ArrViewModel, kind: Kind, text: String, land: Boolean = false, force: Boolean = false) {
        val t = text.trim()
        if (land) this.land = true
        if (typed.value[kind]?.trim() != t) typed.value = typed.value + (kind to t)
        if (t.isEmpty()) {
            asked++
            term.value = term.value + (kind to "")
            found.value = found.value + (kind to emptyList<ArrService.Found>())
            busy = false
            return
        }
        if (!force && !busy && term.value[kind] == t && found.value[kind] != null) return
        val mine = ++asked
        term.value = term.value + (kind to t)
        busy = true
        vm.viewModelScope.launch {
            val got = vm.lookup(kind, t)
            if (mine == asked) { found.value = found.value + (kind to got); busy = false }
        }
    }

    /** The last few names searched for in Add new, newest first. */
    fun recent(prefs: SharedPreferences, kind: Kind): List<String> = prefs.getString(kind.name + ".recent", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    /** [text] put at the head of them. Gives the list as it is now. */
    fun keep(prefs: SharedPreferences, kind: Kind, text: String): List<String> {
        val t = text.trim()
        if (t.length < 2) return recent(prefs, kind)
        val now = (listOf(t) + recent(prefs, kind).filter { !it.equals(t, ignoreCase = true) }).take(4)
        prefs.edit().putString(kind.name + ".recent", now.joinToString("\n")).apply()
        return now
    }
}

/**
 * Add new: say or type a name (the mic is first; typing looks it up as it goes), then OK on an answer for how it's
 * to be added. One that's in the library already opens its menu, as its own line there does.
 */
@Composable
internal fun RowScope.ArrAdd(kind: Kind, vm: ArrViewModel, library: List<ArrService.Item>?) {
    val movies: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    val context = LocalContext.current
    val state = ArrAddState
    val prefs = remember { context.getSharedPreferences("arr_add", android.content.Context.MODE_PRIVATE) }
    var adding by remember { mutableStateOf<ArrService.Found?>(null) }
    var menuFor by remember { mutableStateOf<ArrService.Item?>(null) }
    var recent by remember(kind) { mutableStateOf(state.recent(prefs, kind)) }
    val term = state.term.value[kind].orEmpty()
    val typed = state.typed.value[kind] ?: term
    val found = state.found.value[kind]
    val field = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val search: (String) -> Unit = { text ->
        state.typed.value = state.typed.value + (kind to text)
        state.look(vm, kind, text, land = true)
        recent = state.keep(prefs, kind, text)
    }
    ArrAddEffects(kind, vm, typed, found, listState, first)
    Column(Modifier.weight(1f).fillMaxHeight()) {
        ArrFindBar(value = typed, onChange = { state.typed.value = state.typed.value + (kind to it) }, placeholder = if (kind == Kind.Radarr) "A film to add" else "A show to add", field = field,
            modifier = Modifier.padding(start = 24.dp, end = 48.dp, bottom = 8.dp), onHeard = search, onSearch = { search(typed) },
            down = { !found.isNullOrEmpty() && runCatching { first.requestFocus() }.isSuccess })
        Text(addStatus(kind, term, found, state.busy), fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 28.dp, end = 48.dp, bottom = 8.dp))
        if (found.isNullOrEmpty() && !state.busy && recent.isNotEmpty()) ArrRecent(recent, search)
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 4.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(found.orEmpty(), key = { n, _ -> n }) { n, f ->
                ArrFoundLine(kind, f, if (n == 0) Modifier.focusRequester(first) else Modifier) {
                    val here = f.libraryId?.let { id -> library?.firstOrNull { it.id == id } }
                    if (here != null) menuFor = here else adding = f
                }
            }
        }
    }
    ArrItemHost(kind, vm, movies, shows, menuFor) { menuFor = null }
    adding?.let { f ->
        // (In the library by Radarr's / Sonarr's word, but not in the list read from it: read again, it'll be there.)
        if (f.libraryId != null) OptionsPopup(title = f.title, subtitle = "It's already in ${kind.label}. Read again, in the Library section, shows it there.", options = emptyList(), onClose = { adding = null })
        else ArrAddSheet(kind, vm, f, library) { adding = null }
    }
}

private fun addStatus(kind: Kind, term: String, found: List<ArrService.Found>?, busy: Boolean): String = when {
    busy -> "${kind.label} is looking it up…"
    term.isBlank() -> "Say or type a name. A TMDB, TVDB or IMDb number works too, as tmdb:603, tvdb:81189 or imdb:tt0133093."
    found == null -> "${kind.label} didn't answer the look-up."
    found.isEmpty() -> "Nothing found for \"$term\"."
    else -> "${found.size} found for \"$term\". OK on one to add it."
}

/** What Add new does by itself: the look-up as the name is typed, the list back at its top for new answers, the highlight onto the first when it was asked for. */
@Composable
private fun ArrAddEffects(kind: Kind, vm: ArrViewModel, typed: String, found: List<ArrService.Found>?, listState: LazyListState, first: FocusRequester) {
    val state = ArrAddState
    // (Once the typing has stopped a moment, and not for a letter or two: each look-up goes out to the internet.)
    LaunchedEffect(kind, typed) {
        val t = typed.trim()
        if (t == state.term.value[kind].orEmpty()) return@LaunchedEffect
        if (t.isEmpty()) { state.look(vm, kind, ""); return@LaunchedEffect }
        if (t.length < 3) return@LaunchedEffect
        delay(900)
        state.look(vm, kind, t)
    }
    LaunchedEffect(found) { runCatching { listState.scrollToItem(0) } }
    LaunchedEffect(state.land, state.busy, found) {
        if (!state.land || state.busy) return@LaunchedEffect
        state.land = false
        if (!found.isNullOrEmpty()) {
            runCatching { listState.scrollToItem(0) }
            awaitFrame(); awaitFrame()
            runCatching { first.requestFocus() }
        }
    }
}

/** The last few searches, one press each, while there's nothing found to show. */
@Composable
private fun ArrRecent(recent: List<String>, onPick: (String) -> Unit) {
    Row(Modifier.padding(start = 24.dp, end = 48.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Again:", fontSize = 13.sp, color = AppColors.TextSecondary)
        recent.forEach { r -> AppPill(r, selected = false, modifier = Modifier.widthIn(max = 150.dp), onClick = { onPick(r) }) }
    }
}

/** What tells one answer from another: who made it, how much of it there is, where it stands, how long, how well liked, what kind. */
private fun foundFacts(f: ArrService.Found): String? = listOfNotNull(
    f.studio, if (f.seasons > 0) (if (f.seasons == 1) "1 season" else "${f.seasons} seasons") else null, arrStatus(f.status), arrMinutes(f.runtime), arrStars(f.rating),
    f.genres.take(2).joinToString(", ").ifEmpty { null }, f.certification,
).joinToString("  ·  ").ifEmpty { null }

/** One answer of a look-up, as a line: in green one that can be added, in grey (and marked on the right) one that's in the library already. */
@Composable
internal fun ArrFoundLine(kind: Kind, f: ArrService.Found, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val has = f.libraryId != null
    ArrLine(f.poster, f.title, f.year?.toString(), if (has) "Already in ${kind.label}" else "Can be added", if (has) Color(0xFF94A3B8) else Color(0xFF22C55E),
        foundFacts(f) ?: f.overview, if (has) "In ${kind.label}" else null, modifier) { onClick() }
}

/** One line of the add sheet: what it sets, what it's set to, and what OK does. */
private class AddRow(val key: String, val label: String, val value: String, val onClick: () -> Unit)

/**
 * How it's to be added, every choice on one sheet: OK on a line opens its choices as a list (the one chosen ticked),
 * and picking comes back to the sheet; a yes / no line just changes. The choices are kept for the next one added,
 * so the highlight then starts on "Add" (one more OK adds it); the first time they start as most of the library has
 * them, with the highlight on the first to check.
 */
@Composable
internal fun ArrAddSheet(kind: Kind, vm: ArrViewModel, f: ArrService.Found, library: List<ArrService.Item>?, onClose: () -> Unit) {
    val context = LocalContext.current
    val side = remember(kind) { vm.side(kind) }
    val folders by side.folders.collectAsStateWithLifecycle()
    val profileMap by side.profiles.collectAsStateWithLifecycle()
    val profiles = remember(profileMap) { profileMap.entries.sortedBy { it.value.lowercase() }.map { it.key to it.value } }
    val prefs = remember { context.getSharedPreferences("arr_add", android.content.Context.MODE_PRIVATE) }
    val k = kind.name
    val film = kind == Kind.Radarr
    val watch = if (film) ArrAddState.watchFilm else ArrAddState.watchShow
    var folder by remember { mutableStateOf(prefs.getString("$k.folder", null)) }
    var profile by remember { mutableStateOf(prefs.getInt("$k.profile", -1)) }
    var monitor by remember { mutableStateOf(prefs.getString("$k.monitor", null) ?: watch.first().first) }
    var avail by remember { mutableStateOf(prefs.getString("$k.out", null) ?: "released") }
    var type by remember { mutableStateOf(prefs.getString("$k.type", null) ?: "standard") }
    var seasonFolders by remember { mutableStateOf(prefs.getBoolean("$k.seasonFolders", true)) }
    var searchNow by remember { mutableStateOf(prefs.getBoolean("$k.search", true)) }
    var picking by remember { mutableStateOf<String?>(null) }
    // (Where the highlight goes when the sheet shows: "Add" once the choices have been made before, else the first of them; after a pick, the line picked for.)
    var at by remember { mutableStateOf(if (prefs.contains("$k.folder")) "add" else "folder") }
    // (Nothing kept yet, or what was kept is gone: what most of the library has.)
    val theFolder = folders.firstOrNull { it.path == folder } ?: folders.firstOrNull { it.path.trimEnd('/') == library.orEmpty().groupingBy { i -> i.folder?.trimEnd('/') }.eachCount().maxByOrNull { e -> e.value }?.key }
        ?: folders.firstOrNull()
    val theProfile = profiles.firstOrNull { it.first == profile } ?: profiles.firstOrNull { it.first == library.orEmpty().groupingBy { i -> i.profileId }.eachCount().maxByOrNull { e -> e.value }?.key }
        ?: profiles.firstOrNull()
    fun word(all: List<Pair<String, String>>, key: String) = all.firstOrNull { it.first == key }?.second ?: key
    fun free(fo: ArrService.Folder) = fo.path + (ArrPage.gb(fo.free)?.let { "  ·  $it free" } ?: "")
    val pick: (String) -> Unit = { key -> at = key; picking = key }
    val done: () -> Unit = { picking = null }
    val rows = buildList<AddRow> {
        add(AddRow("folder", "Folder", theFolder?.let { free(it) } ?: "none") { pick("folder") })
        add(AddRow("profile", "Quality profile", theProfile?.second ?: "none") { pick("profile") })
        add(AddRow("monitor", if (film) "Watch for it" else "Watch for", word(watch, monitor)) { if (film) monitor = (if (monitor == "none") "movieOnly" else "none") else pick("monitor") })
        if (film) add(AddRow("out", "Get it", word(ArrAddState.out, avail)) { pick("out") })
        else {
            add(AddRow("type", "Kind of show", word(ArrAddState.types, type)) { pick("type") })
            add(AddRow("seasonFolders", "A folder for each season", if (seasonFolders) "yes" else "no") { seasonFolders = !seasonFolders })
        }
        add(AddRow("search", "Search for it straight away", if (searchNow) "yes" else "no") { searchNow = !searchNow })
    }
    val add: () -> Unit = {
        val fo = theFolder
        val pr = theProfile
        if (fo != null && pr != null) {
            prefs.edit().putString("$k.folder", fo.path).putInt("$k.profile", pr.first).putString("$k.monitor", monitor).putString("$k.out", avail).putString("$k.type", type)
                .putBoolean("$k.seasonFolders", seasonFolders).putBoolean("$k.search", searchNow).apply()
            val choice = ArrService.AddChoice(fo.path, pr.first, monitor, avail, type, seasonFolders, searchNow)
            // (The view model's own scope: the sheet closes now, and adding carries on.)
            ArrPage.tell(vm.viewModelScope, context, {
                // (Its line in the answers now says it's there.)
                ArrAddState.term.value[kind]?.takeIf { it.isNotBlank() }?.let { t -> ArrAddState.found.value = ArrAddState.found.value + (kind to vm.lookup(kind, t)) }
            }) { vm.add(kind, f, choice) }
            onClose()
        }
    }
    when (picking) {
        "folder" -> ArrPick("Folder", folders.map { it.path to free(it) }, theFolder?.path, onPick = { folder = it; done() }, onClose = done, subtitle = "Where ${f.title} is kept.")
        "profile" -> ArrPick("Quality profile", profiles, theProfile?.first, onPick = { profile = it; done() }, onClose = done,
            subtitle = "What ${kind.label} fetches for it, and when it stops looking for better.")
        "monitor" -> ArrPick("Watch for", watch, monitor, onPick = { monitor = it; done() }, onClose = done, subtitle = "Which episodes Sonarr fetches.")
        "out" -> ArrPick("Get it", ArrAddState.out, avail, onPick = { avail = it; done() }, onClose = done, subtitle = "When Radarr starts looking for it.")
        "type" -> ArrPick("Kind of show", ArrAddState.types, type, onPick = { type = it; done() }, onClose = done, subtitle = "How its episodes are numbered.")
        else -> ArrAddPanel(kind, f, rows, at, ready = theFolder != null && theProfile != null, onAdd = add, onClose = onClose)
    }
}

/** The sheet itself: what it is, its lines, then Add. [start]: the line the highlight starts on ("add": the Add line). */
@Composable
private fun ArrAddPanel(kind: Kind, f: ArrService.Found, rows: List<AddRow>, start: String, ready: Boolean, onAdd: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { focus.requestFocus() } }
    PopupPanel(onClose = onClose) {
        PopupTitle(f.title + (f.year?.let { "  ($it)" } ?: ""), foundFacts(f) ?: "OK on a line changes it. Then Add to ${kind.label}.")
        f.overview?.let {
            Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = AppColors.TextPrimary, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 10.dp))
        }
        rows.forEach { r ->
            MenuItem(text = r.label, selected = false, compact = true, trailing = r.value, modifier = if (r.key == start) Modifier.focusRequester(focus) else Modifier, onClick = r.onClick)
        }
        MenuItem(text = "Add to ${kind.label}", selected = false, compact = true, dim = !ready, modifier = if (start == "add") Modifier.focusRequester(focus) else Modifier,
            onClick = { if (ready) onAdd() })
        MenuItem(text = "Cancel", selected = false, compact = true, onClick = onClose)
        if (!ready) Text("${kind.label} hasn't given its folders and profiles yet. Back, then try again.", fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(top = 8.dp))
    }
}

/** The add sheet for a title known by its TMDB number (from its title page): looked up at Radarr / Sonarr first. */
@Composable
internal fun ArrAddFor(kind: Kind, tmdbId: Int, title: String, onClose: () -> Unit) {
    val vm: ArrViewModel = hiltViewModel(key = "arr")
    val library by remember(kind) { vm.side(kind).library }.collectAsStateWithLifecycle()
    // (Null: still asking. The look-up's first answer is the title itself; none: they don't know it.)
    var found by remember { mutableStateOf<List<ArrService.Found>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(kind, tmdbId) {
        vm.loadLibrary(kind)
        val got = vm.lookup(kind, "tmdb:$tmdbId")
        if (got == null) failed = true else found = got
    }
    val f = found?.firstOrNull()
    when {
        f != null && f.libraryId == null -> ArrAddSheet(kind, vm, f, library, onClose)
        else -> OptionsPopup(title = title, options = emptyList(), onClose = onClose, subtitle = when {
            failed -> "${kind.label} didn't answer the look-up."
            found == null -> "Asking ${kind.label}…"
            f == null -> "${kind.label} doesn't know this title."
            else -> "It's already in ${kind.label}."
        })
    }
}
