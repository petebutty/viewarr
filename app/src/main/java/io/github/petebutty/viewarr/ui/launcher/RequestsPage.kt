package io.github.petebutty.viewarr.ui.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Download
import io.github.petebutty.viewarr.data.remote.services.SeerrService.Asked
import io.github.petebutty.viewarr.data.remote.services.SeerrService.Status
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Previewarr's Requests page (its home screen tile, with Seerr set up): what's been asked of Seerr as a list to follow
 * and manage, not rows of posters to browse (2026-12-15: "more of a management feature"). One line a request: what it
 * is, where it stands (a download with its bar and time left), who asked and when, 1080p or 4K. Down the left: the
 * list narrowed to one state, each with its count. OK on a request: its title's page, cancel it, and approve or
 * decline one that's waiting (with Seerr's API key: a user's own sign-in can only cancel theirs). Read as it opens
 * and every minute while it's on show.
 */
internal object RequestsPage {
    var open by mutableStateOf(false)
        private set
    /** The filter last chosen, kept while the app runs (null: not chosen yet, the page picks). */
    var filter: Filter? = null
    fun show() { open = true }
    fun close() { open = false }

    enum class Stage { Problem, Downloading, Importing, Approval, Waiting, Available }

    /**
     * One line: a request on Seerr, a download in Radarr / Sonarr, or both when they're the same title (a download
     * nobody asked Seerr for has no request; a request not yet found has no download).
     */
    class Line(val asked: Asked?, val down: Download?) {
        val key = asked?.let { "r${it.id}" } ?: "d${down!!.kind.name}${down.titleId}"
        val type: MediaType = asked?.type ?: down!!.kind.type
        val title: String = asked?.title ?: down!!.title
        val year: Int? = asked?.year ?: down?.year
        val poster: String? = asked?.poster ?: down?.poster
        val tmdbId: Int? = asked?.tmdbId ?: down?.tmdbId
        // (What's coming down, as Radarr / Sonarr have it, comes before what Seerr says of the title.)
        val stage: Stage = when {
            asked?.state == Status.Pending -> Stage.Approval
            down?.state == ArrService.State.Problem -> Stage.Problem
            down?.state == ArrService.State.Importing -> Stage.Importing
            down != null || asked?.state == Status.Downloading -> Stage.Downloading
            asked?.state == Status.Available || asked?.state == Status.Partial -> Stage.Available
            else -> Stage.Waiting
        }
        val percent: Int? = down?.percent ?: asked?.percent
        val left: String? = if (down != null) down.minutes?.let(::leftText) else asked?.left
        val word: String = when (stage) {
            Stage.Problem -> "Needs attention"
            Stage.Importing -> "Downloaded, being added"
            Stage.Downloading -> when (down?.state) { ArrService.State.Queued -> "Queued"; ArrService.State.Paused -> "Paused"; else -> "Downloading" }
            Stage.Approval -> "Waiting for approval"
            Stage.Waiting -> "Waiting for a release"
            Stage.Available -> if (asked?.state == Status.Partial) "Partly available" else "Available"
        }
        val colour: Color = when (stage) {
            Stage.Problem -> Color(0xFFF87171)
            Stage.Downloading, Stage.Importing -> Color(0xFF22C55E)
            Stage.Approval -> Color(0xFF818CF8)
            Stage.Waiting -> Color(0xFFF59E0B)
            Stage.Available -> Color(0xFF94A3B8)
        }
    }

    private fun leftText(m: Int): String? =
        if (m < 1) "under a minute left" else if (m < 60) "$m min left" else if (m < 48 * 60) "${m / 60} h ${m % 60} min left" else if (m <= 7 * 1440) "${m / 1440} days left" else null

    /** The requests and the downloads as lines: each download joined to its title's request, the rest on their own. */
    fun lines(asked: List<Asked>, downs: List<Download>): List<Line> {
        val left = downs.toMutableList()
        val out = asked.map { a ->
            val d = left.firstOrNull { d -> d.kind.type == a.type && (d.tmdbId == a.tmdbId || (d.tvdbId != null && d.tvdbId == a.tvdbId)) }
            if (d != null) left.remove(d)
            Line(a, d)
        }
        return (out + left.map { Line(null, it) }).sortedWith(compareBy<Line> { it.stage.ordinal }.thenByDescending { it.asked?.at ?: Long.MAX_VALUE })
    }

