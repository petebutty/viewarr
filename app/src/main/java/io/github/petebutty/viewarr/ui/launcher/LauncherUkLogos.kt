package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The channels' and players' own logos, kept in the app (assets/brands) for the ones whose pictures from TMDB don't
 * work on a tile or in the banner: an app icon, a logo that drew as a blank or a blob, or none at all. They were
 * lettering drawn here in the app's font until 2026-12-16, which read as the name typed out, not as the logo.
 * [white]: a logo in one dark ink, drawn white on the dark tile and banner; the others keep their own colours.
 */
internal object LauncherUkLogos {
    private class Logo(val file: String, val bg: List<Color>, val white: Boolean = false)

    private val dark = listOf(Color(0xFF16181D), Color(0xFF07080A))
    private val navy = listOf(Color(0xFF0E2A5C), Color(0xFF06142E))
    private val youtube = Logo("youtube", dark)

    private val logos: Map<String, Logo> = mapOf(
        "bbc one" to Logo("bbcone", dark),
        "bbc two" to Logo("bbctwo", dark),
        "bbc iplayer" to Logo("iplayer", dark),
        "itv1" to Logo("itv1", listOf(Color(0xFF1C2D6E), Color(0xFF0B1433))),
        "itvx" to Logo("itvx", dark),
        "fx" to Logo("fx", listOf(Color(0xFF141414), Color(0xFF000000)), white = true),
        "sky atlantic" to Logo("skyatlantic", navy),
        "sky go" to Logo("skygo", navy, white = true),
        "now" to Logo("now", listOf(Color(0xFF0A3B3F), Color(0xFF041A1C)), white = true),
        "shudder" to Logo("shudder", listOf(Color(0xFF140000), Color(0xFF000000))),
        "youtube" to youtube,
        // (The app's own YouTube tile, named apart from the YouTube app's.)
        "youtube (native)" to youtube,
        "youtube music" to Logo("ytmusic", dark),
    )

    fun has(service: String) = key(service) in logos
    private fun key(service: String) = service.substringBefore(" · ").trim().lowercase()

    /** [logo] at most [h] tall and [maxW] wide, its shape kept. A stacked one (nearly square) gets half as much height again. */
    @Composable
    private fun Picture(logo: Logo, h: Dp, maxW: Dp) {
        val context = LocalContext.current
        val bmp = remember(logo.file) {
            runCatching { context.assets.open("brands/${logo.file}.png").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull()
        } ?: return
        val ratio = bmp.width.toFloat() / bmp.height
        val tall = if (ratio < 2f) h * 1.5f else h
        val w = if (tall * ratio > maxW) maxW else tall * ratio
        Image(bmp, null, contentScale = ContentScale.Fit, colorFilter = if (logo.white) ColorFilter.tint(Color.White) else null,
            modifier = Modifier.size(width = w, height = w / ratio))
    }

    /** The logo as large as fits in [maxW] by [maxH] (a cover's name place). */
    @Composable
    fun Fitted(service: String, maxW: Dp, maxH: Dp) {
        val logo = logos[key(service)] ?: return
        val context = LocalContext.current
        val bmp = remember(logo.file) {
            runCatching { context.assets.open("brands/${logo.file}.png").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull()
        } ?: return
        val ratio = bmp.width.toFloat() / bmp.height
        val w = if (maxH * ratio > maxW) maxW else maxH * ratio
        Image(bmp, null, contentScale = ContentScale.Fit, colorFilter = if (logo.white) ColorFilter.tint(Color.White) else null,
            modifier = Modifier.size(width = w, height = w / ratio))
    }

    /** The logo filling a tile, on its colours. */
    @Composable
    fun TileFace(service: String) {
        val d = logos[key(service)] ?: return
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(d.bg)), contentAlignment = Alignment.Center) { Picture(d, 34.dp, 132.dp) }
    }

    /** The logo alone (the banner), [h] tall. */
    @Composable
    fun Mark(service: String, h: Dp) { logos[key(service)]?.let { Picture(it, h, 380.dp) } }
}
