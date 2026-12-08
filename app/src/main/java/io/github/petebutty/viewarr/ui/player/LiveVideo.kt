package io.github.petebutty.viewarr.ui.player

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.petebutty.viewarr.playback.AspectMode
import io.github.petebutty.viewarr.playback.PlaybackViewModel
import kotlin.math.roundToInt

/*
 * Live TV's one picture (2026-11-28). The channel used to be drawn by a video view inside each page that showed it
 * (the guide's window and full screen in one, the home screen's corner in another), so moving between those pages
 * handed the decoder from one view to the next and the picture stopped for half a second or more each time.
 *
 * Now there's one video view for the whole app, [LiveVideoHost], low down under every page, kept while a channel
 * plays. A page that shows the channel puts a [liveVideoSlot] where the picture goes: the slot says where it is and
 * leaves that part of the page see-through, so the picture underneath shows there. The view moves to whichever slot is
 * up; with none it waits just off the screen, still holding the picture, so the next slot shows it at once.
 * (The page is see-through only inside the slot's rounded corners: the picture looks rounded with nothing clipping
 * the video itself.)
 */
object LiveVideo {
    /** The one view in use (TV apps); Previewarr Mobile keeps a view in its own channel page. */
    val hosted: Boolean get() = !io.github.petebutty.viewarr.BuildConfig.MOBILE

    internal class Slot(val coords: LayoutCoordinates, val corner: Dp)

    /** The slot on screen now (the latest to appear), and a tick whenever it moves, for the view to follow it. */
    internal var slot: Slot? = null
    /** Where the slot was last seen (in the window) and how round: the view is only told when this changes. */
    internal var seen: androidx.compose.ui.geometry.Rect? = null
    internal var seenCorner: Dp = 0.dp
    /** Bumped when a slot comes or goes (rare); the slot moving is told through [remeasure] instead. */
    internal var moved by mutableIntStateOf(0)
    /** The view's own layout, run again at once when the slot has moved (see liveVideoSlot). */
    internal var remeasure: androidx.compose.ui.layout.Remeasurement? = null
    internal var owner: Any? by mutableStateOf(null)
}

/**
 * Where live TV's picture shows on this page: this space, with [corner] rounded corners while it's a window (not when
 * it fills the screen). Put it under anything that should be over the picture (the info bar, subtitles).
 */
