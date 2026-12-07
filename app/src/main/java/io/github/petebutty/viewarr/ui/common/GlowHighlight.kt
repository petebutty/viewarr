package io.github.petebutty.viewarr.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * The highlight on everything outside the TV guide (both apps): a glow of the highlight colour all the way round, a
 * soft halo spilling out from a lighter edge, breathing slowly brighter and dimmer (2026-12-02, as Projectivy's; it was
 * a light running round the edge). One clock breathes every glow ([GlowClock], hosted once in AppRoot), only while
 * something has the highlight; each glow's outline is made once for its size.
 */
object GlowClock {
    /** One turn in this long (slow: 2026-11-25 "make rotation slower"). */
    const val TURN_MS = 4_500L
    /** The ring moves on about this often (30 steps a second). */
    internal const val STEP_MS = 33L
    var angle by mutableFloatStateOf(0f)
        internal set
    /** How strong the glow is, 0.3–1: it breathes, plainly (Projectivy's swells and fades well within a second or two). */
    var glow by mutableFloatStateOf(1f)
        internal set
    /** Breathing: one breath in this long (faster: 2026-12-02), about 20 steps a second so it stays smooth. */
    internal const val BREATH_MS = 1_600L
    internal const val BREATH_STEP_MS = 50L

    /** Rings showing now: the clock runs only while there's one. */
    internal var users by mutableIntStateOf(0)
}

/** The clock for every ring; put once near the top of the app. */
@Composable
fun GlowClockHost() {
    val on = GlowClock.users > 0
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        // (2026-12-02: no turning any more, a glow all the way round that breathes slowly, as Projectivy's: about 12
        // redraws a second where the turning ring made 30.)
        val start = withFrameMillis { it }
        while (true) {
            kotlinx.coroutines.delay(GlowClock.BREATH_STEP_MS - 10)
            withFrameMillis { t ->
                // From full brightness down and back: a cosine, starting at 1.
                val ph = ((t - start) % GlowClock.BREATH_MS) / GlowClock.BREATH_MS.toFloat()
                GlowClock.glow = 0.65f + 0.35f * kotlin.math.cos(ph * 2f * Math.PI.toFloat())
            }
        }
    }
}

/**
 * The rotating glow ring over this card while [on], following [shape]. [grow]: how much the card grows when
 * highlighted (drawn here before the card's own growing, so the ring is grown to match).
 */
fun Modifier.glowHighlight(on: Boolean, shape: Shape, grow: Float = 1f,
                           /** The trailer's own buttons: lit while one of them has the highlight (the card under them isn't). */
                           keep: Boolean = false): Modifier = composed {
    // (One highlight at a time: while a trailer button is picked, the card it sits above loses its glow.)
    val on = on && (keep || io.github.petebutty.viewarr.ui.media.HeroTrailer.picked == 0)
    // Settings → Appearance → Highlight glow off: no glow at all (and nothing kept moving for it). 2026-12-04.
    if (AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.HIGHLIGHT_GLOW) == 1) return@composed Modifier
    // (Low-memory mode: the ring stands still, no redraw every frame, as Viewarr's other heavy extras are off there.)
    val moving = AppColors.palette.heavyExtras
    if (on && moving) DisposableEffect(Unit) { GlowClock.users++; onDispose { GlowClock.users-- } }
    val accent = AppColors.Accent
    val ring = remember { GlowRingPaint() }
    // A turning ring on a layer of its own (with its card): each step redraws only this card, not the page round it.
    // (The glow is drawn behind the card, so it's brightest right at the card's edge and fades outwards, as
    // Projectivy's; the light edge line over it. 2026-12-02: drawn on top as a blurred ring it left a dark gap by the
    // edge and read as a thick border.)
    (if (on && moving) Modifier.graphicsLayer() else Modifier).drawWithContent {
        val g = if (moving) GlowClock.glow else 1f
        if (on) ring.draw(this, shape, grow, accent, behind = true, glow = g)
        drawContent()
        if (on) ring.draw(this, shape, grow, accent, behind = false, glow = g)
    }
}

/** The halo reaches this far out from the card's edge. */
private const val HALO_DP = 9f
/** Bands it's made of: enough that no steps show. */
private const val HALO_BANDS = 9
/** How bright it is at the edge, altogether (0–255). */
private const val HALO_ALPHA = 230f

private class GlowRingPaint {
    private val soft = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeJoin = android.graphics.Paint.Join.ROUND }
    private val matrix = android.graphics.Matrix()
    private var madeFor: Size? = null
    private var madeShape: Shape? = null
    private var madeColour: Color? = null
    private var shader: android.graphics.SweepGradient? = null
    private var path: android.graphics.Path? = null

    fun draw(scope: DrawScope, shape: Shape, grow: Float, accent: Color, behind: Boolean, glow: Float = 1f) = with(scope) {
        val cx = size.width / 2f; val cy = size.height / 2f
        if (madeFor != size || madeShape != shape || madeColour != accent) {
            madeFor = size; madeShape = shape; madeColour = accent
            // The highlight colour the same all the way round, a touch lighter at the edge itself (2026-12-02: it was a
            // bright head running round a faint trace).
            val edge = lerp(accent, Color.White, 0.25f).toArgb()
            shader = android.graphics.SweepGradient(cx, cy, intArrayOf(edge, edge), floatArrayOf(0f, 1f))
            path = when (val o = shape.createOutline(size, layoutDirection, this)) {
                is Outline.Rectangle -> android.graphics.Path().apply { addRect(o.rect.left, o.rect.top, o.rect.right, o.rect.bottom, android.graphics.Path.Direction.CW) }
                is Outline.Rounded -> android.graphics.Path().apply {
                    val r = o.roundRect
                    addRoundRect(android.graphics.RectF(r.left, r.top, r.right, r.bottom),
                        floatArrayOf(r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, r.topRightCornerRadius.x, r.topRightCornerRadius.y,
                            r.bottomRightCornerRadius.x, r.bottomRightCornerRadius.y, r.bottomLeftCornerRadius.x, r.bottomLeftCornerRadius.y),
                        android.graphics.Path.Direction.CW)
                }
                is Outline.Generic -> android.graphics.Path(o.path.asAndroidPath())
            }
        }
        val p = path ?: return@with
        // As Projectivy's (screenshots side by side, 2026-12-03): no edge line, just a short pale halo hugging the card's
        // rounded shape and fading to nothing. Made of soft bands round the outline, not a blur: Android cuts a blur
        // off at a box round the card, and the glow came out square ("boxxy").
        val g = glow.coerceIn(0f, 1f)
        drawIntoCanvas { c ->
            val n = c.nativeCanvas
            n.save()
            n.scale(grow, grow, cx, cy)
            if (behind) {
                soft.color = lerp(accent, Color.White, 0.6f).toArgb()
                // It swells as it brightens and draws back as it dims (as Projectivy's: wider and brighter at the peak).
                val reach = HALO_DP.dp.toPx() * (0.55f + 0.45f * g) / grow
                // Widest band first, each a little brighter towards the edge: they add up to a smooth fade outwards.
                // (Bands spaced closer near the edge, so it's brightest there and the tail is soft.)
                for (i in HALO_BANDS downTo 1) {
                    val t = i / HALO_BANDS.toFloat()
                    soft.strokeWidth = 2f * reach * t * t
                    soft.alpha = (g * HALO_ALPHA / HALO_BANDS).toInt().coerceAtLeast(1)
                    n.drawPath(p, soft)
                }
            }
            n.restore()
        }
    }
}
