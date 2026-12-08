package io.github.petebutty.viewarr.ui.media

import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.sync.WatchSource
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * Continue watching, one list everywhere (2026-12-02, both TV apps: Previewarr's home, Viewarr's pages, the rows under
 * the info bar, Android TV's home screen). Part-watched episodes and next episodes together, one card a show.
 *
 * Where it comes from, one place only: Trakt when it's connected (every play is sent there, so it knows where you are
 * wherever you watched); else your servers' own lists (with this box's IPTV record); else this box's record.
 *
 * The order: each show by its latest moment, newest first: when you last watched it (a part-watched episode, or the
 * one after the last you finished), or when a new episode came out for a show you were up to date with. Not first
 * for part-watched: something given up halfway sinks by itself (and Drop show takes it off). Shows not watched for two
 * months drop off; finished means 80% (the card moves on to the next episode). Films only with Settings' switch on.
 */
object ContinueList {
    private const val TWO_MONTHS = 60L * 86_400_000L

    /** Films in it too (Settings: Continue watching → Include films; off to start with: TV shows only). */
    val filmsOn get() = AppColors.palette.opt(UiOpts.CONTINUE_FILMS) == 1

    /**
     * One type's list. [trakt]: Trakt's next episodes (shows) or nothing (films); [paused]: Trakt's paused points;
     * [servers]: the servers' On deck / resume; [local]: this box's record (IPTV); [newEps]: new episodes of the shows
     * you watch (each with when it arrived). [finished]: a card that's really done (watched elsewhere, 80% through).
     */
    fun build(
        type: MediaType, trakt: List<MediaItem>, paused: List<MediaItem>, servers: List<MediaItem>, local: List<MediaItem>,
        newEps: List<MediaItem>, finished: (MediaItem) -> Boolean, now: Long = System.currentTimeMillis(),
    ): List<MediaItem> {
        val base = when {
            // Trakt alone only while every play is sent there. With Trakt linked but Send plays to Trakt off, what's
            // watched in the app never reaches it: Trakt's list with your servers' and this box's own (2026-12-03: a
            // film paused in the app went missing from the list).
            WatchSource.sendToTrakt -> paused + trakt
            WatchSource.hasTrakt -> paused + trakt + servers + local
            WatchSource.hasServer -> servers + local
            else -> local
        }.filter { it.type == type && !finished(it) }
        val best = LinkedHashMap<String, MediaItem>()
        fun put(i: MediaItem) {
            val k = showKey(i)
            val cur = best[k]
            best[k] = if (cur == null) i else merge(cur, i)
        }
        base.forEach(::put)
        // A new episode: the show comes up to when it arrived, when it's the one you're up to (you were up to date
        // with the show); a show you're behind on keeps its own episode and date. A show not in the list: its own card.
        if (type == MediaType.Show) newEps.filter { !finished(it) }.forEach { n ->
            val k = showKey(n)
            val cur = best[k]
            if (cur == null) best[k] = n
            else if (cur.nextSeason == n.nextSeason && cur.nextEpisode == n.nextEpisode && (n.lastWatchedAt ?: 0L) > (cur.lastWatchedAt ?: 0L))
                best[k] = cur.copy(lastWatchedAt = n.lastWatchedAt)
        }
        // (Removed from Continue watching on this box and not watched since: kept off, whichever source still lists it.)
        return best.values.filter { (now - (it.lastWatchedAt ?: 0L) < TWO_MONTHS || it.lastWatchedAt == null) && !ContinueRemoved.hides(it) }
            .sortedByDescending { it.lastWatchedAt ?: 0L }
    }

    /** Shows (and films, with the switch on) together, newest moment first. */
    fun together(shows: List<MediaItem>?, films: List<MediaItem>?): List<MediaItem> =
        (shows.orEmpty() + if (filmsOn) films.orEmpty() else emptyList()).sortedByDescending { it.lastWatchedAt ?: 0L }.distinctBy { it.key }

    private fun showKey(i: MediaItem) = i.type.name + ":" + (i.tmdbId?.let { "tmdb:$it" } ?: i.imdbId?.takeIf { it.isNotBlank() }?.let { "imdb:$it" } ?: i.title.lowercase())

    /**
     * Two cards for one show: the episode further on (or the part-watched one, for the same episode, with its progress),
     * dated by the later moment of the two.
     */
    private fun merge(a: MediaItem, b: MediaItem): MediaItem {
        val at = maxOf(a.lastWatchedAt ?: 0L, b.lastWatchedAt ?: 0L).takeIf { it > 0 }
        fun ep(i: MediaItem) = (i.nextSeason ?: 0) * 10_000 + (i.nextEpisode ?: 0)
        val keep = when {
            a.type != MediaType.Show -> if ((b.lastWatchedAt ?: 0L) > (a.lastWatchedAt ?: 0L)) b else a
            ep(a) == ep(b) -> if (a.progress != null || b.progress == null) a else b
            ep(b) > ep(a) -> b
            else -> a
        }
        return keep.copy(lastWatchedAt = at, progress = keep.progress ?: listOf(a, b).firstOrNull { ep(it) == ep(keep) && it.progress != null }?.progress)
    }
}
