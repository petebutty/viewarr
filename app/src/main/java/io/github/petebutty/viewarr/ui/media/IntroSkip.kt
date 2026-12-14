package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.theme.AppColors
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.petebutty.viewarr.ui.common.glass
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.media.SkipMarker
import io.github.petebutty.viewarr.data.settings.SkipMode
import io.github.petebutty.viewarr.data.media.EpisodeInfo
import io.github.petebutty.viewarr.ui.player.OsdPoster

/**
 * The episode after the one playing (found as it starts), for the players: Skip credits plays it, and its countdown
 * starts over the credits (Settings → Playback → Episodes). Null episode: none (a film, the last episode, unknown).
 */
object NextUp {
    var episode by mutableStateOf<EpisodeInfo?>(null)
    /** For which stream (its address), so a late answer for the previous episode is ignored. */
    var forUrl: String? = null
    var play: () -> Unit = {}
    /**
     * The season playing, every episode (then the start of the next season near its end): the Episodes row under the
     * film bar, opening on the one playing ([startAt]) so an earlier one missed is a Left away.
     */
    var upcoming by mutableStateOf<List<EpisodeInfo>>(emptyList())
    /** Where the playing episode is in [upcoming] (the row opens there, in the middle). */
    var startAt by androidx.compose.runtime.mutableIntStateOf(0)
    /** The episode playing (season, number): its card is marked ▶. */
    var current by mutableStateOf<Pair<Int, Int>?>(null)
    var playEpisode: (EpisodeInfo) -> Unit = {}
    /** The episode before the one playing (into the previous season at a season's start), for the Previous episode
     *  button; null: the first episode, or not a show. */
    var previous by mutableStateOf<EpisodeInfo?>(null)
    var playPrevious: () -> Unit = {}
    /** [upcoming] as the info bar's cards (the show's picture where an episode has none). */
    fun cards(): List<OsdPoster> = upcoming.map { ep ->
        OsdPoster(
            key = "ep-${ep.season}-${ep.number}",
            // Just the season and episode, and when it came out (no name or running time). ▶ the one playing.
            title = (if (current == ep.season to ep.number) "▶  " else "") + "S${ep.season} · E${ep.number}",
            subtitle = null,
            centred = true,
            note = released(ep.airDate),
            // (Hide spoilers: the ones still to watch show the show's picture.)
            image = (if (AppColors.palette.hideSpoilers && current != ep.season to ep.number) null else ep.still) ?: fallbackArt,
            fallbackImage = fallbackArt,
            unreleased = notOut(ep.airDate),
            onClick = { playEpisode(ep) },
        )
    }
    var fallbackArt: String? = null

    /** An air date still to come (no date: taken as out). */
    private fun notOut(airDate: String?): Boolean =
        runCatching { java.time.LocalDate.parse(airDate?.take(10)) }.getOrNull()?.isAfter(java.time.LocalDate.now()) == true

    /** When it came out ("18 Sep 2026"), or comes out ("Out Fri 20 Nov"), from the episode's air date. */
    private fun released(airDate: String?): String? {
        val d = runCatching { java.time.LocalDate.parse(airDate?.take(10)) }.getOrNull() ?: return null
        val today = java.time.LocalDate.now()
        return if (d.isAfter(today)) "Out " + d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK))
        else d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK))
    }
}

/**
 * Skip intro / Skip credits, for both players (Settings → Playback → Episodes). The server says where they are
 * (VodStream.markers). Button: a "Skip intro" pill while it's on; OK skips to its end. Auto: skipped as it starts,
 * with a few seconds to press OK and go back. Skipping the credits jumps to the end, so the next episode's countdown
 * starts (or a film ends).
 */
