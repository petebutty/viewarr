package io.github.petebutty.viewarr.ui.arr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.arr.ArrViewModel.JobState
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.common.ViewarrPopup
import io.github.petebutty.viewarr.ui.common.glass
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.delay

/**
 * Control on the Radarr and Sonarr pages (2026-12-16): what's asked of them is followed to its end
 * ([ArrViewModel.follow]) and shown where the person is looking: on the line it's about, in a strip above the list,
 * and said when it ends. Here: the words for it, the ways a search is started, and the pieces the pages share.
 */
internal object ArrJobs {
    val Good = Color(0xFF22C55E)
    val Busy = Color(0xFF38BDF8)
    val Warn = Color(0xFFF59E0B)
    val Bad = Color(0xFFF87171)
    val Quiet = Color(0xFF94A3B8)

    /** Says something on screen from anywhere, whatever menu or page has closed meanwhile. */
    fun teller(context: android.content.Context): (String) -> Unit {
        val app = context.applicationContext
        return { words -> android.widget.Toast.makeText(app, words, android.widget.Toast.LENGTH_LONG).show() }
    }

    /** A followed job as a line shows it: its word and colour. */
    fun word(j: ArrViewModel.Job): Pair<String, Color> = when (j.state) {
        JobState.Running -> "Working" to Busy
        JobState.Done -> "Done" to Good
        JobState.Nothing -> "Finished" to Warn
        JobState.Failed -> "Didn't work" to Bad
    }

    /** What a line shows: its own word, colour and facts, or its job's while one is being followed and just after. */
    fun line(job: ArrViewModel.Job?, own: String, colour: Color, facts: String?): Triple<String, Color, String?> =
        if (job == null) Triple(own, colour, facts) else word(job).let { (w, c) -> Triple(w, c, words(job)) }

    /** A job's words as a sentence of their own ("looking for a better copy…" → "Looking for a better copy…"). */
    fun words(j: ArrViewModel.Job): String = j.words.replaceFirstChar { it.uppercase() }

