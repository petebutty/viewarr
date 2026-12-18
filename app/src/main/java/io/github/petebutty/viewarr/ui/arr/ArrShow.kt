package io.github.petebutty.viewarr.ui.arr

import kotlinx.coroutines.ensureActive
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.media.ArrChoose
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import kotlinx.coroutines.delay

private fun seasonName(n: Int) = if (n == 0) "Specials" else "Season $n"
private fun episodeCode(e: ArrService.Episode) = String.format(java.util.Locale.UK, "S%02dE%02d", e.season, e.number)

/** The highlight's place among the seasons when it's on the line for the whole show. */
private const val WHOLE = Int.MIN_VALUE

/**
 * One show in Sonarr, over its page: a line for the whole show, its seasons, and in a season its episodes, each with
 * what it has (quality, size), whether it's coming down now, and anything asked of Sonarr for it as it runs and ends.
 * OK on a line: upgrade or search, choose a release, watch for it or not; an episode's file can be deleted. Back from
 * the episodes is the seasons, on the season that was open; Back from those closes it. The lines are read again after
 * anything is done and every half minute while it's open (twenty times at most), the highlight staying where it was.
 */
@Composable
internal fun ArrShow(show: ArrService.Item, vm: ArrViewModel, movies: MediaViewModel, onClose: () -> Unit) {
    val jobs by remember { vm.side(Kind.Sonarr).jobs }.collectAsStateWithLifecycle()
    var seasons by remember { mutableStateOf<List<ArrService.Season>?>(null) }
    var season by remember { mutableStateOf<Int?>(null) }
    var episodes by remember { mutableStateOf<List<ArrService.Episode>?>(null) }
    var coming by remember { mutableStateOf<List<ArrService.Coming>>(emptyList()) }
    // (Counted up to read the lists again after something was changed.)
    var turn by remember { mutableIntStateOf(0) }
    var watched by remember { mutableStateOf(show.monitored) }
    var wholeMenu by remember { mutableStateOf(false) }
    var schemeMenu by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var seasonMenu by remember { mutableStateOf<ArrService.Season?>(null) }
    var episodeMenu by remember { mutableStateOf<ArrService.Episode?>(null) }
    var choose by remember { mutableStateOf<Pair<Int?, ArrService.Episode?>?>(null) }
    // (Where the highlight is, by season number and by episode id: it's put back there, not on the first line.)
    var spotSeason by remember { mutableIntStateOf(WHOLE) }
    var spotEpisode by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(turn) {
        seasons = vm.seasons(show.id) ?: seasons ?: emptyList()
        vm.coming(show.id)?.let { coming = it }
    }
    // (Not when left meanwhile: a load cut short by Back wrote an empty list, and the next season said it had no episodes.)
    LaunchedEffect(season, turn) { season?.let { n -> val got = vm.episodesWithFiles(show.id, n); kotlinx.coroutines.currentCoroutineContext().ensureActive(); episodes = got ?: episodes ?: emptyList() } }
    LaunchedEffect(Unit) { repeat(20) { delay(30_000); turn++ } }
    val first = remember { FocusRequester() }
    // The highlight when a list first shows: on the line it was last on there (the season just come back from), scrolled to if need be.
    LaunchedEffect(season, seasons != null, episodes != null) {
        val at = if (season == null) seasons.orEmpty().indexOfFirst { it.number == spotSeason } + 1 else episodes.orEmpty().indexOfFirst { it.id == spotEpisode }
        runCatching { if (at <= 0) listState.scrollToItem(0) else if (listState.layoutInfo.visibleItemsInfo.none { it.index == at }) listState.scrollToItem(at) }
        delay(80)
        runCatching { first.requestFocus() }
    }
    val again: suspend () -> Unit = { delay(600); turn++ }
    val all = seasons
    val eps = episodes
    val open = season
    val seasonTarget = if (all.orEmpty().any { it.number == spotSeason }) spotSeason else WHOLE
    val episodeTarget = eps.orEmpty().firstOrNull { it.id == spotEpisode }?.id ?: eps?.firstOrNull()?.id
    fun spot(target: Boolean, onFocus: () -> Unit): Modifier = Modifier.then(if (target) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) onFocus() }
    ArrSheet(
        title = show.title + (open?.let { "  ·  ${seasonName(it)}" } ?: ""), state = listState,
        words = when {
            open == null && all == null -> "Asking Sonarr…"
            open == null && all.isNullOrEmpty() -> "Sonarr didn't give its seasons."
            open == null -> "OK on a season for its episodes and what can be done with it."
            eps == null -> "Asking Sonarr…"
            eps.isEmpty() -> "Sonarr has no episodes for this season."
            else -> "OK on an episode to upgrade or search for it, choose a release, or stop watching for it."
        },
        onClose = { if (season != null) { season = null; episodes = null } else onClose() },
        top = { ArrJobStrip(Kind.Sonarr, vm, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp)) },
    ) {
        if (open == null) {
            if (!all.isNullOrEmpty()) item(key = "whole") {
                ShowWholeLine(watched, all, coming.size, jobs["t${show.id}"], spot(seasonTarget == WHOLE) { spotSeason = WHOLE }) { wholeMenu = true }
            }
            items(all.orEmpty(), key = { "s${it.number}" }) { s ->
                ShowSeasonLine(s, coming.count { it.season == s.number }, jobs["s${show.id}:${s.number}"], spot(seasonTarget == s.number) { spotSeason = s.number }) { seasonMenu = s }
            }
        } else items(eps.orEmpty(), key = { "e${it.id}" }) { e ->
            ShowEpisodeLine(e, coming.firstOrNull { it.episodeId == e.id }, jobs["e${e.id}"], spot(episodeTarget == e.id) { spotEpisode = e.id }) { episodeMenu = e }
        }
    }
    if (wholeMenu) ShowWholeMenu(show, watched, all.orEmpty(), vm, again, onScheme = { schemeMenu = true }, onHistory = { history = true }) { wholeMenu = false }
    if (schemeMenu) ShowSchemeMenu(show, vm, again, onWatched = { watched = it }) { schemeMenu = false }
    if (history) ArrTitleHistory(Kind.Sonarr, vm, show.id, show.title) { history = false }
    seasonMenu?.let { s -> ShowSeasonMenu(show, s, vm, again, onEpisodes = { season = s.number }, onChoose = { choose = s.number to null }) { seasonMenu = null } }
    episodeMenu?.let { e -> ShowEpisodeMenu(show, e, vm, again, onChoose = { choose = e.season to e }) { episodeMenu = null } }
    choose?.let { (n, e) ->
        ArrChoose(movies, Kind.Sonarr, show.id, if (e != null) "${show.title} ${episodeCode(e)}" else show.title, onlySeason = n, episodeId = e?.id) { choose = null; turn++ }
    }
}

