package io.github.petebutty.viewarr.ui.player

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ClickableSurfaceDefaults
import io.github.petebutty.viewarr.ui.common.Surface
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.data.local.GuideProgram
import io.github.petebutty.viewarr.playback.PlaybackState
import io.github.petebutty.viewarr.playback.PlaybackViewModel
import io.github.petebutty.viewarr.ui.common.ignoreHeldOk
import io.github.petebutty.viewarr.ui.common.trapFocus
import io.github.petebutty.viewarr.ui.guide.displayTitle
import io.github.petebutty.viewarr.ui.guide.formatNumber
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.NoScale
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame

/** Most windows at once: four is what TV boxes can usually decode together. */
const val MULTI_VIEW_MAX = 4

/** Channels for more windows, from a viewarr://multiview link (HomeMultiViewLink): taken by the multi-view showing. */
object MultiViewLink {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<List<ChannelListItem>?>(null)
    /** Windows on the multi-view showing (0: none open), so a link knows how many more fit. */
    @Volatile var windows = 0
    /** How many windows the multi-view showing allows (its Dispatcharr user's stream limit, else MULTI_VIEW_MAX). */
    @Volatile var cap = MULTI_VIEW_MAX
}

/**
 * How many windows a Dispatcharr user's stream limit allows, the main window included: [limit] 0 = no limit, null =
 * not known (not read yet, or couldn't be): as before, up to MULTI_VIEW_MAX, and a window the server closes says so.
 */
fun streamCap(limit: Int?): Int = limit?.takeIf { it > 0 }?.coerceAtMost(MULTI_VIEW_MAX) ?: MULTI_VIEW_MAX
/** How long the windows' channel and programme lines stay up after a press. */
private const val LABEL_MS = 4_000L

/** A window's sound on or off (passthrough on: Dolby sent on undecoded can't be silenced, so it's switched off). */
private fun ExoPlayer.setAudio(on: Boolean) {
    volume = if (on) 1f else 0f
    val params = trackSelectionParameters
    if (params.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO) == !on) return
    trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build()
}

/** One window. The first is the main player (the channel you were watching); the rest have their own players. */
private class Tile(channel: ChannelListItem, player: ExoPlayer?, val main: Boolean) {
    var channel by mutableStateOf(channel)
    /** (The main window's follows the main player when that's replaced: another source, a reconnect.) */
    var player by mutableStateOf(player)
    /** "Loading…", an error, or null while playing. Not used for the main window (the main player says). */
    var status by mutableStateOf<String?>("Loading…")
    /** When the server last ended this window's stream (reconnects, as the main player's: at most 4 in 2 minutes). */
    val ends = ArrayDeque<Long>()
}

/**
 * Multi-view: up to four live channels on screen at once. Arrows move between windows and the sound follows the
 * selected one. OK enlarges it (again: back to equal size); Back makes it full screen; holding OK (or Menu) changes,
 * enlarges or removes it, makes it full screen, or adds a channel. Opening it goes straight to the channel list for the
 * second channel.
 * (No empty "Add a channel" window any more, 2026-12-04: with two channels it took a third of the screen.)
 */
