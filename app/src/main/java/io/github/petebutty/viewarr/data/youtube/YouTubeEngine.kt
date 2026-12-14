package io.github.petebutty.viewarr.data.youtube

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube, through Viewarr Tube (2026-12-12): an add-on app with no screens of its own that does the talking to
 * YouTube, sign-in included. Nothing in Viewarr or Previewarr needs it; once it's on the box, the YouTube page, its
 * home screen tile and search's YouTube row come from it, drawn and played here like everything else.
 *
 * It's asked by name over Android's content provider calls and answers in JSON ([call]); it only answers apps signed
 * with the same key as itself, so nothing else on the box can read a signed-in account through it.
 */
object YouTubeEngine {
    const val PKG = "io.github.petebutty.viewarr.tube"
    private val DOOR: Uri = Uri.parse("content://$PKG")

    class Failed(message: String) : Exception(message)

    /** A card in a row: a video, a channel or a playlist. [ref] is what the engine knows it by (open, up next). */
    class Card(
        val ref: String?, val kind: String, val videoId: String?, val channelId: String?, val playlistId: String?,
        val title: String, val subtitle: String?, val thumb: String?, val durationMs: Long, val badge: String?,
        val live: Boolean, val upcoming: Boolean, val shorts: Boolean, val watched: Int,
    ) {
        val key: String get() = ref ?: (videoId ?: channelId ?: playlistId ?: title)
    }

    /** A row of cards; [more]: the engine has further cards for it ([YouTubeEngine.more]). */
    class Row(val id: Int, val title: String?, val more: Boolean, val items: List<Card>)

    class Account(val id: String, val name: String, val picture: String?, val selected: Boolean)
    class Status(val signedIn: Boolean, val accounts: List<Account>, val version: String)

    /** Signing in: [code] is typed at [url] on a phone or computer; [state] is waiting, done, error or idle. */
    class SignIn(val state: String, val code: String?, val url: String, val error: String?)

    /** What the player needs: [url] is the list of streams (DASH, or HLS when it's live). */
    class Video(val videoId: String, val title: String?, val author: String?, val url: String?, val live: Boolean, val reason: String?)

    /** A part of the video SponsorBlock marked (YouTubeSkips): [category] its kind, [action] "skip" or "mute". */
    class Segment(val startMs: Long, val endMs: Long, val category: String, val action: String?)

    class Details(
        val title: String?, val description: String?, val author: String?, val authorPicture: String?, val channelId: String?,
        val views: String?, val published: String?, val subscribed: Boolean, val next: Card?, val suggestions: List<Row>,
    )

    /** Whether Viewarr Tube is on the box; looked at each time the app comes to the front ([look]). */
    var here by mutableStateOf(false)
        private set

    fun installed(c: Context): Boolean = runCatching { c.packageManager.getPackageInfo(PKG, 0) }.isSuccess
    fun look(c: Context) { here = installed(c) }

    /** One question to the engine. Throws [Failed] with what went wrong in words. */
    private suspend fun call(c: Context, method: String, arg: String? = null, extras: Bundle? = null): String = withContext(Dispatchers.IO) {
        val answer: Bundle? = try {
            c.applicationContext.contentResolver.call(DOOR, method, arg, extras)
        } catch (e: SecurityException) {
            throw Failed("Viewarr Tube doesn't recognise this app. Install the Viewarr Tube made for it.")
        } catch (e: Exception) {
            throw Failed("Viewarr Tube isn't answering (${e.javaClass.simpleName})")
        }
        val out = answer ?: throw Failed("Viewarr Tube isn't on this box")
        out.getString("error")?.let { throw Failed(it) }
        out.getString("json") ?: throw Failed("Viewarr Tube gave no answer")
    }