class IntroSkip {
    /** The marker whose Skip button is showing, or null. */
    var offered by mutableStateOf<SkipMarker?>(null)
        private set
    /** Skipped by itself: the "skipped · OK to watch it" note, until [undoUntil]. */
    var skipped by mutableStateOf<SkipMarker?>(null)
        private set
    /** The next episode's countdown over the end of this one: seconds left, or null when it isn't showing. */
    var nextIn by mutableStateOf<Int?>(null)
        private set
    /** Whether the credits pill means the next episode (there is one) rather than jumping to the end. */
    var creditsToNext by mutableStateOf(false)
        private set
    /** How far through the marked part on offer (0–1): the pill's progress line. */
    var offeredProgress by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    /** How much of the next episode's countdown is left (1 → 0): its ring. */
    var nextFraction by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set
    /**
     * The episode ended with one after it and nothing set to play it (Play next episode automatically off): the
     * "Play next episode?" card over the last frame. OK plays it; Back, or two minutes with no press, closes the film
     * as it would have ([askClose]).
     */
    var askNext by mutableStateOf(false)
        private set
    private var askClose: () -> Unit = {}
    private var undoUntil = 0L
    private var undoFrom = 0L
    private var nextLeftMs = -1L
    private var nextTotalMs = 1L
    private var lastTick = 0L
    private var nextCancelled = false
    private var nextDone = false
    private var declined = false
    /**
     * The next episode has been asked for (the countdown ran out, OK, the credits skipped on to it) and is being found:
     * this one reaching its end mustn't close the player, which stopped the search (2026-12-02: with a slow source the
     * film closed and the next one never played, or popped up seconds after).
     */
    val nextAsked get() = nextDone && !declined
    // Each marker is skipped by itself once: going back to watch it (or seeking into it) doesn't skip it again.
    private val autoDone = HashSet<Long>()
    // Pills put away with Back: not offered again for that marked part (a wrong marker can't keep one up).
    private val dismissed = HashSet<Long>()

    /** Back with a skip pill up: put it away for this marked part (true: there was one). */
    fun dismissPill(): Boolean {
        val m = offered ?: return false
        dismissed += m.startMs; offered = null
        return true
    }

    // (A YouTube part carries its own setting: Settings → Playback → YouTube.)
    private fun mode(m: SkipMarker, intro: SkipMode, credits: SkipMode) = m.mode ?: if (m.kind == SkipMarker.Kind.Intro) intro else credits

