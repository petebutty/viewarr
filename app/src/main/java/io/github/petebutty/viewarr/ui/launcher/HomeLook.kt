package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaRow
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.media.Discover
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.sin

/**
 * The home screen's wallpaper and weather (Customise home screen, 2026-12-09).
 *
 * Wallpaper: with "Changing pictures", while the highlight is on the tiles the background is a film or show from the
 * chosen sources (Trending, your library, recently added, the streaming services), a new one every so often, with its
 * name and story in the banner. A highlighted film or show is the wallpaper as before. Only titles already loaded for
 * the home screen's rows are used: nothing more is fetched for it.
 *
 * Weather: the weather where you are (Open-Meteo: free, no key or account) drawn over the wallpaper, behind the tiles
 * and rows: rain, snow, a storm's flashes, fog, clouds, sun or stars. Fetched every 30 minutes while the home screen is
 * up; drawn only while the home screen shows (not under a full-screen film, nor with the app in the background).
 */
internal object HomeLook {
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** Only the highlighted row on screen, at its foot (Customise home screen → Rows on screen). */
    val oneRow get() = AppColors.palette.opt(UiOpts.HOME_ROWS) == 1

    // ---- Wallpaper ----
    val changing get() = AppColors.palette.opt(UiOpts.HOME_WALL) == 0
    private val everyMs get() = longArrayOf(30_000, 60_000, 300_000, 900_000)[AppColors.palette.opt(UiOpts.HOME_WALL_EVERY).coerceIn(0, 3)]
    private fun on(name: String) = AppColors.palette.opt(name) == 0

