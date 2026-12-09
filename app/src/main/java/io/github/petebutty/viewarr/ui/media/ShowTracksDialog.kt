package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.petebutty.viewarr.data.media.ShowTracks
import io.github.petebutty.viewarr.data.media.TitleTracks
import io.github.petebutty.viewarr.data.media.TrackPref
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame

/**
 * A show's Audio & subtitles, kept for every episode (ShowTracks): each audio language and each subtitle language and
 * kind the next episode's file has. [tracks] null: still reading it.
 */
@Composable
internal fun ShowTracksDialog(show: String, tracks: TitleTracks?, pref: TrackPref?, onPick: (TrackPref) -> Unit, onDone: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(tracks == null) { awaitFrame(); runCatching { first.requestFocus() } }
    val p = pref ?: TrackPref()
    PopupPanel(onClose = onDone, width = Tokens.PopupWide) {
        PopupTitle("Audio & subtitles", "For every episode of $show. Each episode's file is matched by language and kind, so a release that orders its tracks differently still gets the same choice.")
        if (tracks == null) {
            Text("Reading the next episode's tracks…", fontSize = 15.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(12.dp))
            MenuItem(text = "Done", selected = false, onClick = onDone, modifier = Modifier.focusRequester(first))
            return@PopupPanel
        }
        val (audio, subs0) = ShowTracks.choices(tracks)
        // (Nothing read from your server, e.g. a show only on addons: the usual English choices.)
        val subs = subs0.ifEmpty { listOf("eng|forced", "eng|full", "eng|sdh") }
        @Composable fun row(text: String, on: Boolean, focus: Boolean = false, go: () -> Unit) =
            MenuItem(text = (if (on) "✓  " else "     ") + text, selected = false, onClick = go, modifier = if (focus) Modifier.focusRequester(first) else Modifier)
        if (audio.size > 1) {
            Heading("Audio")
            row("As the file says", p.audio == null, focus = true) { onPick(p.copy(audio = null)) }
            audio.forEach { l -> row(ShowTracks.name(l), p.audio == l) { onPick(p.copy(audio = l)) } }
        }
        Heading("Subtitles")
        row(ShowTracks.subsLabel(null), p.subs == null, focus = audio.size <= 1) { onPick(p.copy(subs = null)) }
        row(ShowTracks.subsLabel(ShowTracks.OFF), p.subs == ShowTracks.OFF) { onPick(p.copy(subs = ShowTracks.OFF)) }
        subs.forEach { s -> row(ShowTracks.subsLabel(s), p.subs == s) { onPick(p.copy(subs = s)) } }
        MenuItem(text = "Done", selected = false, onClick = onDone, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(top = 8.dp, start = 12.dp, bottom = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}