    enum class Filter(val label: String, val of: (Line) -> Boolean) {
        All("All", { true }),
        Approval("Needs approval", { it.stage == Stage.Approval }),
        Downloading("Downloading", { it.stage == Stage.Problem || it.stage == Stage.Downloading || it.stage == Stage.Importing }),
        Waiting("Waiting for a release", { it.stage == Stage.Waiting }),
        Available("Available", { it.stage == Stage.Available }),
    }

    /** "today", "yesterday", "3 days ago", "2 weeks ago", then the date. */
    fun ago(at: Long?, now: Long = System.currentTimeMillis()): String? {
        at ?: return null
        val zone = java.time.ZoneId.systemDefault()
        val day = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(day, java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return when {
            days <= 0L -> "today"
            days == 1L -> "yesterday"
            days < 14L -> "$days days ago"
            days < 60L -> "${days / 7} weeks ago"
            else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
        }
    }

    /** A title not out yet: "Out 18 Dec" (the year too when it isn't this one); null once it's out or with no date. */
    fun outOn(a: Asked): String? {
        val d = a.releaseDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
        val today = java.time.LocalDate.now()
        if (!d.isAfter(today)) return null
        return "Out " + d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMM" else "d MMM yyyy"))
    }
}

@Composable
internal fun RequestsPageScreen() {
    val movies: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val read by movies.requests.collectAsStateWithLifecycle()
    val downs by movies.downloads.collectAsStateWithLifecycle()
    val admin by movies.seerrAdmin.collectAsStateWithLifecycle()
    val seerrOn by movies.seerrOn.collectAsStateWithLifecycle()
    val arrOn by movies.arrOn.collectAsStateWithLifecycle()
    // (Which of them didn't answer the last look, if any; and whether there's been a look at all.)
    var failed by remember { mutableStateOf<String?>(null) }
    var looked by remember { mutableStateOf(read != null) }
    LaunchedEffect(Unit) { while (true) { failed = movies.refreshRequests(); looked = true; delay(60_000) } }
    val all = remember(read, downs) { RequestsPage.lines(read.orEmpty(), downs) }
    // (Opens on what needs doing: the requests waiting for approval, for a sign-in that can approve them.)
    var filter by remember { mutableStateOf(RequestsPage.filter) }
    LaunchedEffect(looked) {
        if (looked && filter == null) filter = if (admin && all.any(RequestsPage.Filter.Approval.of)) RequestsPage.Filter.Approval else RequestsPage.Filter.All
    }
    val now = filter ?: RequestsPage.Filter.All
    val list = remember(all, now) { all.filter(now.of) }
    var menuFor by remember { mutableStateOf<RequestsPage.Line?>(null) }
    var choose by remember { mutableStateOf<Triple<ArrService.Kind, Int, String>?>(null) }
    BackHandler { if (menuFor != null) menuFor = null else RequestsPage.close() }
    // The highlight: on the first line once there is one, else on the filters.
    val firstRow = remember { FocusRequester() }
    val firstFilter = remember { FocusRequester() }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(looked, list.isEmpty()) {
        if (!looked || placed) return@LaunchedEffect
        delay(80)
        if (runCatching { (if (list.isEmpty()) firstFilter else firstRow).requestFocus() }.isSuccess) placed = true
    }
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()

    Column(Modifier.fillMaxSize()) {
        PageHead(false) {
            Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.github.petebutty.viewarr.R.drawable.logo_seerr), null, Modifier.size(28.dp))
                Text("Requests", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, modifier = Modifier.padding(start = 12.dp).weight(1f))
                val coming = all.count(RequestsPage.Filter.Downloading.of)
                Text(
                    when {
                        !looked -> "Loading…"
                        failed != null -> "$failed didn't answer just now" + if (all.isNotEmpty()) ": showing the last it gave" else ""
                        else -> listOfNotNull(if (all.size == 1) "1 line" else "${all.size} lines", "$coming downloading".takeIf { coming > 0 }).joinToString("  ·  ")
                    // (On a pill of its own: over a bright wallpaper the bare words couldn't be read.)
                    }, fontSize = 13.sp, color = AppColors.TextPrimary,
                    modifier = Modifier.background(AppColors.Panel, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Row(Modifier.fillMaxSize().padding(top = 18.dp)) {
            // The filters, each with how many it holds.
            Column(Modifier.padding(start = 48.dp).width(230.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestsPage.Filter.entries.forEachIndexed { i, f ->
                    val on = f == now
                    FocusCard(onClick = { filter = f; RequestsPage.filter = f },
                        modifier = Modifier.fillMaxWidth().height(42.dp).then(if (i == 0) Modifier.focusRequester(firstFilter) else Modifier)
                            // (Moving down the filters shows each one's lines as it goes: nothing to press.)
                            .onFocusChanged { if (it.isFocused && placed && filter != f) { filter = f; RequestsPage.filter = f } },
                        shape = RoundedCornerShape(12.dp), containerColor = AppColors.Panel) {
                        Row(Modifier.fillMaxSize().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            // (The one whose lines are listed: a bar in the accent colour down its left edge, its words in it.)
                            Box(Modifier.padding(end = 10.dp).width(4.dp).fillMaxHeight().background(if (on) AppColors.Accent else Color.Transparent))
                            Text(f.label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) AppColors.Accent else AppColors.TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(all.count(f.of).toString(), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) AppColors.Accent else AppColors.TextSecondary)
                        }
                    }
                }
                if (seerrOn) Text(if (admin) "Seerr: signed in with its API key, so everyone's requests." else "Seerr: signed in as a user, so what Seerr lets them see.",
                    fontSize = 11.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
                Text(if (arrOn) "Downloads come from Radarr / Sonarr themselves." else "Add Radarr and Sonarr in Settings → Sign-ins for every download, what's stuck and why, and searching again.",
                    fontSize = 11.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp))
            }
            if (looked && list.isEmpty()) {
                Text(if (all.isEmpty()) "Nothing has been requested, and nothing is downloading." else "Nothing here: ${now.label.lowercase()} is empty.",
                    fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 28.dp, top = 12.dp))
            // (weight: the room left beside the filters. Without it the list was the screen's whole width and ran off its right edge.)
            } else LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 4.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(list, key = { _, l -> l.key }) { i, l ->
                    RequestLine(l, Modifier.then(if (i == 0) Modifier.focusRequester(firstRow) else Modifier)) { menuFor = l }
                }
            }
        }
    }

