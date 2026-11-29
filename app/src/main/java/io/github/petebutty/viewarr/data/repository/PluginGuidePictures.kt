package io.github.petebutty.viewarr.data.repository

import io.github.petebutty.viewarr.data.remote.services.HttpJson
import io.github.petebutty.viewarr.data.session.Session
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The TV guide's programme pictures as the Viewarr plugin works them out (its "Guide pictures" function,
 * viewarr_guide_pictures): one list for the house's main channel groups, so the guide needn't ask Dispatcharr channel
 * by channel while it's scrolled (thousands of requests an hour, all again after a restart). Read when the guide first
 * wants a picture and again at most every [RECHECK_MS]; channels it doesn't cover (other groups, or no plugin) are still
 * looked up by [GuideRepository] itself. 2026-11-28.
 */
@Singleton
class PluginGuidePictures @Inject constructor(private val http: HttpJson) {

    /** What the list says about one programme: [url] its picture, null when the plugin knows it has none. */
    class Hit(val url: String?)

    private class Pictures(val at: Long, val fromS: Long, val toS: Long, val byChannel: Map<String, Map<Long, String>>)

    @Volatile private var pictures: Pictures? = null
    @Volatile private var checkedAt = 0L
    @Volatile private var server: String? = null
    private val mutex = Mutex()

    /** The list read again if it's been a while (or the server changed); a missing list (no plugin, or switched off)
     *  leaves every channel to be looked up as before. */
    suspend fun refresh(session: Session) = mutex.withLock {
        val now = System.currentTimeMillis()
        if (server == session.serverUrl && now - checkedAt < RECHECK_MS) return@withLock
        checkedAt = now
        if (server != session.serverUrl) { pictures = null; server = session.serverUrl }
        val r = runCatching {
            http.get(session.serverUrl.trimEnd('/') + "/api/accounts/users/me/app-data/$KEY/", mapOf("X-API-Key" to session.apiKey))
        }.getOrNull() ?: return@withLock
        if (r.code == 404) { pictures = null; return@withLock }
        val o = (r.body as? JsonObject)?.takeIf { r.code in 200..299 } ?: return@withLock
        // (Dispatcharr's app-data answer: the value itself, or wrapped in "value".)
        val v = (o["value"] as? JsonObject) ?: o
        val at = (v["at"] as? JsonPrimitive)?.longOrNull ?: return@withLock
        if (pictures?.at == at) return@withLock
        pictures = runCatching { parse(v, at) }.getOrNull()
    }

    /** [rawStartMs]: the programme's start as Dispatcharr has it (the guide's own offset taken back off). Null: not
     *  covered by the list, so look it up yourself. */
    fun lookup(tvgId: String, rawStartMs: Long): Hit? {
        val p = pictures ?: return null
        val ch = p.byChannel[tvgId] ?: return null
        val s = rawStartMs / 1000
        // (A programme still on that began before the list's start is in it too, so it's looked for by its start
        // first; past the list's end it isn't known.)
        ch[s / 60]?.let { return Hit(it) }
        // (Outside the list's window either way: not known, so looked up as before. Before its start, catch-up
        // programmes from yesterday were taken as "no picture" for good. Code review, 2026-11-29.)
        if (s > p.toS || s < p.fromS) return null
        return Hit(null)
    }

    private fun parse(v: JsonObject, at: Long): Pictures {
        val fromS = (v["from"] as JsonPrimitive).longOrNull ?: error("no from")
        val toS = (v["to"] as JsonPrimitive).longOrNull ?: error("no to")
        val fixes = (v["x"] as? JsonArray).orEmpty().map { f ->
            val a = f as JsonArray
            (a[0] as JsonPrimitive).content to (a[1] as JsonPrimitive).content
        }
        val which = (v["g"] as? JsonArray).orEmpty().map { (it as JsonPrimitive).intOrNull ?: 0 }
        val urls = (v["u"] as? JsonArray).orEmpty().mapIndexed { i, u ->
            val (prefix, suffix) = fixes.getOrElse(which.getOrElse(i) { 0 }) { "" to "" }
            prefix + (u as JsonPrimitive).content + suffix
        }
        val baseMin = fromS / 60
        val byChannel = HashMap<String, Map<Long, String>>()
        (v["c"] as? JsonObject)?.forEach { (tvgId, list) ->
            val a = list as? JsonArray ?: return@forEach
            val m = HashMap<Long, String>(a.size / 2)
            var i = 0
            while (i + 1 < a.size) {
                val minute = (a[i] as JsonPrimitive).longOrNull
                val idx = (a[i + 1] as JsonPrimitive).intOrNull
                if (minute != null && idx != null) urls.getOrNull(idx)?.let { m[baseMin + minute] = it }
                i += 2
            }
            byChannel[tvgId] = m
        }
        return Pictures(at, fromS, toS, byChannel)
    }

    private companion object {
        const val KEY = "viewarr_guide_pictures"
        /** The plugin rebuilds it hourly (or when the guide changes): looked at again every 15 minutes. */
        const val RECHECK_MS = 15 * 60_000L
    }
}