/** The line for the show as a whole: whether it's watched for, how much of it is there, how much is coming down. */
@Composable
private fun ShowWholeLine(watched: Boolean, seasons: List<ArrService.Season>, coming: Int, job: ArrViewModel.Job?, modifier: Modifier, onClick: () -> Unit) {
    val have = seasons.sumOf { it.have }
    val of = seasons.sumOf { it.episodes }
    val bytes = seasons.sumOf { it.bytes }
    val (word, colour, facts) = ArrJobs.line(job, if (watched) "Watched for" else "Not watched for", if (watched) ArrJobs.Good else ArrJobs.Quiet,
        listOfNotNull("$have of $of episodes", ArrPage.gb(bytes), "$coming downloading".takeIf { coming > 0 }).joinToString("  ·  "))
    ArrLine(null, "The whole show", null, word, colour, facts, null, modifier, plain = true, onClick = onClick)
}

@Composable
private fun ShowSeasonLine(s: ArrService.Season, coming: Int, job: ArrViewModel.Job?, modifier: Modifier, onClick: () -> Unit) {
    val (own, ownColour) = when {
        !s.monitored -> "Not watched for" to ArrJobs.Quiet
        s.have < s.episodes -> "Missing ${s.episodes - s.have}" to ArrJobs.Warn
        else -> "Complete" to ArrJobs.Good
    }
    val (word, colour, facts) = ArrJobs.line(job, own, ownColour, listOfNotNull("${s.have} of ${s.episodes} episodes", ArrPage.gb(s.bytes)).joinToString("  ·  "))
    ArrLine(null, seasonName(s.number), null, word, colour, facts, "$coming downloading".takeIf { coming > 0 }, modifier, plain = true, onClick = onClick)
}