    /** How many releases a search sent to download, from its own last words ("… 1 reports downloaded."). Null: it didn't say. */
    private fun found(message: String?): Int? = Regex("(\\d+) reports? downloaded").find(message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()

    /** A search's ending in words. [upgrade]: it was for something already there, so what's found replaces a file. */
    fun searched(kind: Kind, upgrade: Boolean): (String?) -> Pair<JobState, String> = { message ->
        val n = found(message)
        when {
            n == null -> JobState.Done to "${kind.label} has finished searching."
            n == 0 && upgrade -> JobState.Nothing to "nothing better was found. To pick one yourself, use Choose a release."
            n == 0 -> JobState.Nothing to "nothing was found. Choose a release shows what your indexers have."
            upgrade && n == 1 -> JobState.Done to "a better copy was found and is downloading. It replaces the one you have."
            upgrade -> JobState.Done to "$n downloads started. Each better copy replaces the one you have."
            n == 1 -> JobState.Done to "found, and downloading now."
            else -> JobState.Done to "$n found, and downloading now."
        }
    }

    private fun doing(upgrade: Boolean) = if (upgrade) "looking for a better copy…" else "searching…"

    /** A film / a whole show looked for by Radarr's / Sonarr's own rules ([upgrade]: for a better copy of what's there). */
    fun search(vm: ArrViewModel, context: android.content.Context, kind: Kind, id: Int, name: String, upgrade: Boolean, after: suspend () -> Unit = {}) =
        vm.follow(kind, "t$id", name, doing(upgrade), teller(context), { vm.rereadLists(kind); after() }, searched(kind, upgrade)) { arr, a ->
            arr.job(a, if (kind == Kind.Radarr) "MoviesSearch" else "SeriesSearch", id)
        }

    /**
     * "Upgrade to 4K": the title is moved to the quality profile [step] (it stays on it), then looked for by that
     * profile's rules. One job on its line: the profile first, and only if that took, the search.
     */
    fun upgradeTo(vm: ArrViewModel, context: android.content.Context, kind: Kind, id: Int, name: String, step: ArrService.Step, after: suspend () -> Unit = {}) =
        vm.follow(kind, "t$id", name, "profile ${step.name}: looking for a ${step.label} copy…", teller(context), { vm.rereadLists(kind); after() }, searched(kind, true)) { arr, a ->
            if (arr.edit(a, kind, id, profileId = step.id)) arr.job(a, if (kind == Kind.Radarr) "MoviesSearch" else "SeriesSearch", id) else null
        }

    /** The "Upgrade to …" choices for a menu: one per profile that aims higher, named by its picture (and the profile when two share one). */
    fun stepOptions(steps: List<ArrService.Step>, kind: Kind, film: Boolean, go: (ArrService.Step) -> Unit): List<io.github.petebutty.viewarr.ui.common.PopupOption> =
        steps.take(4).map { s ->
            val twins = steps.count { it.height == s.height } > 1
            io.github.petebutty.viewarr.ui.common.PopupOption(
                "Upgrade to ${s.label}" + (if (twins) "  ·  ${s.name}" else ""), keepOpen = true, destructive = true, confirmTitle = "Upgrade to ${s.label}?",
                confirm = "${kind.label} moves it to the quality profile ${s.name} and searches for " + (if (film) "a ${s.label} copy" else "${s.label} copies of every watched-for episode") +
                    ". What it finds is downloaded and replaces the " + (if (film) "file" else "files") + " you have. It stays on that profile afterwards.",
            ) { go(s) }
        }

    fun searchSeason(vm: ArrViewModel, context: android.content.Context, seriesId: Int, season: Int, name: String, upgrade: Boolean, after: suspend () -> Unit = {}) =
        vm.follow(Kind.Sonarr, "s$seriesId:$season", name, doing(upgrade), teller(context), { vm.rereadLists(Kind.Sonarr); after() }, searched(Kind.Sonarr, upgrade)) { arr, a ->
            arr.job(a, "SeasonSearch", seriesId, season)
        }

    fun searchEpisode(vm: ArrViewModel, context: android.content.Context, episodeId: Int, name: String, upgrade: Boolean, after: suspend () -> Unit = {}) =
        vm.follow(Kind.Sonarr, "e$episodeId", name, doing(upgrade), teller(context), { vm.rereadLists(Kind.Sonarr); after() }, searched(Kind.Sonarr, upgrade)) { arr, a ->
            arr.job(a, "EpisodeSearch", episodeId)
        }

    /** Its details and the files on its disk read again. */
    fun refresh(vm: ArrViewModel, context: android.content.Context, kind: Kind, id: Int, name: String, after: suspend () -> Unit = {}) =
        vm.follow(kind, "t$id", name, "reading its details and files again…", teller(context), after, { JobState.Done to "details and files read again." }) { arr, a ->
            arr.job(a, if (kind == Kind.Radarr) "RefreshMovie" else "RefreshSeries", id)
        }

    /** Its files renamed to the naming rules set in Radarr / Sonarr. */
    fun rename(vm: ArrViewModel, context: android.content.Context, kind: Kind, id: Int, name: String, after: suspend () -> Unit = {}) =
        vm.follow(kind, "t$id", name, "renaming its files…", teller(context), after, { JobState.Done to "files renamed." }) { arr, a ->
            arr.job(a, if (kind == Kind.Radarr) "RenameMovie" else "RenameSeries", id)
        }

    /** What "Upgrade" does, said under a menu's name before it's pressed. [atTarget]: the file is already as good as its profile asks. */
    fun upgradeWords(kind: Kind, atTarget: Boolean?, many: Boolean = false): String = when {
        many -> "Upgrade: ${kind.label} looks for better copies of what's here, and for anything missing, by its own rules. A better copy replaces the file you have."
        atTarget == true -> "This copy already meets its quality profile's target, so Upgrade may find nothing better. An \"Upgrade to…\" choice moves it to a higher profile and searches; Choose a release lets you pick one by hand."
        else -> "Upgrade: ${kind.label} looks for a better copy by its own rules. If it finds one, it downloads it and replaces the file you have."
    }

    /** Where a download stands, in a word and its colour. [waiting]: held back, not yet with the download client. */
    fun downloadWord(state: ArrService.State, waiting: Boolean = false): Pair<String, Color> = when (state) {
        ArrService.State.Problem -> "Needs attention" to Bad
        ArrService.State.Importing -> "Downloaded, being added" to Good
        ArrService.State.Queued -> (if (waiting) "Held back" else "Queued") to (if (waiting) Warn else Good)
        ArrService.State.Paused -> "Paused" to Quiet
        ArrService.State.Downloading -> "Downloading" to Good
    }

    fun left(minutes: Int?): String? = minutes?.let { m -> if (m < 1) "under a minute left" else if (m < 60) "$m min left" else if (m < 48 * 60) "${m / 60} h ${m % 60} min left" else null }

    /** A size for one download or one episode: megabytes under a gigabyte. */
    fun size(bytes: Long): String? = if (bytes <= 0) null else if (bytes < 1_073_741_824L) "${bytes / 1_048_576L} MB" else ArrPage.gb(bytes)
}

/**
 * The strip above a list: what's running at Radarr / Sonarr for this page and what's just ended (the last three), each
 * with a dot in its colour. Nothing to show: it takes no room.
 */
@Composable
internal fun ArrJobStrip(kind: Kind, vm: ArrViewModel, modifier: Modifier = Modifier) {
    val jobs by remember(kind) { vm.side(kind).jobs }.collectAsStateWithLifecycle()
    if (jobs.isEmpty()) return
    Column(modifier.fillMaxWidth().background(AppColors.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        jobs.values.toList().takeLast(3).forEach { j ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(7.dp).background(ArrJobs.word(j).second, CircleShape))
                Text("${j.name}: ${j.words}", fontSize = 12.sp, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A full-screen sheet over the page, for a list that belongs to one title (a show's seasons, a title's downloads, its
 * history): its name, a line of words, an optional row above the lines ([top]), then the lines. Back closes it.
 */
@Composable
internal fun ArrSheet(
    title: String, words: String, onClose: () -> Unit, state: LazyListState = rememberLazyListState(), top: (@Composable () -> Unit)? = null, lines: LazyListScope.() -> Unit,
) {
    ViewarrPopup(onClose = onClose) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f))) {
            Column(Modifier.fillMaxSize().padding(horizontal = Tokens.Gutter, vertical = 36.dp).glass(radius = Tokens.PopupRadius).padding(horizontal = 26.dp, vertical = 20.dp)) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(words, fontSize = 13.sp, color = AppColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                top?.invoke()
                LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = lines)
            }
        }
    }
}

