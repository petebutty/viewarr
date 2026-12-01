package io.github.petebutty.viewarr.ui.mobile

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.downloads.DlState
import io.github.petebutty.viewarr.data.downloads.Download
import io.github.petebutty.viewarr.data.downloads.Downloads
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.media.PlayerArt
import io.github.petebutty.viewarr.data.media.VodStream
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.media.DetailUi
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.media.VodSource
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/*
 * Previewarr Mobile's downloads (2026-11-29, data/downloads/Downloads.kt): the Download button on a film's page and in
 * an episode's sheet, and the Downloads page (Home's Downloads row, See all): each download with how far it's got,
 * a tap to watch it (with no connection), a long press to pause, carry on or delete, and the downloads' settings.
 */

private fun gb(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(b / 1e9) else "%d MB".format(b / 1_000_000)

/** Whether this title is on one of your servers (only those can be downloaded for now: not IPTV or addons). */
internal fun canDownload(ui: DetailUi) = ui.copies.orEmpty().any { (it.source == "Plex" || it.source == "Jellyfin" || it.source == "Emby") && it.ref != null }

/**
 * A film's Download button: a tap downloads in the chosen quality (Settings on the Downloads page: smaller copy to
 * start); a long press asks which. Once it's there it says how far it's got, and opens Downloads.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun DownloadPill(ui: DetailUi, vm: MediaViewModel) {
    val context = LocalContext.current
    val all by Downloads.all.collectAsStateWithLifecycle()
    val mine = all.firstOrNull { it.itemKey == ui.detail.item.key && it.watch?.season == null }
    var asking by remember { mutableStateOf(false) }
    val say: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    if (asking) QualitySheet(ui, null) { original -> asking = false; if (original != null) vm.download(context, null, null, original, say) }
    val label = when (mine?.state) {
        null -> "Download"
        DlState.Done -> "Downloaded"
        DlState.Running -> "Downloading " + (if (mine.total > 0) "${(mine.fraction * 100).toInt()}%" else "…")
        DlState.WaitingWifi -> "Waiting for Wi-Fi"
        DlState.Paused -> "Download paused"
        DlState.Failed -> "Download failed"
        DlState.Queued -> "Download waiting"
    }
    Row(
        Modifier.clip(RoundedCornerShape(22.dp)).border(1.dp, MobileColors.Line, RoundedCornerShape(22.dp))
            .combinedClickable(onLongClick = { if (mine == null) asking = true else openDownloads() }) {
                if (mine == null) vm.download(context, null, null, Downloads.originalByDefault(context), say) else openDownloads()
            }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (mine?.state == DlState.Done) AppIcons.DownloadDone else AppIcons.Download, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Downloads, from anywhere (a title's page closes first). */
internal fun openDownloads() { MobileTitle.type = null; Mobile.tab = "downloads" }

/**
 * Which quality: a smaller copy (about 1.3 GB an hour, the size worked out from the length) or the original file (its
 * size from the server, when it says). [onPick]: true the original, false the smaller copy, null cancelled.
 */
@Composable
internal fun QualitySheet(ui: DetailUi, episodeMinutes: Int?, onPick: (Boolean?) -> Unit) {
    val minutes = episodeMinutes ?: ui.detail.runtimeMin
    val small = minutes?.takeIf { it > 0 }?.let { "about " + gb(it * 60L * (2_835 + 128) * 125) }
    val version = ui.copies.orEmpty().firstOrNull { it.source == "Plex" || it.source == "Jellyfin" || it.source == "Emby" }?.version
    val orig = listOfNotNull(version?.height?.let { if (it >= 2000) "4K" else "${it}p" }, version?.sizeBytes?.takeIf { episodeMinutes == null && it > 0 }?.let(::gb)).joinToString(" · ").ifEmpty { null }
    Sheet("Download", listOf(
        PlayRow("Smaller copy (720p)", small) { onPick(false) },
        PlayRow("Original file", orig) { onPick(true) },
    ), "The smaller copy is made by your server as it downloads. Downloads go on Wi-Fi only unless that's switched off on the Downloads page.") { onPick(null) }
}

/** An episode's sheet rows to download it (only when it's on one of your servers). */
internal fun episodeDownloadRows(context: android.content.Context, ui: DetailUi, vm: MediaViewModel, season: Int, episode: Int, onClose: () -> Unit): List<PlayRow> {
    val k = season to episode
    if (k !in ui.plexEpisodes && k !in ui.serverEpisodes) return emptyList()
    val have = Downloads.find(ui.detail.item.key, season, episode)
    if (have != null) return listOf(PlayRow(if (have.state == DlState.Done) "Downloaded: open Downloads" else "Downloading: open Downloads", null) { onClose(); openDownloads() })
    val say: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    return listOf(
        PlayRow("Download (smaller copy)", "about " + gb(45L * 60 * (2_835 + 128) * 125) + " an episode") { onClose(); vm.download(context, season, episode, false, say) },
        PlayRow("Download the original file", null) { onClose(); vm.download(context, season, episode, true, say) },
    )
}

/** Home's Downloads row (when there's something downloaded or downloading): see MobileHome. */
@Composable
internal fun rememberDownloads(): List<Download> {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Downloads.init(context); Downloads.wake(context) }
    val all by Downloads.all.collectAsStateWithLifecycle()
    return all
}

