package io.github.petebutty.viewarr.ui.youtube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.media.PlayerArt
import io.github.petebutty.viewarr.data.media.VodStream
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.media.VodSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * A YouTube video in the app's own film player (the same one as films, episodes and recordings: its controls, its
 * mini player, its settings). Viewarr Tube says where the video's streams are ([YouTubeEngine.video]); the player
 * fetches and plays them itself. Where it's got to is told back now and then, so YouTube's own history and "continue
 * watching" keep up when signed in.
 */
object YouTubePlayer {
    private val playing = MutableStateFlow<VodStream?>(null)
    private val art = MutableStateFlow<PlayerArt?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    // Which video each stream is (by its address), so progress goes to the video that reported it: the old video's
    // last "stopped" arrives after the next one has started. The last few are kept.
    private val ids = LinkedHashMap<String, String>()
    private var toldAt = 0L
    // Bumped by [cancel] and each new [play]: a video that answers after it no longer opens.
    private var round = 0

    /** The video being got ready (its card shows it), null when none is. */
    var loading by mutableStateOf<String?>(null)
        private set

    // (Closing also gives up a video still being got ready: the next one after an ended video, stopped while it loads.)
    private val source = VodSource(playing, art, onClose = { round++; loading = null; playing.value = null; YouTubeRows.clear() }, onProgress = { stream, state, positionMs, _ -> tell(stream, state, positionMs) })

    /** The video being got ready is given up (its page was closed): if it answers later it doesn't open. */
    fun cancel() { round++; loading = null }


    /**
     * The video ended (Settings → Play the next video automatically): the one YouTube lines up after it, else its first
     * recommendation, as YouTube's own apps do. False: nothing is known to follow (the player closes as usual).
     */
    fun playNext(c: Context): Boolean {
        val d = known?.takeIf { it.first == nowId }?.second ?: return false
        val next = d.next?.takeIf { it.videoId != null && it.videoId != nowId && !it.shorts }
            ?: d.suggestions.flatMap { it.items }.firstOrNull { it.kind == "video" && it.videoId != null && it.videoId != nowId && !it.shorts && !it.upcoming }
            ?: return false
        if (loading != null) return false
        play(c, next.videoId ?: return false, next.title, next.thumb, next.subtitle, followsEnd = true)
        return true
    }

    /** [followsEnd]: started by [playNext] with the ended video still up on its last frame; if this one won't play, that closes. */
    fun play(c: Context, videoId: String, title: String, thumb: String? = null, about: String? = null, resumeMs: Long = 0, followsEnd: Boolean = false) {
        if (loading != null) return
        app = c.applicationContext
        loading = videoId
        val mine = ++round
        scope.launch {
            try {
                // At most 20 s: a stuck engine can't hold every YouTube video after this. (Asked on its own, so the wait
                // can be given up even while the engine's call is still blocked.)
                val v = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                    CoroutineScope(Dispatchers.IO).async { YouTubeEngine.video(c, videoId) }.await()
                } ?: throw YouTubeEngine.Failed("Viewarr Tube took too long to answer")
                if (mine != round) return@launch
                val url = v.url ?: throw YouTubeEngine.Failed(v.reason?.takeIf { it != "OK" } ?: "YouTube won't play this video here")
                ids.remove(url); ids[url] = videoId
                while (ids.size > 10) ids.remove(ids.keys.first())
                YouTubeRows.load(c, videoId)
                toldAt = 0L
                nowId = videoId
                art.value = PlayerArt(backdrop = thumb, logo = null, episodeLine = v.author ?: about)
                // (The same video again: its details aren't asked for twice, so what's known is put back.)
                known?.takeIf { it.first == videoId }?.let { about(videoId, it.second) }
                // (Subtitles off to start with, whatever Settings says for films: on YouTube that put its machine-made
                // captions on every video. They're picked in Audio & subtitles when wanted.)
                playing.value = VodStream(url = url, title = v.title ?: title, resumeMs = resumeMs, from = "YouTube", subtitleTrack = -1)
                VodHost.show(source)
                // SponsorBlock's parts, once it's playing (not worth holding the start for): the player skips what
                // Settings → Playback → YouTube says (YouTubeSkips). The last few videos' are kept.
                launch {
                    val parts = YouTubeEngine.segments(c, videoId)
                    if (io.github.petebutty.viewarr.data.youtube.YouTubeSkips.found.size > 10) io.github.petebutty.viewarr.data.youtube.YouTubeSkips.found.clear()
                    if (parts.isNotEmpty()) io.github.petebutty.viewarr.data.youtube.YouTubeSkips.found[url] = parts
                }
            } catch (e: Exception) {
                if (mine == round) android.widget.Toast.makeText(c, e.message ?: "That video couldn't be played", android.widget.Toast.LENGTH_LONG).show()
                if (followsEnd && mine == round) { playing.value = null; YouTubeRows.clear() }
            } finally {
                if (mine == round) loading = null
            }
        }
    }

    // The video playing, and the last details the engine gave (YouTubeRows asks once per video).
    private var nowId: String? = null
    private var known: Pair<String, YouTubeEngine.Details>? = null
    // The video whose channel is known, the channel's id and its name (state: the info bar's Channel button appears with it).
    private var channelOf by androidx.compose.runtime.mutableStateOf<Triple<String, String, String>?>(null)
    /** The channel of the video playing (id, name), once its details are in: the info bar's Go to channel. */
    val channel: Pair<String, String>? get() = channelOf?.takeIf { it.first == nowId }?.let { it.second to it.third }

    /**
     * The video's details have arrived: the info bar's line under the title becomes channel · views · when it was
     * published, and its description is the text below. (That's what YouTube gives here: no likes or subscriber counts.)
     */
    fun about(videoId: String, d: YouTubeEngine.Details) {
        known = videoId to d
        d.channelId?.takeIf { it.isNotBlank() }?.let { channelOf = Triple(videoId, it, d.author?.trim()?.takeIf { n -> n.isNotEmpty() } ?: "Channel") }
        val a = art.value ?: return
        if (nowId != videoId || playing.value == null) return
        val line = listOfNotNull(d.author ?: a.episodeLine, d.views, d.published).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        art.value = a.copy(episodeLine = line.ifEmpty { a.episodeLine }, overview = d.description?.trim()?.takeIf { it.isNotEmpty() }?.take(1_200) ?: a.overview)
    }

    /** Every half minute while it plays, and as it stops. */
    private fun tell(stream: VodStream, state: String, positionMs: Long) {
        val id = ids[stream.url] ?: return
        val c = app ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (state != "stopped" && now - toldAt < 30_000) return
        toldAt = now
        scope.launch { YouTubeEngine.position(c, id, positionMs / 1000f) }
    }
}
