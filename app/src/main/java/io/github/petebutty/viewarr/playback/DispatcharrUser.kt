package io.github.petebutty.viewarr.playback

import io.github.petebutty.viewarr.data.remote.services.HttpJson
import io.github.petebutty.viewarr.data.remote.services.int
import io.github.petebutty.viewarr.data.session.Session
import java.util.concurrent.ConcurrentHashMap

/**
 * The signed-in Dispatcharr user's own details (users/me/, which every level may read): its level and stream limit,
 * read once per login. Null while unknown (not asked yet, the lookup failed, a playlist or IPTV login): callers then
 * behave as before, and a failed lookup is tried again after a minute.
 */
object DispatcharrUser {
    data class Me(val level: Int, val streamLimit: Int) {
        /** Dispatcharr's live stream status (proxy/ts/status) answers admins only. */
        val admin get() = level >= ADMIN_LEVEL
    }

    const val ADMIN_LEVEL = 10
    private const val RETRY_MS = 60_000L

    private val known = ConcurrentHashMap<String, Me>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    private fun key(s: Session) = "${s.serverUrl.trimEnd('/')}|${s.username}|${s.apiKey}"

    fun cached(s: Session?): Me? = s?.takeIf { !it.isDirect }?.let { known[key(it)] }

    suspend fun get(s: Session?, http: HttpJson): Me? {
        if (s == null || s.isDirect) return null
        val k = key(s)
        known[k]?.let { return it }
        failedAt[k]?.let { if (System.currentTimeMillis() - it < RETRY_MS) return null }
        val r = runCatching { http.get(s.serverUrl.trimEnd('/') + "/api/accounts/users/me/", mapOf("X-API-Key" to s.apiKey)) }.getOrNull()
        val level = r?.takeIf { it.code in 200..299 }?.body?.int("user_level")
        if (level == null) { failedAt[k] = System.currentTimeMillis(); return null }
        // (stream_limit: 0 or missing = no limit.)
        return Me(level, r.body.int("stream_limit")?.coerceAtLeast(0) ?: 0).also { known[k] = it; failedAt.remove(k) }
    }
}
