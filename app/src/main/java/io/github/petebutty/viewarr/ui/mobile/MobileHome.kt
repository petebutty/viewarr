package io.github.petebutty.viewarr.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.dvr.DvrState
import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.data.local.GuideProgram
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaRow
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.data.sports.SportFollow
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.dvr.DvrViewModel
import io.github.petebutty.viewarr.ui.guide.GuideViewModel
import io.github.petebutty.viewarr.ui.guide.channelLogo
import io.github.petebutty.viewarr.ui.media.Discover
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.player.RowSets
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Dates

/**
 * Previewarr Mobile's Home (2026-11-27, the first tab and where it opens): rows that each show only when there's
 * something in them: carry on watching, what's on your favourite channels, your teams' next games, recordings due
 * today and new ones, your streaming services, and what's newly added to your library.
 */
@Composable
internal fun MobileHomePage(session: Session?, modifier: Modifier) {
    val films: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    LaunchedEffect(Unit) { films.load(MediaType.Movie); shows.load(MediaType.Show) }
    // Long press on a Continue watching card: Remove from Continue watching (and Drop show), as holding OK on the TV.
    var held by remember { mutableStateOf<Pair<MediaItem, MediaType>?>(null) }
    held?.let { (item, type) -> ContinueSheet(item, if (type == MediaType.Show) shows else films) { held = null } }
    val context = androidx.compose.ui.platform.LocalContext.current
    listOf(films, shows).forEach { vm ->
        val note by vm.notice.collectAsStateWithLifecycle()
        LaunchedEffect(note) { note?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearNotice() } }
    }
    val filmRows by films.rows.collectAsStateWithLifecycle()
    val showRows by shows.rows.collectAsStateWithLifecycle()
    val discover by Discover.rows.collectAsStateWithLifecycle()
    fun deck(rows: List<MediaRow>) = rows.filter { it.group == "deck" || it.title.startsWith("Continue watching") }.flatMap { it.items }
    fun recent(rows: List<MediaRow>) = rows.firstOrNull { it.group?.startsWith("recent:") == true || it.title.startsWith("Recently added") }?.items.orEmpty()
    val carryOn = (deck(filmRows.rows).map { it to MediaType.Movie } + deck(showRows.rows).map { it to MediaType.Show }).distinctBy { it.first.key }.take(20)
    val services = remember(discover) {
        (discover[MediaType.Movie].orEmpty() + discover[MediaType.Show].orEmpty()).mapNotNull { RowSets.name(it) }.distinct()
    }
    // Libraries pinned to Home (MobileLibraries.kt): a row each, newest first, See all for the library.
    val pins = remember(MobilePins.version) { MobilePins.pins(context) }
    val downloads = rememberDownloads()
    val filmLibs = if (pins.any { it.type == MediaType.Movie }) rememberLibraries(films, MediaType.Movie) else emptyList()
    val showLibs = if (pins.any { it.type == MediaType.Show }) rememberLibraries(shows, MediaType.Show) else emptyList()
    BoxWithConstraints(modifier.background(MobileColors.Background)) {
        val tile = posterWidth(maxWidth, maxHeight)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            item(key = "top") { BrandBar("Home") { TopBarIcon(AppIcons.Download, "Downloads") { openDownloads() }; TopBarIcon(AppIcons.Person, "Settings") { MobileSettingsNav.open = true } } }
            if (carryOn.isNotEmpty()) item(key = "carry") {
                Section("Continue watching") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(carryOn, key = { it.first.key }) { (item, type) ->
                            PosterTile(item, tile, onLongPress = { held = item to type }) { openTitle(if (type == MediaType.Show) shows else films, item, type) }
                        }
                    }
                }
            }
            pins.forEach { pin ->
                item(key = "pin-" + pin.type.name + pin.key) {
                    val vm = if (pin.type == MediaType.Show) shows else films
                    val libs = if (pin.type == MediaType.Show) showLibs else filmLibs
                    PinnedRow(pin, vm, libs, tile)
                }
            }
            if (downloads.isNotEmpty()) item(key = "downloads") {
                Section("Downloads", seeAll = { openDownloads() }) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(downloads.sortedByDescending { it.addedAt }.take(20), key = { it.id }) { d ->
                            PosterTile(MediaItem(key = "dl:" + d.id, type = d.type, title = d.title, poster = d.poster, subtitle = d.line, origin = "Downloaded",
                                progress = if (d.state == io.github.petebutty.viewarr.data.downloads.DlState.Done) null else d.fraction), tile) { openDownloads() }
                        }
                    }
                }
            }
            if (io.github.petebutty.viewarr.data.profiles.Access.liveTv) item(key = "fav") { FavouritesOnNow(session) }
            item(key = "teams") { TeamsRow() }
            if (io.github.petebutty.viewarr.data.profiles.Access.liveTv) item(key = "recs") { RecordingsRow() }
            if (services.isNotEmpty()) item(key = "services") {
                Section("Streaming") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(services, key = { it }) { s ->
                            Box(Modifier.width(150.dp).aspectRatio(156f / 88f).clip(RoundedCornerShape(14.dp)).background(AppColors.Panel)
                                .clickable { MobileServicesNav.open = s; MobileServicesNav.fromHome = true; Mobile.tab = "services" }, contentAlignment = Alignment.Center) {
                                io.github.petebutty.viewarr.ui.launcher.LauncherBrands.TileFace(s, films) {
                                    Text(s, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
                                }
                            }
                        }
                    }
                }
            }
            listOf(recent(filmRows.rows) to (MediaType.Movie to "Recently added films"), recent(showRows.rows) to (MediaType.Show to "Recently added shows")).forEach { (list, kind) ->
                if (list.isNotEmpty()) item(key = "recent-" + kind.first.name) {
                    Section(kind.second) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(list.take(20), key = { it.key }) { item -> PosterTile(item, tile) { openTitle(if (kind.first == MediaType.Show) shows else films, item, kind.first) } }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A library pinned to Home: its newest titles (All my films / shows: the newest across every library), and See all
 * for the library's page. Nothing shows until it has titles.
 */
@Composable
private fun PinnedRow(pin: MobilePins.Pin, vm: MediaViewModel, libs: List<io.github.petebutty.viewarr.data.media.MediaLibrary>, tile: androidx.compose.ui.unit.Dp) {
    val lib = libs.firstOrNull { it.key == pin.key }
    val items by produceState<List<MediaItem>?>(null, pin.key, lib, libs.size) {
        value = if (pin.key == ALL_LIBRARIES) {
            if (libs.isEmpty()) null else io.github.petebutty.viewarr.ui.launcher.MergedList("pin-" + pin.type.name, libs.map { it to pin.type }, vm).let { m ->
                m.reorder(io.github.petebutty.viewarr.ui.launcher.MergedOrder.Added); m.more(20); m.items.toList().take(20)
            }
        } else lib?.let { pinnedRow(vm, it, pin.type) }
    }
    val list = items.orEmpty()
    if (list.isEmpty()) return
    Section(lib?.title ?: pin.title, seeAll = {
        Mobile.tab = if (pin.type == MediaType.Show) "shows" else "films"
        if (pin.key == ALL_LIBRARIES) MobileLibraryNav.merged = pin.type else lib?.let { vm.openLibrary(it, pin.type) }
    }) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.key }) { item -> PosterTile(item, tile) { openTitle(vm, item, pin.type) } }
        }
    }
}

