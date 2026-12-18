package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.trailers.TrailerRepository
import io.github.petebutty.viewarr.ui.theme.Wallpaper

/**
 * The Viewarr launcher's trailer (its home screen and every page, 2026-11-25): no frame, at the top right, 58% of the
 * width, 16:9. The whole picture shows (no zoom), its left and lower edges fading into the title's full-page wallpaper
 * behind it (appBackground's title artwork, which stays while it plays): the left tenth and the lowest 15%, nothing
 * hidden. 2026-12-17.
 *
 * Put it in a full-width box at the top of the screen.
 */
@Composable
fun BoxScope.FadedTrailer(item: MediaItem?, active: Boolean, trailers: TrailerRepository, onShowing: (Boolean) -> Unit = {},
                          /** The space is shorter than the corner picture (a page's header): the trailer that tall, 16:9,
                           *  so the whole picture shows (it was cut off at the header's foot, half of it out of sight). */
                          fitHeight: Dp? = null,
                          /** How far down from the top it starts (the pages: level with the header's text). */
                          top: Dp = androidx.compose.ui.unit.Dp(0f),
                          /** Its buttons just above the card with the highlight ([TrailerSpot]) instead of at the
                           *  trailer's foot: for where rows of cards come up over the foot (Previewarr's home with all
                           *  its rows showing), which hid them. */
                          buttonsAboveCard: Boolean = false) {
    // (No trailer while a shared look's screenshots are taken: it held up the pages. 2026-12-10.)
    @Suppress("NAME_SHADOWING") val active = active && !io.github.petebutty.viewarr.ui.settings.LookShots.capturing
    var showing by remember { mutableStateOf(false) }
    Box(Modifier.align(Alignment.TopEnd).padding(top = top)
        .then(if (fitHeight != null) Modifier.height(fitHeight).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true) else Modifier.fillMaxWidth(0.58f).aspectRatio(16f / 9f))
        .clipToBounds()
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // A little see-through all over (the page faintly through it), and its left and lower edges melting into
            // the wallpaper behind it; the top and right run to the screen's edges (2026-12-17: all four faded was tried;
            // the left fifth and from 65% down, the lowest 14% hidden, was too much: now the left tenth and lowest 15%).
            drawRect(Color.Black.copy(alpha = 0.85f), blendMode = BlendMode.DstIn)
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.1f to Color.Black), blendMode = BlendMode.DstIn)
            drawRect(Brush.verticalGradient(0f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }) {
        TrailerPreview(item = item, active = active, trailers = trailers, onShowing = { showing = it; onShowing(it) },
            // (The whole picture, no zoom: the left and lower edges fade instead. 2026-12-17; was enlarged 35%, then 15%, cutting off
            // its edges, a channel's logo in the corner among them.)
            modifier = Modifier.fillMaxSize())
    }
    // Its Watch and Full screen buttons (HeroTrailer). Over a row of cards: just above the card with the highlight, at
    // the right (level with the row's name, at the left), measured from the card itself ([TrailerSpot]), so they're
    // right whatever size the rows are set to and wherever the row has come to rest. Otherwise (a grid of posters, one
    // row at a time, nothing measured yet): over the trailer's foot, clear of its faded edges.
    if (showing && active && buttonsAboveCard && TrailerSpot.has) {
        var here by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
        val room = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
        Box(Modifier.align(Alignment.TopEnd).onGloballyPositioned { here = it }) {
            TrailerButtons(item, Modifier.padding(end = 24.dp).offset {
                TrailerSpot.moved
                val cardTop = runCatching {
                    val h = here?.takeIf { it.isAttached }
                    val c = TrailerSpot.card?.takeIf { it.isAttached }
                    if (h != null && c != null) h.localPositionOf(c, androidx.compose.ui.geometry.Offset.Zero).y else null
                }.getOrNull()
                // (The card gone this moment, a page closing: off the screen rather than somewhere wrong.)
                androidx.compose.ui.unit.IntOffset(0, if (cardTop == null) -10000 else (cardTop - room).toInt().coerceAtLeast(0))
            })
        }
    } else if (showing && active) Box(Modifier.align(Alignment.TopEnd).padding(top = top)
        .then(if (fitHeight != null) Modifier.height(fitHeight).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true) else Modifier.fillMaxWidth(0.58f).aspectRatio(16f / 9f))) {
        TrailerButtons(item, Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 40.dp))
    }
}

/**
 * Where the card with the highlight is on screen, for the trailer's buttons that sit just above it (a row of cards
 * under the faded trailer: Previewarr's home screen and its pages). A card says so with [track]; only the highlighted
 * one is watched, so it costs nothing for the rest.
 */
object TrailerSpot {
    internal var card: androidx.compose.ui.layout.LayoutCoordinates? = null
    /** A row's card has the highlight (not a grid's poster: there the buttons stay at the trailer's foot). */
    internal var has by mutableStateOf(false)
    /** Goes up each time the highlighted card is placed somewhere new (the highlight moved, the rows scrolled). */
    internal var moved by androidx.compose.runtime.mutableIntStateOf(0)

    /** [row] false: a grid's poster; with the highlight on it, no card is followed (rows above it are in the way). */
    fun Modifier.track(row: Boolean = true): Modifier = composed {
        var focused by remember { mutableStateOf(false) }
        onFocusChanged { focused = it.isFocused; if (it.isFocused && !row) { card = null; has = false } }
            .then(if (focused && row) Modifier.onGloballyPositioned { card = it; has = true; moved++ } else Modifier)
    }
}