/**
 * Everything Radarr / Sonarr did to one film / show, newest first: sent to download, added, failed (with why),
 * files deleted (with why). OK on a download that was sent: mark it as failed, so another is found.
 */
@Composable
internal fun ArrTitleHistory(kind: Kind, vm: ArrViewModel, id: Int, title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var turn by remember { mutableIntStateOf(0) }
    var events by remember { mutableStateOf<List<ArrService.Event>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ArrService.Event?>(null) }
    LaunchedEffect(id, turn) {
        val got = vm.titleHistory(kind, id)
        failed = got == null
        if (got != null) events = got
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(events != null) { if (!events.isNullOrEmpty()) { delay(80); runCatching { first.requestFocus() } } }
    val list = events
    ArrSheet(
        title = "$title  ·  History", onClose = onClose,
        words = when {
            failed && list == null -> "${kind.label} didn't answer. Back, then try again."
            list == null -> "Asking ${kind.label}…"
            list.isEmpty() -> "${kind.label} has done nothing with it yet."
            else -> "Newest first. OK on a download that was sent to mark it as failed, so another is found."
        },
    ) {
        itemsIndexed(list.orEmpty(), key = { _, e -> e.id }) { n, e ->
            ArrLine(null, e.what, e.detail, (ArrPage.day(e.at) ?: "some time ago").replaceFirstChar { it.uppercase() },
                when (e.bad) { true -> ArrJobs.Bad; false -> ArrJobs.Good; null -> ArrJobs.Quiet },
                listOfNotNull(e.quality, e.why, e.release).joinToString("  ·  ").ifBlank { null }, null,
                if (n == 0) Modifier.focusRequester(first) else Modifier, plain = true) { menuFor = e }
        }
    }
    menuFor?.let { e ->
        OptionsPopup(
            title = title, subtitle = listOfNotNull(e.what, e.detail, ArrPage.day(e.at), e.quality).joinToString("  ·  "), width = Tokens.PopupWide,
            description = listOfNotNull(e.release, e.why?.replaceFirstChar { it.uppercase() }).joinToString("\n").ifBlank { null }, onClose = { menuFor = null },
            options = if (e.what != "Sent to download") emptyList() else listOf(PopupOption("Mark as failed and find another", destructive = true,
                confirm = "This release is never used again, and ${kind.label} looks for another.") {
                vm.perform(ArrJobs.teller(context), { turn++; vm.rereadLists(kind) }) { vm.markFailed(kind, e.copy(title = title)) }
            }),
        )
    }
}
