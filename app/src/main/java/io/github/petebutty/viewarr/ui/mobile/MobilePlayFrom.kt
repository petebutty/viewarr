package io.github.petebutty.viewarr.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.petebutty.viewarr.data.media.EpisodeInfo
import io.github.petebutty.viewarr.data.media.PROVIDER
import io.github.petebutty.viewarr.data.media.StreamOption
import io.github.petebutty.viewarr.ui.media.DetailUi
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.media.PlayOrder
import io.github.petebutty.viewarr.ui.media.StreamLabel
import io.github.petebutty.viewarr.ui.media.episodeWatched
import io.github.petebutty.viewarr.ui.theme.AppColors

/** One choice in the sheet: what it is, a note on the right, and what a tap does. */
internal class PlayRow(val label: String, val note: String?, val dim: Boolean = false, val onTap: () -> Unit)

/**
 * Long press on Play (2026-11-27, as holding OK on the TV): every place this film can play from, in your Play order,
 * the best for this device marked: your servers' versions (4K · Dolby Vision · Atmos…), IPTV and your addons' streams.
 */
@Composable
internal fun PlayFromSheet(ui: DetailUi, vm: MediaViewModel, onClose: () -> Unit) {
    val ranked by produceState<List<MediaViewModel.RankedCopy>?>(null, ui.copies) { value = vm.rankedCopies(ui.copies.orEmpty()) }
    val streams by produceState<List<StreamOption>?>(if (ui.hasAddons) null else emptyList(), ui.detail.item.key) { value = vm.addonOptions() }
    val rows = buildList {
        val (iptv, servers) = ranked.orEmpty().partition { it.copy.source == PROVIDER || it.copy.source == "Recording" }
        fun copies(list: List<MediaViewModel.RankedCopy>) = list.forEach { r ->
            add(PlayRow((if (r.best) "★ " else "") + vm.copyLabel(r.copy), if (r.best) "Best for this device" else r.note, r.note != null && !r.best) { onClose(); vm.playCopy(r.copy) })
        }
        PlayOrder.ordered().forEach { src ->
            when (src) {
                PlayOrder.Source.Iptv -> copies(iptv)
                PlayOrder.Source.Addons -> streams?.take(25)?.forEach { s -> add(PlayRow(StreamLabel.summary(s), listOfNotNull(StreamLabel.from(s), s.file).joinToString(" · ")) { onClose(); vm.playStream(s) }) }
                else -> copies(servers.filter { it.place == src })
            }
        }
    }
    val waiting = when {
        ranked == null -> "Checking your copies…"
        ui.hasAddons && streams == null -> "Searching your addons…"
        rows.isEmpty() -> "Nowhere to play this from."
        else -> null
    }
    Sheet("Play from", rows, waiting, onClose)
}

/**
 * Long press on a show's Play or an episode (as holding OK on the TV): that episode's sources, on Plex, your other
 * server, IPTV and your addons, and watched or not.
 */
@Composable
internal fun EpisodeFromSheet(ui: DetailUi, vm: MediaViewModel, ep: EpisodeInfo, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val k = ep.season to ep.number
    val streams by produceState<List<StreamOption>?>(if (ui.hasAddons) null else emptyList(), ui.detail.item.key, ep.season, ep.number) { value = vm.addonOptions(ep.season, ep.number) }
    val seen = ui.episodeWatched(k, vm.localWatch.episodesOf(ui.detail.item))
    val rows = buildList {
        ui.plexEpisodes[k]?.let { p -> add(PlayRow(if (p.viewOffsetMs > 0 && !p.watched) "Resume on Plex" else "Play on Plex", null) { onClose(); vm.playPlexEpisode(ep.season, ep.number) }) }
        ui.serverEpisodes[k]?.let { se ->
            val name = ui.copies?.firstOrNull { it.source == "Jellyfin" || it.source == "Emby" }?.source ?: "server"
            add(PlayRow(if (se.viewOffsetMs > 0 && !se.watched) "Resume on $name" else "Play on $name", null) { onClose(); vm.playServerEpisode(ep.season, ep.number) })
        }
        if (k in ui.providerEpisodes) add(PlayRow("Play from IPTV", null) { onClose(); vm.playProviderEpisode(ep.season, ep.number) })
        streams?.take(25)?.forEach { s -> add(PlayRow(StreamLabel.summary(s), listOfNotNull(StreamLabel.from(s), s.file).joinToString(" · ")) { onClose(); vm.playStream(s) }) }
        add(PlayRow(if (seen) "Mark as not watched" else "Mark as watched", null) { onClose(); vm.markEpisode(ep.season, ep.number, !seen) })
        // Download it (on one of your servers): MobileDownloads.kt.
        addAll(episodeDownloadRows(context, ui, vm, ep.season, ep.number, onClose))
    }
    val waiting = if (ui.hasAddons && streams == null) "Searching your addons…" else null
    Sheet("S${ep.season} · E${ep.number}  ${ep.name}", rows, waiting, onClose)
}

/** The sheet from the bottom of the screen: a title, the choices (scrolling when there are many), and a waiting line. */
@Composable
internal fun Sheet(title: String, rows: List<PlayRow>, waiting: String?, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().clickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF1E1E1E))
                    .clickable(enabled = false) {}.navigationBarsPadding().padding(top = 12.dp, bottom = 20.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(MobileColors.Line))
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp))
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    rows.forEach { r ->
                        Row(Modifier.fillMaxWidth().clickable(onClick = r.onTap).padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.label, color = if (r.dim) AppColors.TextSecondary else Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            r.note?.let { Text(it, color = AppColors.TextSecondary, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 12.dp)) }
                        }
                    }
                    waiting?.let { Text(it, color = AppColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)) }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** Long press on a Continue watching card (Home): take it off the row everywhere, or drop the show. */
@Composable
internal fun ContinueSheet(item: io.github.petebutty.viewarr.data.media.MediaItem, vm: MediaViewModel, onClose: () -> Unit) {
    val rows = buildList {
        add(PlayRow("Remove from Continue watching", null) { onClose(); vm.removeFromContinue(item) })
        if (vm.canDrop(item)) add(PlayRow("Drop show", null) { onClose(); vm.dropShow(item) })
    }
    Sheet(item.title, rows, null, onClose)
}
