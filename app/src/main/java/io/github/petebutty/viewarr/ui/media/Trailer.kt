package io.github.petebutty.viewarr.ui.media

import io.github.petebutty.viewarr.ui.common.touchFocusable
import io.github.petebutty.viewarr.ui.common.videoBleed
import io.github.petebutty.viewarr.ui.common.glowHighlight
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.settings.LocalPlayback
import io.github.petebutty.viewarr.data.settings.TrailerPreview
import io.github.petebutty.viewarr.data.settings.TrailerSound
import io.github.petebutty.viewarr.data.trailers.TrailerRepository
import io.github.petebutty.viewarr.ui.common.trapFocus
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import io.github.petebutty.viewarr.data.settings.LocalRemote
import io.github.petebutty.viewarr.ui.common.BackLayer

/**
 * Small windows don't need more than 480p; less to download and decode on a weak box. Previewarr's preview fills
 * the top right of the page (about half the screen's height), where 480p looked soft on a 4K TV: 1080p there, 720p
 * in low-memory mode (2026-11-26).
 */
private val PREVIEW_HEIGHT: Int get() = when {
    !io.github.petebutty.viewarr.ui.launcher.LauncherLook.on -> 480
    io.github.petebutty.viewarr.ui.theme.AppColors.palette.heavyExtras -> 1080
    else -> 720
}

/** A full-screen trailer is open (the Trailer button): live TV stops for it, as for a film (one stream, one sound). */
object FullTrailer {
    private val state = mutableStateOf(false)
    var active: Boolean
        get() = state.value
        set(v) { state.value = v }
}

private fun trailerPlayer(context: android.content.Context, small: Boolean): ExoPlayer =
    ExoPlayer.Builder(context)
        .setLoadControl(
            if (small) DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 12_000, 1_000, 2_000).build()
            else DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 30_000, 1_500, 3_000).build(),
        )
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .build()
        // Never the TV's refresh rate for a trailer (a preview on a poster or title page, or the full-screen one): the
        // player's own frame-rate hint switched some TVs' mode, a blank screen and a flicker each time. Frame rate
        // matching is for films and live TV only (Settings → Video). (2026-11-17.)
        .also { it.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF }

/**
 * Picture-in-picture trailer for the focused poster. Starts once the poster has been focused for the chosen time
 * (Settings → Playback → Trailers), fades in on its first frame and fades out when it ends or focus moves.
 * [active] is false while the title page, a film or the menu has the screen: the trailer stops at once.
 */