    menuFor?.let { l ->
        val a = l.asked
        val d = l.down
        fun run(what: suspend () -> String) { menuFor = null; scope.launch { toast(what()) } }
        // The title's number at Radarr / Sonarr: its download's, else asked of the connected one itself by TMDB number.
        // (Never the number Seerr holds: that's for whichever Radarr / Sonarr Seerr uses, which may be another one.)
        val arrId by androidx.compose.runtime.produceState(d?.titleId?.takeIf { it > 0 }, l.key) {
            val tmdb = l.tmdbId
            if (value == null && d == null && arrOn && tmdb != null) value = movies.arrTitle(io.github.petebutty.viewarr.data.media.MediaItem(
                key = "tmdb:${l.type.name}:$tmdb", type = l.type, title = l.title, year = l.year, poster = l.poster, tmdbId = tmdb, origin = "Seerr"))?.id
        }
        val options = buildList {
            if (a != null && admin && a.state == Status.Pending) {
                add(PopupOption("Approve") { run { movies.requestAct(a, "approve") } })
                add(PopupOption("Decline", destructive = true, confirm = "The request is turned down on Seerr.") { run { movies.requestAct(a, "decline") } })
            }
            l.tmdbId?.let { tmdb ->
                add(PopupOption("Open title page") {
                    menuFor = null
                    // (The page stays open under the title's: Back from it comes back here.)
                    val show = l.type == MediaType.Show
                    val item = a?.let(movies::requestItem) ?: io.github.petebutty.viewarr.data.media.MediaItem(key = "tmdb:${l.type.name}:$tmdb", type = l.type,
                        title = l.title, year = l.year, poster = l.poster, tmdbId = tmdb, origin = d?.kind?.label ?: "Seerr")
                    (if (show) shows else movies).open(item)
                    Launcher.openTitle(if (show) Page.Shows else Page.Movies)
                })
            }
            // Radarr / Sonarr's own tools, with them set up: look again by their rules; take what's coming off.
            if (arrOn) {
                val kind = d?.kind ?: if (l.type == MediaType.Movie) ArrService.Kind.Radarr else ArrService.Kind.Sonarr
                // (A download not matched to a title has none to search for.)
                val titleId = arrId
                if (titleId != null && l.stage != RequestsPage.Stage.Approval) {
                    add(PopupOption("Search again") { run { movies.arrSearch(kind, titleId, l.title) } })
                    add(PopupOption("Choose a release") { menuFor = null; choose = Triple(kind, titleId, l.title) })
                }
                if (d != null) {
                    add(PopupOption("Remove and find another release", destructive = true,
                        confirmTitle = if (d.count > 1) "Remove all ${d.count} downloads of it?" else null,
                        confirm = (if (d.count > 1) "All ${d.count} downloads of it are taken off and their files deleted, those releases are never used again, " else "This download is taken off and its files deleted, that release is never used again, ") +
                            "and ${d.kind.label} looks for another. For one download on its own, use the ${d.kind.label} page.") { run { movies.arrRemove(d, blocklist = true) } })
                    add(PopupOption("Remove download", destructive = true,
                        confirmTitle = if (d.count > 1) "Remove all ${d.count} downloads of it?" else null,
                        confirm = (if (d.count > 1) "All ${d.count} downloads of it are taken off and their files deleted." else "This download is taken off and its files deleted.") +
                            " What's already in your library stays.") { run { movies.arrRemove(d, blocklist = false) } })
                }
            }
            // (Its admin may remove any request; a user only their own while it waits for approval: Seerr says no otherwise.)
            if (a != null && a.state != Status.Available && (admin || a.state == Status.Pending))
                add(PopupOption("Cancel request", destructive = true, confirm = "The request is removed from Seerr. Anything already downloading or downloaded stays.") {
                    run { movies.requestAct(a, "cancel") }
                })
        }
        OptionsPopup(title = l.title, options = options, onClose = { menuFor = null },
            subtitle = listOfNotNull(l.word, a?.let { if (it.uhd) "4K" else "1080p" }, a?.by?.let { "asked for by $it" }, "not requested through Seerr".takeIf { a == null && seerrOn }).joinToString("  ·  "),
            description = d?.problem)
    }
    ChooseHost(movies, choose) { choose = null }
}

