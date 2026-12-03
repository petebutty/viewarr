package io.github.petebutty.viewarr.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * How long the splash's logo takes (2026-12-03, the new one: about 3 s, ending on the particles' dot). The home screen is drawn only after
 * [END_MS] (AppRoot), so the animation has the main thread to itself. After it, while the app is still getting ready, the
 * logo keeps a gentle wave and the particle stream keeps flowing, so it plainly isn't stuck.
 */
object SplashTiming {
    const val END_MS: Long = 3_000L
}

/**
 * Opening splash (2026-12-03, chosen from a preview page: "Stack assembles"): the logo's three play buttons fly in from off
 * screen like ships, back one first, each with a fading trail of light behind it, and brake hard to land as the logo; the
 * front one gives a small press with a glow; the name comes in (Previewarr: "pre" then drops in from above in orange and
 * nudges "viewarr" along); and particles in the buttons' colours pour out of the logo, flow along under the name and
 * gather at its end into a coloured dot. Still loading after that: a wave runs through the buttons and the dot breathes.
 * AppRoot fades it.
 * All plain shapes and two words, drawn on one canvas: cheap on a weak stick. Animations switched off on the box (Android's
 * accessibility setting): the finished logo, still.
 */
@Composable
fun ViewarrSplash() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val still = remember {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    var t by remember { mutableFloatStateOf(if (still) 9f else 0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { t = (it - start) / 1e9f }
    }
    val measurer = rememberTextMeasurer()
    val launcher = io.github.petebutty.viewarr.BuildConfig.LAUNCHER
    val mobile = io.github.petebutty.viewarr.BuildConfig.MOBILE
    val from = ViewarrBrand.From
    val to = ViewarrBrand.To
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF0B0D14))
        // Sizes on the TV's 960-wide canvas (the mark 170 tall at 1920); a phone: the mark and the name one above the other.
        val u = if (mobile) min(size.width, size.height) / 1080f else size.width / 1920f
        val markS = if (mobile) min(size.width, size.height) * 0.55f else 170f * u
        val wordPx = if (mobile) min(size.width, size.height) * 0.145f else 80f * u
        val style = TextStyle(fontFamily = ViewarrBrand.Font, fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(wordPx / density / fontScale, androidx.compose.ui.unit.TextUnitType.Sp), letterSpacing = (-0.03).em)
        val word = measurer.measure("viewarr", style)
        val preText = if (launcher) measurer.measure("pre", style.copy(color = from)) else null
        val preW = preText?.size?.width?.toFloat() ?: 0f
        val wordW = word.size.width + preW
        val gap = 36f * u
        val markX: Float; val markY: Float; val textX: Float; val textY: Float
        if (mobile) {
            markX = (size.width - markS) / 2f; markY = size.height / 2f - markS * 0.8f
            textX = (size.width - wordW) / 2f; textY = markY + markS + 28f * u
        } else {
            val groupW = markS + gap + wordW + 28f * u // (and the dot at the end)
            markX = (size.width - groupW) / 2f; markY = size.height / 2f - markS / 2f
            textX = markX + markS + gap; textY = size.height / 2f - word.size.height / 2f + 6f * u
        }
        val k = markS / 200f

        // The ships: from off screen on the left, fast, braking hard; back first, 0.15 s apart, 0.8 s each.
        val far = (markX + markS) / k + 200f
        fun flyX(i: Int, s: Float): Float = far * (1f - brake(span(s, STARTS[i], STARTS[i] + FLY)))
        // The press as the front one lands: down to 90 %, springing past full, settling.
        val p = t - 1.05f
        val press = when {
            p > 0f && p < 0.12f -> 1f - 0.1f * (p / 0.12f)
            p >= 0.12f && p < 0.3f -> 0.9f + 0.14f * sin(((p - 0.12f) / 0.18f) * PI.toFloat() / 2f)
            p >= 0.3f && p < 0.5f -> 1.04f - 0.04f * easeOut((p - 0.3f) / 0.2f)
            else -> 1f
        }
        val glowPeak = if (p > 0f) max(0f, 1f - abs(p - 0.2f) / 0.5f) else 0f
        // Still loading: a wave back to front through the buttons.
        val waveIn = if (t > END_S) min(1f, (t - END_S) / 0.4f) else 0f
        fun wave(i: Int) = if (waveIn > 0f && !still) max(0f, sin((t - END_S) * 2f * PI.toFloat() / 1.2f - i * 0.9f)) * waveIn else 0f

        translate(markX, markY) {
            // The soft glow behind the front button.
            val glow = 0.35f * span(t, 0.85f, 1.15f) + 0.65f * glowPeak + 0.25f * wave(2)
            if (glow > 0f) {
                val c = Offset(64f * k, 100f * k); val r = 150f * k
                drawCircle(Brush.radialGradient(0f to from.copy(alpha = 0.55f * min(1f, glow)), 1f to to.copy(alpha = 0f), center = c, radius = r), radius = r, center = c)
            }
            scale(k, pivot = Offset.Zero) {
                val brush = Brush.linearGradient(listOf(from, to), start = Offset.Zero, end = Offset(200f, 200f))
                val paths = listOf(ViewarrBrand.Back, ViewarrBrand.Middle, ViewarrBrand.Front)
                for (i in 0..2) {
                    if (t < STARTS[i]) continue
                    val a = min(1f, BASE[i] + 0.35f * wave(i))
                    val x = -flyX(i, t)
                    // The trail: a streak from where it was a moment ago, thinning and fading out behind, with a few
                    // fading copies of the button along it. Gone once it has landed.
                    val back = -flyX(i, t - 0.09f)
                    if (x - back > 2f) {
                        val half = when (i) { 0 -> 30f; 1 -> 28f; else -> 26f }
                        val streak = Path().apply { moveTo(back, 98f); lineTo(x + 40f, 100f - half); lineTo(x + 40f, 100f + half); lineTo(back, 102f); close() }
                        drawPath(streak, Brush.horizontalGradient(0f to to.copy(alpha = 0f), 0.7f to to.copy(alpha = 0.35f), 1f to from.copy(alpha = 0.9f), startX = back, endX = x + 40f), alpha = min(1f, BASE[i] + 0.25f))
                        for (g in 1..4) translate(left = -flyX(i, t - g * 0.025f)) { drawPath(paths[i], brush, alpha = BASE[i] * 0.22f * (1f - g / 5f)) }
                    }
                    translate(left = x + 4f * wave(i)) {
                        if (i == 2 && press != 1f) scale(press, pivot = Offset(60f, 100f)) { drawPath(paths[i], brush, alpha = a) }
                        else drawPath(paths[i], brush, alpha = a)
                    }
                }
            }
        }

        // The name: "viewarr" slides in; Previewarr's "pre" then drops in from above and nudges it along.
        val w = easeOut(span(t, 1.15f, 1.6f))
        val pre = if (launcher) easeOut(span(t, 1.6f, 2.05f)) else 0f
        if (w > 0f) drawText(word, color = Color.White, topLeft = Offset(textX + preW * pre - (1f - w) * 18f * u, textY), alpha = w)
        if (preText != null && pre > 0f) drawText(preText, topLeft = Offset(textX, textY - (1f - pre) * 60f * u), alpha = pre)

        // Particles in the buttons' colours pour out of the logo's tip, stream along under the name and gather at its end,
        // where they settle into a coloured dot, a full stop after the name (2026-12-03). Then the splash is done.
        val wordEnd = textX + preW * pre + word.size.width
        val dotR = 11f * u
        val dotX = wordEnd + 16f * u
        val dotY = textY + word.firstBaseline - dotR * 0.95f
        var arrived = 0
        if (t > FLOW_FROM && !still) {
            val x0 = if (mobile) textX - 20f * u else markX + 150f * k
            val yUnder = textY + word.size.height + 4f * u
            for (n in 0 until PARTICLES) {
                val r1 = rnd(n * 3 + 1); val r2 = rnd(n * 3 + 2); val r3 = rnd(n * 3 + 3)
                val born = FLOW_FROM + (n / PARTICLES.toFloat()) * 0.75f + r1 * 0.1f
                val life = (t - born) / (FLOW_LIFE * (0.85f + 0.3f * r2))
                if (life <= 0f) continue
                if (life >= 1f) { arrived++; continue }
                val e = if (life < 0.5f) 2f * life * life else 1f - (-2f * life + 2f).pow(2) / 2f
                val x = x0 + (dotX - x0) * e
                val rise = life.pow(3)
                val y = (yUnder + (r2 - 0.5f) * 22f * u + sin(t * 4f + r3 * 6.3f) * 4f * u) * (1f - rise) + dotY * rise
                val fade = min(1f, life * 6f)
                val col = lerp(from, to, e)
                val rad = (1.6f + 2.4f * r3) * u * (1.1f - 0.5f * rise)
                // A soft halo and a bright core: two circles, not a gradient each (cheaper on weak boxes).
                drawCircle(col.copy(alpha = 0.22f * fade), radius = rad * 3f, center = Offset(x, y), blendMode = BlendMode.Plus)
                drawCircle(col.copy(alpha = 0.85f * fade), radius = rad, center = Offset(x, y), blendMode = BlendMode.Plus)
            }
        }
        // The dot grows as they arrive, with a little pop when the last one lands; still loading after that, it breathes.
        // (Animations off: the finished dot.)
        if (arrived > 0 || still) {
            val f = if (still) 1f else arrived / PARTICLES.toFloat()
            val popT = t - (FLOW_FROM + 0.85f + FLOW_LIFE * 1.15f)
            val pop = if (popT > 0f && popT < 0.3f) 1f + 0.25f * sin(popT / 0.3f * PI.toFloat()) else 1f
            val breathe = if (t > END_S && !still) 1f + 0.12f * sin((t - END_S) * 2f * PI.toFloat() / 1.2f) else 1f
            val r = dotR * kotlin.math.sqrt(f) * pop * breathe
            drawCircle(Brush.radialGradient(0f to to.copy(alpha = 0.45f), 1f to to.copy(alpha = 0f), center = Offset(dotX, dotY), radius = r * 3f), radius = r * 3f, center = Offset(dotX, dotY))
            drawCircle(Brush.linearGradient(listOf(from, to), start = Offset(dotX - r, dotY - r), end = Offset(dotX + r, dotY + r)), radius = r, center = Offset(dotX, dotY))
        }
    }
}

private val STARTS = floatArrayOf(0f, 0.15f, 0.3f)
private const val FLY = 0.8f
private val BASE = floatArrayOf(0.3f, 0.6f, 1f)
private const val END_S = SplashTiming.END_MS / 1000f
private const val FLOW_FROM = 1.0f
private const val FLOW_LIFE = 0.95f
private const val PARTICLES = 90

private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun easeOut(x: Float) = 1f - (1f - x).pow(3)
private fun brake(x: Float) = 1f - (1f - x).pow(4)
/** A steady pseudo-random number in 0..1 for particle [n] (the same every frame). */
private fun rnd(n: Int): Float { val s = sin(n * 12.9898f + 78.233f) * 43758.547f; return s - floor(s) }
