package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/**
 * Logo animations (Customise home screen → Logo animations; 2026-12-17): every home tile plays the app's own logo
 * animation while it's highlighted ([Sting]). (Streaming services first played animations from a shared collection
 * list on GitHub; their links stopped working, so the app's own is used for all tiles.)
 */
internal object TileAnimations {
    /**
     * The app's own logo animation, for a logo there's no animation of: the tile goes dark, the logo comes up out of a
     * glow in the service's colour, and a light passes over it, again and again while the tile is highlighted.
     */
    @Composable
    private fun Sting(mark: @Composable (Dp, Dp) -> Unit, colour: Color) {
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
        val loop by rememberInfiniteTransition(label = "sting").animateFloat(0f, 1f, infiniteRepeatable(tween(3400, easing = LinearEasing)), label = "pass")
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF050608))) {
            val w = maxWidth; val h = maxHeight
            // The glow, breathing.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = enter.value * (0.6f + 0.25f * kotlin.math.sin(loop * 6.2832f)) }
                .background(Brush.radialGradient(listOf(colour.copy(alpha = 0.75f), Color.Transparent))))
            Box(Modifier.fillMaxSize().graphicsLayer { val s = 0.55f + 0.45f * enter.value; scaleX = s; scaleY = s; alpha = enter.value }, contentAlignment = Alignment.Center) {
                mark(w * 0.7f, h * 0.44f)
            }
            // The light, crossing in the first part of each turn.
            Canvas(Modifier.fillMaxSize()) {
                val x = (loop * 2.6f - 0.4f) * size.width; val half = size.width * 0.16f
                if (x - half < size.width) drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.2f * enter.value), Color.Transparent),
                    start = Offset(x - half, 0f), end = Offset(x + half, size.height * 0.6f)))
            }
        }
    }

    // (Customise home screen → Logo animations, with any tile style.)
    val on: Boolean get() = io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.TILE_ANIMATED) == 1

    /**
     * Over a tile, once the highlight has rested on it a moment (not while passing over it): the app's own animation
     * for its [mark] ([Sting]), in [colour].
     */
    @Composable
    fun Overlay(service: String, lit: Boolean, mark: @Composable (Dp, Dp) -> Unit, colour: Color) {
        if (!on) return
        var show by remember(service) { mutableStateOf(false) }
        LaunchedEffect(lit) { if (lit) { delay(450); show = true } else show = false }
        if (show) Sting(mark, colour)
    }
}