@Composable
fun TrailerPreview(item: MediaItem?, active: Boolean, trailers: TrailerRepository, modifier: Modifier = Modifier, onShowing: (Boolean) -> Unit = {},
                   /** Sound on / off now, without restarting (the poster's trailer: muted in the card, sound in the panel); null: the setting. */
                   audio: Boolean? = null) {
    val pb = LocalPlayback.current
    if (pb.trailerPreview == TrailerPreview.Off || !AppColors.palette.heavyExtras) return
    // No trailer while the mini player is on (a live channel or a film in the corner): one picture and one sound at a
    // time. Every trailer that starts by itself comes through here (home's corner, the pages' headers, the posters).
    // 2026-11-28. (Nor while a shared look's screenshots are taken: it held up the pages. 2026-12-10.)
    @Suppress("NAME_SHADOWING")
    val active = active && !miniPlayerUp() && !io.github.petebutty.viewarr.ui.settings.LookShots.capturing
    val context = LocalContext.current
    var showing by remember { mutableStateOf(false) }
    var currentId by remember { mutableStateOf<String?>(null) }
    val listener = remember {
        object : Player.Listener {
            override fun onRenderedFirstFrame() { showing = true }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) showing = false }
            override fun onPlayerError(error: PlaybackException) {
                showing = false
                android.util.Log.w("Trailers", "preview failed: ${error.errorCodeName}")
                currentId?.let(trailers::markDead)
            }
        }
    }
    // Made for the first trailer that plays, not before: the hero is on several pages at once, and each held an idle
    // ExoPlayer (its threads, buffers and picture) whether a trailer ever played or not.
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { player?.let { if (TrailerHandoff.player === it) TrailerHandoff.player = null; it.removeListener(listener); it.release() } } }
    val sound = if (audio != null) true else pb.trailerSound == TrailerSound.On
    // (Its volume follows [audio] as it changes; the trailer carries on.)
    SideEffect { player?.volume = if (audio ?: sound) 1f else 0f }
    LaunchedEffect(item?.key, active, pb.trailerDelay, sound) {
        showing = false
        player?.run { stop(); clearMediaItems() }
        currentId = null
        if (item == null || !active) return@LaunchedEffect
        // The hero itself already waited 250 ms for focus to settle.
        delay((pb.trailerDelay.ms - 250).coerceAtLeast(0))
        // The title's trailers in turn (up to three): one that won't play (age-restricted, removed) is marked and the
        // next tried; one with no sound, when sound is wanted, is kept only in case none has any (2026-11-25: a refused
        // trailer meant no trailer, and some played silent).
        var chosen: Pair<String, io.github.petebutty.viewarr.data.trailers.TrailerStreams>? = null
        var silent: Pair<String, io.github.petebutty.viewarr.data.trailers.TrailerStreams>? = null
        for (tid in trailers.youtubeIds(item).take(3)) {
            val st = trailers.resolve(tid, PREVIEW_HEIGHT)
            // (Resolving marks it itself: for good when YouTube refuses it, ten minutes after a network failure.)
            if (st == null) continue
            if (sound && st.audio == null) { if (silent == null) silent = tid to st; continue }
            chosen = tid to st; break
        }
        val (id, streams) = chosen ?: silent ?: return@LaunchedEffect
        val source = trailers.mediaSource(streams, withAudio = sound) ?: return@LaunchedEffect
        currentId = id
        val p = player ?: trailerPlayer(context, small = true).also { it.addListener(listener); player = it }
        TrailerHandoff.key = item.key; TrailerHandoff.id = id; TrailerHandoff.player = p
        p.volume = if (audio ?: sound) 1f else 0f
        p.setMediaSource(source)
        p.prepare()
        p.playWhenReady = true
    }
    // (In the poster: the card widens once the trailer's first frame is in, and back when it stops.)
    LaunchedEffect(showing && active) { onShowing(showing && active) }
    // Gone (the page left while it showed): not showing any more, or the card stayed wide.
    DisposableEffect(Unit) { onDispose { onShowing(false) } }
    val alpha by animateFloatAsState(if (showing && active) 1f else 0f, tween(350), label = "trailer")
    Box(modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; this.alpha = alpha }.background(Color.Black)) {
        player?.let { p ->
            AndroidView(
                factory = { ctx -> TextureView(ctx).also { p.setVideoTextureView(it) } },
                modifier = Modifier.fillMaxSize().videoBleed(),
            )
        }
    }
}

