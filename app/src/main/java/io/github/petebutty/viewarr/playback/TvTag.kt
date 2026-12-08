package io.github.petebutty.viewarr.playback

/**
 * This TV's live streams' name on the server: "Viewarr/<ver> tv-<tag>", a tag made fresh each time the app starts.
 * Every TV sent the same "Viewarr/0.7", so letting go of a channel nobody else watched (releaseLeft) took another
 * TV's connection for its own and stopped that TV's channel (2026-12-08). The tag tells this TV's streams apart.
 */
object TvTag {
    val id: String = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
    /** ExoPlayer's live streams. */
    val exo = "Viewarr/0.7 tv-$id"
    /** mpv's live streams. */
    val mpv = "Viewarr/0.9 tv-$id"
    /** One of this TV's own live streams. */
    fun mine(agent: String) = agent == exo || agent == mpv
}
