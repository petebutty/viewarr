package io.github.petebutty.viewarr.playback

/**
 * Dispatcharr's provider accounts (names, and how many connections each allows) change rarely, and the full list is
 * about 160 KB: read once and kept on the box for [KEEP_MS], not on every channel change. How many connections are in
 * use right now comes from the small live status call instead (PlaybackViewModel.accounts). Read again at once when the
 * user refreshes the channels and guide (Settings → Refresh channels & guide). 2026-11-28.
 */
object ProviderList {
    const val KEEP_MS = 12 * 3_600_000L
    const val PREFS = "provider_list"

    /** Bumped by a refresh the user asked for: the kept copy is read again. */
    @Volatile var asked = 0L
        private set

    fun refreshAsked() { asked = System.currentTimeMillis() }
}