/** Full-screen trailer with sound. OK pauses, Left / Right skip (Settings → Remote), Back closes. */
@OptIn(UnstableApi::class)
@Composable
fun TrailerPlayer(item: MediaItem, trailers: TrailerRepository, onClose: () -> Unit) {
    val context = LocalContext.current
    val pb = LocalPlayback.current
    val player = remember { trailerPlayer(context, small = false) }
    var message by remember { mutableStateOf<String?>("Loading trailer…") }
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    var paused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val seekMs = LocalRemote.current.seek.ms
    BackHandler(onBack = onClose)
    BackLayer()
    DisposableEffect(Unit) {
        FullTrailer.active = true
        onDispose { FullTrailer.active = false }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { message = null }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { paused = !isPlaying && player.playbackState == Player.STATE_READY }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) onClose() }
            override fun onPlayerError(error: PlaybackException) { message = "The trailer couldn't be played (${error.errorCodeName})." }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(item.key) {
        awaitFrame()
        runCatching { focus.requestFocus() }
        val maxHeight = (pb.maxResolution.height ?: 1080).coerceAtMost(1080)
        // (The one playing in the window, on from where it is; else the first of the title's trailers with sound.
        // 2026-12-07: it took the first trailer from the start, which could be one with no sound.)
        val h = TrailerHandoff.takeIf { it.key == item.key && it.id != null }
        val startMs = h?.startMs ?: 0L
        var streams: io.github.petebutty.viewarr.data.trailers.TrailerStreams? = h?.id?.let { trailers.resolve(it, maxHeight) }?.takeIf { it.audio != null }
        val fromWindow = streams != null
        if (streams == null) {
            var silent: io.github.petebutty.viewarr.data.trailers.TrailerStreams? = null
            for (tid in trailers.youtubeIds(item).take(3)) {
                val st = trailers.resolve(tid, maxHeight) ?: continue
                if (st.audio == null) { if (silent == null) silent = st; continue }
                streams = st; break
            }
            streams = streams ?: silent
        }
        val chosen = streams ?: run { message = "No trailer found for this title."; return@LaunchedEffect }
        val source = trailers.mediaSource(chosen, withAudio = true) ?: run { message = "The trailer couldn't be played."; return@LaunchedEffect }
        player.setMediaSource(source, if (fromWindow) startMs else 0L)
        player.prepare()
        player.playWhenReady = true
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .trapFocus()
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    // (Once per press: held, OK paused and played again with every repeat.)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> { if (e.nativeKeyEvent.repeatCount == 0) player.playWhenReady = !player.playWhenReady; true }
                    Key.MediaPlay -> { player.playWhenReady = true; true }
                    Key.MediaPause -> { player.playWhenReady = false; true }
                    Key.DirectionRight, Key.MediaFastForward -> { player.seekTo(player.currentPosition + seekMs); true }
                    Key.DirectionLeft, Key.MediaRewind -> { player.seekTo((player.currentPosition - seekMs).coerceAtLeast(0)); true }
                    Key.DirectionUp, Key.DirectionDown -> true
                    else -> false
                }
            }
            .touchFocusable(),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
            modifier = Modifier.aspectRatio(aspect),
        )
        message?.let { Text(it, fontSize = 16.sp, color = AppColors.TextSecondary) }
        if (paused && message == null) {
            Text(
                "Paused · ${item.title} trailer",
                fontSize = 16.sp,
                color = AppColors.TextPrimary,
                modifier = Modifier.align(Alignment.BottomStart).padding(48.dp).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 8.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The window trailer (the page's top, Previewarr's home): whether one is showing, and its two buttons, **Watch** (the
 * film, or the show's next episode) and **Full screen** (the trailer, with sound). When a preview starts the highlight
 * goes onto Play movie / Play show: Left / Right move between the two, OK does it; Up / Down put the highlight back on the posters and
 * move on as usual; Back puts it back on the poster and stays (then OK opens the title page as always). Play / Pause
 * opens the trailer full screen. (2026-12-02: it replaced the poster that grew into a big panel, "gimmicky and overly
 * complicated", and works on remotes without Play / Pause.)
 */
/** The trailer playing in the window now, so Trailer fullscreen plays the same one on from where it is (with sound). */
object TrailerHandoff {
    var key: String? = null
    var id: String? = null
    var player: ExoPlayer? = null
    /** Where it was when Trailer fullscreen was pressed (the window's player stops, and forgets, as the full one opens). */
    var startMs = 0L
    fun snap() { startMs = player?.currentPosition ?: 0L }
}

object HeroTrailer {
    var showing by mutableStateOf(false)
        private set
    /** Which button has the highlight: [WATCH], [FULL], or none (0). */
    var picked by mutableStateOf(0)
        private set
    const val WATCH = 1
    const val FULL = 2
    /** The highlight is on something by the card that isn't a title (a row's gear, its move control): the keys are
     *  that thing's, not the buttons', and the buttons aren't drawn. */
    var offCard by mutableStateOf(false)

    /** The preview started or stopped (TrailerPreview's onShowing). */
    // (The highlight stays on the card when a preview starts; Up takes it to the buttons. 2026-12-07: Play was lit as well,
    // two highlights at once, and Up then left both for the row above.)
    fun shown(on: Boolean) { showing = on; picked = 0 }

    /** OK is being held (it repeats): the hold belongs to the card under the buttons (its hold-OK menu), not to a button. */
    private var held = false

    /**
     * A key while a preview plays: [full] shows the trailer full screen, [watch] plays the title. True: used here.
     * The buttons sit above the card you're on (2026-12-03): Down from them goes back to that card, not on to the row
     * below, and Up from the card goes to them. OK held is the card's own hold (its menu: Remove from Continue
     * watching, Drop show…): only a short OK presses a button.
     */
    fun key(e: androidx.compose.ui.input.key.KeyEvent, full: () -> Unit, watch: () -> Unit): Boolean {
        if (!showing || offCard) return false
        val down = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
        val up = e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp
        val K = androidx.compose.ui.input.key.Key
        val k = e.key
        val fresh = e.nativeKeyEvent.repeatCount == 0
        if (k == K.MediaPlayPause || k == K.MediaPlay) { if (down) { picked = 0; TrailerHandoff.snap(); full() }; return true }
        if (picked == 0) {
            // On the card: Up goes to the buttons above it (a fresh press; held Up carries on up the page).
            if (k == K.DirectionUp && down && fresh) { picked = WATCH; return true }
            return false
        }
        return when (k) {
            K.DirectionCenter, K.Enter, K.NumPadEnter -> when {
                // (The press goes on to the card, so a hold opens its menu; the release is the button's only when it
                // wasn't held. The card's own click never comes: its release is used here.)
                down -> { if (!fresh) held = true; false }
                up && held -> { held = false; picked = 0; false }
                up -> { val p = picked; picked = 0; if (p == WATCH) watch() else { TrailerHandoff.snap(); full() }; true }
                else -> false
            }
            K.DirectionLeft -> { if (down) picked = WATCH; true }
            K.DirectionRight -> { if (down) picked = FULL; true }
            K.Back -> { if (up) picked = 0; true }
            // Up or Down: back to the card the buttons belong to (not the row above or below). 2026-12-07.
            K.DirectionDown, K.DirectionUp -> { if (down) picked = 0; true }
            else -> false
        }
    }
}

/** The window trailer's buttons, Watch and Full screen: the one with the highlight has the fill and the glow. */
@Composable
fun TrailerButtons(item: MediaItem?, modifier: Modifier = Modifier) {
    if (!HeroTrailer.showing || HeroTrailer.offCard || item == null) return
    // (Named for what they do, 2026-12-02: "Watch" and "Full screen" both read as the trailer.)
    androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        TrailerButton(if (item.type == io.github.petebutty.viewarr.data.media.MediaType.Show) "Play show" else "Play movie",
            io.github.petebutty.viewarr.ui.common.AppIcons.Play, HeroTrailer.picked == HeroTrailer.WATCH)
        TrailerButton("Trailer fullscreen", null, HeroTrailer.picked == HeroTrailer.FULL)
    }
}

@Composable
private fun TrailerButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, on: Boolean) {
    val fg = if (on) io.github.petebutty.viewarr.ui.theme.AppColors.OnAccent else Color.White
    androidx.compose.foundation.layout.Row(Modifier
        .glowHighlight(on, io.github.petebutty.viewarr.ui.theme.Tokens.PillShape, keep = true)
        .background(if (on) io.github.petebutty.viewarr.ui.theme.AppColors.Accent else Color.Black.copy(alpha = 0.55f), io.github.petebutty.viewarr.ui.theme.Tokens.PillShape)
        .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) androidx.compose.material3.Icon(icon, null, modifier = Modifier.padding(end = 6.dp).size(14.dp), tint = fg)
        androidx.tv.material3.Text(label, fontSize = 13.sp, maxLines = 1, color = fg)
    }
}

/**
 * Trailer previews in the poster (Settings → Playback → Trailers → Trailer previews play: In the poster; ideas from
 * Nuvio KE, 2026-11-18). One trailer for the whole app, drawn over everything ([PosterTrailerHost]): it sits on
 * the highlighted poster (which widens to 16:9, stage 1, muted), then grows from there into a big panel in the middle
 * with sound (stage 2), the same trailer playing on throughout. OK in the panel opens the title page, Back / a D-pad
 * key closes it (not again until you move off that poster).
 */
object PosterTrailer {
    var repo: TrailerRepository? = null
    /** The page may play one now (it has focus, nothing over it). */
    var active by mutableStateOf(false)
    /** The poster with a preview under way, and where it is on screen (its card's bounds, root coordinates). */
    var item by mutableStateOf<MediaItem?>(null)
    var cardRect by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** Its trailer's first frame is in. */
    var showing by mutableStateOf(false)
    /** Stage 2: the big panel. */
    var panel by mutableStateOf(false)
    /** The poster's OK (its title page), for OK in the panel. */
    var onOpen: (() -> Unit)? = null
    /** Closed with Back / a key: that poster doesn't start again until it loses the highlight. */
    var dismissed: String? = null
    /** Bumped when the panel closes, so the poster takes the highlight back. */
    var closedAt by mutableStateOf(0L)
    // (Not with wide cards, in either app: they don't play trailers in the card, which left no trailers at all; they play
    // in the corner instead. Previewarr's were never here until both apps could pick poster cards. 2026-12-02.)
    // (Off in both apps, 2026-12-02: previews play only in the window, with its Play / Trailer fullscreen buttons. The
    // poster code (the 16:9 trailer in the poster) is KEPT on purpose: it may be used again. Not for the clean-up.)
    val on get() = false

    fun start(i: MediaItem, open: () -> Unit) {
        if (item?.key == i.key) return
        item = i; onOpen = open; showing = false; panel = false; cardRect = null
    }
    fun stop(key: String) { if (item?.key == key && !panel) { item = null; showing = false; cardRect = null; onOpen = null } }
    /** A key while the panel is open (the poster passes them on): OK opens the title page, Back / arrows close. */
    fun panelKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val k = e.key
        val ok = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
        val closes = k == Key.Back || k == Key.Escape || k == Key.DirectionLeft || k == Key.DirectionRight || k == Key.DirectionUp || k == Key.DirectionDown
        if (!ok && !closes) return false // (other keys, Menu and the media keys, go through: UI review, 2026-11-18)
        // OK opens the title when it's let go: on the press, the release landed on the new page's Play and started
        // the film. Back and the arrows close on the press.
        if (ok) {
            if (e.type == KeyEventType.KeyUp) { val open = onOpen; close(); open?.invoke() }
            return true
        }
        if (e.type == KeyEventType.KeyDown) close()
        return true
    }
    /** [quiet]: the poster went away (a row refreshed, the page closed), not a Back: it may start again later. */
    fun close(quiet: Boolean = false) {
        if (!quiet) dismissed = item?.key
        item = null; showing = false; panel = false; cardRect = null; onOpen = null
        closedAt = System.currentTimeMillis()
    }
}

