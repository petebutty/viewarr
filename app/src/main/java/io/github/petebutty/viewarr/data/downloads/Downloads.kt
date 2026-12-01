package io.github.petebutty.viewarr.data.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.petebutty.viewarr.data.media.CatalogRepository
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.media.WatchTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/*
 * Downloads on a phone or tablet (Previewarr Mobile, 2026-11-29): films and episodes from your own Plex, Jellyfin and
 * Emby servers, kept in the app's own storage to watch with no connection. Two qualities: a smaller copy the server
 * makes as it goes (720p, about 1.3 GB an hour) or the original file (resumed where it stopped if the connection
 * drops). One at a time, in the background with a notification (DownloadService), Wi-Fi only unless switched off.
 * Where you stopped in a download is kept here and told to the server once there's a connection again.
 */

enum class DlState { Queued, Running, Paused, WaitingWifi, Done, Failed }

/** One download and how far it's got. [total]: bytes expected (an estimate for a smaller copy; 0 not known). */
data class Download(
    val id: String,
    val title: String,
    /** The episode's line ("S2 · E4 · Name") or the year. */
    val line: String?,
    val poster: String?,
    val type: MediaType,
    val itemKey: String,
    val source: String,
    val ref: String,
    val original: Boolean,
    val plexMedia: Int? = null,
    val sourceId: String? = null,
    val file: String = "",
    val total: Long = 0,
    val done: Long = 0,
    val state: DlState = DlState.Queued,
    val error: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    /** Where you stopped watching it, and its length. */
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Watched offline: the position still to tell the server. */
    val unreported: Boolean = false,
    val watch: WatchTarget? = null,
) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** What a download fetches: the address (with its sign-in), how big (when known), the file type and the length. */
data class DownloadSource(val url: String, val headers: Map<String, String> = emptyMap(), val bytes: Long?, val ext: String,
                          val durationMs: Long?, val stopUrl: String? = null)

/** The downloads on this device, kept in files/downloads.json; their files in the app's own storage. */
object Downloads {
    private val _all = MutableStateFlow<List<Download>>(emptyList())
    val all: StateFlow<List<Download>> = _all.asStateFlow()
    private var loaded = false
    private lateinit var app: Context

    private fun prefs(c: Context) = c.getSharedPreferences("downloads_settings", Context.MODE_PRIVATE)
    /** Only on Wi-Fi (or another connection that isn't metered). On to start. */
    fun wifiOnly(c: Context) = prefs(c).getBoolean("wifi_only", true)
    fun setWifiOnly(c: Context, on: Boolean) { prefs(c).edit().putBoolean("wifi_only", on).apply(); if (!on) wake(c) }
    /** What a plain tap on Download fetches: the original file (true) or a smaller copy (false, to start). */
    fun originalByDefault(c: Context) = prefs(c).getBoolean("original", false)
    fun setOriginalByDefault(c: Context, on: Boolean) = prefs(c).edit().putBoolean("original", on).apply()
    /** Delete a download once it's been watched to the end. Off to start. */
    fun deleteWatched(c: Context) = prefs(c).getBoolean("delete_watched", false)
    fun setDeleteWatched(c: Context, on: Boolean) = prefs(c).edit().putBoolean("delete_watched", on).apply()

    fun init(c: Context) {
        if (loaded) return
        app = c.applicationContext
        loaded = true
        _all.value = runCatching { read(listFile(app)) }.getOrDefault(emptyList()).map {
            // (Running when the app was closed: carries on from where it got to.)
            if (it.state == DlState.Running || it.state == DlState.WaitingWifi) it.copy(state = DlState.Queued) else it
        }
    }

    fun folder(c: Context): File = File(c.getExternalFilesDir(null) ?: c.filesDir, "downloads").apply { mkdirs() }
    private fun listFile(c: Context) = File(c.filesDir, "downloads.json")

    fun find(itemKey: String, season: Int?, episode: Int?): Download? =
        _all.value.firstOrNull { it.itemKey == itemKey && it.watch?.season == season && it.watch?.episode == episode }

    /** Adds a download (one per title / episode) and starts the background work. */
    fun add(c: Context, d: Download) {
        init(c)
        if (find(d.itemKey, d.watch?.season, d.watch?.episode) != null) return
        _all.update { it + d.copy(file = File(folder(c), d.id).path) }
        save()
        wake(c)
    }

    fun pause(c: Context, id: String) { change(id) { if (it.state == DlState.Done) it else it.copy(state = DlState.Paused) }; DownloadService.stopCurrent(id) }
    fun resume(c: Context, id: String) { change(id) { if (it.state == DlState.Done) it else it.copy(state = DlState.Queued, error = null) }; wake(c) }

    fun delete(c: Context, id: String) {
        DownloadService.stopCurrent(id)
        _all.value.firstOrNull { it.id == id }?.let { d -> runCatching { File(d.file).delete(); File(d.file + ".part").delete() } }
        _all.update { l -> l.filterNot { it.id == id } }
        save()
    }

