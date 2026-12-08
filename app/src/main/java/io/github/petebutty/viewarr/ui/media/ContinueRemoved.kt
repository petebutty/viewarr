package io.github.petebutty.viewarr.ui.media

import android.content.Context
import io.github.petebutty.viewarr.data.media.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Titles taken off Continue watching on this box, and when. A card stays off until it's watched again after that
 * (its last-watched moment is later). 2026-12-08: with Trakt linked, Remove said "Removed" but the show came straight
 * back, as Trakt's next-episode list is made from your watch history, which Remove doesn't change.
 */
object ContinueRemoved {
    private const val PREFS = "continue_removed"
    private const val KEEP_MS = 180L * 86_400_000L
    private var prefs: android.content.SharedPreferences? = null
    private val _state = MutableStateFlow<Map<String, Long>>(emptyMap())
    val state = _state.asStateFlow()

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val now = System.currentTimeMillis()
        _state.value = p.all.mapNotNull { (k, v) -> (v as? Long)?.takeIf { now - it < KEEP_MS }?.let { k to it } }.toMap()
    }

    /** The title's key: the same show or film whichever source's card it is. */
    fun key(i: MediaItem) = i.type.name + ":" + (i.tmdbId?.let { "tmdb:$it" } ?: i.imdbId?.takeIf { it.isNotBlank() }?.let { "imdb:$it" } ?: i.title.lowercase())

    fun add(i: MediaItem) {
        val now = System.currentTimeMillis()
        _state.value = _state.value + (key(i) to now)
        prefs?.edit()?.putLong(key(i), now)?.apply()
    }

    /** Off the list: removed, and not watched since. */
    fun hides(i: MediaItem, removed: Map<String, Long> = _state.value): Boolean {
        val at = removed[key(i)] ?: return false
        return (i.lastWatchedAt ?: 0L) <= at
    }
}
