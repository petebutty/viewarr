package io.github.petebutty.viewarr.ui.settings

import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.data.media.MediaRow

/**
 * Privacy mode (2026-12-10): while a shared look's screenshots are taken (LookShots), the app draws stand-ins for
 * anything personal, so a shared screenshot never carries anyone's details: channels as "Channel 1…" (no logos, no
 * groups), libraries as "Library", and no Continue watching, watchlists or history. Posters, colours and the layout stay.
 */
object Privacy {
    val on: Boolean get() = LookShots.capturing

    fun channels(list: List<ChannelListItem>): List<ChannelListItem> = if (!on) list else
        list.mapIndexed { i, c -> c.copy(name = "Channel ${i + 1}", number = (i + 1).toDouble(), logoId = null, logoUrl = null, groupName = null) }

    /** A row about what this person watches or keeps (Continue watching, watchlists, Trakt), or named after their library. */
    fun personal(row: MediaRow): Boolean {
        val id = row.id
        return id.endsWith("-going") || id.startsWith("trakt-") || id.contains("watchlist") || id.contains("-favourites") ||
            id.startsWith("librow-") || id.startsWith("justadded-") || id.contains("continue") || id.contains("resume") || id.contains("history")
    }

    fun rows(list: List<MediaRow>): List<MediaRow> = if (!on) list else list.filterNot(::personal)

    fun library(name: String): String = if (on) "Library" else name
}
