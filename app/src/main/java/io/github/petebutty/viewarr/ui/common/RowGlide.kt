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
     * For the LazyRow: [pinned] the highlight stays put (Row alignment not Free); [lastIndex] the last card's index;
     * [clipStart] nothing drawn left of this (the card before the highlighted one peeking in at the edge).
     */
    fun modifier(pinned: Boolean, lastIndex: Int, clipStart: Dp): Modifier = if (!pinned) Modifier else Modifier
        .onFocusChanged { rowFocused = it.hasFocus }
        .drawWithContent {
            val left = clipStart.toPx()
            clipRect(left = left, top = -size.height, right = size.width * 2, bottom = size.height * 2) { this@drawWithContent.drawContent() }
        }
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
