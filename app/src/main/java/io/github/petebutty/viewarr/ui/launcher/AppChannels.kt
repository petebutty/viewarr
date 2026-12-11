package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Other apps' channels as home rows (2026-12-10: "like Projectivy and the Android launcher do it: any app that
 * offers channels"). Apps publish channels for TV launchers (SmartTube: Subscriptions, Recommended, History; Plex,
 * YouTube…) to Android's TV listings; with "read TV listings" (a normal permission, no prompt) Android lets any app
 * read them. Customise home screen → App channels: each one on or off (off to start with). OK on a card opens it in
 * its own app. Previewarr's and Viewarr's own channels aren't listed (they're its rows already).
 */
object AppChannels {
    private const val TAG = "AppChannels"
    /** The origin of a card from an app's channel (row cards check it: OK opens the app, not a title page). */
    const val ORIGIN = "app-channel"

    class Channel(val id: Long, val pkg: String, val app: String, val name: String, val appLink: String?) {
        /** Kept by app and name: an app that makes its channels again gives them new ids. */
        val key get() = "$pkg|$name"
        val rowKey get() = "chan-$key"
        val title get() = "$app · $name"
    }

    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    /** Each channel's cards, by channel id, as row cards. */
    var programs by mutableStateOf<Map<Long, List<MediaItem>>>(emptyMap())
        private set
    /** What OK on a card opens: card key → its intent. */
    private val intents = HashMap<String, String>()
    private var loadedAt = 0L

    private val CHANNELS = Uri.parse("content://android.media.tv/channel")
    private val PREVIEW = Uri.parse("content://android.media.tv/preview_program")

    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** "See TV listings", asked for once (Customise home screen → App channels → Allow): without it Android shows an
     *  app only its own channels. */
    const val PERMISSION = "android.permission.READ_TV_LISTINGS"
    fun allowed(c: Context) = androidx.core.content.ContextCompat.checkSelfPermission(c, PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun allowedNow(c: Context) { loadedAt = 0; version++ }

    /** The channels switched on (by [Channel.key]). */
    fun chosen(c: Context): Set<String> = prefs(c).getStringSet("app_channels", emptySet()).orEmpty()

    var version by mutableStateOf(0)
        private set

    fun set(c: Context, ch: Channel, on: Boolean) {
        val now = chosen(c).toMutableSet().apply { if (on) add(ch.key) else remove(ch.key) }
        prefs(c).edit().putStringSet("app_channels", now).apply()
        version++
    }

    /** Read again if it's been [maxAgeMs] (the apps update their channels by themselves, every so often). */
    suspend fun load(c: Context, maxAgeMs: Long = 10 * 60_000L) = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() - loadedAt < maxAgeMs && channels.isNotEmpty()) return@withContext
        runCatching {
            val pm = c.packageManager
            val own = setOf("io.github.petebutty.viewarr", "io.github.petebutty.viewarr.launcher", "io.github.petebutty.viewarr.mobile")
            val list = ArrayList<Channel>()
            // (Android allows no filter in the question to its TV listings without full access: everything readable
            // comes back and is sorted out here.)
            c.contentResolver.query(CHANNELS, arrayOf("_id", "package_name", "display_name", "type", "browsable", "app_link_intent_uri"), null, null, null)?.use { cur ->
                while (cur.moveToNext()) {
                    val pkg = cur.getString(1) ?: continue
                    if (pkg in own || cur.getString(3) != "TYPE_PREVIEW") continue
                    val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: continue
                    list += Channel(cur.getLong(0), pkg, app, cur.getString(2).orEmpty().ifBlank { app }, cur.getString(5))
                }
            }
            val ids = list.map { it.id }.toSet()
            val byChannel = HashMap<Long, MutableList<Pair<Int, MediaItem>>>()
            val newIntents = HashMap<String, String>()
            c.contentResolver.query(PREVIEW, arrayOf("_id", "channel_id", "title", "episode_title", "poster_art_uri", "thumbnail_uri", "poster_art_aspect_ratio", "intent_uri", "weight", "browsable"), null, null, null)?.use { cur ->
                while (cur.moveToNext()) {
                    val ch = cur.getLong(1)
                    if (ch !in ids || cur.getInt(9) == 0) continue
                    val intent = cur.getString(7) ?: continue
                    val key = "chan:${cur.getLong(0)}"
                    // A wide picture for the 16:9 cards: the thumbnail when the poster is a tall one.
                    val tall = cur.getInt(6) >= 3
                    val art = (if (tall) cur.getString(5) else null) ?: cur.getString(4) ?: cur.getString(5)
                    newIntents[key] = intent
                    byChannel.getOrPut(ch) { ArrayList() } += cur.getInt(8) to MediaItem(key = key, type = MediaType.Movie,
                        title = cur.getString(2).orEmpty(), backdrop = art, origin = ORIGIN, subtitle = cur.getString(3)?.ifBlank { null })
                }
            }
            synchronized(intents) { intents.clear(); intents.putAll(newIntents) }
            // (Highest weight first, as the apps order them for the launcher; otherwise as they were published.)
            programs = byChannel.mapValues { (_, l) -> l.withIndex().sortedWith(compareBy({ -it.value.first }, { it.index })).map { it.value.second } }
            channels = list.sortedWith(compareBy({ it.app.lowercase() }, { it.name.lowercase() }))
            loadedAt = System.currentTimeMillis()
            Log.i(TAG, "${list.size} channels from ${list.map { it.pkg }.distinct().size} apps, ${newIntents.size} cards")
        }.onFailure { Log.w(TAG, "couldn't read the TV listings: ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** OK on a card: the app opens it (a video plays, a show opens…). */
    fun open(c: Context, item: MediaItem): Boolean {
        val uri = synchronized(intents) { intents[item.key] } ?: return false
        return runCatching {
            c.startActivity(Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.onFailure { Log.w(TAG, "couldn't open ${item.key}: ${it.message}") }.getOrDefault(false)
    }

    /** The rows switched on, in the order they're listed: (channel, its cards). */
    fun rows(c: Context): List<Pair<Channel, List<MediaItem>>> {
        @Suppress("UNUSED_VARIABLE") val v = version
        val on = chosen(c)
        return channels.filter { it.key in on }.map { it to programs[it.id].orEmpty() }
    }
}