    /** The titles the changing wallpaper picks from, with artwork, each once. */
    fun pool(all: Map<MediaType, List<MediaRow>>, recent: List<MediaItem>, services: List<MediaItem>): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        if (on(UiOpts.HOME_WALL_TRENDING)) out += Discover.pageRows(Discover.TRENDING, all).flatMap { it.items }
        if (on(UiOpts.HOME_WALL_LIBRARY)) out += all.values.flatten().flatMap { it.items }.filter { it.owned }
        if (on(UiOpts.HOME_WALL_RECENT)) out += recent
        if (on(UiOpts.HOME_WALL_SERVICES)) out += services
        return out.filter { it.backdrop != null }.distinctBy { it.tmdbId?.let { id -> "${it.type}:$id" } ?: it.key }
    }

    /** The changing wallpaper's title (or a photo: no title, its name and credit instead) and the picture shown for it. */
    class Pick(val item: MediaItem?, val art: String, val photo: WallSources.Photo? = null)

    /**
     * The changing wallpaper's title now (null: off, or nothing to show); a new one every so often. Only a wide
     * picture will do: the server's own backdrop if it's wide, else TMDB's ([publicArt]), else the title is passed
     * over (2026-12-09: a film whose server "backdrop" was its poster showed as a small poster in the corner).
     */
    @Composable
    fun rotating(pool: List<MediaItem>, photos: List<WallSources.Photo>, publicArt: suspend (MediaItem) -> String?): androidx.compose.runtime.State<Pick?> {
        val state = remember { mutableStateOf<Pick?>(null) }
        val context = androidx.compose.ui.platform.LocalContext.current
        val on = changing && (pool.isNotEmpty() || photos.isNotEmpty())
        val every = everyMs
        LaunchedEffect(on, pool.size, photos.size, every) {
            if (!on) { state.value = null; return@LaunchedEffect }
            // (Titles and photos mixed: each a Pick still to check, a photo's picture as it is. 2026-12-10.)
            val order: List<Any> = (pool + photos).shuffled()
            var i = 0
            var misses = 0
            while (true) {
                val next = order[i % order.size]; i++
                val pick = when (next) {
                    is MediaItem -> (next.backdrop?.takeIf { wide(context, it) }
                        ?: runCatching { publicArt(next) }.getOrNull()?.takeIf { wide(context, it) })?.let { Pick(next, it) }
                    // (Your own photos may be upright: shown as they are, cropped to the corner like any picture.)
                    is WallSources.Photo -> Pick(null, next.art, next).takeIf { next.title == null || wide(context, next.art) }
                    else -> null
                }
                if (pick != null) { state.value = pick; misses = 0; delay(every) }
                // (Nothing wide for any of them: stop asking.)
                else if (++misses >= order.size) return@LaunchedEffect
            }
        }
        return state
    }

    /** Whether the picture at [url] is wide (a backdrop, not a poster): read small, from the picture cache if it's there. */
    private suspend fun wide(c: Context, url: String): Boolean {
        val r = runCatching {
            coil.Coil.imageLoader(c).execute(coil.request.ImageRequest.Builder(c).data(url).size(240, 240)
                .precision(coil.size.Precision.INEXACT)
                .apply { if (WallSources.isPhoto(url)) diskCachePolicy(coil.request.CachePolicy.DISABLED) }.build())
        }.getOrNull() as? coil.request.SuccessResult ?: return false
        val d = r.drawable
        return d.intrinsicWidth > 0 && d.intrinsicWidth >= d.intrinsicHeight * 1.3f
    }

    // ---- Weather ----
    /** Weather over the wallpaper: 0 off, 1 subtle, 2 full. */
    val weatherLevel get() = AppColors.palette.opt(UiOpts.WEATHER).coerceIn(0, 2)
    val showTemp get() = weatherLevel > 0 && AppColors.palette.opt(UiOpts.WEATHER_TEMP) == 0

    /** Where the weather is for: its name, latitude, longitude (null: not set yet). */
    var place by mutableStateOf<Triple<String, Double, Double>?>(null)
        private set
    private var placeRead = false
    fun readPlace(c: Context) {
        if (placeRead) return
        placeRead = true
        val p = prefs(c)
        val name = p.getString("weather_place", null) ?: return
        place = Triple(name, p.getFloat("weather_lat", 0f).toDouble(), p.getFloat("weather_lon", 0f).toDouble())
        country = p.getString("weather_cc", "").orEmpty()
        io.github.petebutty.viewarr.data.media.BoxRegion.town = country
    }
    /** The town's country (its two-letter code): Fahrenheit there or Celsius, by where the town is, not the box's
     *  region (a UK box set to the US showed 38° for a cold day, 2026-12-09). */
    private var country = ""

    /** The weather now: its WMO code, day or night, and the temperature (in the box's usual unit). */
    class Now(val code: Int, val day: Boolean, val temp: Int)
    var now by mutableStateOf<Now?>(null)
        private set
    private var fetchedAt = 0L
    private var fetchedFor: Triple<String, Double, Double>? = null

    /** Looks up [town] (Open-Meteo's place search) and keeps the first match; its name, or null when none was found. */
    suspend fun setTown(c: Context, town: String): String? = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(town.trim(), "UTF-8")
        val hit = runCatching {
            val o = org.json.JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json"))
            o.optJSONArray("results")?.optJSONObject(0)
        }.getOrNull() ?: return@withContext null
        val name = listOf(hit.optString("name"), hit.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
        val lat = hit.optDouble("latitude"); val lon = hit.optDouble("longitude")
        country = hit.optString("country_code").uppercase()
        io.github.petebutty.viewarr.data.media.BoxRegion.town = country
        prefs(c).edit().putString("weather_place", name).putFloat("weather_lat", lat.toFloat()).putFloat("weather_lon", lon.toFloat())
            .putString("weather_cc", country).apply()
        place = Triple(name, lat, lon)
        now = null; fetchedAt = 0L
        name
    }

    private fun get(url: String): String {
        val con = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        con.connectTimeout = 8_000; con.readTimeout = 8_000
        return try { con.inputStream.bufferedReader().use { it.readText() } } finally { con.disconnect() }
    }

    /** The weather now, fetched at most every 30 minutes (and again when the place changes). */
    private suspend fun refresh() {
        val p = place ?: return
        if (p == fetchedFor && System.currentTimeMillis() - fetchedAt < 30 * 60_000L) return
        // (A town saved before its country was kept: from the country at the end of its name.)
        val fahrenheit = if (country.isNotEmpty()) country in setOf("US", "LR", "MM")
            else listOf("United States", "Liberia", "Myanmar").any { p.first.endsWith(it) }
        val got = withContext(Dispatchers.IO) {
            runCatching {
                // (The forecast in the same request: the next 24 hours and 7 days, for the weather pill's forecast. 2026-12-10.)
                val o = org.json.JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=${p.second}&longitude=${p.third}" +
                    "&current=temperature_2m,weather_code,is_day,apparent_temperature,wind_speed_10m" +
                    "&hourly=temperature_2m,weather_code,precipitation_probability,is_day&forecast_hours=24" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset&forecast_days=7&timezone=auto" +
                    (if (fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else "&wind_speed_unit=mph")))
                val c = o.getJSONObject("current")
                val n = Now(c.getInt("weather_code"), c.optInt("is_day", 1) == 1, Math.round(c.getDouble("temperature_2m")).toInt())
                n to runCatching { forecastOf(o, c) }.getOrNull()
            }.getOrNull()
        }
        // (A failed fetch is tried again in 30 minutes, not straight away.)
        fetchedAt = System.currentTimeMillis(); fetchedFor = p
        if (got != null) { now = got.first; got.second?.let { forecast = it } }
    }

    // ---- The forecast (OK on the weather pill, top right) ----
    class Hour(val time: String, val code: Int, val day: Boolean, val temp: Int, val rain: Int)
    class Day(val date: java.time.LocalDate, val code: Int, val high: Int, val low: Int, val rain: Int, val sunrise: String, val sunset: String)
    class Forecast(val feels: Int, val windMph: Int, val hours: List<Hour>, val days: List<Day>)
    var forecast by mutableStateOf<Forecast?>(null)
        private set
    /** The forecast is showing. */
    var forecastOpen by mutableStateOf(false)

    private fun forecastOf(o: org.json.JSONObject, c: org.json.JSONObject): Forecast {
        val h = o.getJSONObject("hourly"); val d = o.getJSONObject("daily")
        fun arr(j: org.json.JSONObject, k: String) = j.optJSONArray(k) ?: org.json.JSONArray()
        val hTime = arr(h, "time"); val hT = arr(h, "temperature_2m"); val hC = arr(h, "weather_code"); val hR = arr(h, "precipitation_probability"); val hD = arr(h, "is_day")
        val hours = (0 until hTime.length()).map { i ->
            Hour(hTime.optString(i).substringAfter('T'), hC.optInt(i), hD.optInt(i, 1) == 1, Math.round(hT.optDouble(i)).toInt(), hR.optInt(i))
        }
        val dTime = arr(d, "time")
        val days = (0 until dTime.length()).map { i ->
            Day(java.time.LocalDate.parse(dTime.optString(i)), arr(d, "weather_code").optInt(i), Math.round(arr(d, "temperature_2m_max").optDouble(i)).toInt(),
                Math.round(arr(d, "temperature_2m_min").optDouble(i)).toInt(), arr(d, "precipitation_probability_max").optInt(i),
                arr(d, "sunrise").optString(i).substringAfter('T'), arr(d, "sunset").optString(i).substringAfter('T'))
        }
        return Forecast(Math.round(c.optDouble("apparent_temperature")).toInt(), Math.round(c.optDouble("wind_speed_10m")).toInt(), hours, days)
    }

    /** A small picture of the weather (an emoji), for the forecast. */
    fun glyph(code: Int, day: Boolean = true): String = when (code) {
        0, 1 -> if (day) "☀️" else "🌙"; 2 -> if (day) "⛅" else "☁️"; 3 -> "☁️"; 45, 48 -> "🌫️"
        in 51..57 -> "🌦️"; in 61..67, in 80..82 -> "🌧️"; in 71..77, 85, 86 -> "❄️"; in 95..99 -> "⛈️"; else -> "🌡️"
    }

    /** Keeps the weather fresh while the home screen is up and the weather is on. */
    @Composable
    fun WeatherFetcher(c: Context) {
        remember { readPlace(c) }
        val level = weatherLevel
        val p = place
        LaunchedEffect(level > 0, p) {
            if (level == 0 || p == null) return@LaunchedEffect
            while (true) { refresh(); delay(5 * 60_000L) }
        }
    }

    /** The weather in a word, for beside the clock. */
    fun word(code: Int): String = when (code) {
        0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"
        45, 48 -> "Fog"; in 51..57 -> "Drizzle"; in 61..67, in 80..82 -> "Rain"
        in 71..77, 85, 86 -> "Snow"; in 95..99 -> "Storm"; else -> ""
    }

    private enum class Sky { Clear, PartCloud, Cloud, Fog, Drizzle, Rain, HeavyRain, Snow, Storm }
    private fun sky(code: Int) = when (code) {
        0, 1 -> Sky.Clear; 2 -> Sky.PartCloud; 3 -> Sky.Cloud; 45, 48 -> Sky.Fog
        in 51..57 -> Sky.Drizzle; 61, 63, 66, 80 -> Sky.Rain; 65, 67, 81, 82 -> Sky.HeavyRain
        in 71..77, 85, 86 -> Sky.Snow; in 95..99 -> Sky.Storm; else -> Sky.Cloud
    }

    // Each drop, flake, star and cloud: x, y (0..1), size, speed, phase. Made once.
    private val drops: List<FloatArray> = java.util.Random(11).let { r -> List(160) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.8f, 0.9f + r.nextFloat() * 0.6f, r.nextFloat()) } }
    private val flakes: List<FloatArray> = java.util.Random(7).let { r -> List(110) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 1.1f, 0.03f + r.nextFloat() * 0.05f, r.nextFloat() * 6.28f) } }
    private val stars: List<FloatArray> = java.util.Random(5).let { r -> List(60) { floatArrayOf(r.nextFloat(), r.nextFloat() * 0.6f, 0.5f + r.nextFloat(), 0.5f + r.nextFloat() * 1.5f, r.nextFloat() * 6.28f) } }
    // (Across in 40 to 100 seconds, was 100 to 250: crossing that slowly, a cloudy sky hardly looked to move. 2026-12-17.)
    private val clouds: List<FloatArray> = java.util.Random(3).let { r -> List(10) { floatArrayOf(r.nextFloat(), 0.05f + r.nextFloat() * 0.4f, 0.6f + r.nextFloat() * 0.6f, 0.010f + r.nextFloat() * 0.012f, r.nextFloat()) } }

    private val time = mutableFloatStateOf(0f)

    /** Customise home screen → Try the weather: a kind of weather shown for a look (its WMO code; null: the real
     *  weather). Not kept: back to the real weather when the app's next opened. */
    var preview by mutableStateOf<Int?>(null)
    val previews = listOf("Live weather" to null, "Rain" to 63, "Heavy rain" to 65, "Drizzle" to 53, "Storm" to 95, "Snow" to 73,
        "Fog" to 45, "Cloudy" to 3, "Partly cloudy" to 2, "Sunny" to 0, "Clear night" to -1)

    /** The weather drawn over the wallpaper (behind everything else on the home screen), while [visible]. */
    @Composable
    fun WeatherLayer(visible: Boolean) {
        // (Trying one out: shown at Full if the weather's off; -1 is a clear night.)
        val pv = preview
        val n = if (pv != null) Now(if (pv < 0) 0 else pv, pv >= 0, now?.temp ?: 0) else now
        val level = if (pv != null && weatherLevel == 0) 2 else weatherLevel
        if (!visible || level == 0 || n == null) return
        val s = sky(n.code)
        // (Falling things and clouds at 30 frames a second; the slow ones (fog, stars, the sun) at 15.)
        val frameNs = if (s == Sky.Rain || s == Sky.HeavyRain || s == Sky.Drizzle || s == Sky.Snow || s == Sky.Storm || s == Sky.Cloud || s == Sky.PartCloud) 33_000_000L else 66_000_000L
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, frameNs) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                var last = 0L
                while (true) androidx.compose.runtime.withFrameNanos { t -> if (t - last >= frameNs) { time.floatValue = t / 1_000_000_000f; last = t } }
            }
        }
        val full = level == 2
        Canvas(Modifier.fillMaxSize()) {
            val t = time.floatValue
            when (s) {
                Sky.Clear -> if (n.day) sun(t, full) else starsAt(t, full)
                Sky.PartCloud -> { if (n.day) sun(t, full) else starsAt(t, full); cloudsAt(t, full, 4, 0.11f) }
                Sky.Cloud -> { drawRect(Color.Black.copy(alpha = if (full) 0.12f else 0.06f)); cloudShadow(t, full); cloudsAt(t, full, 10, 0.14f) }
                Sky.Fog -> fog(t, full)
                Sky.Drizzle -> rain(t, if (full) 60 else 30, 0.5f, 0.18f)
                Sky.Rain -> { drawRect(Color.Black.copy(alpha = 0.06f)); rain(t, if (full) 110 else 55, 0.8f, 0.24f) }
                Sky.HeavyRain -> { drawRect(Color.Black.copy(alpha = 0.1f)); rain(t, if (full) 160 else 80, 1f, 0.3f) }
                Sky.Snow -> snow(t, if (full) 110 else 55)
                Sky.Storm -> { drawRect(Color.Black.copy(alpha = 0.12f)); rain(t, if (full) 160 else 80, 1f, 0.3f); flash(t, full) }
            }
        }
    }

    private fun DrawScope.rain(t: Float, count: Int, length: Float, alpha: Float) {
        val w = size.width; val h = size.height; val unit = size.minDimension / 540f
        val c = Color(0xFFCFE3FF)
        for (i in 0 until count) {
            val d = drops[i]
            val len = 18f * unit * d[2] * length
            val y = ((d[1] + t * d[3]) % 1.1f) * h - 0.05f * h
            val x = ((d[0] + 0.0f) * w + (y * 0.12f)) % w
            drawLine(c.copy(alpha = alpha * (0.6f + 0.4f * d[2] / 1.4f)), Offset(x, y), Offset(x + len * 0.12f, y + len), strokeWidth = 1.2f * unit)
        }
    }

    private fun DrawScope.snow(t: Float, count: Int) {
        val w = size.width; val h = size.height; val unit = size.minDimension / 540f
        for (i in 0 until count) {
            val f = flakes[i]
            val y = ((f[1] + t * f[3]) % 1.1f) * h - 0.05f * h
            val x = ((f[0] + 0.02f * sin(t * 0.6f + f[4])) % 1f + 1f) % 1f * w
            drawCircle(Color.White.copy(alpha = 0.35f + 0.4f * (f[2] / 1.5f)), f[2] * 1.6f * unit, Offset(x, y))
        }
    }

    private fun DrawScope.flash(t: Float, full: Boolean) {
        // (A flash every 9 to 15 seconds, fading over half a second; twice in quick succession now and then.)
        val cycle = 12f
        val k = (t % cycle)
        val a = when {
            k < 0.5f -> 1f - k / 0.5f
            k in 0.7f..1.0f && ((t / cycle).toInt() % 2 == 0) -> 1f - (k - 0.7f) / 0.3f
            else -> 0f
        }
        if (a > 0f) drawRect(Color.White.copy(alpha = a * if (full) 0.22f else 0.12f))
    }

    private fun DrawScope.sun(t: Float, full: Boolean) {
        val centre = Offset(size.width * 0.86f, size.height * 0.02f)
        val r = size.minDimension * (0.7f + 0.03f * sin(t * 0.4f))
        val a = if (full) 0.22f else 0.12f
        drawCircle(Brush.radialGradient(0f to Color(0xFFFFE6A8).copy(alpha = a), 0.5f to Color(0xFFFFC56B).copy(alpha = a * 0.35f), 1f to Color.Transparent, center = centre, radius = r), r, centre)
    }

    private fun DrawScope.starsAt(t: Float, full: Boolean) {
        val unit = size.minDimension / 540f
        val count = if (full) 60 else 30
        for (i in 0 until count) {
            val s = stars[i]
            val a = (0.25f + 0.45f * (0.5f + 0.5f * sin(t * s[3] + s[4]))) * if (full) 1f else 0.7f
            drawCircle(Color.White.copy(alpha = a), s[2] * unit, Offset(s[0] * size.width, s[1] * size.height))
        }
    }

    private fun DrawScope.cloudsAt(t: Float, full: Boolean, count: Int, alpha: Float) {
        val a = if (full) alpha else alpha * 0.6f
        for (i in 0 until count) {
            val c = clouds[i]
            val phase = c[4] * 6.28f
            val r = size.minDimension * 0.45f * c[2]
            // (The bigger, nearer ones drift faster than the small far ones; each rises and falls a little as it goes.)
            val x = (((c[0] + t * c[3] * (0.6f + 0.6f * c[2])) % 1.4f) - 0.2f) * size.width
            val centre = Offset(x, c[1] * size.height + sin(t * 0.25f + phase) * size.height * 0.012f)
            // (A cloud: three soft puffs side by side, each swelling and shrinking on its own, so its shape keeps changing.)
            for (p in -1..1) {
                val pr = r * 0.7f * (1f + 0.09f * sin(t * 0.45f + phase + p * 2.1f))
                val pc = Offset(centre.x + p * r * (0.55f + 0.05f * sin(t * 0.3f + phase + p)), centre.y + (if (p == 0) -r * 0.12f else 0f))
                drawCircle(Brush.radialGradient(0f to Color(0xFFE8EDF5).copy(alpha = a), 1f to Color.Transparent, center = pc, radius = pr), pr, pc)
            }
        }
    }

    /** A cloudy day: big soft shadows of the clouds passing slowly over the whole screen, the light changing under them. */
    private fun DrawScope.cloudShadow(t: Float, full: Boolean) {
        val a = if (full) 0.16f else 0.09f
        for (i in 0 until 2) {
            val x = (((i * 0.7f + t * (0.008f + i * 0.004f)) % 1.8f) - 0.4f) * size.width
            val centre = Offset(x, size.height * (0.35f + i * 0.3f))
            val r = size.width * 0.45f
            drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = a), 1f to Color.Transparent, center = centre, radius = r), r, centre)
        }
    }

    private fun DrawScope.fog(t: Float, full: Boolean) {
        val a = if (full) 0.2f else 0.11f
        drawRect(Color(0xFFB8C0CC).copy(alpha = a * 0.5f))
        for (i in 0 until 4) {
            val y = size.height * (0.3f + i * 0.2f)
            val x = (((i * 0.37f + t * (0.006f + i * 0.002f)) % 1.6f) - 0.3f) * size.width
            val r = size.width * 0.5f
            val centre = Offset(x, y)
            drawCircle(Brush.radialGradient(0f to Color(0xFFD5DBE3).copy(alpha = a), 1f to Color.Transparent, center = centre, radius = r), r, centre)
        }
    }
}
