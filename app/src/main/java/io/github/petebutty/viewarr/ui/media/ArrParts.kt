package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.ui.arr.ArrJobs
import io.github.petebutty.viewarr.ui.arr.ArrSheet
import io.github.petebutty.viewarr.ui.arr.ArrViewModel
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.delay

/**
 * Radarr / Sonarr on a title's page (2026-12-15), for a title one of them has and a sign-in that runs the box: a
 * button in the page's row saying which, and on OK what it has, with Upgrade (or Search again when there's no file
 * yet), Choose a release and whether it's watched for.
 */
@Composable
internal fun ArrAction(ui: DetailUi, vm: MediaViewModel) {
    val on by vm.arrOn.collectAsStateWithLifecycle()
    if (!on) return
    var again by remember { mutableIntStateOf(0) }
    // (Asked, and what came back: a title neither has can be added from here.)
    val found by produceState<Pair<Boolean, ArrService.Title?>>(false to null, ui.detail.item.key, again) { value = true to vm.arrTitle(ui.detail.item) }
    val t = found.second ?: run {
        if (found.first) ArrAddAction(ui, vm) { again++ }
        return
    }
    var menu by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    IconAction(AppIcons.Download, t.kind.label, { menu = true }, Modifier.free(), on = t.monitored)
    if (menu) ArrActionMenu(t, ui.detail.item.title, vm, onChoose = { choosing = true }, onChanged = { again++ }) { menu = false }
    if (choosing) ArrChoose(vm, t.kind, t.id, t.title) { choosing = false }
}

/** The title page's Radarr / Sonarr menu: what it has on top, then upgrade or search (followed to its end, said here), choose a release, watch for it or not. */
@Composable
private fun ArrActionMenu(t: ArrService.Title, title: String, vm: MediaViewModel, onChoose: () -> Unit, onChanged: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val avm: ArrViewModel = hiltViewModel(key = "arr")
    val jobs by remember(t.kind) { avm.side(t.kind).jobs }.collectAsStateWithLifecycle()
    val job = jobs["t${t.id}"]
    val film = t.kind == ArrService.Kind.Radarr
    // (A film's file: whether it's already as good as its profile asks, said before Upgrade is pressed.)
    val atTarget by produceState<Boolean?>(null, t.id) { if (film && t.hasFile) value = avm.filmAtTarget(t.id) }
    // (The profiles that aim higher than its own: "Upgrade to 4K" and the like, under Upgrade.)
    val steps by produceState(emptyList<ArrService.Step>(), t.id, t.profile) { if (t.hasFile) value = avm.stepsAbove(t.kind, t.profile) }
    OptionsPopup(
        title = title,
        subtitle = listOfNotNull(t.kind.label, if (t.monitored) "watched for" else "not watched for", t.files, t.profile?.let { "profile $it" }).joinToString("  ·  "),
        description = if (t.hasFile) ArrJobs.upgradeWords(t.kind, atTarget, many = !film) else null,
        message = job?.let { ArrJobs.words(it) },
        options = listOf(
            // (Kept open: how the search stands, then how it ended, shows under the choices.)
            PopupOption(if (t.hasFile) "Upgrade" else "Search again", keepOpen = true) { ArrJobs.search(avm, context, t.kind, t.id, t.title, t.hasFile) { onChanged() } },
        ) + ArrJobs.stepOptions(steps, t.kind, film) { s -> ArrJobs.upgradeTo(avm, context, t.kind, t.id, t.title, s) { onChanged() } } + listOf(
            PopupOption("Choose a release") { onChoose() },
            if (t.monitored) PopupOption("Stop watching for it", destructive = true, confirm = "${t.kind.label} stops fetching new or better releases of it. What you have stays.") {
                avm.perform(ArrJobs.teller(context), { onChanged() }) { vm.arrMonitor(t, false) }
            } else PopupOption("Watch for it") { avm.perform(ArrJobs.teller(context), { onChanged() }) { vm.arrMonitor(t, true) } },
        ),
        onClose = onClose,
    )
}

/**
 * A title Radarr / Sonarr doesn't have yet: a button that adds it, with the same sheet of choices as their own pages'
 * Add new (folder, quality profile, what to watch for). So any search, by voice too, ends in "Add to Radarr".
 */