/** An episode's line: what it has (quality, size, whether a better copy is still wanted), or how its download stands, with a bar while it comes down. */
@Composable
private fun ShowEpisodeLine(e: ArrService.Episode, coming: ArrService.Coming?, job: ArrViewModel.Job?, modifier: Modifier, onClick: () -> Unit) {
    val at = e.aired
    val aired = at != null && at <= System.currentTimeMillis()
    val (own, ownColour) = when {
        coming != null -> ArrJobs.downloadWord(coming.state)
        e.hasFile -> "In your library" to ArrJobs.Good
        !aired -> "Not aired yet" to Color(0xFF818CF8)
        !e.monitored -> "Not watched for" to ArrJobs.Quiet
        else -> "Missing" to ArrJobs.Warn
    }
    val ownFacts = listOfNotNull(e.quality, ArrJobs.size(e.bytes), "better copy wanted".takeIf { e.atTarget == false && e.monitored },
        ArrPage.day(at)?.let { (if (aired) "aired " else "airs ") + it }).joinToString("  ·  ").ifBlank { null }
    val (word, colour, facts) = ArrJobs.line(job, own, ownColour, ownFacts)
    ArrLine(null, "${e.number}.  ${e.title}", null, word, colour, facts, if (e.monitored) null else "not watched for", modifier,
        percent = coming?.percent.takeIf { job == null && coming?.state == ArrService.State.Downloading }, plain = true, onClick = onClick)
}

/** The whole show: upgrade or search, what's watched for across it, its history, its files read again. */
@Composable
private fun ShowWholeMenu(
    show: ArrService.Item, watched: Boolean, seasons: List<ArrService.Season>, vm: ArrViewModel, again: suspend () -> Unit, onScheme: () -> Unit, onHistory: () -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val has = seasons.any { it.have > 0 }
    OptionsPopup(
        title = show.title, onClose = onClose,
        subtitle = listOfNotNull(if (watched) "watched for" else "not watched for", "${seasons.sumOf { it.have }} of ${seasons.sumOf { it.episodes }} episodes", ArrPage.gb(seasons.sumOf { it.bytes }))
            .joinToString("  ·  "),
        description = if (has) ArrJobs.upgradeWords(Kind.Sonarr, null, many = true) else null,
        options = listOf(
            PopupOption(if (has) "Upgrade" else "Search for every episode", destructive = true, confirmTitle = if (has) "Upgrade the whole show?" else "Search for every episode?",
                confirm = "Sonarr searches your indexers for every watched-for season of it: missing episodes, and better copies of the ones here. A better copy replaces the file you have.") { ArrJobs.search(vm, context, Kind.Sonarr, show.id, show.title, has, again) },
            PopupOption("Watch for…") { onScheme() },
            PopupOption("History") { onHistory() },
            PopupOption("Refresh and scan its files") { ArrJobs.refresh(vm, context, Kind.Sonarr, show.id, show.title, again) },
        ),
    )
}

/** Sonarr's own words for what's watched for across a show, and ours. */
private val Schemes = listOf(
    "all" to "Every episode", "future" to "New episodes only", "missing" to "Missing episodes", "existing" to "Episodes already here",
    "firstSeason" to "The first season", "lastSeason" to "The latest season", "pilot" to "The first episode only",
)