fun Modifier.liveVideoSlot(corner: Dp = 0.dp): Modifier = composed {
    val me = remember { Any() }
    DisposableEffect(Unit) {
        LiveVideo.owner = me
        android.util.Log.i("LiveVideo", "slot ${System.identityHashCode(me)} appears and takes the picture")
        onDispose {
            android.util.Log.i("LiveVideo", "slot ${System.identityHashCode(me)} goes${if (LiveVideo.owner === me) " (it had the picture)" else ""}")
            if (LiveVideo.owner === me) { LiveVideo.owner = null; LiveVideo.slot = null; LiveVideo.seen = null; LiveVideo.moved++ }
        }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    // Where this space was last seen, whether or not it had the picture: for taking the picture over at once when the
    // slot that had it goes. (Multi-view's window over full-screen live TV, 2026-12-04: closing it left the full-screen
    // slot, which hadn't moved, without the picture and the screen black.)
    val lastCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    if (LiveVideo.owner == null) androidx.compose.runtime.SideEffect {
        if (LiveVideo.owner != null) return@SideEffect
        LiveVideo.owner = me
        android.util.Log.i("LiveVideo", "slot ${System.identityHashCode(me)} takes the picture over (no slot had it)")
        lastCoords[0]?.takeIf { it.isAttached }?.let { c ->
            LiveVideo.slot = LiveVideo.Slot(c, corner)
            LiveVideo.seen = androidx.compose.ui.geometry.Rect(c.positionInRoot(), c.size.toSize()); LiveVideo.seenCorner = corner
        }
        LiveVideo.moved++
    }
    this
        // The view is told only when this space has really moved or changed size, and then laid out again at once,
        // in the same frame, before anything is drawn: so the picture never trails behind its space (black showed
        // ahead of it as it grew to full screen), and nothing is laid out again while it stays put (telling it on
        // every pass made the two lay each other out for ever, 60 times a second. 2026-11-28).
        .onGloballyPositioned { c ->
            lastCoords[0] = c
            if (LiveVideo.owner == null) LiveVideo.owner = me
            if (LiveVideo.owner !== me) return@onGloballyPositioned
            val at = androidx.compose.ui.geometry.Rect(c.positionInRoot(), c.size.toSize())
            val first = LiveVideo.slot == null
            LiveVideo.slot = LiveVideo.Slot(c, corner)
            if (at == LiveVideo.seen && corner == LiveVideo.seenCorner && !first) return@onGloballyPositioned
            LiveVideo.seen = at; LiveVideo.seenCorner = corner
            val r = LiveVideo.remeasure
            if (r == null || runCatching { r.forceRemeasure() }.isFailure) LiveVideo.moved++
        }
        // See-through here: the page drawn so far is cleared to show the picture under it (rounded only while it's a
        // window, as the picture is).
        .drawBehind {
            val r = if (size.width < view.width * 0.9f) corner.toPx() else 0f
            drawRoundRect(Color.Black, cornerRadius = CornerRadius(r), blendMode = BlendMode.Clear)
        }
}

/**
 * The one live video view, under every page (TV apps). Kept while a channel plays; placed over the slot on screen,
 * else just off the screen at its last size (still holding the picture, so it shows again without a pause).
 */
@OptIn(UnstableApi::class)
@Composable
fun LiveVideoHost(vm: PlaybackViewModel) {
    if (!LiveVideo.hosted) return
    val channel by vm.channel.collectAsStateWithLifecycle()
    // Auto frame rate for live TV: the TV's own mode is put back here, once no channel is playing. (It was put back
    // whenever the guide's screens left, with the channel still playing in the home screen's corner: the TV changed
    // rate and went black for a second on every trip from the guide to the home screen. 2026-12-01.)
    val afrActivity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    androidx.compose.runtime.LaunchedEffect(channel == null) {
        if (channel == null && afrActivity != null) io.github.petebutty.viewarr.playback.FrameRateMatcher.Live.restore(afrActivity)
    }
    if (channel == null) return
    val playerVersion by vm.playerVersion.collectAsStateWithLifecycle()
    val aspect by vm.aspect.collectAsStateWithLifecycle()
    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // (The last size used, kept while parked off the screen: no resizing the decoder's picture when it comes back.)
    val last = remember { intArrayOf(1, 1) }
    // (Rounded while it's a window, square when it fills the screen: the page doesn't cover the picture's corners, so
    // the view rounds them itself. 2026-11-28: the guide's window had gone square.)
    val round = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { here = it }) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    keepScreenOn = true
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    // (Subtitles are drawn by the page, over the picture: this view is under the page.)
                    subtitleView?.visibility = android.view.View.GONE
                }
            },
            update = { view ->
                @Suppress("UNUSED_EXPRESSION") playerVersion
                if (view.player !== vm.player) view.player = vm.player
                view.resizeMode = when (aspect) {
                    AspectMode.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectMode.Zoom -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectMode.Stretch -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
            onRelease = { view -> view.player = null },
            // Placed in the layout step only (read there), so following a slot as it glides doesn't rebuild anything.
            // (Never takes the highlight: sitting in Multi-view's first window, it took presses meant for the windows.)
            modifier = Modifier.focusProperties { canFocus = false }.then(RemeasureHook).layout { measurable, constraints ->
                @Suppress("UNUSED_EXPRESSION") LiveVideo.moved
                val host = here
                val slot = LiveVideo.slot?.coords?.takeIf { it.isAttached }
                val box = if (host != null && host.isAttached && slot != null) host.localBoundingBoxOf(slot, clipBounds = false) else null
                if (box != null && box.width >= 1f && box.height >= 1f) {
                    last[0] = box.width.roundToInt(); last[1] = box.height.roundToInt()
                    val small = box.width < constraints.maxWidth * 0.9f
                    round.floatValue = if (small) (LiveVideo.slot?.corner ?: 0.dp).toPx() else 0f
                    val p = measurable.measure(Constraints.fixed(last[0], last[1]))
                    layout(constraints.maxWidth, constraints.maxHeight) { p.place(box.left.roundToInt(), box.top.roundToInt()) }
                } else {
                    val p = measurable.measure(Constraints.fixed(last[0], last[1]))
                    layout(constraints.maxWidth, constraints.maxHeight) { p.place(-last[0] - 16, 0) }
                }
            }.graphicsLayer {
                val r = round.floatValue
                clip = r > 0f
                shape = androidx.compose.foundation.shape.RoundedCornerShape(r)
            }
                // Black behind the picture where it sits, Overscan correction's border included: a 4:3 or letterboxed
                // channel's bars showed the background there (2026-12-08, as the film player).
                .background(androidx.compose.ui.graphics.Color.Black),
        )
    }
}

/** Hands the view's layout to [LiveVideo.remeasure], so a slot that moved can have it run again straight away. */
private object RemeasureHook : androidx.compose.ui.layout.RemeasurementModifier {
    override fun onRemeasurementAvailable(remeasurement: androidx.compose.ui.layout.Remeasurement) { LiveVideo.remeasure = remeasurement }
}

/** Live TV's subtitles, over the picture (the video view under the page doesn't draw them). */
@OptIn(UnstableApi::class)
@Composable
fun LiveSubtitles(vm: PlaybackViewModel, modifier: Modifier = Modifier) {
    val playerVersion by vm.playerVersion.collectAsStateWithLifecycle()
    val player = remember(playerVersion) { vm.player }
    val cues = remember { mutableStateOf<List<androidx.media3.common.text.Cue>>(emptyList()) }
    DisposableEffect(player) {
        val p = player ?: return@DisposableEffect onDispose { }
        val l = object : androidx.media3.common.Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { cues.value = cueGroup.cues }
        }
        p.addListener(l)
        onDispose { p.removeListener(l); cues.value = emptyList() }
    }
    AndroidView(
        factory = { ctx -> androidx.media3.ui.SubtitleView(ctx).apply { setUserDefaultStyle(); setUserDefaultTextSize() } },
        update = { it.setCues(cues.value) },
        modifier = modifier,
    )
}