@Composable
private fun ArrAddAction(ui: DetailUi, vm: MediaViewModel, onAdded: () -> Unit) {
    val item = ui.detail.item
    val kind = if (item.type == io.github.petebutty.viewarr.data.media.MediaType.Movie) ArrService.Kind.Radarr else ArrService.Kind.Sonarr
    val on by (if (kind == ArrService.Kind.Radarr) vm.radarrOn else vm.sonarrOn).collectAsStateWithLifecycle()
    val tmdb = item.tmdbId
    if (!on || tmdb == null) return
    var adding by remember { mutableStateOf(false) }
    IconAction(AppIcons.Download, "Add to ${kind.label}", { adding = true }, Modifier.free())
    if (adding) io.github.petebutty.viewarr.ui.arr.ArrAddFor(kind, tmdb, item.title) { adding = false; onAdded() }
}

/**
 * Choose a release: for a show which season first, then what the indexers have (Radarr's / Sonarr's own search),
 * each with its quality, size, age and where it's from, the ones they'd refuse marked with why. OK has it downloaded.
 * Back from a season's releases is the seasons again.
 */
@Composable
internal fun ArrChoose(vm: MediaViewModel, kind: ArrService.Kind, titleId: Int, title: String, onlySeason: Int? = null, episodeId: Int? = null, onClose: () -> Unit) {
    // A film: straight to its releases. A show: its seasons first (one season is asked for at a time).
    // ([onlySeason] / [episodeId]: asked for from a season's or an episode's own line, so there's nothing to choose first.)
    val direct = kind == ArrService.Kind.Radarr || onlySeason != null || episodeId != null
    var season by remember { mutableStateOf(onlySeason) }
    var seasons by remember { mutableStateOf<List<Int>?>(if (direct) emptyList() else null) }
    if (!direct) LaunchedEffect(titleId) { seasons = vm.arrSeasons(titleId) }
    val all = seasons
    if (!direct && season == null) {
        OptionsPopup(
            title = title, subtitle = "Choose a release",
            message = if (all == null) "Asking Sonarr…" else if (all.isEmpty()) "Sonarr didn't give its seasons." else null,
            options = all.orEmpty().map { n -> PopupOption("Season $n", keepOpen = true) { season = n } },
            onClose = onClose,
        )
        return
    }
    ArrReleases(vm, kind, titleId, title, season, episodeId, onBack = { if (direct) onClose() else season = null }, onDone = onClose)
}

private enum class ReleaseSort(val label: String) {
    Theirs("their own order"), Quality("best quality first"), Score("highest score first"), Biggest("biggest first"), Smallest("smallest first"), Newest("newest first"),
    Seeders("most seeders first")
}

private enum class ReleaseKind(val label: String) { All("everything"), Packs("whole seasons only"), Singles("single episodes only") }

/** The releases to list: the ones wanted ([hideRefused], [only]), in the order asked for ([ReleaseSort.Theirs]: as Radarr / Sonarr rank them). */
private fun releasesShown(all: List<ArrService.Release>, sort: ReleaseSort, hideRefused: Boolean, only: ReleaseKind): List<ArrService.Release> {
    val kept = all.distinctBy { it.guid + it.indexerId }.filter { r ->
        (!hideRefused || r.rejected.isEmpty()) && when (only) { ReleaseKind.All -> true; ReleaseKind.Packs -> r.fullSeason; ReleaseKind.Singles -> !r.fullSeason }
    }
    return when (sort) {
        ReleaseSort.Theirs -> kept
        ReleaseSort.Quality -> kept.sortedWith(compareByDescending<ArrService.Release> { it.weight }.thenByDescending { it.score ?: 0 })
        ReleaseSort.Score -> kept.sortedByDescending { it.score ?: 0 }
        ReleaseSort.Biggest -> kept.sortedByDescending { it.bytes }
        ReleaseSort.Smallest -> kept.sortedBy { it.bytes }
        ReleaseSort.Newest -> kept.sortedBy { it.ageDays ?: Int.MAX_VALUE }
        ReleaseSort.Seeders -> kept.sortedByDescending { it.seeders ?: -1 }
    }
}