/** What's watched for across the whole show, set in one go (each season and episode can still be changed after). */
@Composable
private fun ShowSchemeMenu(show: ArrService.Item, vm: ArrViewModel, again: suspend () -> Unit, onWatched: (Boolean) -> Unit, onClose: () -> Unit) {
    val tell = ArrJobs.teller(LocalContext.current)
    fun change(word: String, said: String, on: Boolean) = vm.perform(tell, again) {
        vm.monitorScheme(show.title, show.id, word, said).also { answer -> if (!answer.endsWith("didn't do that.")) onWatched(on) }
    }
    OptionsPopup(
        title = show.title, onClose = onClose,
        subtitle = "What Sonarr watches for across the whole show. It changes which seasons and episodes are watched for; nothing is deleted.",
        options = Schemes.map { (word, label) -> PopupOption(label, destructive = true, confirmTitle = "Watch for: ${label.replaceFirstChar { it.lowercase() }}?",
            confirm = "Sonarr sets every season and episode of the show to this, over anything set by hand. Specials are left out. Nothing is deleted.") { change(word, "now watching for: ${label.replaceFirstChar { it.lowercase() }}.", true) } } +
            PopupOption("Nothing: stop watching for the show", destructive = true, confirmTitle = "Stop watching for the show?",
                confirm = "Sonarr stops fetching anything for it, and every season and episode is set to not watched for. To start again, choose one of the others here. What you have stays.") { change("none", "no longer watched for.", false) },
    )
}

@Composable
private fun ShowSeasonMenu(
    show: ArrService.Item, s: ArrService.Season, vm: ArrViewModel, again: suspend () -> Unit, onEpisodes: () -> Unit, onChoose: () -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val name = "${show.title}, ${seasonName(s.number)}"
    val has = s.have > 0
    OptionsPopup(
        title = name, onClose = onClose,
        subtitle = listOfNotNull(if (s.monitored) "watched for" else "not watched for", "${s.have} of ${s.episodes} episodes", ArrPage.gb(s.bytes)).joinToString("  ·  "),
        description = if (has) ArrJobs.upgradeWords(Kind.Sonarr, null, many = true) else null,
        options = listOf(
            PopupOption("Episodes") { onEpisodes() },
            PopupOption(if (has) "Upgrade" else "Search for the season") { ArrJobs.searchSeason(vm, context, show.id, s.number, name, has, again) },
            PopupOption("Choose a release") { onChoose() },
            PopupOption(if (s.monitored) "Stop watching for the season" else "Watch for the season") {
                vm.perform(ArrJobs.teller(context), again) { vm.monitorSeason(name, show.id, s.number, !s.monitored) }
            },
        ),
    )
}

/** An episode: the everyday choices first; deleting its file last, apart, and asked about first. */
@Composable
private fun ShowEpisodeMenu(show: ArrService.Item, e: ArrService.Episode, vm: ArrViewModel, again: suspend () -> Unit, onChoose: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = "${show.title} ${episodeCode(e)}"
    fun run(what: suspend () -> String) = vm.perform(ArrJobs.teller(context), again, what)
    OptionsPopup(
        title = name, onClose = onClose,
        subtitle = listOfNotNull(e.title, e.quality, ArrJobs.size(e.bytes), if (e.monitored) "watched for" else "not watched for").joinToString("  ·  "),
        description = if (e.hasFile) ArrJobs.upgradeWords(Kind.Sonarr, e.atTarget) else null,
        options = buildList {
            add(PopupOption(if (e.hasFile) "Upgrade" else "Search for it") { ArrJobs.searchEpisode(vm, context, e.id, name, e.hasFile, again) })
            add(PopupOption("Choose a release") { onChoose() })
            add(PopupOption(if (e.monitored) "Stop watching for it" else "Watch for it") { run { vm.monitorEpisode(name, e.id, !e.monitored) } })
            if (e.hasFile) add(PopupOption("Delete its file…", destructive = true,
                confirm = "The file is deleted from the disk and can't be brought back. Sonarr doesn't fetch it again by itself: Search for it does.") { run { vm.deleteEpisodeFile(name, e.id) } })
        },
    )
}