@OptIn(UnstableApi::class)
@Composable
fun MultiView(
    vm: PlaybackViewModel,
    /** What's on a channel now (each window's programme line). */
    programFor: (ChannelListItem) -> GuideProgram?,
    now: Long,
    /** Leaves multi-view, full screen on this channel. */
    onExit: (ChannelListItem) -> Unit,
    /** The channel list, to pick a channel for a window; calls onPick or onClose. */
    channelPicker: @Composable (current: ChannelListItem, onPick: (ChannelListItem) -> Unit, onClose: () -> Unit) -> Unit,
) {
    val mainChannel by vm.channel.collectAsStateWithLifecycle()
    val mainState by vm.state.collectAsStateWithLifecycle()
    val first = mainChannel ?: return
    val tiles = remember { mutableStateListOf(Tile(first, vm.player, main = true)) }
    LaunchedEffect(first) { tiles[0].channel = first }
    val playerVersion by vm.playerVersion.collectAsStateWithLifecycle()
    LaunchedEffect(playerVersion) { tiles.firstOrNull { it.main }?.player = vm.player }
    // The channel you were watching stays in the app's one live video view, which moves into the first window (a
    // liveVideoSlot, as the guide's window): its decoder keeps the same picture output. (2026-12-04: the player used
    // to be handed to a window of its own, and the decoder's output was switched several times in a moment on the way
    // in and again on the way out; the picture stuttered, and an AM9's video driver crashed the box.)
    var selected by remember { mutableIntStateOf(0) }
    /** Where focus goes when a pop-up closes (the window it was for, or the one just added). */
    var focusTo by remember { mutableIntStateOf(0) }
    /** Window index whose channel is being picked; tiles.size = the empty "add" window. */
    var picking by remember { mutableStateOf<Int?>(null) }
    var options by remember { mutableStateOf<Int?>(null) }
    /** The window shown large (hold OK → Enlarge); null: all the same size. */
    var bigTile by remember { mutableStateOf<Tile?>(null) }
    val focus = remember { List(MULTI_VIEW_MAX) { FocusRequester() } }
    // The user's Dispatcharr stream limit (null until read, or for a playlist / IPTV login): more windows than it
    // allows would end the oldest window's stream on the server, with the picture frozen and nothing said.
    var limit by remember { mutableStateOf(vm.knownStreamLimit()) }
    LaunchedEffect(Unit) { vm.streamLimit()?.let { limit = it } }
    val cap = streamCap(limit)
    LaunchedEffect(cap) { MultiViewLink.cap = cap }

    fun newTile(ch: ChannelListItem): Tile? {
        val p = vm.tilePlayer(ch) ?: return null
        val t = Tile(ch, p, main = false)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> t.status = null
                    Player.STATE_BUFFERING -> if (t.status == null) t.status = "Loading…"
                    // (Live never ends by itself: the server closed it, its provider stopping or the user's limit. Connected
                    // again as the main player is; before, the window froze on its last picture.)
                    Player.STATE_ENDED -> again("stream ended by the server", 1_000L, null)
                    else -> Unit
                }
            }
            // (A refusal or dropped connection is tried again too, more slowly: Dispatcharr refuses a channel for a while
            // after its provider stops. Only after the tries does the window say why.)
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode in 2000..2999) again("stream failed (${error.errorCodeName})", 5_000L, vm.describeError(error))
                else t.status = vm.describeError(error)
            }
            // Up to 6 tries in 3 minutes, each waiting longer (Dispatcharr can refuse a channel for about a minute
            // while it restarts it).
            fun again(why: String, stepMs: Long, finalText: String?) {
                val now = android.os.SystemClock.uptimeMillis()
                while (t.ends.isNotEmpty() && now - t.ends.first() > 180_000) t.ends.removeFirst()
                if (t.ends.size >= 6) { t.status = finalText ?: "Stream closed by the server"; return }
                t.ends.addLast(now)
                t.status = "Reconnecting…"
                android.util.Log.i("MultiView", "window ${ch.id}: $why, connecting again (${t.ends.size})")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    val item = p.currentMediaItem
                    if (t.player === p && item != null) { p.setMediaItem(item); p.prepare() }
                }, stepMs * t.ends.size)
            }
        })
        return t
    }

    fun exit(i: Int = selected) {
        val ch = tiles.getOrNull(i)?.channel ?: first
        onExit(ch)
    }

    // The sound comes from the selected window only (2026-12-04, kept simple). Passthrough off: every window's sound is
    // decoded and keeps going, and moving it is just the volumes. Passthrough on: Dolby sent on undecoded can't be
    // silenced or shared, so the other windows' sound is switched off, and it comes back a moment after a window is
    // selected (no restart of the stream).
    val passthrough = io.github.petebutty.viewarr.data.settings.LocalPlayback.current.passthrough == io.github.petebutty.viewarr.data.settings.Passthrough.On
    LaunchedEffect(selected, tiles.size, tiles.map { it.player }, passthrough) {
        tiles.forEachIndexed { i, t -> if (i != selected) { if (passthrough) t.player?.setAudio(false) else t.player?.volume = 0f } }
        tiles.getOrNull(selected)?.player?.let { p -> if (passthrough) p.setAudio(true) else p.volume = 1f }
        android.util.Log.i("MultiView", "sound: window $selected of ${tiles.size} (passthrough $passthrough)")
    }
    // Leaving: the extra players stop and the main one has its sound back.
    DisposableEffect(Unit) {
        onDispose {
            tiles.filter { !it.main }.forEach { it.player?.release() }
            vm.player?.setAudio(true)
        }
    }
    // Sent to the background: back to one channel (the box shouldn't keep several streams running unseen).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val exitNow by rememberUpdatedState { exit(0) }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) exitNow() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Focus the selected window on opening and after a pop-up closes.
    LaunchedEffect(picking == null, options == null, tiles.size) {
        if (picking != null || options != null) return@LaunchedEffect
        // A window just added may not be laid out yet on the first frame.
        val target = focusTo.coerceIn(0, tiles.size - 1)
        repeat(3) { awaitFrame(); if (runCatching { focus[target].requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    BackHandler(enabled = picking == null && options == null) { exit() }
    // The windows' channel and programme lines: up as it opens and for LABEL_MS after any press, then faded out.
    var labelPoke by remember { mutableIntStateOf(0) }
    var labelsOn by remember { mutableStateOf(true) }
    LaunchedEffect(labelPoke, selected, tiles.size, picking == null, options == null) {
        labelsOn = true
        if (picking != null || options != null) return@LaunchedEffect
        kotlinx.coroutines.delay(LABEL_MS)
        labelsOn = false
    }
    // Channels from a viewarr://multiview link: a window each (not one already showing), as many as fit. The sound
    // stays where it is (the first window, on a fresh open).
    LaunchedEffect(tiles.size) { MultiViewLink.windows = tiles.size }
    DisposableEffect(Unit) { onDispose { MultiViewLink.windows = 0; MultiViewLink.cap = MULTI_VIEW_MAX } }
    // (Collected here, not keyed on the value: clearing it would restart the effect and cancel the wait below.)
    LaunchedEffect(Unit) {
        MultiViewLink.pending.collect { list ->
            if (list == null) return@collect
            MultiViewLink.pending.value = null
            picking = null; options = null
            val keep = selected
            focusTo = keep
            for (ch in list) {
                if (tiles.size >= streamCap(limit)) break
                if (tiles.any { it.channel.id == ch.id }) continue
                newTile(ch)?.let { tiles.add(it) } ?: android.util.Log.w("MultiView", "link: no player for channel ${ch.id}")
            }
            android.util.Log.i("MultiView", "link: ${list.size} asked, ${tiles.size} windows now (cap ${streamCap(limit)})")
        }
    }
    // Focus moves between windows only by the remote: when it moves by itself (the main window's video view settling
    // into its window took focus from it, and the second window got it, with the sound), it goes back.
    val lastKey = remember { longArrayOf(0L) }
    LaunchedEffect(selected) {
        if (picking != null || options != null) return@LaunchedEffect
        if (android.os.SystemClock.uptimeMillis() - lastKey[0] < 1500) focusTo = selected
        else if (selected != focusTo && focusTo < tiles.size) runCatching { focus[focusTo].requestFocus() }
    }
    // Opened with only the channel you were watching: the channel list for the second window, a moment after the
    // picture has settled in its window (opened at once, the list's loading landed on the picture moving).
    LaunchedEffect(Unit) {
        if (tiles.size != 1) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        if (tiles.size == 1 && picking == null && options == null && cap > 1) picking = tiles.size
    }

    val slots = tiles.size
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Opened by OK on the player menu: that press's release mustn't make a window full screen at once.
            .ignoreHeldOk()
            // (Any press brings the windows' lines back for a while; the press itself carries on as usual.)
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown) { labelPoke++; lastKey[0] = android.os.SystemClock.uptimeMillis() }; false }
            // The guide is underneath: the remote stays in multi-view.
            .trapFocus(),
    ) {
        val rows = if (slots <= 2) listOf(0 until slots) else listOf(0 until 2, 2 until slots)
        // One window enlarged (hold OK → Enlarge, 2026-12-04): most of the screen, the others small down the right.
        val bigAt = bigTile?.let { tiles.indexOf(it) }?.takeIf { it >= 0 && tiles.size > 1 }
        @Composable
        fun slot(i: Int, size: Modifier) {
            val t = tiles.getOrNull(i) ?: return
            TileView(
                t, selected == i, labelsOn,
                status = if (t.main) when (val s = mainState) {
                    PlaybackState.Buffering -> "Loading…"
                    is PlaybackState.Error -> s.message
                    else -> null
                } else t.status,
                program = programFor(t.channel),
                now = now,
                // OK enlarges the window (again: back to equal size), 2026-12-04; Back or the options make it full screen.
                onClick = { if (tiles.size < 2) exit(i) else bigTile = if (bigTile === t) null else t },
                big = bigTile === t,
                onOptions = { focusTo = i; options = i },
                size = size,
                focusMod = Modifier
                    // Nothing behind an open menu or channel list may take focus (Down in the menu went here).
                    .focusProperties { canFocus = options == null && picking == null }
                    .focusRequester(focus[i])
                    // (Anywhere in the window counts: the highlight landing inside it took a second press to select it.)
                    .onFocusChanged { if (it.hasFocus && i < tiles.size) selected = i },
            )
        }
        if (bigAt != null) Row(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            slot(bigAt, Modifier.weight(3f).aspectRatio(16f / 9f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                for (i in tiles.indices) if (i != bigAt) slot(i, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            }
        } else Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (r in rows) {
                // Two windows: side by side, as wide as the screen allows. More: a 2 × 2 grid, as tall as it allows.
                val rowMod = if (slots <= 2) Modifier.fillMaxWidth() else Modifier.weight(1f).fillMaxWidth()
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, modifier = rowMod) {
                    for (i in r) slot(i, if (slots <= 2) Modifier.weight(1f).aspectRatio(16f / 9f) else Modifier.fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true))
                }
            }
        }

        // Hold OK on a window: its options, in the shared options pop-up (its own panel and buttons until the UI
        // review, 2026-11-17). Each choice closes it (onClose), then the highlight goes back to the window.
        options?.let { i ->
            val t = tiles.getOrNull(i)
            if (t == null) { options = null; return@let }
            OptionsPopup(
                title = t.channel.name,
                width = Tokens.PopupNarrow,
                options = listOfNotNull(
                    PopupOption("Full screen") { exit(i) },
                    PopupOption("Change channel") { picking = i },
                    when {
                        tiles.size < 2 -> null
                        bigTile === t -> PopupOption("Back to equal size") { bigTile = null }
                        else -> PopupOption("Enlarge") { bigTile = t }
                    },
                    when {
                        tiles.size >= MULTI_VIEW_MAX -> null
                        // (At the user's stream limit: says so, adds nothing.)
                        tiles.size >= cap -> PopupOption("Stream limit reached ($limit)") { }
                        else -> PopupOption("Add a channel") { focusTo = tiles.size; picking = tiles.size }
                    },
                    if (t.main) null else PopupOption("Remove this window") {
                        tiles.removeAt(i).player?.release()
                        selected = (i - 1).coerceAtLeast(0)
                        focusTo = selected
                    },
                    PopupOption("Back to one channel") { exit(0) },
                ),
                onClose = { options = null },
            )
        }

        picking?.let { i ->
            val current = tiles.getOrNull(i)?.channel ?: tiles[selected].channel
            Box(Modifier.fillMaxSize()) {
                channelPicker(
                    current,
                    { ch ->
                        picking = null
                        val t = tiles.getOrNull(i)
                        when {
                            t == null -> if (tiles.size < cap) newTile(ch)?.let { tiles.add(it); selected = tiles.size - 1; focusTo = tiles.size - 1 }
                            t.main -> if (ch.id != t.channel.id) vm.play(ch)
                            // (The old stream let go first: opened before it, the window held one stream too many for a moment.)
                            ch.id != t.channel.id -> {
                                t.player?.release(); t.player = null
                                newTile(ch)?.let { nt -> if (bigTile === t) bigTile = nt; tiles[i] = nt } ?: run { t.status = "Couldn't start ${ch.name}" }
                            }
                        }
                    },
                    // (Closed without picking the second channel, just opened: back to the one channel.)
                    { picking = null; if (tiles.size == 1) exit(0) },
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TileView(
    t: Tile,
    selected: Boolean,
    /** The channel and programme line along the bottom (shown for a few seconds after a press). */
    showLabel: Boolean,
    status: String?,
    program: GuideProgram?,
    /** This window is the enlarged one (OK puts it back to equal size). */
    big: Boolean = false,
    now: Long,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    /** The window's place and size. */
    size: Modifier,
    /** Its focus (taken by the frame, which is what's highlighted). */
    focusMod: Modifier,
) {
    // The channel you were watching: the app's one live video view shows through here, behind the window's frame, which
    // is see-through for it. (Inside the frame the see-through part was drawn in a layer of its own, and showed black.)
    val shows = t.main && LiveVideo.hosted
    val back = if (shows) Color.Transparent else Color.Black
    Box(size) {
    if (shows) Box(Modifier.matchParentSize().liveVideoSlot(corner = 8.dp))
    Surface(
        onClick = onClick,
        onLongClick = onOptions,
        modifier = focusMod.matchParentSize()
            .onPreviewKeyEvent { e -> if (io.github.petebutty.viewarr.ui.common.RemoteKeys.action(e) == io.github.petebutty.viewarr.ui.common.RemoteAction.Menu && e.type == KeyEventType.KeyDown) { onOptions(); true } else false }
            .border(3.dp, if (selected) AppColors.Accent else Color(0x33FFFFFF), RoundedCornerShape(8.dp)),
        scale = NoScale,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = back, focusedContainerColor = back, pressedContainerColor = back),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (!shows) AndroidView(
                factory = { ctx ->
                    // TextureView (as the film player): several SurfaceViews inside Compose showed sound but no
                    // picture on some boxes (Fire TV Stick 4K Max).
                    (android.view.LayoutInflater.from(ctx).inflate(io.github.petebutty.viewarr.R.layout.vod_player_view, null) as PlayerView).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(AndroidColor.BLACK)
                        keepScreenOn = true
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    }
                },
                update = { view -> if (view.player !== t.player) view.player = t.player },
                onRelease = { view -> view.player = null },
                // (The video view never takes the highlight: it took the first press, and the window wasn't selected.)
                modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
            )
            status?.let {
                Text(
                    it, fontSize = 13.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp).background(Color(0xAA000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            // Channel and programme along the bottom; the selected window also says what the buttons do. Shown for a few
            // seconds after a press, then gone (2026-12-04: on all the time, it covered the subtitles and the picture).
            androidx.compose.animation.AnimatedVisibility(
                visible = showLabel,
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 8.dp),
            ) {
                Text(
                    listOfNotNull(t.channel.number?.let(::formatNumber), t.channel.name).joinToString("  ") +
                        (program?.let { "  ·  " + displayTitle(it) } ?: ""),
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (selected) Text((if (big) "OK: equal size" else "OK: enlarge") + "  ·  Back: full screen  ·  Hold OK: options", fontSize = 11.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                program?.takeIf { it.endTime > it.startTime }?.let { p ->
                    val f = ((now - p.startTime).toFloat() / (p.endTime - p.startTime)).coerceIn(0f, 1f)
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().background(Color(0x44FFFFFF))) {
                        Box(Modifier.fillMaxWidth(f).padding(vertical = 1.dp).background(AppColors.Accent))
                    }
                }
            }
            }
        }
    }
}
}