    /**
     * Called a few times a second while it plays. [hasNext]: the episode after this one is known (NextUp). [countdownMs]:
     * the next episode countdown (0 = Play next episode automatically is off); it starts with the credits, or that long
     * before the end when nothing marks them, and plays it ([onNext]) when it runs out.
     */
    fun update(
        markers0: List<SkipMarker>, positionMs: Long, durationMs: Long, intro: SkipMode, credits: SkipMode, seek: (Long) -> Unit,
        hasNext: Boolean = false, countdownMs: Long = 0, onNext: () -> Unit = {},
    ) {
        val now = System.currentTimeMillis()
        val tick = if (lastTick == 0L) 0L else (now - lastTick).coerceIn(0, 1_000)
        lastTick = now
        if (skipped != null && now > undoUntil) skipped = null
        creditsToNext = hasNext
        // "Play next episode?" is for the end: sought back from it (to watch again), it goes, and its 2-minute wait with
        // it (2026-12-08: it stayed up, and the wait closed the film mid-watch). It's asked again at the end.
        if (askNext && durationMs > 0 && positionMs < durationMs - 5_000) askNext = false
        // A marker running "to the end" (no end given): the end of the file.
        val markers = markers0.map { if (it.endMs <= 0 || (durationMs > 0 && it.endMs > durationMs)) it.copy(endMs = durationMs.coerceAtLeast(it.startMs + 1)) else it }
        // The next episode's countdown: from the credits (or near the end), counting only while it plays.
        if (hasNext && countdownMs > 0 && durationMs > 0 && !nextCancelled && !nextDone) {
            val creditsAt = markers.firstOrNull { it.kind == SkipMarker.Kind.Credits }?.startMs
            val startAt = creditsAt ?: (durationMs - countdownMs - 3_000).coerceAtLeast(0)
            if (positionMs >= startAt) {
                // Never longer than what's left (short credits): it has to finish before the episode does.
                if (nextLeftMs < 0) { nextLeftMs = minOf(countdownMs, (durationMs - positionMs - 1_500).coerceAtLeast(1)); nextTotalMs = nextLeftMs.coerceAtLeast(1) } else nextLeftMs -= tick
                nextFraction = (nextLeftMs.toFloat() / nextTotalMs).coerceIn(0f, 1f)
                if (nextLeftMs <= 0) { nextDone = true; nextIn = null; offered = null; onNext(); return }
                nextIn = ((nextLeftMs + 999) / 1_000).toInt()
            } else { nextLeftMs = -1; nextIn = null }
        } else nextIn = null
        // In a marked part (not its last second, where skipping would do nothing).
        val here = markers.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - 1_000 && mode(it, intro, credits) != SkipMode.Off && it.startMs !in dismissed &&
            (it.offerMs == null || positionMs < it.startMs + it.offerMs) }
        if (here == null) { offered = null; return }
        // The countdown is up: it takes the place of the credits button (OK plays the next episode there too).
        if (here.kind == SkipMarker.Kind.Credits && nextIn != null) { offered = null; return }
        // The next episode is already on its way (OK on the countdown, or it ran out): nothing more is offered over
        // these credits. (The "Next episode · OK" pill flashed up in the moment before the next one took over.)
        if (here.kind == SkipMarker.Kind.Credits && nextDone) { offered = null; return }
        if (mode(here, intro, credits) == SkipMode.Auto && here.startMs !in autoDone) {
            autoDone += here.startMs
            offered = null
            // The credits with an episode after this one: straight on to it.
            if (here.kind == SkipMarker.Kind.Credits && hasNext && !nextDone) { nextDone = true; onNext(); return }
            undoFrom = positionMs
            seek(here.endMs)
            // The credits end the episode, so there's nothing to go back to: only the intro (and a YouTube part) offers it.
            if (here.kind != SkipMarker.Kind.Credits) { skipped = here; undoUntil = now + 6_000 }
            return
        }
        offered = if (mode(here, intro, credits) == SkipMode.Button) here else null
        offeredProgress = ((positionMs - here.startMs).toFloat() / (here.endMs - here.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    /**
     * OK pressed with nothing else open: the next episode now (countdown up, or Skip credits with one after), skip
     * what's offered, or go back to an intro skipped by itself. True if used.
     */
    fun ok(seek: (Long) -> Unit, onNext: () -> Unit = {}): Boolean {
        if (askNext) { askNext = false; nextDone = true; onNext(); return true }
        if (nextIn != null && !nextDone) { nextDone = true; nextIn = null; onNext(); return true }
        offered?.let { m ->
            offered = null
            if (m.kind == SkipMarker.Kind.Credits && creditsToNext && !nextDone) { nextDone = true; onNext() } else seek(m.endMs)
            return true
        }
        if (skipped != null && System.currentTimeMillis() <= undoUntil) { skipped = null; seek(undoFrom); return true }
        return false
    }

    /**
     * The episode ended with the next one known: play it (true), rather than just closing, whenever Play next episode
     * automatically is on ([countdownOn]), even if Back hid the countdown (that only hides it for this episode).
     */
    fun nextAtEnd(hasNext: Boolean, countdownOn: Boolean): Boolean {
        if (!hasNext || !countdownOn || nextDone) return false
        nextDone = true; nextIn = null
        return true
    }

    /**
     * The episode ended and nothing plays the next one by itself: ask (true; the film stays up on its last frame until
     * answered), rather than just closing. [close]: what closing does.
     */
    fun askAtEnd(hasNext: Boolean, close: () -> Unit): Boolean {
        if (!hasNext || nextDone || askNext) return false
        askClose = close; askNext = true; nextIn = null; offered = null
        return true
    }

    /** "Play next episode?" turned down (Back, or left unanswered): the film closes as it would have at its end. */
    fun declineAsk() {
        if (!askNext) return
        askNext = false; nextDone = true; declined = true
        askClose()
    }

    /** Back while the countdown is up: hide it and keep watching (the next one still plays when this one ends). */
    fun cancelNext(): Boolean {
        if (askNext) { declineAsk(); return true }
        if (nextIn == null) return false
        nextCancelled = true; nextIn = null
        return true
    }
}

/**
 * The pill at the bottom right: "Skip intro · OK", "Next episode · OK" (the credits, with one after), "Intro skipped ·
 * OK to watch it", or the next episode's countdown card ("Next episode in 18", its name, OK / Back).
 */
@Composable
fun AskNextTimeout(skip: IntroSkip) {
    // (In the player itself, not the card: in the corner window the card isn't drawn, so nothing ever closed the film
    // and its last frame stayed there.)
    androidx.compose.runtime.LaunchedEffect(skip.askNext) { if (skip.askNext) { kotlinx.coroutines.delay(120_000); skip.declineAsk() } }
}

@Composable
fun IntroSkipPill(skip: IntroSkip, modifier: Modifier = Modifier) {
    val next = NextUp.episode
    // Sized with the info bar (Customise the info bar → Info bar size), so it doesn't tower over a small bar.
    val k = (AppColors.palette.infoBarScale + 0.38f).coerceIn(0.8f, 1.15f)
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * k, d.fontScale)) {
        when {
            // The episode has ended: the next one, asked for.
            skip.askNext -> {
                SkipCard(modifier, "ask") {
                    SkipIcon(AppIcons.Play)
                    androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp, end = 14.dp)) {
                        Text("Play next episode?", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                        next?.let { Text("S${it.season} · E${it.number}  ${it.name}", fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp)) }
                    }
                    KeyCap("OK", "play"); KeyCap("Back", "close", Modifier.padding(start = 8.dp))
                }
            }
            // The next episode's countdown: a ring draining round the seconds left.
            skip.nextIn != null -> SkipCard(modifier, "next") {
                val accent = AppColors.Accent
                val left = skip.nextFraction
                androidx.compose.foundation.layout.Box(Modifier.size(40.dp).drawBehind {
                    val w = 3.dp.toPx()
                    drawArc(Color.White.copy(alpha = 0.18f), 0f, 360f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    drawArc(accent, -90f, 360f * left, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }, contentAlignment = Alignment.Center) {
                    Text("${skip.nextIn}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false)
                }
                androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp, end = 14.dp)) {
                    Text("Next episode", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                    next?.let { Text("S${it.season} · E${it.number}  ${it.name}", fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp)) }
                }
                KeyCap("OK", "play now"); KeyCap("Back", "hide", Modifier.padding(start = 8.dp))
            }
            skip.offered != null -> {
                val intro = skip.offered?.kind == SkipMarker.Kind.Intro
                // (A YouTube part: "Skip sponsor", "Skip self-promotion"…)
                val part = skip.offered?.takeIf { it.kind == SkipMarker.Kind.Segment }?.label
                SkipCard(modifier, if (part != null) "part" else if (intro) "intro" else "credits", progress = skip.offeredProgress) {
                    SkipIcon(AppIcons.SkipNext)
                    Text(if (part == "Highlight") "Jump to highlight" else if (part != null) "Skip ${part.lowercase()}" else if (intro) "Skip intro" else if (skip.creditsToNext) "Next episode" else "Skip credits", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp, end = 14.dp))
                    KeyCap("OK", null)
                }
            }
            skip.skipped != null -> SkipCard(modifier, "skipped") {
                SkipIcon(AppIcons.Replay)
                Text(skip.skipped?.takeIf { it.kind == SkipMarker.Kind.Segment }?.label.let { if (it == "Highlight") "Jumped to highlight" else (it ?: "Intro") + " skipped" }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp, end = 14.dp))
                KeyCap("OK", "watch it")
            }
        }
    }
}