/** Over everything (the app's root): the poster's trailer, on its card, then grown into the big panel. */
@Composable
fun PosterTrailerHost() {
    // (Composed whether or not a poster has a trailer going: the one player is kept between posters instead of
    // being made again for each. UI review, 2026-11-18.)
    val item = PosterTrailer.item
    val repo = PosterTrailer.repo ?: return
    if (io.github.petebutty.viewarr.ui.settings.LookShots.capturing) return
    // Stage 2 after it has played in the card a while (Settings → Playback → Trailers → Then the big panel).
    LaunchedEffect(item?.key, PosterTrailer.showing) {
        if (item == null) return@LaunchedEffect
        val after = listOf(1_000L, 2_000L, 3_000L, 4_000L, 5_000L, 0L)[AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.TRAILER_GROW).coerceIn(0, 5)]
        if (!PosterTrailer.showing || PosterTrailer.panel || after == 0L) return@LaunchedEffect
        delay(after)
        if (PosterTrailer.item?.key == item.key && PosterTrailer.showing && PosterTrailer.active) PosterTrailer.panel = true
    }
    // The page lost the screen (the menu, quick search, a link): the panel closes rather than playing on over it.
    LaunchedEffect(PosterTrailer.active) { if (!PosterTrailer.active && PosterTrailer.panel) PosterTrailer.close(quiet = true) }
    // The panel is a pop-up for Back: with a film in the corner, one Back closes the panel (the poster takes the key),
    // not the panel and the corner together.
    BackLayer(PosterTrailer.panel)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val grow by animateFloatAsState(if (PosterTrailer.panel) 1f else 0f, tween(480, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "trailerPanel")
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        // (Most of the screen, 2026-11-18: 78% wide, its title and hints in the room left under it.)
        val pw = w * 0.78f; val ph = pw * 9f / 16f
        // (Up a little more: its title and hints under it were on the very edge of the screen.)
        val panelRect = androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset((w - pw) / 2f, (h - ph) / 2f - h * 0.08f), androidx.compose.ui.geometry.Size(pw, ph))
        val r = if (item == null) androidx.compose.ui.geometry.Rect.Zero else androidx.compose.ui.geometry.lerp(PosterTrailer.cardRect ?: panelRect, panelRect, grow)
        // The corners: the poster's radius growing to the panel's.
        val radius = androidx.compose.ui.unit.lerp(io.github.petebutty.viewarr.ui.theme.Tokens.CardRadius, 18.dp, grow)
        // The rest of the screen darkens as it grows.
        if (grow > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f * grow)))
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(r.left.toInt(), r.top.toInt()) }
                .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(radius))

        ) {
            TrailerPreview(
                item = item, active = PosterTrailer.active || PosterTrailer.panel, trailers = repo, modifier = Modifier.fillMaxSize(),
                // Sound from the start when Preview sound is on (2026-11-18: it used to stay muted in the poster).
                onShowing = { PosterTrailer.showing = it }, audio = PosterTrailer.panel || LocalPlayback.current.trailerSound == TrailerSound.On,
            )
            // The highlight ring, on the trailer as it grows (the poster's own goes while the panel is open).
            if (PosterTrailer.showing) Box(Modifier.fillMaxSize().border(3.dp, AppColors.Accent, androidx.compose.foundation.shape.RoundedCornerShape(radius)))
            if (item != null && PosterTrailer.showing && grow < 1f) {
                // Stage 1: its title bottom-left, muted bottom-right, over a soft shade (fading as it grows).
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; alpha = 1f - grow }
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
                androidx.tv.material3.Text(item.title, fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 34.dp, bottom = 8.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; alpha = 1f - grow })
                if (LocalPlayback.current.trailerSound != TrailerSound.On)
                    androidx.tv.material3.Text("🔇", fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 7.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; alpha = 1f - grow })
            }
        }
        // Stage 2: the title, a line about it and what the buttons do, under the panel.
        if (item != null && grow > 0.5f) androidx.compose.foundation.layout.Column(
            Modifier.offset { androidx.compose.ui.unit.IntOffset(panelRect.left.toInt(), (panelRect.bottom + with(density) { 14.dp.toPx() }).toInt()) }
                .width(with(density) { panelRect.width.toDp() }).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; alpha = (grow - 0.5f) * 2f },
        ) {
            androidx.tv.material3.Text(item.title, fontSize = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = Color.White, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            listOfNotNull(item.year?.toString(), item.origin.takeIf { it.isNotBlank() }).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let {
                androidx.tv.material3.Text(it, fontSize = 14.sp, color = Color.White.copy(alpha = 0.75f), modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            // What the buttons do, as key prompts (2026-11-18: the faint line went unseen). OK opens the title page,
            // films and shows alike: that's where Play, Up next and the episodes are.
            androidx.compose.foundation.layout.Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                KeyPrompt("OK", "Details and play")
                Spacer(Modifier.width(18.dp))
                KeyPrompt("BACK", "Close")
            }
        }
    }
}

