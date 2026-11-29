package io.github.petebutty.viewarr.data.media

import android.content.Context

/**
 * Which IPTV film / series a title is on Dispatcharr's on-demand list (or that it isn't there), as found by searching
 * the list by name: remembered for [KEEP_MS], on the box, so it isn't searched again every time Home or Movies opens
 * (60 to 120 name searches each time) or after a restart. 2026-11-28.
 */
internal object VodIdMemory {
    private const val KEEP_MS = 12 * 3_600_000L
    private const val PREFS = "vod_ids"
    /** Saved as "id|time" (id -1: not on the list). */
    private val mem = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()
    @Volatile private var loaded = false

    fun key(type: MediaType, title: String, year: Int?, tmdbId: Int?) = "${type.name}|${title.lowercase()}|${year ?: ""}|${tmdbId ?: ""}"

    /** null: not known (search); -1: known not to be there; else the list's id. */
    fun get(context: Context, key: String): Int? {
        load(context)
        val (id, at) = mem[key] ?: return null
        if (System.currentTimeMillis() - at > KEEP_MS) { mem.remove(key); return null }
        return id
    }

    fun put(context: Context, key: String, id: Int?) {
        load(context)
        val now = System.currentTimeMillis()
        mem[key] = (id ?: -1) to now
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(key, "${id ?: -1}|$now").apply()
        // (Old answers cleared out now and then, so the file stays small.)
        if (mem.size % 200 == 0) prune(context)
    }

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val now = System.currentTimeMillis()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                val parts = (v as? String)?.split('|') ?: return@forEach
                val id = parts.getOrNull(0)?.toIntOrNull() ?: return@forEach
                val at = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                if (now - at <= KEEP_MS) mem[k] = id to at
            }
            loaded = true
        }
    }

    private fun prune(context: Context) {
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.all.filter { (_, v) -> ((v as? String)?.substringAfter('|')?.toLongOrNull() ?: 0L) < now - KEEP_MS }.keys
        if (old.isNotEmpty()) prefs.edit().apply { old.forEach { remove(it) } }.apply()
    }
}