    /** Where you stopped watching it ([watched]: to the end). Kept, and marked to tell the server if it couldn't be told. */
    fun watched(c: Context, id: String, positionMs: Long, durationMs: Long, reported: Boolean) {
        change(id) { it.copy(positionMs = positionMs, durationMs = durationMs.takeIf { d -> d > 0 } ?: it.durationMs, unreported = !reported) }
        val end = durationMs > 0 && positionMs >= durationMs * 0.95
        if (end && deleteWatched(c) && reported) delete(c, id)
    }

    fun markReported(id: String) = change(id) { it.copy(unreported = false) }

    /** Bytes the finished and part-done files take. */
    fun usedBytes(): Long = _all.value.sumOf { d -> File(d.file).length() + File(d.file + ".part").length() }

    internal fun change(id: String, persist: Boolean = true, f: (Download) -> Download) {
        _all.update { l -> l.map { if (it.id == id) f(it) else it } }
        save(force = persist)
    }

    private var lastSave = 0L
    internal fun save(force: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSave < 5_000) return
        lastSave = now
        if (!::app.isInitialized) return
        runCatching {
            val tmp = File(app.filesDir, "downloads.json.tmp")
            tmp.writeText(write(_all.value))
            tmp.renameTo(listFile(app))
        }.onFailure { Log.w("Downloads", "couldn't save the list: ${it.message}") }
    }

    fun wake(c: Context) {
        if (_all.value.none { it.state == DlState.Queued }) return
        runCatching {
            val i = Intent(c, DownloadService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }.onFailure { Log.w("Downloads", "couldn't start: ${it.message}") }
    }

    // ---- the list as JSON (org.json: small and stable)

    private fun write(l: List<Download>): String = JSONArray().apply {
        l.forEach { d ->
            put(JSONObject().apply {
                put("id", d.id); put("title", d.title); put("line", d.line ?: ""); put("poster", d.poster ?: ""); put("type", d.type.name)
                put("itemKey", d.itemKey); put("source", d.source); put("ref", d.ref); put("original", d.original)
                d.plexMedia?.let { put("plexMedia", it) }; d.sourceId?.let { put("sourceId", it) }
                put("file", d.file); put("total", d.total); put("done", d.done); put("state", d.state.name); put("error", d.error ?: "")
                put("addedAt", d.addedAt); put("positionMs", d.positionMs); put("durationMs", d.durationMs); put("unreported", d.unreported)
                d.watch?.let { w ->
                    put("watch", JSONObject().apply {
                        w.plexRatingKey?.let { put("plex", it) }; w.serverSource?.let { put("ss", it) }; w.serverItemId?.let { put("si", it) }
                        w.tmdbId?.let { put("tmdb", it) }; w.imdbId?.let { put("imdb", it) }; w.season?.let { put("s", it) }; w.episode?.let { put("e", it) }
                    })
                }
            })
        }
    }.toString()

    private fun read(f: File): List<Download> {
        if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            runCatching {
                val type = MediaType.valueOf(o.getString("type"))
                fun s(k: String) = o.optString(k).ifEmpty { null }
                val w = o.optJSONObject("watch")?.let { j ->
                    fun js(k: String) = j.optString(k).ifEmpty { null }
                    fun ji(k: String) = if (j.has(k)) j.optInt(k) else null
                    WatchTarget(type, plexRatingKey = js("plex"), serverSource = js("ss"), serverItemId = js("si"), tmdbId = ji("tmdb"), imdbId = js("imdb"), season = ji("s"), episode = ji("e"))
                }
                Download(
                    id = o.getString("id"), title = o.getString("title"), line = s("line"), poster = s("poster"), type = type,
                    itemKey = o.getString("itemKey"), source = o.getString("source"), ref = o.getString("ref"), original = o.optBoolean("original"),
                    plexMedia = if (o.has("plexMedia")) o.optInt("plexMedia") else null, sourceId = s("sourceId"),
                    file = o.optString("file"), total = o.optLong("total"), done = o.optLong("done"),
                    state = runCatching { DlState.valueOf(o.optString("state")) }.getOrDefault(DlState.Queued), error = s("error"),
                    addedAt = o.optLong("addedAt"), positionMs = o.optLong("positionMs"), durationMs = o.optLong("durationMs"),
                    unreported = o.optBoolean("unreported"), watch = w,
                )
            }.getOrNull()
        }
    }
}

/**
 * The background work: one download at a time with a notification showing how far it's got, until none is left
 * waiting. Waits (and says so) while there's no Wi-Fi when Wi-Fi only is on.
 */