/** A row's heading (and "See all" when there's somewhere to see it), then the row. */
@Composable
private fun Section(title: String, seeAll: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            seeAll?.let { Text("See all", color = AppColors.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = it).padding(horizontal = 10.dp, vertical = 6.dp)) }
        }
        content()
    }
}

/** What's on your favourite channels now: a card each (logo, name, the programme and how far in). Tap: its page. */
@Composable
private fun FavouritesOnNow(session: Session?) {
    val guide: GuideViewModel = hiltViewModel()
    val now by guide.now.collectAsStateWithLifecycle()
    val favs by produceState<List<Pair<ChannelListItem, List<GuideProgram>>>?>(null) {
        value = runCatching { guide.favouriteChannels().take(15).map { ch -> ch to runCatching { guide.programsFor(ch, 6 * 3_600_000L) }.getOrDefault(emptyList()) } }.getOrDefault(emptyList())
    }
    val list = favs ?: return
    if (list.isEmpty()) return
    val serverUrl = session?.serverUrl.orEmpty()
    Section("On now", seeAll = { Mobile.tab = "live" }) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.first.uuid }) { (ch, progs) ->
                val on = GuideViewModel.programAt(progs, now)
                Column(Modifier.width(220.dp).clip(RoundedCornerShape(16.dp)).background(MobileColors.Card).clickable { MobileNav.open(ch, watch = false) }.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 52.dp, height = 32.dp), contentAlignment = Alignment.Center) {
                            channelLogo(serverUrl, ch)?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        }
                        Text(ch.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
                    }
                    Text(on?.title ?: "No listing", color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    if (on != null && on.endTime > on.startTime) {
                        val f = ((now - on.startTime).toFloat() / (on.endTime - on.startTime)).coerceIn(0f, 1f)
                        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MobileColors.Track)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(AppColors.Accent))
                        }
                    }
                    GuideViewModel.programAt(progs, (on?.endTime ?: now) + 1)?.takeIf { it != on }?.let {
                        Text("Next: ${it.title}", color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

/** Your teams' next games, a compact card each; See all: the Sports page. */
@Composable
private fun TeamsRow() {
    val vm: MobileSportsViewModel = hiltViewModel()
    val follows by vm.repo.follows.collectAsState(initial = emptyList())
    val teams = follows.filter { it.kind == SportFollow.Kind.Team }.sortedBy { !it.pinned }
    if (teams.isEmpty()) return
    Section("My teams", seeAll = { MobileSportsNav.open = true }) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(teams, key = { it.shortcutId }) { f -> NextFixtureCard(vm.repo, f) { MobileSportsNav.open = true } }
        }
    }
}

