package io.github.petebutty.viewarr.ui.youtube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube channels added to the home screen (a channel's page: Add to home screen), each a row of its latest videos
 * there, "YouTube · <channel>", placed and hidden in the home rows list like any other row. Kept on the box; the videos
 * come from Viewarr Tube, asked again every [EVERY_MS]. OK on a card plays the video. (2026-12-18: "favourite YouTube
 * channels to add them to the home screen as rows".)
 */
object YouTubeFavourites {
    /** The origin of a card from one of these rows (home's card OK plays it, not a title page). */
    const val ORIGIN = "youtube-favourite"
    private const val PREFS = "youtube_favourites"
    private const val LIST = "channels"
    private const val CARDS = 20
    private const val EVERY_MS = 30 * 60_000L

    class Channel(val id: String, val name: String) { val rowKey get() = "yt-$id" }

    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    /** Each channel's latest videos, by channel id, as row cards. */
    var videos by mutableStateOf<Map<String, List<MediaItem>>>(emptyMap())
        private set
    private var read = false
    private var loadedAt = 0L
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun readAll(c: Context) {
        if (read) return
        read = true
        channels = runCatching {
            val a = JSONArray(prefs(c).getString(LIST, "[]"))
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                o.optString("id").takeIf { it.isNotBlank() }?.let { Channel(it, o.optString("name").ifBlank { "YouTube" }) }
            }
        }.getOrDefault(emptyList())
    }

    fun isOn(c: Context, id: String): Boolean { readAll(c); return channels.any { it.id == id } }

    /** On the home screen if it wasn't, off if it was. Returns whether it's on now. */
    fun toggle(c: Context, id: String, name: String): Boolean {
        readAll(c)
        val on = channels.none { it.id == id }
        channels = if (on) channels + Channel(id, name) else channels.filter { it.id != id }
        if (!on) videos = videos - id
        prefs(c).edit().putString(LIST, JSONArray(channels.map { JSONObject().put("id", it.id).put("name", it.name) }).toString()).apply()
        if (on) { loadedAt = 0L; scope.launch { load(c.applicationContext) } }
        return on
    }

    /** The rows for the home screen: each channel with its videos (none until they've loaded). */
    fun rows(c: Context): List<Pair<Channel, List<MediaItem>>> { readAll(c); return channels.map { it to videos[it.id].orEmpty() } }

    /** Asks Viewarr Tube for each channel's latest videos, when it's on the box and it's time (or one was just added). */
    suspend fun load(c: Context) {
        readAll(c)
        if (!YouTubeEngine.here || channels.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - loadedAt < EVERY_MS && channels.all { videos.containsKey(it.id) }) return
        loadedAt = now
        val got = HashMap(videos)
        for (ch in channels) {
            val cards = runCatching { YouTubeEngine.channel(c, ch.id) }.getOrNull()?.flatMap { it.items }
                ?.filter { it.kind == "video" && it.videoId != null && !it.shorts }?.distinctBy { it.videoId }?.take(CARDS) ?: continue
            got[ch.id] = cards.map { card ->
                MediaItem(
                    key = "yt:${card.videoId}", type = MediaType.Movie, title = card.title,
                    poster = card.thumb, backdrop = card.thumb, origin = ORIGIN, subtitle = card.subtitle,
                    overview = ch.name, imdbId = card.videoId,
                )
            }
        }
        videos = got
    }

    /** OK on a card: the video plays (its id is kept in the card's [MediaItem.imdbId]). */
    fun play(c: Context, item: MediaItem) {
        val id = item.imdbId ?: return
        YouTubePlayer.play(c, id, item.title, item.poster, item.overview)
    }
}
