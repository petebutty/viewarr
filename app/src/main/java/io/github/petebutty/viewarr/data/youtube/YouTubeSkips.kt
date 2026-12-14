package io.github.petebutty.viewarr.data.youtube

import io.github.petebutty.viewarr.data.media.SkipMarker
import io.github.petebutty.viewarr.data.settings.SkipMode

/**
 * SponsorBlock's parts of a YouTube video (community-marked, the same list SmartTube skips), for videos played through
 * Viewarr Tube. Each kind: skipped by itself, a Skip button, or left alone (Settings → Playback → YouTube). They go to
 * the players as skip markers, so they get the films' Skip pill and "skipped · OK to watch it" note (IntroSkip).
 */
object YouTubeSkips {
    /**
     * [id]: SponsorBlock's name for it. [pill]: on the pill ("Skip sponsor", "Sponsor skipped"). [colour]: its mark on
     * the seek bar (SponsorBlock's own colours, as SmartTube and the browser extension show them).
     */
    class Kind(val id: String, val title: String, val pill: String, val about: String, val default: SkipMode, val colour: Long)

    /** The highlight: SponsorBlock's "best bit" of a video, one moment rather than a part. Offered as a jump near the start. */
    // (SponsorBlock's "highlight" isn't used: no Jump to highlight. Removed 2026-12-13, SmartTube's main features only.)
    /** How long into a video "Jump to highlight" stays offered. */

    val kinds = listOf(
        Kind("sponsor", "Sponsors", "Sponsor", "Paid promotions and adverts read out in the video.", SkipMode.Auto, 0xFF00D400),
        Kind("selfpromo", "Self-promotion", "Self-promotion", "The creator plugging their own merch, Patreon or other channels.", SkipMode.Auto, 0xFFFFFF00),
        Kind("interaction", "Subscribe reminders", "Reminder", "\"Like and subscribe\" and other reminders to do something.", SkipMode.Auto, 0xFFCC00FF),
        Kind("intro", "Intros", "Intro", "Intro animations and openings with nothing in them.", SkipMode.Button, 0xFF00FFFF),
        Kind("outro", "End cards", "End cards", "End screens and credits at the end of a video.", SkipMode.Button, 0xFF0202ED),
        Kind("preview", "Previews and recaps", "Preview", "What's coming up later, or what happened in earlier videos.", SkipMode.Button, 0xFF008FD6),
        Kind("filler", "Filler", "Filler", "Tangents and jokes away from what the video is about.", SkipMode.Button, 0xFF7300FF),
        Kind("music_offtopic", "Non-music in music videos", "Non-music", "The talking and other non-music parts of music videos.", SkipMode.Button, 0xFFFF9900),
    )

    /** Each playing video's parts, by its stream address (the player reads them as they come, a moment after it starts). */
    val found = androidx.compose.runtime.mutableStateMapOf<String, List<YouTubeEngine.Segment>>()

    /** Its setting's key in Settings → Playback. */
    fun key(id: String) = "yt_skip_$id"

    /** The engine's segments (JSON from Viewarr Tube) as skip markers, with each kind's chosen mode. */
    fun markers(segments: List<YouTubeEngine.Segment>, modes: Map<String, SkipMode>): List<SkipMarker> =
        segments.mapNotNull { s ->
            val kind = kinds.firstOrNull { it.id == s.category } ?: return@mapNotNull null
            val mode = modes[kind.id] ?: kind.default
            when {
                mode == SkipMode.Off -> null
                // ("mute" parts aren't skipped: the video carries on, only its sound goes: [muted].)
                (s.action != null && s.action != "skip") || s.endMs <= s.startMs -> null
                else -> SkipMarker(SkipMarker.Kind.Segment, s.startMs, s.endMs, label = kind.pill, mode = mode)
            }
        }.sortedBy { it.startMs }

    /** In a part marked "mute" (only the sound should go) whose kind isn't set to Off: the player goes quiet there. */
    fun muted(segments: List<YouTubeEngine.Segment>, modes: Map<String, SkipMode>, positionMs: Long): Boolean =
        segments.any { s ->
            s.action == "mute" && positionMs >= s.startMs && positionMs < s.endMs &&
                kinds.firstOrNull { it.id == s.category }?.let { (modes[it.id] ?: it.default) != SkipMode.Off } == true
        }

    /** Where each part is, for the seek bar's coloured marks (every kind there is, whatever it's set to). */
    fun seekMarks(segments: List<YouTubeEngine.Segment>, durationMs: Long): List<SeekMark> =
        if (durationMs <= 0) emptyList() else segments.mapNotNull { s ->
            val kind = kinds.firstOrNull { it.id == s.category } ?: return@mapNotNull null
            val from = (s.startMs.toFloat() / durationMs).coerceIn(0f, 1f)
            // (The highlight is a moment: a short tick.)
            val to = (s.endMs.toFloat() / durationMs).coerceIn(from, 1f)
            SeekMark(from, to, androidx.compose.ui.graphics.Color(kind.colour))
        }

    /** A coloured stretch of the seek bar: [from] to [to] as fractions of the video. */
    class SeekMark(val from: Float, val to: Float, val colour: androidx.compose.ui.graphics.Color)
}
