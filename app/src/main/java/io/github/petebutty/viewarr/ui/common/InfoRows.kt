package io.github.petebutty.viewarr.ui.common

import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * The rows under the info bars (Down from the buttons): which ones each player shows and in what order, chosen in
 * Settings → Appearance → Info bar & controls → Rows under the info bar (one list for live TV, one for films &
 * shows). They stack as scrolling preview rows: the one you're on, the next peeking in below; rows above slide away.
 *
 * Kept with the appearance settings like the bar's buttons: the order as ids ("rows_live" / "rows_film"), and each
 * row's on / off as a mark in the "switched off" list ("rows:<player>:<id>" for rows on unless switched off,
 * "rows:<player>:+<id>" for rows off unless switched on).
 */
object InfoRows {
    const val LIVE = "live"
    const val FILM = "film"

    /** One kind of row: which players can have it, and whether it's there without being chosen. */
    enum class Kind(val id: String, val label: String, val about: String, val live: Boolean, val film: Boolean, val onLive: Boolean = false, val onFilm: Boolean = false) {
        NEXT("next", "Episodes", "The season playing, opening on the episode you're watching (episodes only).", live = false, film = true, onFilm = true),
        // (One Continue watching, the same list as everywhere: ContinueList. The per-source rows (IPTV, Trakt,
        // servers) went 2026-12-02; one of them switched on counts as this one: shown().)
        CONTINUE("continue", "Continue watching", "Shows you're part way through and the next episode of the shows you're watching, newest first (films too with Continue watching's Include films). From Trakt when it's connected, else your servers.", live = true, film = true),
        RECENT_CHANNELS("recent_channels", "Recent channels", "The channels you watched last, with what's on now.", live = true, film = true, onLive = true),
        FAVOURITES("favourites", "Favourite channels", "Your ★ favourites, with what's on now.", live = true, film = true),
        ON_NOW("on_now", "On now in this group", "What's on the other channels of the group you're watching.", live = true, film = false),
        COMING_UP("coming_up", "Coming up on this channel", "The next programmes on the channel you're watching.", live = true, film = false),
        // (Films and shows you play only: they're known by their id, so the cast is right. On live TV the film had to be
        // guessed from the guide's title, and "It" (1990) got the 2017 film's cast: taken off live TV, 2026-11-30.)
        // (Off until chosen, 2026-12-02: which rows show is the user's choice, not the app's; it had been on for everyone.)
        CAST("cast", "Cast and their films", "The lead actors of the film or show playing, with their photos. Rest on one and that actor's other films and shows are listed in the row below.", live = false, film = true),
        RECORDINGS("recordings", "Recordings", "Your latest recordings.", live = true, film = true),
        RECENTLY_ADDED("recent_added", "Recently added", "The newest films and shows on your servers.", live = true, film = true),
        WATCHLIST("watchlist", "Your watchlist", "Your Trakt watchlist.", live = true, film = true),
        SIMILAR("similar", "More like this", "Films or shows like the one playing.", live = false, film = true),
        // YouTube videos only (Viewarr Tube): these rows show only while a YouTube video plays, in place of the film rows.
        YT_RECOMMENDED("yt_recommended", "YouTube: recommended", "Videos YouTube suggests for the one playing. Only when watching a YouTube video.", live = false, film = true, onFilm = true),
        YT_CHANNEL("yt_channel", "YouTube: more from the channel", "More videos from the channel of the one playing. Only when watching a YouTube video.", live = false, film = true, onFilm = true);

        fun allowed(player: String) = if (player == LIVE) live else film
        fun default(player: String) = if (player == LIVE) onLive else onFilm
    }

    fun kinds(player: String) = Kind.entries.filter { it.allowed(player) }

    /** Whether [kind] is shown under [player]'s bar. */
    fun shown(player: String, kind: Kind): Boolean {
        if (!kind.allowed(player)) return false
        // Before this list existed, live TV's recent channels had their own switch (Info bar: recent channels).
        if (player == LIVE && kind == Kind.RECENT_CHANNELS && AppColors.palette.opt(UiOpts.INFOBAR_RECENT) == 1 &&
            AppColors.palette.shows("rows:$player:${kind.id}")) return false
        if (kind == Kind.CONTINUE && OLD_CONTINUE.any { !AppColors.palette.shows("rows:$player:+$it") }) return true
        return if (kind.default(player)) AppColors.palette.shows("rows:$player:${kind.id}") else !AppColors.palette.shows("rows:$player:+${kind.id}")
    }

    /** The per-source Continue watching rows there were before 2026-12-02 (switched on: Continue watching shows). */
    private val OLD_CONTINUE = listOf("continue_iptv", "continue_trakt", "continue_servers")

    /** Switches [kind] on / off for [player]; [setPart] is the appearance store's setTitlePart, [setOpt] its UiOpts setter. */
    fun setShown(player: String, kind: Kind, show: Boolean, setPart: (String, Boolean) -> Unit, setOpt: (String, Int) -> Unit = { _, _ -> }) {
        // (Switching Continue watching off clears the old per-source rows too, or they'd keep it on.)
        if (kind == Kind.CONTINUE && !show) OLD_CONTINUE.forEach { setPart("rows:$player:+$it", true) }
        if (kind.default(player)) setPart("rows:$player:${kind.id}", show) else setPart("rows:$player:+${kind.id}", !show)
        if (player == LIVE && kind == Kind.RECENT_CHANNELS && show) setOpt(UiOpts.INFOBAR_RECENT, 0)
    }

    /** [player]'s rows in your order (every kind it can have): the ones switched on first, then the rest. */
    fun ordered(player: String): List<Kind> {
        val saved = PendingOrder.get("rows_$player", AppColors.palette.barOrder["rows_$player"].orEmpty())
        val all = kinds(player)
        // (Your saved order, then the rows not placed yet as listed above: Episodes first. A row switched on joins the
        // end of the ones already on, toggledOrder.)
        val base = saved.mapNotNull { id -> all.firstOrNull { it.id == id } } + all.filter { it.id !in saved }
        return base.filter { shown(player, it) } + base.filterNot { shown(player, it) }
    }

    /**
     * The order with [kind] switched on or off: on, it joins the end of the rows switched on (it jumps up the list);
     * off, it goes to the top of the rest (the same place either way). Save it with saveBarOrder("rows_<player>"). Its
     * new place is the number of other rows switched on.
     */
    fun toggledOrder(player: String, kind: Kind): List<String> {
        val all = ordered(player)
        val picked = all.filter { it != kind && shown(player, it) }
        val rest = all.filter { it != kind && !shown(player, it) }
        val ids = (picked + kind + rest).map { it.id }
        PendingOrder.set("rows_$player", ids)
        return ids
    }

    /** The rows switched on, in order. */
    fun active(player: String): List<Kind> = ordered(player).filter { shown(player, it) }

    /** The order with [kind] moved one place ([dir] -1 up, 1 down); null at an end. Saved with saveBarOrder("rows_<player>"). */
    fun moved(player: String, kind: Kind, dir: Int): List<String>? {
        val ids = ordered(player).map { it.id }.toMutableList()
        val i = ids.indexOf(kind.id); val j = i + dir
        if (i < 0 || j !in ids.indices) return null
        // (Within its own half: a row switched on can't move in among the ones switched off, where ordered() put it straight
        // back while the screen's marker moved on to another row.)
        val on = active(player).size
        if ((i < on) != (j < on)) return null
        java.util.Collections.swap(ids, i, j)
        PendingOrder.set("rows_$player", ids)
        return ids
    }
}
