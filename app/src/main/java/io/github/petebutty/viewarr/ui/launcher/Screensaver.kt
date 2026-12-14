package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.ui.theme.Dates
import kotlinx.coroutines.delay

/**
 * The screensaver (2026-12-11): the home screen's wallpaper pictures full screen, one after another, with the clock
 * and the weather. Two ways in:
 *  - Previewarr's own: after so many minutes with no button pressed on its home screen, with nothing playing
 *    (Settings → Home screen → Screensaver). Any button ends it (and does nothing else).
 *  - The box's screensaver (ScreensaverDream): Previewarr chosen in Android's screensaver settings, for when any app's
 *    been left. It shows the last pictures the home screen had (kept on the box, addresses only).
 */
object Screensaver {
    val MINUTES = listOf(0, 5, 10, 15, 30, 60)
    private const val SHOW_MS = 20_000L
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var showing by mutableStateOf(false)
        private set
    private var lastKey by mutableLongStateOf(System.currentTimeMillis())
    /** Any button: the idle time starts again; true if it ended the screensaver (the press does nothing else). */
    fun poke(): Boolean { lastKey = System.currentTimeMillis(); if (showing) { showing = false; return true }; return false }

    /** Started by hand (Quick settings); false with no pictures to show yet. */
    fun start(c: Context): Boolean { if (pictures.isEmpty()) return false; saveWeather(c); showing = true; return true }

    fun minutes(c: Context) = prefs(c).getInt("saver_minutes", 0)
    fun setMinutes(c: Context, m: Int) { prefs(c).edit().putInt("saver_minutes", m).apply(); lastKey = System.currentTimeMillis() }

    /** The pictures to show (the wallpaper's), newest list from the home screen; kept for the box's screensaver too. */
    var pictures by mutableStateOf<List<String>>(emptyList())
        private set
    fun offer(c: Context, urls: List<String>) {
        val list = urls.filter { it.startsWith("http") || it.startsWith("content:") }.distinct().take(80)
        if (list.isEmpty() || list == pictures) return
        pictures = list
        prefs(c).edit().putString("saver_pictures", list.joinToString("\n")).apply()
    }
    fun saved(c: Context): List<String> = prefs(c).getString("saver_pictures", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    fun weatherLine(): String? = HomeLook.now?.let { "${it.temp}°  ${HomeLook.word(it.code)}" }
    fun saveWeather(c: Context) { weatherLine()?.let { prefs(c).edit().putString("saver_weather", it).apply() } }
    fun savedWeather(c: Context) = prefs(c).getString("saver_weather", null)

    /** Watches the idle time on the home screen ([allowed]: nothing playing, no pop-up). */
    @Composable
    fun Timer(allowed: Boolean) {
        val c = androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(allowed) {
            if (!allowed) return@LaunchedEffect
            lastKey = System.currentTimeMillis()
            while (true) {
                delay(15_000)
                val m = minutes(c)
                if (m > 0 && !showing && pictures.isNotEmpty() && System.currentTimeMillis() - lastKey > m * 60_000L) { saveWeather(c); showing = true }
            }
        }
    }

    /** The screensaver over everything, while [showing]. */
    @Composable
    fun Layer() {
        if (!showing) return
        // (Its own window, over everything; any button ends it and does nothing else.)
        io.github.petebutty.viewarr.ui.common.ViewarrPopup(onClose = { poke() }) {
            val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Box(Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { e ->
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) poke(); true
            }.focusable()) { Slides(pictures, weatherLine()) }
        }
    }
}

/** Pictures one after another (a slow crossfade), the clock and the weather in the corner. */
@Composable
internal fun Slides(pictures: List<String>, weather: String?) {
    var i by androidx.compose.runtime.remember { mutableStateOf((pictures.indices).randomOrNull() ?: 0) }
    var now by androidx.compose.runtime.remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pictures) { while (true) { delay(20_000); if (pictures.isNotEmpty()) i = (i + 1) % pictures.size } }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(pictures.getOrNull(i), animationSpec = tween(1_500), label = "saver") { url ->
            if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 36.dp), horizontalAlignment = Alignment.End) {
            Text(Dates.time(now), fontSize = 54.sp, fontWeight = FontWeight.Light, color = Color.White)
            weather?.let { Text(it, fontSize = 18.sp, color = Color.White.copy(alpha = 0.85f)) }
        }
    }
}
