@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package io.github.petebutty.viewarr.data.media

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.debounce
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The TV home screen's "Watch Next" row: Continue watching, the same list as in the app (ContinueList), as cards
 * with progress. Picking a card opens that title in Viewarr ([DeepLink]). Refreshed when the app starts and after
 * something is watched; cards for things no longer in progress are removed.
 */
@Singleton
class WatchNext @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: CatalogRepository,
    private val followed: FollowedShows,
    private val local: io.github.petebutty.viewarr.data.local.LocalWatchStore,
    private val rowLayouts: io.github.petebutty.viewarr.data.settings.RowLayoutStore,
) {
    private val lock = Mutex()

    init {
        // Another person or sign-in (2026-12-08): the cards were the last one's (on the TV's own home screen, for anyone
        // to see), and a bare Plex key opened a different title on the new server. Made again once things settle.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).launch {
            catalog.personChanged.debounce(10_000).collect { runCatching { refresh() } }
        }
    }

    suspend fun refresh() = lock.withLock {
        // (Not on a phone or tablet: Android's TV home screen isn't there, and each card asked for it in vain, filling
        // the log with "Failed to find provider info for android.media.tv": 2026-11-27.)
        if (io.github.petebutty.viewarr.BuildConfig.MOBILE) return@withLock
        runCatching {
            // Continue watching, the same list as in the app (ContinueList, 2026-12-02): Trakt when connected, else
            // your servers; TV shows, films too with Settings' switch on; dropped shows left out.
            val dropped = runCatching { rowLayouts.droppedShows.first() }.getOrDefault(emptyList())
            fun gone(i: MediaItem) = i.type == MediaType.Show && dropped.any { (k, title) ->
                k == (i.tmdbId?.let { "tmdb:$it" } ?: i.imdbId?.let { "imdb:$it" } ?: "title:" + i.title.lowercase()) || title.equals(i.title, ignoreCase = true) }
            fun finished(i: MediaItem) = (i.progress ?: 0f) >= io.github.petebutty.viewarr.data.sync.WatchSource.WATCHED_AT ||
                (i.type == MediaType.Movie && catalog.traktWatchedMovie(i)) ||
                (i.type == MediaType.Show && i.nextSeason != null && i.nextEpisode != null && (i.nextSeason to i.nextEpisode) in catalog.traktEpisodesOf(i))
            // (A source that couldn't be reached (network down at start, Trakt or a server timing out): the cards stay as
            // they are rather than being replaced by what the others had. 2026-12-08: they all went.)
            var failed = false
            suspend fun <T> got(block: suspend () -> List<T>): List<T> = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { failed = true; emptyList() }
            suspend fun one(t: MediaType) = io.github.petebutty.viewarr.ui.media.ContinueList.build(t,
                got { catalog.traktContinue(t) }, got { catalog.traktPaused(t) },
                got { catalog.continueWatching(t) }, local.continueItems(t),
                if (t == MediaType.Show) followed.playNextCards(always = true) else emptyList(), ::finished).filterNot(::gone)
            val films = if (io.github.petebutty.viewarr.ui.media.ContinueList.filmsOn) one(MediaType.Movie) else emptyList()
            val shows = one(MediaType.Show)
            if (failed) { Log.i(TAG, "watch next: a source didn't answer, cards left as they were"); return@runCatching }
            publish(io.github.petebutty.viewarr.ui.media.ContinueList.together(shows, films))
        }.onFailure { Log.w(TAG, "watch next refresh failed: $it") }
    }

    private suspend fun publish(items: List<MediaItem>) = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        // Only this app's cards come back from the query.
        val existing = HashMap<String, Long>()
        cr.query(
            TvContractCompat.WatchNextPrograms.CONTENT_URI,
            arrayOf(TvContractCompat.WatchNextPrograms._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) }
        }
        val now = System.currentTimeMillis()
        val wanted = items.distinctBy { it.key }.take(MAX).withIndex().associate { (i, item) -> item.key to (i to item) }
        // Replace this app's cards outright: an update keeps old values for anything not set this time.
        existing.values.forEach { id -> runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) } }
        for ((key, pair) in wanted) {
            val (i, item) = pair
            // A picture the home screen can load: one with the title's name on it first (the card shows only the
            // picture: TMDB's English backdrops carry the title), else the title's own when it needs no sign-in, else TMDB's.
            val titled = runCatching { catalog.titledBackdrop(item) }.getOrNull()?.let { it to true }
            val own = DeepLink.publicImage(item.backdrop)?.let { it to true } ?: DeepLink.publicImage(item.poster)?.let { it to false }
            val art = titled ?: own ?: catalog.publicArt(item)
            runCatching { cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, program(item, key, now - i * 1_000L, art).toContentValues()) }
                .onFailure { Log.w(TAG, "watch next card '${item.title}': $it") }
        }
        Log.i(TAG, "watch next: ${wanted.size} cards; " + wanted.values.take(4).joinToString { (_, it) -> "${it.title} ${it.durationMs?.div(60_000)}min ${((it.progress ?: 0f) * 100).toInt()}%" })
    }

    /** [art]: the card's picture and whether it's wide (16:9) or a poster (2:3); null: none. */
    private fun program(item: MediaItem, key: String, engaged: Long, art: Pair<String, Boolean>?): WatchNextProgram {
        val episode = item.type == MediaType.Show
        val wide = item.backdrop != null
        val b = WatchNextProgram.Builder()
            .setType(if (episode) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            .setWatchNextType(
                if (item.progress != null && item.progress > 0f) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
            )
            .setLastEngagementTimeUtcMillis(engaged)
            .setInternalProviderId(key)
            .setIntentUri(DeepLink.uriFor(item))
        b.setTitle(item.title)
        // The home screen's own line is the full length; the description says how far through you are.
        val length = item.durationMs?.takeIf { it > 0 }
        val at = item.progress?.takeIf { it > 0f }?.let { p -> length?.let { (p * it).toLong() } }
        val where = when {
            at != null && length != null -> "Stopped at ${clock(at)} of ${clock(length)}"
            item.progress != null && item.progress > 0f -> "${(item.progress * 100).toInt()}% watched"
            else -> null
        }
        listOfNotNull(where, item.overview).joinToString("\n").takeIf { it.isNotBlank() }?.let { b.setDescription(it) }
        // Only pictures that carry no sign-in (publish: the title's own, else TMDB's): the home screen (another app)
        // keeps these, and a Plex or Jellyfin picture link has the server's token in it.
        art?.let { b.setPosterArtUri(Uri.parse(it.first)) }
        b.setPosterArtAspectRatio(if (art?.second == true || (art == null && wide)) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
        if (episode) {
            item.nextSeason?.let { b.setSeasonNumber(it) }
            item.nextEpisode?.let { b.setEpisodeNumber(it) }
            item.subtitle?.substringAfter("  ", "")?.takeIf { it.isNotBlank() }?.let { b.setEpisodeTitle(it) }
        }
        // The real length when the server gave it (the home screen shows it, and the bar is measured against it).
        if (length != null) {
            b.setDurationMillis(length.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            item.progress?.let { p -> b.setLastPlaybackPositionMillis((p.coerceIn(0f, 1f) * length).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }
        }
        return b.build()
    }

    /** 45 min, 1h 05m. */
    private fun clock(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "%dh %02dm".format(m / 60, m % 60) else "$m min"
    }

    private companion object {
        const val TAG = "WatchNext"
        const val MAX = 20
    }
}

/** Opening a title from outside the app (a Watch Next card): viewarr://title?…, picked up by the home screen. */
object DeepLink {
    val pending = MutableStateFlow<MediaItem?>(null)

    /**
     * A live channel asked for from outside (home automation, a remote web page over ADB…):
     * viewarr://channel?uuid=<Dispatcharr channel UUID> or viewarr://channel?number=<channel number>. [at] makes the
     * same channel asked for twice a new request (it's reconnected, which helps when a stream froze).
     */
    data class ChannelRequest(val uuid: String?, val number: Double?, val at: Long = System.nanoTime())
    val pendingChannel = MutableStateFlow<ChannelRequest?>(null)

    /**
     * Multi-view asked for from outside: viewarr://multiview?uuid=<uuid1>,<uuid2>… (or number=101,102…), up to four,
     * the first one with the sound; [add]: viewarr://multiview?add=<uuid or number>, one more window on the multi-view
     * showing (opened with the channel playing if it isn't).
     */
    data class MultiViewRequest(val uuids: List<String>, val numbers: List<Double>, val add: Boolean, val at: Long = System.nanoTime())
    val pendingMultiView = MutableStateFlow<MultiViewRequest?>(null)

    /**
     * The other controls from outside, each run as the remote's own button would (a profile's limits apply):
     * step (channel up / down), stop, guide, page, record, search.
     */
    data class Command(val kind: String, val arg: String? = null, val uuid: String? = null, val number: Double? = null, val at: Long = System.nanoTime())
    val pendingCommand = MutableStateFlow<Command?>(null)

    /** The title link just handled asked for it to start playing (play=1), not only its page: read once by [takePlay]. */
    @Volatile var playOnOpen = false
    fun takePlay(): Boolean = playOnOpen.also { playOnOpen = false }

    /** Presses a remote key in the app (MainActivity sets it): viewarr://pause, play, playpause act as the remote's own. */
    @Volatile var keySink: ((Int) -> Unit)? = null

    /** Any viewarr:// link: a title or a channel, each to its own queue. */
    fun handle(uri: Uri?) {
        // (This app's own link name, and "viewarr" itself for links made inside the app: Home Assistant's commands.)
        if (uri == null || (uri.scheme != "viewarr" && uri.scheme != io.github.petebutty.viewarr.BuildConfig.LINK_SCHEME)) return
        when (uri.host) {
            // (play=1: started straight away, not just its page opened: Play on TV from Previewarr Mobile.)
            "title" -> parse(uri)?.let { playOnOpen = uri.getQueryParameter("play") == "1"; pending.value = it }
            // A recording, played where you stopped (Play on TV).
            "recording" -> uri.getQueryParameter("id")?.toIntOrNull()?.let { io.github.petebutty.viewarr.data.dvr.RecordingOpen.pending.value = it }
            "channel" -> {
                val uuid = uri.getQueryParameter("uuid")?.trim()?.takeIf { it.isNotEmpty() }
                val number = uri.getQueryParameter("number")?.trim()?.toDoubleOrNull()
                val step = uri.getQueryParameter("step")?.trim()?.lowercase()
                if (uuid != null || number != null) pendingChannel.value = ChannelRequest(uuid, number)
                else if (step == "up" || step == "down") pendingCommand.value = Command("step", step)
            }
            "multiview" -> {
                // (Each a comma list; add= takes UUIDs or numbers alike.)
                fun list(k: String) = uri.getQueryParameters(k).flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                val add = list("add")
                val words = if (add.isNotEmpty()) add else list("uuid") + list("number")
                val numbers = words.mapNotNull { it.toDoubleOrNull() }
                val uuids = words.filter { it.toDoubleOrNull() == null }
                if (uuids.isNotEmpty() || numbers.isNotEmpty()) pendingMultiView.value = MultiViewRequest(uuids, numbers, add.isNotEmpty())
            }
            "stop", "guide" -> pendingCommand.value = Command(uri.host!!)
            "page" -> uri.getQueryParameter("name")?.trim()?.lowercase()?.takeIf { it in setOf("movies", "shows", "music", "recordings", "guide", "sports") }
                ?.let { pendingCommand.value = Command("page", it) }
            "record" -> pendingCommand.value = Command("record", uuid = uri.getQueryParameter("uuid")?.trim()?.takeIf { it.isNotEmpty() },
                number = uri.getQueryParameter("number")?.trim()?.toDoubleOrNull())
            "search" -> pendingCommand.value = Command("search", uri.getQueryParameter("q")?.take(200))
            "rows" -> pendingCommand.value = Command("rows", uri.getQueryParameter("use")?.trim()?.lowercase())
            "homerows" -> pendingCommand.value = Command("homerows", uri.getQueryParameter("add")?.trim()?.lowercase())
            "refresh" -> pendingCommand.value = Command("refresh", if (uri.getQueryParameter("guide") in setOf("1", "true", "yes")) "guide" else null)
            // A remote button (Home Assistant's remote, ADB): viewarr://key?name=up|down|left|right|ok|back|menu|info|
            // ffwd|rewind|record|red|green|yellow|blue|chup|chdown|0-9: pressed as the remote's own.
            "key" -> {
                val n = uri.getQueryParameter("name")?.trim()?.lowercase().orEmpty()
                val code = when (n) {
                    "up" -> android.view.KeyEvent.KEYCODE_DPAD_UP; "down" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
                    "left" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT; "right" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    "ok", "select", "enter" -> android.view.KeyEvent.KEYCODE_DPAD_CENTER; "back" -> android.view.KeyEvent.KEYCODE_BACK
                    "menu" -> android.view.KeyEvent.KEYCODE_MENU; "info" -> android.view.KeyEvent.KEYCODE_INFO
                    "ffwd", "fast_forward" -> android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD; "rewind" -> android.view.KeyEvent.KEYCODE_MEDIA_REWIND
                    "record" -> android.view.KeyEvent.KEYCODE_MEDIA_RECORD
                    "red" -> android.view.KeyEvent.KEYCODE_PROG_RED; "green" -> android.view.KeyEvent.KEYCODE_PROG_GREEN
                    "yellow" -> android.view.KeyEvent.KEYCODE_PROG_YELLOW; "blue" -> android.view.KeyEvent.KEYCODE_PROG_BLUE
                    "chup", "channel_up" -> android.view.KeyEvent.KEYCODE_CHANNEL_UP; "chdown", "channel_down" -> android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
                    else -> n.singleOrNull()?.takeIf { it.isDigit() }?.let { android.view.KeyEvent.KEYCODE_0 + (it - '0') }
                }
                if (code != null) keySink?.let { k -> android.os.Handler(android.os.Looper.getMainLooper()).post { k(code) } }
            }
            // Pause / play: the remote's media keys, so live TV, films and music each do what their own button does.
            "pause", "play", "playpause" -> {
                val code = when (uri.host) {
                    "pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
                    "play" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                    else -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                keySink?.let { k -> android.os.Handler(android.os.Looper.getMainLooper()).post { k(code) } }
            }
        }
    }

    fun uriFor(item: MediaItem): Uri = Uri.Builder().scheme(io.github.petebutty.viewarr.BuildConfig.LINK_SCHEME).authority("title").apply {
        appendQueryParameter("key", item.key.removeSuffix(":deck"))
        appendQueryParameter("type", item.type.name)
        appendQueryParameter("title", item.title)
        item.tmdbId?.let { appendQueryParameter("tmdb", it.toString()) }
        item.imdbId?.let { appendQueryParameter("imdb", it) }
        item.year?.let { appendQueryParameter("year", it.toString()) }
        // Never a picture link with a sign-in in it: this link is handed to the home screen (and kept there).
        publicImage(item.poster)?.let { appendQueryParameter("poster", it) }
        publicImage(item.backdrop)?.let { appendQueryParameter("backdrop", it) }
        item.nextSeason?.let { appendQueryParameter("season", it.toString()) }
        item.nextEpisode?.let { appendQueryParameter("episode", it.toString()) }
        appendQueryParameter("origin", item.origin)
    }.build()

    /**
     * [url] if it's a plain http(s) picture link with no sign-in in it, else null. Plex links carry X-Plex-Token,
     * Jellyfin / Emby api_key: those (and any user:password@ link) are never handed outside the app.
     */
    fun publicImage(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        if (u.scheme?.lowercase() !in setOf("http", "https") || u.host.isNullOrBlank() || u.userInfo != null) return null
        val names = runCatching { u.queryParameterNames }.getOrNull() ?: return null
        if (names.any { SECRET_PARAM.containsMatchIn(it) }) return null
        // (Some servers take the token in the path too: /…/X-Plex-Token/… or ?…;api_key=….)
        if (SECRET_IN_PATH.containsMatchIn(u.encodedPath.orEmpty())) return null
        return url
    }

    private val SECRET_PARAM = Regex("(?i)token|api[_-]?key|apikey|passw|secret|auth|session|signature|^sig$")
    private val SECRET_IN_PATH = Regex("(?i)x-plex-token|x-emby-token|api_key|apikey|access_token")

    /** From an incoming intent's data, or null if it isn't one of ours. */
    fun parse(uri: Uri?): MediaItem? {
        if (uri == null || (uri.scheme != "viewarr" && uri.scheme != io.github.petebutty.viewarr.BuildConfig.LINK_SCHEME) || uri.host != "title") return null
        // ("type" may be Movie / Show, or movie / show / tv from outside.)
        val type = when (uri.getQueryParameter("type")?.lowercase()) { "show", "tv", "series" -> MediaType.Show; else -> MediaType.Movie }
        // From outside with just a TMDB id: the title's page is looked up from it.
        val key = uri.getQueryParameter("key") ?: uri.getQueryParameter("tmdb")?.toIntOrNull()?.let { "tmdb:${type.name}:$it" } ?: return null
        return MediaItem(
            key = key,
            type = type,
            title = uri.getQueryParameter("title").orEmpty(),
            year = uri.getQueryParameter("year")?.toIntOrNull(),
            poster = uri.getQueryParameter("poster"),
            backdrop = uri.getQueryParameter("backdrop"),
            tmdbId = uri.getQueryParameter("tmdb")?.toIntOrNull(),
            imdbId = uri.getQueryParameter("imdb"),
            origin = uri.getQueryParameter("origin") ?: "Viewarr",
            nextSeason = uri.getQueryParameter("season")?.toIntOrNull(),
            nextEpisode = uri.getQueryParameter("episode")?.toIntOrNull(),
        )
    }
}