/** The Downloads page: each download, the space they take, and the settings. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MobileDownloadsPage(modifier: Modifier) {
    val context = LocalContext.current
    val all = rememberDownloads()
    // Reports where you stopped, to the servers (films' view model: it knows how).
    val vm: MediaViewModel = hiltViewModel(key = "media-Movie")
    var held by remember { mutableStateOf<Download?>(null) }
    // Watched offline: told to the server now there may be a connection.
    LaunchedEffect(all.count { it.unreported }) {
        all.filter { it.unreported && it.watch != null }.forEach { d ->
            if (online(context)) {
                vm.reportProgress(VodStream(url = "", title = d.title, watch = d.watch), "stopped", d.positionMs, d.durationMs)
                Downloads.markReported(d.id)
            }
        }
    }
    // Played in the films' player, with where you stop kept (and told to the server).
    val flow = remember { MutableStateFlow<VodStream?>(null) }
    val art = remember { MutableStateFlow<PlayerArt?>(null) }
    var playingId by remember { mutableStateOf<String?>(null) }
    val source = remember {
        VodSource(flow, art, onClose = { flow.value = null }, onProgress = { s, state, pos, dur ->
            val id = playingId ?: return@VodSource
            if (state == "stopped" || state == "paused") {
                val up = online(context)
                if (up) vm.reportProgress(s, state, pos, dur)
                Downloads.watched(context, id, pos, dur, reported = up)
            }
        })
    }
    fun play(d: Download) {
        val f = File(d.file)
        if (!f.exists()) { Toast.makeText(context, "The file has gone: delete it and download it again.", Toast.LENGTH_LONG).show(); return }
        playingId = d.id
        art.value = PlayerArt(backdrop = d.poster, logo = null)
        flow.value = VodStream(url = android.net.Uri.fromFile(f).toString(), title = d.title + (d.line?.let { "  ·  $it" } ?: ""),
            resumeMs = d.positionMs.takeIf { d.durationMs <= 0 || it < d.durationMs * 0.95 } ?: 0, watch = d.watch, from = "Downloaded")
        VodHost.show(source)
    }
    held?.let { d ->
        Sheet(d.title, buildList {
            if (d.state == DlState.Done) add(PlayRow("Play", null) { held = null; play(d) })
            if (d.state == DlState.Running || d.state == DlState.Queued || d.state == DlState.WaitingWifi) add(PlayRow("Pause", null) { held = null; Downloads.pause(context, d.id) })
            if (d.state == DlState.Paused || d.state == DlState.Failed) add(PlayRow("Carry on downloading", null) { held = null; Downloads.resume(context, d.id) })
            add(PlayRow("Delete", null) { held = null; Downloads.delete(context, d.id) })
        }, null) { held = null }
    }
    Column(modifier) {
        // (Its settings live in Settings → Downloads: the gear goes straight there.)
        BrandBar("Downloads", onBack = { Mobile.tab = "home" }) { TopBarIcon(AppIcons.Settings, "Download settings") { openDownloadSettings() } }
        LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
            item(key = "space") {
                val free = runCatching { Downloads.folder(context).usableSpace }.getOrDefault(0L)
                Text("${gb(Downloads.usedBytes())} used  ·  ${gb(free)} free on this device", color = AppColors.TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (all.isEmpty()) item(key = "none") {
                Text("Nothing downloaded yet. On a film's page, tap Download (hold it to choose the quality); on an episode, hold it. Wi-Fi only and the quality are in Settings → Downloads.",
                    color = AppColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
            }
            items(all.sortedByDescending { it.addedAt }, key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { held = d }) { if (d.state == DlState.Done) play(d) else held = d }
                    .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(MobileColors.Card)) {
                        d.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(d.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(d.line, if (d.original) "Original" else "Smaller copy").joinToString("  ·  "), color = AppColors.TextSecondary, fontSize = 13.sp, maxLines = 1)
                        val status = when (d.state) {
                            DlState.Done -> gb(d.total) + (if (d.positionMs > 0 && d.durationMs > 0) "  ·  ${(d.positionMs * 100 / d.durationMs)}% watched" else "")
                            DlState.Running -> if (d.total > 0) "${gb(d.done)} of ${gb(d.total)}" else "${gb(d.done)}…"
                            DlState.WaitingWifi -> "Waiting for Wi-Fi"
                            DlState.Queued -> "Waiting"
                            DlState.Paused -> "Paused at ${gb(d.done)}"
                            DlState.Failed -> d.error ?: "Couldn't download"
                        }
                        Text(status, color = if (d.state == DlState.Failed) Color(0xFFE57373) else AppColors.TextSecondary, fontSize = 13.sp, maxLines = 2)
                        if (d.state == DlState.Running) {
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MobileColors.Track)) {
                                Box(Modifier.fillMaxWidth(d.fraction).fillMaxHeight().background(AppColors.Accent))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun online(c: android.content.Context): Boolean = runCatching {
    val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
    cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}.getOrDefault(false)

/** Settings → Downloads' page id. */
internal const val DOWNLOAD_SETTINGS = "m:downloads"