/** (Its own piece: the release list a line's "Choose a release" opens.) */
@Composable
private fun ChooseHost(movies: MediaViewModel, of: Triple<ArrService.Kind, Int, String>?, onClose: () -> Unit) {
    of?.let { (kind, id, title) -> io.github.petebutty.viewarr.ui.media.ArrChoose(movies, kind, id, title, onClose = onClose) }
}

/** One line. */
@Composable
private fun RequestLine(l: RequestsPage.Line, modifier: Modifier, onClick: () -> Unit) {
    val a = l.asked
    val d = l.down
    FocusCard(onClick = onClick, modifier = modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(12.dp), containerColor = AppColors.Panel) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 31.dp, height = 46.dp).clip(RoundedCornerShape(5.dp)).background(AppColors.PanelAlt)) {
                l.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(l.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    l.year?.let { Text(it.toString(), fontSize = 12.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 8.dp)) }
                    if (l.type == MediaType.Show) Text(if (d != null && d.count > 1) "Show  ·  ${d.count} downloads" else "Show", fontSize = 11.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(7.dp).background(l.colour, CircleShape))
                    Text(l.word, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = l.colour, maxLines = 1)
                    when (l.stage) {
                        RequestsPage.Stage.Downloading -> {
                            l.percent?.let { p ->
                                Box(Modifier.width(120.dp).height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))) {
                                    Box(Modifier.fillMaxWidth(p / 100f).fillMaxHeight().background(l.colour))
                                }
                            }
                            Text(listOfNotNull(l.percent?.let { "$it%" }, l.left).joinToString("  ·  "), fontSize = 12.sp, color = AppColors.TextPrimary, maxLines = 1)
                        }
                        // (Why it's stuck, in Radarr's / Sonarr's own words: all of it is in the line's menu.)
                        RequestsPage.Stage.Problem -> d?.problem?.let { Text(it, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                        RequestsPage.Stage.Waiting -> a?.let { RequestsPage.outOn(it) }?.let { Text(it, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1) }
                        else -> {}
                    }
                }
            }
            Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(a?.let { if (it.uhd) "4K" else "1080p" } ?: d!!.kind.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp))
                Text(if (a == null) "not requested" else listOfNotNull(a.by, RequestsPage.ago(a.at)).joinToString("  ·  "), fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1)
            }
        }
    }
}
