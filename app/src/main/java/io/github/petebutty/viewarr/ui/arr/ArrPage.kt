package io.github.petebutty.viewarr.ui.arr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.launcher.PageHead
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Radarr's and Sonarr's own pages in Previewarr (2026-12-15), for whoever runs the server: what each has as a list to
 * go through and manage, as their web pages do, by remote. One page for both: the sections down the left (the
 * library, what's downloading, what it says of itself), the section's lines on the right, OK on a line for what can
 * be done to it. Opened from their home screen tiles, which show once each is connected (Settings → Sign-ins).
 */
internal object ArrPage {
    var open by mutableStateOf<Kind?>(null)
        private set
    /** The section last on show, kept while the app runs. */
    var section by mutableStateOf(Section.Library)
    fun show(kind: Kind) {
        // (A fresh start each time: what was looked for in one isn't carried into the other.)
        ArrLibraryView.find = ""; ArrLibraryView.show = ArrLibraryView.Show.All; ArrLibraryView.sort = ArrLibraryView.Sort.entries.first()
        ArrLibraryView.forgetPlace()
        section = Section.Library; open = kind
    }
    fun close() { open = null }

    enum class Section(val label: String) {
        Library("Library"), Add("Add new"), Downloads("Downloads"), Missing("Missing"), Upgrades("Better copy wanted"), Calendar("Coming up"), History("History"),
        Blocked("Blocked releases"), System("System")
    }

    /** "today", "tomorrow", "yesterday", else "14 Dec" (with the year when it isn't this one). */
    fun day(at: Long?): String? {
        at ?: return null
        val zone = java.time.ZoneId.systemDefault()
        val d = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = java.time.LocalDate.now(zone)
        return when (d) {
            today -> "today"; today.plusDays(1) -> "tomorrow"; today.minusDays(1) -> "yesterday"
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMM" else "d MMM yyyy", java.util.Locale.UK))
        }
    }

    /** Runs [what], shows what it says, then [after] (reading a list again). */
    fun tell(scope: kotlinx.coroutines.CoroutineScope, context: android.content.Context, after: suspend () -> Unit = {}, what: suspend () -> String) {
        scope.launch { android.widget.Toast.makeText(context, what(), android.widget.Toast.LENGTH_LONG).show(); after() }
    }

    fun gb(bytes: Long): String? = if (bytes <= 0) null else if (bytes >= 1_099_511_627_776L) String.format(java.util.Locale.UK, "%.1f TB", bytes / 1_099_511_627_776.0)
        else String.format(java.util.Locale.UK, "%.1f GB", bytes / 1_073_741_824.0)
    fun films(kind: Kind, n: Int) = String.format(java.util.Locale.UK, "%,d", n) + if (kind == Kind.Radarr) (if (n == 1) " film" else " films") else (if (n == 1) " show" else " shows")
}

@Composable
internal fun ArrPageScreen(kind: Kind) {
    val vm: ArrViewModel = hiltViewModel(key = "arr")
    val movies: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    val side = remember(kind) { vm.side(kind) }
    val library by side.library.collectAsStateWithLifecycle()
    val downloads by side.downloads.collectAsStateWithLifecycle()
    val system by side.system.collectAsStateWithLifecycle()
    val missing by side.missing.collectAsStateWithLifecycle()
    val upgrades by side.upgrades.collectAsStateWithLifecycle()
    val calendar by side.calendar.collectAsStateWithLifecycle()
    val history by side.history.collectAsStateWithLifecycle()
    val blocked by side.blocked.collectAsStateWithLifecycle()
    val failed by side.failed.collectAsStateWithLifecycle()
    val section = ArrPage.section
    // Each section read when it's opened; the downloads again every minute while they're on show.
    LaunchedEffect(kind, section) {
        when (section) {
            ArrPage.Section.Library -> vm.loadLibrary(kind)
            ArrPage.Section.Downloads -> while (true) { vm.loadDownloads(kind); delay(60_000) }
            ArrPage.Section.System -> vm.loadSystem(kind)
            ArrPage.Section.Add -> vm.loadLibrary(kind)
            ArrPage.Section.Missing -> vm.loadMissing(kind)
            ArrPage.Section.Upgrades -> vm.loadUpgrades(kind)
            ArrPage.Section.Calendar -> vm.loadCalendar(kind)
            ArrPage.Section.History -> vm.loadHistory(kind)
            ArrPage.Section.Blocked -> vm.loadBlocked(kind)
        }
    }
    // (The downloads' count beside their section, once, without opening it.)
    LaunchedEffect(kind) { if (side.downloads.value == null) vm.loadDownloads(kind); if (side.missing.value == null) vm.loadMissing(kind) }
    BackHandler { ArrPage.close() }
    // Covered while still open (a title's own page over it): coming back, the library goes back to where it was.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (ArrPage.open != null && ArrPage.section == ArrPage.Section.Library) ArrLibraryView.back = true } }
    val firstSection = remember { FocusRequester() }
    val firstLine = remember { FocusRequester() }
    // The highlight: on the first line once the library's there, else on the sections.
    var placed by remember(kind) { mutableStateOf(false) }
    // (Once, when the library first arrives with its section still showing: the highlight may be waiting on the section's card.)
    var lined by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(library != null, failed) {
        if (lined || (library == null && !failed)) return@LaunchedEffect
        lined = true
        delay(80)
        val line = !library.isNullOrEmpty() && ArrPage.section == ArrPage.Section.Library
        // (Back from a title's page: the library puts the highlight on the line it was on itself. ArrLibrary.)
        if (line && ArrLibraryView.back) { placed = true; return@LaunchedEffect }
        if (runCatching { (if (line) firstLine else firstSection).requestFocus() }.isSuccess) placed = true
    }
    // Nothing highlighted (the line under the highlight went: a download removed, a film no longer missing; or the
    // list emptied): after a moment the highlight goes to the section that's showing, so the remote always has a place.
    var has by remember { mutableStateOf(true) }
    LaunchedEffect(has) {
        if (has) return@LaunchedEffect
        delay(400)
        if (runCatching { firstSection.requestFocus() }.isSuccess) placed = true
    }
    Column(Modifier.fillMaxSize().onFocusChanged { has = it.hasFocus }) {
        ArrHead(kind, library, failed)
        Row(Modifier.fillMaxSize().padding(top = 18.dp)) {
            ArrSections(firstSection, placed) { s ->
                when (s) {
                    ArrPage.Section.Library -> library?.size?.let { String.format(java.util.Locale.UK, "%,d", it) }
                    ArrPage.Section.Downloads -> downloads?.size?.toString()
                    ArrPage.Section.System -> system?.health?.size?.takeIf { it > 0 }?.toString()
                    ArrPage.Section.Missing -> missing?.first?.toString()
                    ArrPage.Section.Upgrades -> upgrades?.first?.let { String.format(java.util.Locale.UK, "%,d", it) }
                    ArrPage.Section.Calendar -> calendar?.size?.toString()
                    ArrPage.Section.Blocked -> blocked?.first?.let { String.format(java.util.Locale.UK, "%,d", it) }
                    ArrPage.Section.Add, ArrPage.Section.History -> null
                }.orEmpty()
            }
            when (section) {
                ArrPage.Section.Library -> ArrLibrary(kind, vm, movies, shows, library, firstLine)
                ArrPage.Section.Downloads -> ArrDownloads(kind, vm, movies, downloads)
                ArrPage.Section.System -> ArrSystem(kind, vm, system)
                ArrPage.Section.Add -> ArrAdd(kind, vm, library)
                ArrPage.Section.Missing -> ArrWanted(kind, vm, movies, missing, upgrades = false)
                ArrPage.Section.Upgrades -> ArrWanted(kind, vm, movies, upgrades, upgrades = true)
                ArrPage.Section.Calendar -> ArrCalendar(kind, vm, movies, calendar)
                ArrPage.Section.History -> ArrHistory(kind, vm, history)
                ArrPage.Section.Blocked -> ArrBlocked(kind, vm, blocked)
            }
        }
    }
}

/** The page's name, and in a pill what it holds (or that it didn't answer). */
@Composable
private fun ArrHead(kind: Kind, library: List<ArrService.Item>?, failed: Boolean) {
    PageHead(false) {
        Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(kind.label, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, modifier = Modifier.weight(1f))
            val missing = library?.count { it.missing } ?: 0
            Text(
                when {
                    failed -> "${kind.label} didn't answer just now" + if (library != null) ": showing the last it gave" else ""
                    library == null -> "Loading…"
                    else -> listOfNotNull(ArrPage.films(kind, library.size), (if (kind == Kind.Radarr) "$missing missing" else "$missing with episodes missing").takeIf { missing > 0 }).joinToString("  ·  ")
                }, fontSize = 13.sp, color = AppColors.TextPrimary,
                modifier = Modifier.background(AppColors.Panel, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

/** The sections down the left: moving the highlight onto one shows it (nothing to press). [count]: the number beside each. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ArrSections(first: FocusRequester, placed: Boolean, count: (ArrPage.Section) -> String) {
    // Coming in from a list, the highlight lands on the section that's showing, whatever line it came from: only
    // moving up and down the sections themselves changes which one shows.
    val cards = remember { ArrPage.Section.entries.associateWith { FocusRequester() } }
    Column(Modifier.padding(start = 48.dp).width(230.dp).focusProperties { enter = { cards.getValue(ArrPage.section) } }.focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ArrPage.Section.entries.forEachIndexed { i, s ->
            val on = s == ArrPage.section
            FocusCard(onClick = { ArrPage.section = s },
                modifier = Modifier.fillMaxWidth().height(38.dp).focusRequester(cards.getValue(s)).then(if (on) Modifier.focusRequester(first) else Modifier)
                    .onFocusChanged { if (it.isFocused && placed && ArrPage.section != s) ArrPage.section = s },
                shape = RoundedCornerShape(12.dp), containerColor = AppColors.Panel) {
                Row(Modifier.fillMaxSize().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(end = 10.dp).width(4.dp).fillMaxHeight().background(if (on) AppColors.Accent else Color.Transparent))
                    Text(s.label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) AppColors.Accent else AppColors.TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(count(s), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) AppColors.Accent else AppColors.TextSecondary)
                }
            }
        }
    }
}

/**
 * One line, the same in every section: a picture, a name with what follows it, a coloured word with the facts after
 * it (or a bar when [percent] is given), and something on the right. OK and holding OK both open its menu.
 */
@Composable
internal fun ArrLine(
    picture: Any?, title: String, after: String?, word: String, colour: Color, facts: String?, right: String?, modifier: Modifier = Modifier,
    percent: Int? = null, plain: Boolean = false, onClick: () -> Unit,
) {
    FocusCard(onClick = onClick, onLongClick = onClick, modifier = modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(12.dp), containerColor = AppColors.Panel) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            // ([plain]: a line with no picture to it: a season, an episode, a blocked release.)
            if (!plain) Box(Modifier.size(width = 31.dp, height = 46.dp).clip(RoundedCornerShape(5.dp)).background(AppColors.PanelAlt)) {
                if (picture != null) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = if (plain) 4.dp else 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    after?.let { Text(it, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1, modifier = Modifier.padding(start = 8.dp)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { ArrLineFacts(word, colour, facts, percent) }
            }
            right?.let {
                Text(it, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1,
                    modifier = Modifier.padding(start = 10.dp).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun RowScope.ArrLineFacts(word: String, colour: Color, facts: String?, percent: Int?) {
    Box(Modifier.size(7.dp).background(colour, CircleShape))
    Text(word, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colour, maxLines = 1)
    percent?.let { p ->
        Box(Modifier.width(120.dp).height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))) {
            Box(Modifier.fillMaxWidth(p / 100f).fillMaxHeight().background(colour))
        }
    }
    facts?.let { Text(it, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
}