/** Settings → Downloads, from the Downloads page's gear. */
internal fun openDownloadSettings() { MobileSettingsNav.open = true; MobileSettingsNav.page = DOWNLOAD_SETTINGS }

/** Settings → Downloads: Wi-Fi only, the quality a tap fetches, and deleting what's been watched. */
@Composable
internal fun MobileDownloadSettings(onBack: () -> Unit) {
    val context = LocalContext.current
    var wifiOnly by remember { mutableStateOf(Downloads.wifiOnly(context)) }
    var original by remember { mutableStateOf(Downloads.originalByDefault(context)) }
    var deleteWatched by remember { mutableStateOf(Downloads.deleteWatched(context)) }
    PhonePage("Downloads", onBack) {
        item { PhoneSwitch("Wi-Fi only", "Downloads wait for Wi-Fi rather than using mobile data.", wifiOnly) { wifiOnly = it; Downloads.setWifiOnly(context, it) } }
        item { PhoneSwitch("Original file by default", "A tap on Download fetches the original file, not the smaller copy (hold Download to choose each time).", original) { original = it; Downloads.setOriginalByDefault(context, it) } }
        item { PhoneSwitch("Delete once watched", "A download goes once you've watched it to the end.", deleteWatched) { deleteWatched = it; Downloads.setDeleteWatched(context, it) } }
    }
}
