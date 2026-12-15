package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.data.media.DiscoverLists
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import kotlinx.coroutines.launch

/**
 * Lists, beside a Discover page's name (Previewarr's Discover Movies / Discover Shows; Up from the first row goes
 * there): the lists that can be rows on the page, each on or off (DiscoverLists: Trakt's charts, curated lists,
 * genres), and lists of your own added from Trakt's popular or trending ones, a search there, or by address. A
 * change shows once the menu's closed: the page's rows are asked for again.
 */
internal object DiscoverListsMenu {
    private var open by mutableStateOf(false)
    /** The menu's page: "main", a part's ticks ("chart", "list", "genre", "mine"), "add", "found" (lists to add) or "remove". */
    private var page by mutableStateOf("main")
    /** (A switch was flipped: the ticks drawn again.) */
    private var flips by mutableIntStateOf(0)
    /** The lists on the "found" page, and what they are ("Popular lists on Trakt"). */
    private var found by mutableStateOf<List<DiscoverLists.Found>>(emptyList())
    private var foundTitle by mutableStateOf("")
    /** Typing: a "search" of Trakt's lists, or a list's "address". */
    private var asking by mutableStateOf<String?>(null)
    /** Under the choices: "Looking…", or why nothing came of it. */
    private var note by mutableStateOf<String?>(null)