/**
 * What the indexers have for a film, a season or an episode, in a sheet: Sort, Show and Search again along the top,
 * then a line a release. OK on one: everything about it and every reason it would be refused, then, asked once more,
 * it's sent to download. The sending runs to its end even if the sheet is left; a list too old to pick from (they
 * remember a search for half an hour) says so and offers the search again in one press.
 */
@Composable
private fun ArrReleases(vm: MediaViewModel, kind: ArrService.Kind, titleId: Int, title: String, season: Int?, episodeId: Int?, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val avm: ArrViewModel = hiltViewModel(key = "arr")
    var list by remember { mutableStateOf<List<ArrService.Release>?>(null) }
    var failed by remember { mutableStateOf(false) }
    // (Counted up to make the search again.)
    var turn by remember { mutableIntStateOf(0) }
    var sort by remember { mutableStateOf(ReleaseSort.Theirs) }
    var hideRefused by remember { mutableStateOf(false) }
    var only by remember { mutableStateOf(ReleaseKind.All) }
    var picked by remember { mutableStateOf<ArrService.Release?>(null) }
    var sorting by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var stale by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(titleId, season, turn) {
        failed = false
        val got = vm.arrReleases(kind, titleId, season, episodeId)
        if (got == null) failed = true else list = got
    }
    LaunchedEffect(done) { if (done) onDone() }
    // (Whole seasons and single episodes come back together only for a season of a show.)
    val packs = kind == ArrService.Kind.Sonarr && episodeId == null
    val rows = list
    val shown = remember(rows, sort, hideRefused, only) { releasesShown(rows.orEmpty(), sort, hideRefused, if (packs) only else ReleaseKind.All) }
    val first = remember { FocusRequester() }
    val pills = remember { FocusRequester() }
    // The highlight on the first release when a list arrives, on the pills when there's none to show. (Not on a new order: it stays on its pill.)
    LaunchedEffect(rows, failed) { if (rows != null || failed) { delay(80); runCatching { (if (rows.isNullOrEmpty()) pills else first).requestFocus() } } }
    val name = title + (if (episodeId != null) "" else season?.let { "  ·  Season $it" } ?: "")
    val again = { stale = false; list = null; turn++ }
    var askAgain by remember { mutableStateOf(false) }
    val rowsAt = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(sort, hideRefused, only) { runCatching { rowsAt.scrollToItem(0) } }
    fun grab(r: ArrService.Release) {
        sending = true
        avm.perform(ArrJobs.teller(context), { avm.rereadLists(kind) }) {
            val (code, why) = avm.grab(kind, r)
            sending = false
            when {
                code in 200..299 -> { done = true; "$title: ${kind.label} is downloading it. It shows with the downloads in a moment." }
                code == 404 -> { stale = true; "$title: that list is too old to pick from now." }
                code == 0 -> "$title: ${kind.label} didn't answer. Nothing was sent to download."
                else -> "$title: ${kind.label} didn't take that release" + (why?.let { ": $it" } ?: ".")
            }
        }
    }
    ArrSheet(
        title = name, onClose = onBack, state = rowsAt,
        words = when {
            sending -> "Sending it to ${kind.label}…"
            failed -> "${kind.label} didn't answer the search. Search again, or Back."
            rows == null -> "${kind.label} is asking your indexers. This can take a minute or two…"
            rows.isEmpty() -> "Your indexers have nothing for it."
            shown.isEmpty() -> "None of the ${rows.size} releases fit what's shown. Change Show to see them."
            else -> "${shown.size}${if (shown.size < rows.size) " of ${rows.size}" else ""} releases, ${if (sort == ReleaseSort.Theirs) "${kind.label}'s own choice first" else sort.label}. OK on one for its details and to download it. In red: ${kind.label} wouldn't pick it itself, and why."
        },
        top = {
            if (rows != null || failed) ReleasePills(pills, sort.label, listOfNotNull(only.label.takeIf { packs && only != ReleaseKind.All }, "none they'd refuse".takeIf { hideRefused })
                .joinToString(", ").ifBlank { "everything" }, hideRefused || (packs && only != ReleaseKind.All), onSort = { sorting = true }, onShow = { filtering = true },
                // (With a list to lose, it asks first: the search takes a minute or two.)
                onAgain = { if (rows.isNullOrEmpty()) again() else askAgain = true })
        },
    ) {
        itemsIndexed(shown, key = { _, r -> r.guid + r.indexerId }) { i, r -> ReleaseRow(r, (if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties { if (i == 0) up = pills }) { if (!sending) picked = r } }
    }
    if (askAgain) OptionsPopup(title = "Search again?", subtitle = "This list is dropped and ${kind.label} asks your indexers again. That can take a minute or two.", onClose = { askAgain = false },
        options = listOf(PopupOption("Search again") { again() }))
    if (sorting) OptionsPopup(title = "Sort the releases", onClose = { sorting = false },
        options = ReleaseSort.entries.filter { it != ReleaseSort.Seeders || rows.orEmpty().any { r -> r.torrent } }.map { s ->
            PopupOption((if (s == sort) "✓  " else "") + (if (s == ReleaseSort.Theirs) "${kind.label}'s own order" else s.label.replaceFirstChar { it.uppercase() })) { sort = s }
        })
    if (filtering) OptionsPopup(title = "Show", onClose = { filtering = false }, options = buildList {
        add(PopupOption(if (hideRefused) "Show the ones ${kind.label} would refuse" else "Hide the ones ${kind.label} would refuse") { hideRefused = !hideRefused })
        if (packs) ReleaseKind.entries.forEach { k -> add(PopupOption((if (k == only) "✓  " else "") + k.label.replaceFirstChar { it.uppercase() }) { only = k }) }
    })
    picked?.let { r ->
        OptionsPopup(
            title = name, subtitle = releaseFacts(r), width = Tokens.PopupWide, description = (listOf(r.name) + r.rejected.map { "✕ $it" }).joinToString("\n"),
            options = listOf(PopupOption("Download this release", destructive = true,
                confirm = if (r.rejected.isEmpty()) "${kind.label} downloads it and adds it to your library. If you already have a copy, it's replaced."
                else "${kind.label} wouldn't pick this one itself: ${r.rejected.joinToString("; ")}. It downloads it anyway; if you already have a copy, it may be replaced.") { grab(r) }),
            onClose = { picked = null },
        )
    }
    if (stale) OptionsPopup(
        title = "That list is too old", onClose = { stale = false },
        subtitle = "${kind.label} only remembers a search for half an hour, and this one has gone. Nothing was sent to download. Search again for a fresh list to pick from.",
        options = listOf(PopupOption("Search again") { again() }),
    )
}

/** Above the releases: their order, which are shown, and the search made again. */
@Composable
private fun ReleasePills(first: FocusRequester, sort: String, show: String, filtered: Boolean, onSort: () -> Unit, onShow: () -> Unit, onAgain: () -> Unit) {
    Row(Modifier.padding(start = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppPill("Sort: $sort", selected = false, onClick = onSort, modifier = Modifier.focusRequester(first))
        AppPill("Show: $show", selected = filtered, onClick = onShow)
        AppPill("Search again", selected = false, onClick = onAgain)
    }
}

/** One release's line: its name, its facts, and in red the first reason it would be refused (and how many more there are). */
@Composable
private fun ReleaseRow(r: ArrService.Release, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(onClick = onClick, modifier = modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(12.dp), containerColor = AppColors.Panel) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
            Text(r.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(releaseFacts(r), fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1)
                r.rejected.firstOrNull()?.let {
                    Text(it + (if (r.rejected.size > 1) "  (+${r.rejected.size - 1} more)" else ""), fontSize = 12.sp, color = Color(0xFFF87171), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

/** A release's line of facts: quality, a whole season, size, age, where from, how (seeders for a torrent), score, languages. */
private fun releaseFacts(r: ArrService.Release): String = listOfNotNull(
    r.quality,
    "whole season".takeIf { r.fullSeason },
    if (r.bytes > 0) String.format(java.util.Locale.UK, "%.1f GB", r.bytes / 1_073_741_824.0) else null,
    r.ageDays?.let { if (it == 0) "today" else if (it == 1) "1 day old" else if (it < 730) "$it days old" else "${it / 365} years old" },
    r.indexer,
    if (r.torrent) "torrent" + (r.seeders?.let { s -> ", $s seeding" } ?: "") else "usenet",
    r.score?.takeIf { it != 0 }?.let { "score $it" },
    r.languages,
).joinToString("  ·  ")