/**
 * A page saying whether its posters may play trailers now (B5, UI review 2026-11-18: two pages, one over the other,
 * both wrote it and the one underneath kept switching it off). A page writes while it's the one with the screen, and
 * once more (false) when it stops being that; otherwise it keeps quiet.
 */
@Composable
fun PublishPosterTrailerActive(active: Boolean) {
    var wrote by remember { mutableStateOf(false) }
    SideEffect { if (active || wrote) { PosterTrailer.active = active; wrote = active } }
    // The page went while it said yes: off, or the next page's posters played on as if it were still there.
    DisposableEffect(Unit) { onDispose { if (wrote) PosterTrailer.active = false } }
}

/** A remote button and what it does: "[OK] Details and play". */
@Composable
private fun KeyPrompt(key: String, does: String) {
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.tv.material3.Text(key, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Color.Black, maxLines = 1, softWrap = false,
            modifier = Modifier.background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
        Spacer(Modifier.width(8.dp))
        androidx.tv.material3.Text(does, fontSize = 15.sp, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** A live channel or a film in the mini player (the corner window) now, anywhere in the app. */
internal fun miniPlayerUp(): Boolean = io.github.petebutty.viewarr.ui.common.LiveBehind.preview ||
    io.github.petebutty.viewarr.ui.common.LiveBehind.cornerLive || (VodHost.active && VodHost.mini) ||
    // Music playing: no trailer either. A trailer took the sound and the music stopped for good (2026-11-29).
    io.github.petebutty.viewarr.playback.MusicPlayer.isPlaying