@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var repo: CatalogRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(true).build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Downloads.init(this)
        startForegroundNow(notification("Downloads", "Starting…", 0))
        if (loop?.isActive != true) loop = scope.launch { runAll(); stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.coroutineContext[Job]?.cancel(); super.onDestroy() }

    private fun startForegroundNow(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTE_ID, n)
    }

    private fun notification(title: String, text: String, percent: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text)
            .setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100, percent, percent <= 0)
            .setContentIntent(open)
            .build()
    }

    private fun show(n: Notification) = getSystemService(NotificationManager::class.java).notify(NOTE_ID, n)

    private fun onWifi(): Boolean {
        if (!Downloads.wifiOnly(this)) return true
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private suspend fun runAll() {
        while (scope.isActive) {
            val next = Downloads.all.value.firstOrNull { it.state == DlState.Queued } ?: return
            if (!onWifi()) {
                Downloads.change(next.id) { it.copy(state = DlState.WaitingWifi) }
                show(notification("Waiting for Wi-Fi", next.title, 0))
                while (scope.isActive && !onWifi() && Downloads.all.value.any { it.id == next.id && it.state == DlState.WaitingWifi }) delay(15_000)
                Downloads.change(next.id) { if (it.state == DlState.WaitingWifi) it.copy(state = DlState.Queued) else it }
                continue
            }
            current = next.id
            runCatching { fetch(next) }.onFailure { e ->
                Log.w("Downloads", "${next.title}: ${e.message}")
                Downloads.change(next.id) { if (it.state == DlState.Running) it.copy(state = DlState.Failed, error = "Couldn't download: ${e.message ?: "connection lost"}") else it }
            }
            current = null
        }
    }

    private suspend fun fetch(d: Download) {
        Downloads.change(d.id) { it.copy(state = DlState.Running, error = null) }
        show(notification(d.title, "Asking the server…", 0))
        val src = repo.downloadSource(d.source, d.ref, d.original, d.plexMedia, d.sourceId)
            ?: throw IllegalStateException("the server didn't offer this file")
        val part = File(d.file + ".part")
        // An original resumes where it stopped; a smaller copy is made as it goes, so it starts again.
        val from = if (d.original && part.exists()) part.length() else 0L
        if (!d.original) part.delete()
        val req = Request.Builder().url(src.url).apply {
            src.headers.forEach { (k, v) -> header(k, v) }
            if (from > 0) header("Range", "bytes=$from-")
        }.build()
        val call = client.newCall(req)
        currentCall = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("the server said ${resp.code}")
                val append = from > 0 && resp.code == 206
                val body = resp.body ?: throw IllegalStateException("nothing came")
                val expected = src.bytes?.takeIf { it > 0 } ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) from else 0) ?: 0L
                Downloads.change(d.id) { it.copy(total = expected, durationMs = src.durationMs ?: it.durationMs) }
                RandomAccessFile(part, "rw").use { out ->
                    var written = if (append) from else 0L
                    out.setLength(written); out.seek(written)
                    val buf = ByteArray(256 * 1024)
                    var lastNote = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            written += n
                            val now = System.currentTimeMillis()
                            if (now - lastNote > 1_000) {
                                lastNote = now
                                val state = Downloads.all.value.firstOrNull { it.id == d.id }?.state
                                if (state != DlState.Running) throw StoppedException()
                                if (!onWifi()) throw IllegalStateException("Wi-Fi lost")
                                val total = maxOf(expected, written)
                                // (Kept on disk every few seconds, not every second.)
                                Downloads.change(d.id, persist = false) { it.copy(done = written, total = total) }
                                val pct = if (total > 0) (written * 100 / total).toInt() else 0
                                show(notification(d.title, "%.1f of %s".format(written / 1e9, if (total > 0) "%.1f GB".format(total / 1e9) else "?"), pct))
                            }
                        }
                    }
                    // Done: the file in its place (with its type, for the player).
                    val final = File(d.file + "." + src.ext.lowercase().ifEmpty { "mkv" })
                    part.renameTo(final)
                    Downloads.change(d.id) { it.copy(state = DlState.Done, done = written, total = written, file = final.path) }
                    Log.i("Downloads", "${d.title}: done, ${written / 1_000_000} MB")
                }
            }
        } catch (_: StoppedException) {
            Log.i("Downloads", "${d.title}: paused or removed")
        } catch (e: Exception) {
            val state = Downloads.all.value.firstOrNull { it.id == d.id }?.state
            if (state == DlState.Running && e.message == "Wi-Fi lost") Downloads.change(d.id) { it.copy(state = DlState.Queued) }
            else if (state == DlState.Running) throw e
        } finally {
            currentCall = null
            // (Plex: the conversion stopped on the server too.)
            src.stopUrl?.let { u -> runCatching { client.newCall(Request.Builder().url(u).build()).execute().close() } }
        }
    }

    private class StoppedException : Exception()

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTE_ID = 7301
        @Volatile private var current: String? = null
        @Volatile private var currentCall: okhttp3.Call? = null
        /** Paused or removed while it's the one downloading: let go of the connection now. */
        fun stopCurrent(id: String) { if (current == id) runCatching { currentCall?.cancel() } }
    }
}