/**
 * The pill's body: glass, rounded, its parts in a row; a thin line along its foot for [progress] (how far through the
 * intro or credits: when it reaches the end the pill goes). Slides up and fades in each time a different one shows ([what]).
 */
@Composable
private fun SkipCard(modifier: Modifier, what: String, progress: Float? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val enter = androidx.compose.runtime.remember(what) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(what) { enter.animateTo(1f, androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
    val accent = AppColors.Accent
    Row(
        modifier
            .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 14.dp.toPx() }
            .clip(shape)
            .glass(22.dp)
            .drawWithContent {
                drawContent()
                if (progress != null) {
                    val h = 3.dp.toPx()
                    drawRect(Color.White.copy(alpha = 0.16f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
                    drawRect(accent, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width * progress, h))
                }
            }
            .padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The round icon at the pill's start, in the highlight colour. */
@Composable
private fun SkipIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    androidx.compose.foundation.layout.Box(Modifier.size(34.dp).background(AppColors.Accent, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        androidx.tv.material3.Icon(icon, contentDescription = null, tint = AppColors.OnAccent, modifier = Modifier.size(20.dp))
    }
}

/** A remote button drawn as a key ("OK"), with what it does beside it. */
@Composable
private fun KeyCap(key: String, does: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(key, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false,
            modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
        if (does != null) Text(does, fontSize = 12.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 5.dp))
    }
}