/** Recordings due today (and recording now), then ones made in the last two days. Tap: Recordings. */
@Composable
private fun RecordingsRow() {
    val vm: DvrViewModel = hiltViewModel()
    val recs by vm.recordings.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle(initialValue = emptyMap())
    val now = System.currentTimeMillis()
    val endOfDay = java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val coming = recs.filter { (it.state == DvrState.Recording || it.state == DvrState.Scheduled) && it.start < endOfDay }.sortedBy { it.start }
    val fresh = recs.filter { it.state == DvrState.Recorded && it.end > now - 2 * 86_400_000L }.sortedByDescending { it.start }
    val list = (coming + fresh).take(12)
    if (list.isEmpty()) return
    Section("Recordings", seeAll = { Mobile.tab = "recordings" }) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { r ->
                val label = when (r.state) {
                    DvrState.Recording -> "● Recording now"
                    DvrState.Scheduled -> "Today " + java.time.Instant.ofEpochMilli(r.start).atZone(java.time.ZoneId.systemDefault()).format(Dates.time)
                    else -> "New · " + Dates.dayTime(r.start)
                }
                Column(Modifier.width(210.dp).clip(RoundedCornerShape(16.dp)).background(MobileColors.Card).clickable {
                    if (r.state == DvrState.Recorded) MobileRecordingsPending.id = r.id
                    Mobile.tab = "recordings"
                }.padding(12.dp)) {
                    Text(label, color = if (r.state == DvrState.Recording) AppColors.Accent else AppColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(r.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    channels[r.channelId]?.name?.let { Text(it, color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}
