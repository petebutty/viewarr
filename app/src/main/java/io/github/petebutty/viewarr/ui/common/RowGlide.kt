@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.petebutty.viewarr.ui.common

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The Movies / Shows row movement for other rows (Music, 2026-11-29: "the lack of smooth animations when moving"): the
 * highlight keeps its place at the row's start and the cards slide under it. The row jumps to its new place in the same
 * frame as the highlight moves, then is drawn where it was and eased into place (one layer moved, nothing laid out
 * again per frame). The same as MediaScreen's PosterRow, which keeps its own copy.
 *
 * Use: [rememberRowGlide] with the row's state; give the LazyRow [modifier] and, while [pinned], [NoScroll] as its
 * LocalBringIntoViewSpec (only the glide moves the row); tell it [focused] as each card takes the highlight.
 */
class RowGlide internal constructor(private val state: LazyListState, private val scope: CoroutineScope) {
    private val glide = mutableFloatStateOf(0f)
    private var job: Job? = null
    private var rowFocused = false
    private var focusedIdx = -1

    /** For each card: not drawn while it's left of the row's start (the one before the highlighted one). */
    fun item(index: Int): Modifier = hiddenLeftOfStart(state, index, { glide.floatValue })

    /** Card [index] took the highlight. */
    fun focused(index: Int) { focusedIdx = index }

    private fun slideTo(newIdx: Int) {
        if (!rowFocused || focusedIdx < 0) return
        val items = state.layoutInfo.visibleItemsInfo
        val from = items.firstOrNull { it.index == focusedIdx }
        val to = items.firstOrNull { it.index == newIdx }
        // (Not both on screen: the row jumps to the card being moved to, so it isn't highlighted off the edge.)
        if (from == null || to == null) { scope.launch { runCatching { state.scrollToItem(newIdx) } }; return }
        val used = state.dispatchRawDelta((to.offset - from.offset).toFloat())
        if (used == 0f) return
        // (Never more than one card behind, however fast the presses come.)
        val step = kotlin.math.abs(used)
        glide.floatValue = (glide.floatValue + used).coerceIn(-step, step)
        job?.cancel()
        job = scope.launch {
            androidx.compose.animation.core.animate(glide.floatValue, 0f,
                animationSpec = androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { v, _ -> glide.floatValue = v }
        }
    }

    /**
     * For the LazyRow: [pinned] the highlight stays put (Row alignment not Free); [lastIndex] the last card's index.
     * (No line cut at the row's start any more: it cut the highlighted card's grown edge and glow off straight. The
     * card before the highlighted one is hidden whole instead: [item]. 2026-12-02.)
     */
    @Suppress("UNUSED_PARAMETER")
    fun modifier(pinned: Boolean, lastIndex: Int, clipStart: Dp = Dp.Unspecified): Modifier = if (!pinned) Modifier else Modifier
        .onFocusChanged { rowFocused = it.hasFocus }
        .graphicsLayer { translationX = glide.floatValue }
        // (From the key press, not the focus change: moving the row while focus was changing crashed Movies once.)
        .onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown) when (e.key) {
                Key.DirectionRight -> if (focusedIdx < lastIndex) slideTo(focusedIdx + 1)
                Key.DirectionLeft -> if (focusedIdx > 0) slideTo(focusedIdx - 1)
                else -> Unit
            }
            false
        }

    companion object {
        /** A pinned row: bring-into-view never scrolls it (the glide does). */
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        val NoScroll = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
        }
    }
}

@Composable
fun rememberRowGlide(state: LazyListState): RowGlide {
    val scope = rememberCoroutineScope()
    return remember(state) { RowGlide(state, scope) }
}


/**
 * A row's card left of the row's start (the card before the highlighted one, or sliding out) isn't drawn, so rows need
 * no line cut at their start, which cut the highlighted card's grown edge and its glow ring off straight (2026-12-02,
 * every row). [glide]: the row's slide, in pixels (it's drawn shifted by that).
 */
fun hiddenLeftOfStart(state: LazyListState, index: Int, glide: () -> Float = { 0f }, onScreen: Boolean = false): Modifier = Modifier.graphicsLayer {
    val info = state.layoutInfo
    val at = info.visibleItemsInfo.firstOrNull { it.index == index }?.offset
    // ([onScreen]: hidden only once its left edge would go off the row's own edge (past the room before the first
    // card), so at a row's end a card that fits whole in that room still shows. The home screen's rows, 2026-12-09:
    // small tiles at the end of the row left a gap at the left.)
    val edge = if (onScreen) info.viewportStartOffset.toFloat() else 0f
    alpha = if (at != null && at + glide() < edge - 2f) 0f else 1f
}

/**
 * A grid's poster at [index], hidden once it starts going up under the grid's top edge: the room left above the first
 * row (for a grown, glowing poster) otherwise shows a strip of the row scrolled off above. 2026-12-03. [glide]: the
 * grid's own slide, if it has one.
 */
fun hiddenAboveTop(state: androidx.compose.foundation.lazy.grid.LazyGridState, index: Int, glide: () -> Float = { 0f }): Modifier = Modifier.graphicsLayer {
    val info = state.layoutInfo
    val at = info.visibleItemsInfo.firstOrNull { it.index == index }?.offset?.y
    // (Only once it crosses the grid's own top edge, above the room: hidden as soon as it went into the room, the top
    // row, which sits just inside it, vanished. 2026-12-03.)
    alpha = if (at != null && at + glide() < info.viewportStartOffset - 2f) 0f else 1f
}