    /**
     * [enabled]: the page's rows are what's on show. Not under a title's page: as the first thing on the screen that
     * can take the highlight it was given it for a moment when a pop-up opened there, and the OK still held (hold OK
     * on Play: "Play from") opened this menu over it. 2026-12-15.
     */
    @Composable
    fun Button(enabled: Boolean) {
        // (Where Browse is on a library's rows: the same Up from the first row reaches it.)
        AppPill(text = "Lists", selected = false, enabled = enabled, onClick = { page = "main"; note = null; asking = null; open = true },
            modifier = Modifier.focusRequester(LibraryView.browseFocus).onFocusChanged { LibraryView.browseLit = it.isFocused }, height = 28.dp)
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { LibraryView.browseLit = false } }
    }

    @Composable
    fun Menu(vm: MediaViewModel, type: MediaType) {
        if (!open) return
        val c = androidx.compose.ui.platform.LocalContext.current
        val scope = rememberCoroutineScope()
        @Suppress("UNUSED_VARIABLE") val drawn = flips
        val what = if (type == MediaType.Show) "shows" else "films"
        fun of(part: String) = when (part) {
            "chart" -> DiscoverLists.CHARTS
            "genre" -> DiscoverLists.GENRES
            "mine" -> DiscoverLists.mine(c)
            else -> DiscoverLists.lists(c)
        }.filter { it.has(type) }
        fun count(part: String) = of(part).count { DiscoverLists.isOn(c, it) }.let { if (it == 0) "none on" else "$it on" }
        fun look(title: String, kind: String, query: String?) {
            note = "Looking…"
            scope.launch {
                val got = vm.findLists(kind, query)
                note = if (got == null) "Trakt didn't answer. Try again in a moment." else if (got.isEmpty()) "No lists found." else null
                if (!got.isNullOrEmpty()) { found = got; foundTitle = title; page = "found" }
            }
        }
        asking?.let { a ->
            io.github.petebutty.viewarr.ui.report.TextEntryDialog(
                title = if (a == "search") "Search Trakt's lists" else "A list's address",
                subtitle = if (a == "search") "A few words from the list's name, e.g. \"pixar\" or \"oscar winners\"."
                    else "A public Trakt or MDBList list: trakt.tv/users/<name>/lists/<list> or mdblist.com/lists/<name>/<list>. Just <name>/<list> works too.",
                placeholder = if (a == "search") "Search" else "name/list", initial = "", optional = false,
                onDone = { text ->
                    asking = null
                    if (a == "search") look("Lists for \"${text.trim()}\"", "search", text.trim())
                    else {
                        note = "Looking…"
                        scope.launch {
                            val got = vm.listByAddress(text)
                            if (got == null) note = "No public list at that address."
                            else { DiscoverLists.add(c, got.entry); flips++; note = "Added: ${got.entry.name}." }
                        }
                    }
                },
                onClose = { asking = null },
            )
            return
        }
        when (page) {
            "main" -> OptionsPopup(
                title = "Lists",
                description = "Rows of $what for this page, each on or off. A row can then be moved or hidden like any other: Left from its first poster.",
                options = listOfNotNull(
                    PopupOption("Charts  ·  ${count("chart")}", keepOpen = true) { page = "chart" },
                    PopupOption("Curated lists  ·  ${count("list")}", keepOpen = true) { page = "list" },
                    PopupOption("Genres  ·  ${count("genre")}", keepOpen = true) { page = "genre" },
                    PopupOption("A genre's row shows: " + DiscoverLists.GENRE_MODES[DiscoverLists.genreMode(c)], keepOpen = true) {
                        DiscoverLists.setGenreMode(c, (DiscoverLists.genreMode(c) + 1) % DiscoverLists.GENRE_MODES.size); flips++
                    },
                    if (DiscoverLists.mine(c).isEmpty()) null else PopupOption("Your lists  ·  ${count("mine")}", keepOpen = true) { page = "mine" },
                    PopupOption("Add a list…", keepOpen = true) { note = null; page = "add" },
                ),
                onClose = {
                    open = false
                    // (Something was switched: this page's rows again now, the other page's when it's next opened.)
                    if (DiscoverLists.takeStale(type)) vm.load(type, force = true)
                },
            )
            "add" -> OptionsPopup(
                title = "Add a list",
                description = "Any public list on Trakt or MDBList can be a row. Its films go on Discover Movies and its shows on Discover Shows.",
                options = listOf(
                    PopupOption("Popular lists on Trakt", keepOpen = true) { look("Popular lists on Trakt", "popular", null) },
                    PopupOption("Trending lists on Trakt", keepOpen = true) { look("Trending lists on Trakt", "trending", null) },
                    PopupOption("Search Trakt's lists…", keepOpen = true) { note = null; asking = "search" },
                    PopupOption("By its address (Trakt or MDBList)…", keepOpen = true) { note = null; asking = "address" },
                ),
                message = note,
                onClose = { note = null; page = "main" },
            )
            "found" -> OptionsPopup(
                title = foundTitle,
                description = "OK adds a list as a row (and takes it off again).",
                options = found.map { f ->
                    val e = f.entry
                    val has = DiscoverLists.isMine(c, e)
                    PopupOption((if (has) "✓  " else "") + e.name + (f.count?.let { "  ·  $it titles" } ?: "") + "  ·  ${e.by}", keepOpen = true) {
                        if (has) DiscoverLists.remove(c, e) else DiscoverLists.add(c, e)
                        flips++
                    }
                },
                onClose = { page = "add" },
            )
            "remove" -> OptionsPopup(
                title = "Remove a list",
                options = DiscoverLists.mine(c).map { e ->
                    PopupOption(e.name, destructive = true, confirmTitle = "Remove \"${e.name}\"?", confirm = "Its row goes from the Discover pages. It can be added again.", keepOpen = true) {
                        DiscoverLists.remove(c, e); flips++
                        if (DiscoverLists.mine(c).isEmpty()) page = "main"
                    }
                },
                onClose = { page = "mine" },
            )
            else -> OptionsPopup(
                title = when (page) { "chart" -> "Charts"; "genre" -> "Genres"; "mine" -> "Your lists"; else -> "Curated lists" },
                description = when (page) {
                    "chart" -> "Trakt's own charts, from what its members watch and look forward to."
                    "genre" -> "A row for each genre you tick, made by Trakt from what's being watched, so it's always current. They're on both Discover pages."
                    "mine" -> "The lists you've added. A list shows on a page when it has $what in it."
                    else -> "Lists other people keep up to date, on Trakt and MDBList."
                },
                options = of(page).map { e ->
                    val on = DiscoverLists.isOn(c, e)
                    PopupOption((if (on) "✓  " else "") + e.name + (if (page != "chart" && page != "genre" && e.by.isNotBlank()) "  ·  ${e.by}" else ""), keepOpen = true) {
                        DiscoverLists.setOn(c, e, !on); flips++
                    }
                } + (if (page == "mine") listOf(PopupOption("Remove a list…", keepOpen = true) { page = "remove" }) else emptyList()),
                onClose = { page = "main" },
            )
        }
    }
}
