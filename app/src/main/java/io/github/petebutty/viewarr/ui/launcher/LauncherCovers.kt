package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.R
import io.github.petebutty.viewarr.data.media.MediaItem

/**
 * Previewarr's own tiles as cinematic covers (2026-12-10, Customise home screen → Tile style): made from the user's own
 * films and shows (the tile's pictures), the name in film-title lettering. Eleven looks: Clean, Blockbuster, Epic, Hero,
 * Poster stack, Marquee, Film strip, Glass, Minimal, Mosaic, Spotlight (every tile on the home screen follows the one chosen). The highlighted tile moves a little (the collage drifts, the scene zooms, the
 * posters fan out, the neon flickers on, the strip runs); the rest stay still. Fonts: SIL OFL (docs/fonts).
 */
internal object LauncherCovers {
    const val CLEAN = 1; const val BLOCKBUSTER = 2; const val EPIC = 3; const val HERO = 4; const val STACK = 5; const val MARQUEE = 6; const val STRIP = 7
    // (2026-12-17.)
    const val GLASS = 8; const val MINIMAL = 9; const val MOSAIC = 10; const val SPOTLIGHT = 11

    private val bebas = FontFamily(Font(R.font.tile_bebas))
    private val anton = FontFamily(Font(R.font.tile_anton))
    private val archivo = FontFamily(Font(R.font.tile_archivo))
    private val monoton = FontFamily(Font(R.font.tile_monoton))
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private val cinzel = FontFamily(Font(R.font.tile_cinzel, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))))
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private val oswald = FontFamily(Font(R.font.tile_oswald, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))))
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private val playfair = FontFamily(Font(R.font.tile_playfair, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))))

    /**
     * A tile's cover. [items]: the films / shows it's made from (their wide pictures and posters); [still]: a picture of
     * its own when it has no items (Live TV's); [colour]: the tile's own colour; [lit]: highlighted (it moves).
     */
    @Composable
    fun Face(style: Int, label: String, colour: Color, items: List<MediaItem>, still: String?, lit: Boolean, background: (@Composable () -> Unit)? = null,
             logo: (@Composable (Dp, Dp) -> Unit)? = null) {
        val wide = remember(items) { items.mapNotNull { it.backdrop }.distinct().take(9) }
        val tall = remember(items) { items.mapNotNull { it.poster }.distinct().take(3) }
        // A tile with no pictures of its own (Music, All apps, an app): a wall from the home screen's own ([lentPictures]),
        // starting at a different one for each tile, so it isn't a name on a flat colour and it drifts when highlighted
        // as the others do. (Not one with its own drawn background: Sports' pitch.)
        val pool = lentPictures
        val lent = remember(label, pool) {
            if (pool.isEmpty()) pool else Math.floorMod(label.hashCode(), pool.size).let { k -> (pool.drop(k) + pool.take(k)).take(9) }
        }
        val pictures = if (wide.isEmpty() && still != null) listOf(still) else if (wide.isEmpty() && background == null) lent else wide
        val name = label.uppercase()
        // The highlighted tile's movement: one slow loop (0..1), still when not highlighted.
        val t = if (lit) rememberInfiniteTransition(label = "cover").animateFloat(0f, 1f,
            infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse), label = "drift").value else 0f
        // [logo]: the service's or app's own logo where the name would be lettered (given the room it may take); the
        // highlighted tile's swells a little with the cover's movement.
        val mark: (@Composable (Dp, Dp) -> Unit)? = logo?.let { draw ->
            { mw, mh -> Box(Modifier.graphicsLayer { val s = if (lit) 1f + 0.07f * t else 1f; scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) { draw(mw, mh) } }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF07080B))) {
            val w = maxWidth; val h = maxHeight
            when (style) {
                HERO -> Hero(pictures.firstOrNull(), name, colour, w, h, t, mark)
                STACK -> Stack(pictures, tall, name, colour, w, h, t, lit, background, mark)
                GLASS -> Glass(pictures, name, colour, w, h, t, background, mark)
                MINIMAL -> Minimal(name, colour, w, h, t, lit, mark)
                MOSAIC -> Mosaic(if (tall.size >= 3) tall else pictures, tall.size >= 3, name, colour, w, h, t, background, mark)
                SPOTLIGHT -> Spotlight(name, colour, w, h, t, lit, mark)
                else -> {
                    if (background != null) background() else Collage(pictures, w, h, t, tint = if (style == EPIC) Color(0xFFC8A05A) else colour,
                        strength = if (style == MARQUEE) 0.15f else if (style == EPIC) 0.45f else 0.3f)
                    // Darker toward the foot, and at the sides, so the name reads.
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = if (style == MARQUEE) 0.55f else 0.15f), 1f to Color.Black.copy(alpha = 0.85f))))
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.75f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f))))
                    when (style) {
                        CLEAN -> Clean(name, colour, w, h, mark)
                        BLOCKBUSTER -> Blockbuster(name, colour, w, h, mark)
                        EPIC -> Epic(name, w, h, mark)
                        MARQUEE -> Marquee(name, colour, w, h, lit, t, mark)
                        STRIP -> Strip(label, w, h, t, mark)
                    }
                }
            }
        }
    }

    /** A font size that fits [text] across [width] (each font's letters are about [perChar] of the size wide), at most [max]. */
    private fun fit(text: String, width: Dp, perChar: Float, max: TextUnit): TextUnit =
        minOf(max.value, width.value / (text.length.coerceAtLeast(3) * perChar)).sp

    /** The pictures in a tilted wall, tinted toward [tint]; drifting sideways while highlighted. */
    @Composable
    private fun Collage(pictures: List<String>, w: Dp, h: Dp, t: Float, tint: Color, strength: Float) {
        if (pictures.isEmpty()) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tint.copy(alpha = 0.9f), Color(0xFF07080B)))))
            return
        }
        val cw = h * 0.8f; val ch = cw * 9f / 16f; val gap = 3.dp
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(Modifier.requiredSize(w * 1.3f, h * 1.45f).rotate(-9f).graphicsLayer { translationX = (t - 0.5f) * cw.toPx() * 0.6f },
                verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
                var k = 0
                repeat(((h * 1.45f) / (ch + gap)).toInt() + 1) { r ->
                    Row(Modifier.graphicsLayer { translationX = if (r % 2 == 1) (cw / 2).toPx() else 0f }, horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(((w * 1.3f) / (cw + gap)).toInt() + 2) {
                            AsyncImage(model = pictures[k++ % pictures.size], contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(cw, ch).clip(RoundedCornerShape(3.dp)))
                        }
                    }
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            Box(Modifier.fillMaxSize().background(tint.copy(alpha = strength)))
        }
    }

    @Composable
    private fun Clean(name: String, colour: Color, w: Dp, h: Dp, mark: (@Composable (Dp, Dp) -> Unit)?) {
        Column(Modifier.fillMaxSize().padding(bottom = h * 0.12f), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
            if (mark != null) Box(Modifier.padding(bottom = h * 0.05f)) { mark(w * 0.66f, h * 0.3f) }
            else Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = bebas, fontSize = fit(name, w * 0.86f, 0.5f, (h.value * 0.36f).sp),
                color = Color.White, letterSpacing = 0.06.em(), shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 3f), 10f)))
            Box(Modifier.padding(top = 2.dp).width(w * 0.18f).height((h.value * 0.022f).coerceAtLeast(2f).dp).background(colour, RoundedCornerShape(2.dp)))
        }
    }

    @Composable
    private fun Blockbuster(name: String, colour: Color, w: Dp, h: Dp, mark: (@Composable (Dp, Dp) -> Unit)?) {
        val size = fit(name, w * 0.88f, 0.5f, (h.value * 0.4f).sp)
        if (mark != null) {
            // The logo over a glow of the tile's colour.
            Box(Modifier.fillMaxSize().padding(bottom = h * 0.12f), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.size(w * 0.8f, h * 0.44f).background(Brush.radialGradient(listOf(colour.copy(alpha = 0.55f), Color.Transparent))))
                Box(Modifier.padding(bottom = h * 0.05f)) { mark(w * 0.7f, h * 0.34f) }
            }
            return
        }
        Box(Modifier.fillMaxSize().padding(bottom = h * 0.1f), contentAlignment = Alignment.BottomCenter) {
            // The glow (the name in the tile's colour, blurred by its shadow), then the name in a metal sheen.
            Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = anton, fontSize = size, color = colour, shadow = Shadow(colour, Offset.Zero, 28f)))
            Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = anton, fontSize = size,
                brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFAAB0BE)))))
        }
    }

    @Composable
    private fun Epic(name: String, w: Dp, h: Dp, mark: (@Composable (Dp, Dp) -> Unit)?) {
        val gold = Brush.verticalGradient(listOf(Color(0xFFFFECB3), Color(0xFFC48C32)))
        Column(Modifier.fillMaxSize().padding(bottom = h * 0.1f), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
            if (mark != null) Box(Modifier.padding(bottom = h * 0.04f)) { mark(w * 0.62f, h * 0.28f) }
            else Box(contentAlignment = Alignment.Center) {
                val size = fit(name, w * 0.84f, 0.78f, (h.value * 0.26f).sp)
                Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = cinzel, fontSize = size, color = Color.Black.copy(alpha = 0.7f),
                    letterSpacing = 0.05.em(), shadow = Shadow(Color.Black, Offset(2f, 3f), 12f)))
                Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = cinzel, fontSize = size, brush = gold, letterSpacing = 0.05.em()))
            }
            // The ornament: two gold lines and a diamond.
            Canvas(Modifier.padding(top = 3.dp).width(w * 0.5f).height(8.dp)) {
                val y = size.height / 2; val c = size.width / 2; val line = Color(0xC8D4AA5A)
                drawLine(line, Offset(0f, y), Offset(c - 12f, y), strokeWidth = 2f)
                drawLine(line, Offset(c + 12f, y), Offset(size.width, y), strokeWidth = 2f)
                rotate(45f, Offset(c, y)) { drawRect(Color(0xFFE6BE6E), Offset(c - 4f, y - 4f), Size(8f, 8f)) }
            }
        }
    }

    @Composable
    private fun Hero(picture: String?, name: String, colour: Color, w: Dp, h: Dp, t: Float, mark: (@Composable (Dp, Dp) -> Unit)?) {
        if (picture != null) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { val s = 1f + 0.08f * t; scaleX = s; scaleY = s })
        // (No picture (an app): its colour, light at the right, so the tile isn't flat.)
        else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(colour.darker(0.35f), colour.darker(0.8f)), start = Offset.Zero, end = Offset(600f, 200f))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to colour.darker(0.4f), 0.45f to colour.darker(0.4f).copy(alpha = 0.6f), 0.8f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f))))
        Column(Modifier.fillMaxHeight().padding(start = w * 0.06f), verticalArrangement = Arrangement.Center) {
            if (mark != null) Box(Modifier.padding(bottom = h * 0.05f)) { mark(w * 0.46f, h * 0.3f) }
            else Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = oswald, fontSize = fit(name, w * 0.62f, 0.5f, (h.value * 0.3f).sp),
                color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 8f)))
            Text("WATCH NOW", maxLines = 1, style = TextStyle(fontFamily = oswald, fontSize = (h.value * 0.065f).sp, color = colour.lighter(), letterSpacing = 0.1.em()))
        }
    }

    @Composable
    private fun Stack(pictures: List<String>, posters: List<String>, name: String, colour: Color, w: Dp, h: Dp, t: Float, lit: Boolean, background: (@Composable () -> Unit)?,
                      mark: (@Composable (Dp, Dp) -> Unit)?) {
        if (background != null) background() else Collage(pictures, w, h, 0f, colour, 0.5f)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        // Three posters fanned out on the right (further apart while highlighted).
        val pw = h * 0.42f; val spread = if (lit) 1f + 0.25f * t else 1f
        Box(Modifier.fillMaxSize().padding(end = w * 0.08f), contentAlignment = Alignment.CenterEnd) {
            posters.take(3).forEachIndexed { k, p ->
                val ang = (k - 1) * 13f * spread
                AsyncImage(model = p, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.graphicsLayer { rotationZ = -ang; translationX = (k - 1) * pw.toPx() * 0.42f * spread; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1.1f) }
                        .width(pw).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)))
            }
        }
        Column(Modifier.fillMaxSize().padding(start = w * 0.06f, bottom = h * 0.14f), verticalArrangement = Arrangement.Bottom) {
            if (mark != null) Box(Modifier.padding(bottom = h * 0.04f)) { mark(w * 0.4f, h * 0.24f) }
            else Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = archivo, fontSize = fit(name, w * 0.5f, 0.78f, (h.value * 0.2f).sp), color = Color.White))
            Box(Modifier.padding(top = 2.dp).width(w * 0.1f).height(3.dp).background(colour))
        }
    }

    @Composable
    private fun Marquee(name: String, colour: Color, w: Dp, h: Dp, lit: Boolean, t: Float, mark: (@Composable (Dp, Dp) -> Unit)?) {
        val neon = colour.lighter()
        // Flickers on when highlighted, then holds.
        val glow = if (lit) (if (t < 0.04f || (t in 0.07f..0.09f)) 0.35f else 1f) else 0.9f
        if (mark != null) {
            // The logo as the sign: lit from behind in the tile's colour, flickering on with it.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(w * 0.9f, h * 0.7f).background(Brush.radialGradient(listOf(neon.copy(alpha = 0.5f * glow), Color.Transparent))))
                Box(Modifier.graphicsLayer { alpha = glow }) { mark(w * 0.7f, h * 0.36f) }
            }
            return
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val size = fit(name, w * 0.86f, 0.95f, (h.value * 0.3f).sp)
            Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = monoton, fontSize = size, color = neon.copy(alpha = glow), shadow = Shadow(neon, Offset.Zero, 30f * glow)))
            Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = monoton, fontSize = size, color = neon.copy(alpha = glow), shadow = Shadow(neon, Offset.Zero, 10f)))
        }
    }

    @Composable
    private fun Strip(label: String, w: Dp, h: Dp, t: Float, mark: (@Composable (Dp, Dp) -> Unit)?) {
        val band = h * 0.16f
        Canvas(Modifier.fillMaxSize()) {
            val b = band.toPx(); val hole = b * 0.48f; val step = b * 1.05f
            val shift = (t * step * 6) % step
            for (y0 in listOf(0f, size.height - b)) {
                drawRect(Color(0xF008080A), Offset(0f, y0), Size(size.width, b))
                var x = -step + shift
                while (x < size.width) {
                    drawRoundRect(Color(0xFF3C3C42), Offset(x + (step - hole) / 2, y0 + (b - hole * 0.8f) / 2), Size(hole, hole * 0.8f), CornerRadius(3f, 3f))
                    x += step
                }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (mark != null) mark(w * 0.66f, h * 0.36f)
            else Text(label, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, style = TextStyle(fontFamily = playfair,
                fontSize = fit(label, w * 0.82f, 0.5f, (h.value * 0.3f).sp), color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(2f, 3f), 12f)))
        }
    }

    /** The name in white, fitted across [width], or the logo when there is one. */
    @Composable
    private fun NameOrMark(name: String, w: Dp, h: Dp, mark: (@Composable (Dp, Dp) -> Unit)?, font: FontFamily, perChar: Float, maxShare: Float, width: Float = 0.8f) {
        if (mark != null) mark(w * width * 0.85f, h * maxShare)
        else Text(name, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = font, fontSize = fit(name, w * width, perChar, (h.value * maxShare).sp),
            color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 10f)))
    }

    /** Glass: the pictures behind, darkened, and a frosted pane over them with the name or logo; light runs along its top edge. */
    @Composable
    private fun Glass(pictures: List<String>, name: String, colour: Color, w: Dp, h: Dp, t: Float, background: (@Composable () -> Unit)?, mark: (@Composable (Dp, Dp) -> Unit)?) {
        if (background != null) background() else Collage(pictures, w, h, t, colour, 0.35f)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxSize().padding(horizontal = w * 0.09f, vertical = h * 0.16f)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), colour.copy(alpha = 0.22f), Color.White.copy(alpha = 0.10f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f))), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) {
            // The sheen, sliding across while highlighted.
            Canvas(Modifier.fillMaxSize()) {
                val x = (0.15f + 0.7f * t) * size.width
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.16f), Color.Transparent), start = Offset(x - size.width * 0.25f, 0f), end = Offset(x + size.width * 0.25f, size.height)))
            }
            NameOrMark(name, w * 0.82f, h * 0.68f, mark, oswald, 0.5f, 0.42f)
        }
    }

    /** Minimal: near-black, the name or logo in the middle, a thin line in the tile's colour under it (longer while highlighted). */
    @Composable
    private fun Minimal(name: String, colour: Color, w: Dp, h: Dp, t: Float, lit: Boolean, mark: (@Composable (Dp, Dp) -> Unit)?) {
        Box(Modifier.fillMaxSize().background(Color(0xFF101116)))
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(colour.copy(alpha = if (lit) 0.22f else 0.12f), Color.Transparent))))
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            NameOrMark(name, w, h, mark, archivo, 0.72f, 0.22f, width = 0.78f)
            Box(Modifier.padding(top = h * 0.07f).width(w * (if (lit) 0.16f + 0.1f * t else 0.12f)).height(2.dp).background(colour, RoundedCornerShape(1.dp)))
        }
    }

    /** Mosaic: a straight grid of the tile's posters (or its wide pictures), darkened, the name across a band in the middle;
     *  the grid slides slowly while highlighted. */
    @Composable
    private fun Mosaic(pictures: List<String>, posters: Boolean, name: String, colour: Color, w: Dp, h: Dp, t: Float, background: (@Composable () -> Unit)?,
                       mark: (@Composable (Dp, Dp) -> Unit)?) = Box(Modifier.fillMaxSize()) {
        if (background != null || pictures.isEmpty()) { if (background != null) background() else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(colour, Color(0xFF07080B))))) }
        else {
            val cw = if (posters) h * 0.5f * 2f / 3f else h * 0.5f * 16f / 9f; val ch = h * 0.5f
            Column(Modifier.requiredSize(w * 1.4f, h).graphicsLayer { translationX = -(t * cw.toPx()) }) {
                var k = 0
                repeat(2) {
                    Row {
                        repeat(((w * 1.4f) / cw).toInt() + 1) {
                            AsyncImage(model = pictures[k++ % pictures.size], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(cw, ch))
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Box(Modifier.fillMaxWidth().height(h * 0.42f).align(Alignment.Center).background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.8f), Color.Black.copy(alpha = 0.55f)))))
        Box(Modifier.fillMaxWidth().height(2.dp).align(Alignment.Center).offset(y = h * 0.21f).background(colour))
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NameOrMark(name, w, h, mark, bebas, 0.5f, 0.3f) }
    }

    /** Spotlight: a dark stage, a beam in the tile's colour falling on the name or logo; it sweeps while highlighted. */
    @Composable
    private fun Spotlight(name: String, colour: Color, w: Dp, h: Dp, t: Float, lit: Boolean, mark: (@Composable (Dp, Dp) -> Unit)?) {
        val light = colour.lighter()
        Box(Modifier.fillMaxSize().background(Color(0xFF060608)))
        Canvas(Modifier.fillMaxSize()) {
            val top = Offset(size.width * (0.5f + (if (lit) (t - 0.5f) * 0.5f else 0f)), -size.height * 0.15f)
            val spread = size.width * 0.3f; val floor = size.height * 0.92f
            val beam = androidx.compose.ui.graphics.Path().apply {
                moveTo(top.x - size.width * 0.03f, top.y); lineTo(top.x + size.width * 0.03f, top.y)
                lineTo(size.width / 2 + spread, floor); lineTo(size.width / 2 - spread, floor); close()
            }
            drawPath(beam, Brush.verticalGradient(listOf(light.copy(alpha = 0.55f), light.copy(alpha = 0.08f)), startY = top.y, endY = floor))
            // The pool of light on the floor.
            drawOval(Brush.radialGradient(listOf(light.copy(alpha = 0.45f), Color.Transparent), center = Offset(size.width / 2, floor), radius = spread * 1.2f),
                topLeft = Offset(size.width / 2 - spread * 1.2f, floor - size.height * 0.1f), size = Size(spread * 2.4f, size.height * 0.2f))
        }
        Box(Modifier.fillMaxSize().padding(top = h * 0.1f), contentAlignment = Alignment.Center) { NameOrMark(name, w, h, mark, anton, 0.5f, 0.3f) }
    }

    /** Wide pictures from the user's own films and shows (the home screen's wallpaper pool), for tiles that have none. */
    var lentPictures: List<String> by androidx.compose.runtime.mutableStateOf(emptyList())

    /** The cover style that's on (Customise home screen → Tile style), 0 = Colours. */
    // (A value past the last style, the old "Animated logos" (now the Logo animations switch): Clean.)
    val style: Int get() = io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.TILE_STYLE).let { if (it > SPOTLIGHT) CLEAN else it }

    // Each streaming service's own colour, for its name on a cover (the colour its name is known by, not its tile's dark background).
    private val serviceColours = mapOf(
        "netflix" to 0xFFE50914, "prime video" to 0xFF00A8E1, "disney+" to 0xFF1F5BFF, "apple tv+" to 0xFFB8BCC8, "apple tv" to 0xFFB8BCC8,
        "hbo max" to 0xFF2A5BFF, "max" to 0xFF2A5BFF, "paramount+" to 0xFF0064FF, "hulu" to 0xFF1CE783, "peacock" to 0xFFFFB400,
        "now" to 0xFF27C3E8, "bbc iplayer" to 0xFFF54997, "itvx" to 0xFFB6F23B, "channel 4" to 0xFF8C6BFF, "crunchyroll" to 0xFFF47521,
        "discovery+" to 0xFF2F5BFF, "shudder" to 0xFFE0181B, "hbo" to 0xFF9B6BFF, "fx" to 0xFFE53935, "amc" to 0xFFE6E6E6,
        "fox" to 0xFF1E88E5, "sky atlantic" to 0xFF2BA6FF, "youtube" to 0xFFFF2020, "plex" to 0xFFE5A00D, "jellyfin" to 0xFFAA5CC3,
        "emby" to 0xFF52B54B, "spotify" to 0xFF1ED760, "twitch" to 0xFF9146FF)
    private val spare = listOf(0xFFE11D48, 0xFFF59E0B, 0xFF22C55E, 0xFF06B6D4, 0xFF3B82F6, 0xFF8B5CF6, 0xFFEC4899, 0xFF14B8A6)

    /** [name]'s colour: a known service's own, else one of a few strong colours chosen by the name (the same each time). */
    fun colourFor(name: String): Color {
        val key = name.substringBefore(" · ").trim().lowercase()
        val known = serviceColours[key] ?: serviceColours.entries.firstOrNull { key.startsWith(it.key) }?.value
        return Color(known ?: spare[Math.floorMod(key.hashCode(), spare.size)])
    }

    /**
     * An app's colour, read from its icon: the average of its strong, bright pixels (white, black and grey left out), so
     * SmartTube is red, Kodi blue. Null when the icon is all greys.
     */
    fun colourOf(icon: android.graphics.Bitmap): Color? {
        val small = android.graphics.Bitmap.createScaledBitmap(icon, 24, 24, true)
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        val hsv = FloatArray(3)
        for (y in 0 until 24) for (x in 0 until 24) {
            val p = small.getPixel(x, y)
            if (android.graphics.Color.alpha(p) < 200) continue
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.35f || hsv[2] < 0.35f) continue
            r += android.graphics.Color.red(p); g += android.graphics.Color.green(p); b += android.graphics.Color.blue(p); n++
        }
        return if (n < 12) null else Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    private fun Double.em() = (this * 1.0).let { androidx.compose.ui.unit.TextUnit(it.toFloat(), androidx.compose.ui.unit.TextUnitType.Em) }
    private fun Color.darker(f: Float) = Color(red * f, green * f, blue * f, alpha)
    private fun Color.lighter() = Color(minOf(1f, red * 1.2f + 0.2f), minOf(1f, green * 1.2f + 0.2f), minOf(1f, blue * 1.2f + 0.2f), alpha)
}