    private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }

    private fun card(o: JSONObject) = Card(
        ref = o.text("ref"), kind = o.optString("kind", "video"), videoId = o.text("video_id"), channelId = o.text("channel_id"),
        playlistId = o.text("playlist_id"), title = o.text("title").orEmpty(), subtitle = o.text("subtitle"), thumb = o.text("thumb"),
        durationMs = o.optLong("duration_ms", 0), badge = o.text("badge"), live = o.optBoolean("live"), upcoming = o.optBoolean("upcoming"),
        shorts = o.optBoolean("shorts"), watched = o.optInt("watched", -1),
    )

    private fun rows(a: JSONArray): List<Row> = (0 until a.length()).map { a.getJSONObject(it) }.map { g ->
        val items = g.getJSONArray("items")
        Row(g.getInt("id"), g.text("title"), g.optBoolean("more"), (0 until items.length()).map { card(items.getJSONObject(it)) })
    }

    private fun status(json: String): Status = JSONObject(json).let { o ->
        val a = o.optJSONArray("accounts") ?: JSONArray()
        Status(o.optBoolean("signed_in"), (0 until a.length()).map { a.getJSONObject(it) }.map {
            Account(it.optString("id"), it.text("name").orEmpty(), it.text("picture"), it.optBoolean("selected"))
        }, o.optString("version"))
    }

    private fun signIn(json: String): SignIn = JSONObject(json).let { SignIn(it.optString("state", "idle"), it.text("code"), it.optString("url"), it.text("error")) }

    suspend fun status(c: Context): Status = status(call(c, "status"))
    suspend fun signInStart(c: Context): SignIn = signIn(call(c, "signin_start"))
    suspend fun signInState(c: Context): SignIn = signIn(call(c, "signin_state"))
    suspend fun signInCancel(c: Context) { runCatching { call(c, "signin_cancel") } }
    suspend fun signOut(c: Context): Status = status(call(c, "signout"))

    /** The rows of [what]: home, subscriptions, channels, history, recommended, playlists. */
    suspend fun rows(c: Context, what: String): List<Row> = rows(JSONArray(call(c, what)))
    suspend fun channel(c: Context, channelId: String): List<Row> = rows(JSONArray(call(c, "channel", channelId)))
    /** What's behind a playlist or channel card. */
    suspend fun open(c: Context, ref: String): List<Row> = rows(JSONArray(call(c, "open", ref)))
    /** The next cards of the row [rowId] (its own new id comes with them, for the cards after those). */
    suspend fun more(c: Context, rowId: Int): Row? = rows(JSONArray(call(c, "more", rowId.toString()))).firstOrNull()
    suspend fun search(c: Context, query: String): List<Row> = rows(JSONArray(call(c, "search", query)))
    /** Writes the YouTube rows for the TV home screen (Viewarr Tube's channels; the engine does the writing). */
    suspend fun publishChannels(c: Context) { runCatching { call(c, "publish_channels") } }

    /** Channels only, for the Channels tab's search. */
    suspend fun searchChannels(c: Context, query: String): List<Row> = rows(JSONArray(call(c, "search_channels", query)))

    suspend fun video(c: Context, videoId: String): Video = JSONObject(call(c, "video", videoId)).let { o ->
        val unplayable = o.optBoolean("unplayable")
        Video(videoId, o.text("title"), o.text("author"), if (unplayable) null else o.text("mpd") ?: o.text("hls") ?: o.text("dash"), o.optBoolean("live"), o.text("reason"))
    }

    suspend fun details(c: Context, videoId: String): Details = JSONObject(call(c, "details", videoId)).let { o ->
        Details(
            o.text("title"), o.text("description"), o.text("author"), o.text("author_picture"), o.text("channel_id"), o.text("views"),
            o.text("published"), o.optBoolean("subscribed"), o.optJSONObject("next")?.let { card(it) },
            rows(o.optJSONArray("suggestions") ?: JSONArray()),
        )
    }

    /** The video's SponsorBlock parts (every kind; YouTubeSkips picks what's skipped). Empty if none, or on a failure. */
    suspend fun segments(c: Context, videoId: String): List<Segment> = runCatching {
        val a = JSONArray(call(c, "sponsor", videoId))
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }.map { o ->
            Segment(o.optLong("start_ms"), o.optLong("end_ms"), o.optString("category"), o.optString("action").takeIf { it.isNotEmpty() && it != "null" })
        }
    }.getOrDefault(emptyList())

    /** Where the video's got to, for YouTube's own history and "continue watching" (signed in). */
    suspend fun position(c: Context, videoId: String, seconds: Float) {
        runCatching { call(c, "position", videoId, Bundle().apply { putFloat("seconds", seconds) }) }
    }
}
