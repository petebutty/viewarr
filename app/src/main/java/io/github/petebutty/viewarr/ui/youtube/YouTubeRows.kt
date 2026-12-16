package io.github.petebutty.viewarr.ui.youtube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import io.github.petebutty.viewarr.ui.player.OsdPoster
import io.github.petebutty.viewarr.ui.player.OsdRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The rows under a YouTube video's info bar (Down from the buttons): Recommended, and more from its channel. Found when
 * the video starts (Viewarr Tube's details and the channel's videos); OK on a card plays that video in its place.
 */
object YouTubeRows {
    var recommended: OsdRow? by mutableStateOf(null)
        private set
    var channel: OsdRow? by mutableStateOf(null)
        private set
    private var forVideo: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The rows for [videoId] (started now). Says nothing when the engine can't answer: the bar just has no rows. */
    fun load(c: Context, videoId: String) {
        if (forVideo == videoId) return
        forVideo = videoId
        recommended = null
        channel = null
        val app = c.applicationContext
        scope.launch {
            val details = runCatching { YouTubeEngine.details(app, videoId) }.getOrNull() ?: return@launch
            // (Its views, date and description for the info bar, before the slower channel look-up below.)
            withContext(Dispatchers.Main) { YouTubePlayer.about(videoId, details) }
            val suggested = details.suggestions.flatMap { it.items }.videosOnly(videoId).take(ROW_CARDS)
            val more = details.channelId?.let { id ->
                runCatching { YouTubeEngine.channel(app, id) }.getOrDefault(emptyList()).flatMap { it.items }.videosOnly(videoId).take(ROW_CARDS)
            }.orEmpty()
            val rec = suggested.takeIf { it.isNotEmpty() }?.let { OsdRow("Recommended", it.map { c -> poster(app, c) }) }
            val chan = more.takeIf { it.isNotEmpty() }?.let { OsdRow("More from ${details.author ?: "this channel"}", it.map { c -> poster(app, c) }) }
            // (Only if it's still the video playing: a card started another meanwhile.)
            if (forVideo == videoId) withContext(Dispatchers.Main) { recommended = rec; channel = chan }
        }
    }

    /** The video stopped: its rows go. */
    fun clear() {
        forVideo = null
        recommended = null
        channel = null
    }

    private fun List<YouTubeEngine.Card>.videosOnly(current: String): List<YouTubeEngine.Card> =
        filter { it.kind == "video" && it.videoId != null && it.videoId != current }.distinctBy { it.videoId }

    private fun poster(app: Context, card: YouTubeEngine.Card): OsdPoster {
        val id = card.videoId.orEmpty()
        return OsdPoster(key = "yt:$id", title = card.title, subtitle = card.subtitle, image = card.thumb, plays = true,
            onClick = { YouTubePlayer.play(app, id, card.title, card.thumb, card.subtitle) })
    }

    private const val ROW_CARDS = 12
}
