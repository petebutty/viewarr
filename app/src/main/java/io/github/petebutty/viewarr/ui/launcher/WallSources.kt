package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * More sources for the home screen's changing wallpaper (Customise home screen → Wallpaper, 2026-12-10): photos of the
 * day (Bing and Wikimedia's), space and Earth (NASA's image library), films coming to cinemas, top rated films and
 * shows, a genre's popular films, and your own photos (a folder on the box or a USB drive).
 *
 * The online ones are asked for by the box itself, straight from each source: Bing, Wikimedia and NASA need no account
 * or key; the films and shows use the TMDB key set up in the app (without one those choices do nothing). The lists are
 * kept in memory for 6 hours and the pictures load from the internet each time: nothing is saved to the box.
 * Films and shows come back as titles (More info opens them); photos as pictures with their name and credit.
 * Only the home screen's tiles use them: a highlighted title, a library or a catalogue shows its own picture.
 */
internal object WallSources {
    private const val KEEP_MS = 6 * 3600_000L

    /** A photo for the wallpaper: its address, and its name and who took it (shown small in the corner). */
    class Photo(val art: String, val title: String?, val credit: String?)

    /** The genres to choose from (TMDB's ids). */
    val GENRES = listOf("Action" to 28, "Comedy" to 35, "Horror" to 27, "Science fiction" to 878, "Animation" to 16,
        "Thriller" to 53, "Fantasy" to 14, "Crime" to 80, "Documentary" to 99, "Family" to 10751, "Romance" to 10749, "War" to 10752)

    private fun on(name: String) = AppColors.palette.opt(name) == 0
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    // ---- Online ----
    private val kept = HashMap<String, Pair<Long, Any>>()

    private fun get(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 10_000; conn.readTimeout = 20_000
        conn.setRequestProperty("user-agent", "Previewarr")
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        try { if (conn.responseCode == 200) conn.inputStream.bufferedReader().readText() else null } finally { conn.disconnect() }
    }.getOrNull()

    /** [src]'s list, looked up at most every 6 hours (couldn't: the last one this run, if any). Memory only. */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> cached(src: String, fetch: suspend () -> List<T>): List<T> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        kept[src]?.takeIf { now - it.first < KEEP_MS }?.let { return@withContext it.second as List<T> }
        val got = runCatching { fetch() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: (kept[src]?.second as? List<T>) ?: emptyList()
        kept[src] = now to got
        got
    }

    private fun org.json.JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun org.json.JSONObject?.text(k: String) = this?.optString(k)?.takeIf { it.isNotBlank() }
    private fun plain(s: String?) = s.orEmpty().replace(Regex("<[^>]*>"), "").replace(Regex("\\s+"), " ").trim()
    private fun photo(art: String, title: String?, credit: String?) = Photo(art, title?.takeIf { it.isNotBlank() }, credit?.takeIf { it.isNotBlank() }).also { photoUrls += art }

    /** Bing's picture of the day, the last 8. */
    private suspend fun bing() = cached("bing") {
        val o = org.json.JSONObject(get("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=en-GB") ?: return@cached emptyList<Photo>())
        o.optJSONArray("images").objects().mapNotNull { i ->
            val base = i.text("urlbase") ?: return@mapNotNull null
            val copy = i.text("copyright").orEmpty()
            photo("https://www.bing.com${base}_1920x1080.jpg", i.text("title") ?: copy.substringBefore(" ("),
                Regex("\\(([^)]*)\\)\\s*$").find(copy)?.groupValues?.get(1))
        }
    }

    /** Wikimedia Commons' picture of the day, the last 10 days, wide ones only. */
    private suspend fun wiki() = cached("wiki") {
        (0 until 10).mapNotNull { n ->
            val d = java.time.LocalDate.now().minusDays(n.toLong())
            val o = get("https://api.wikimedia.org/feed/v1/wikipedia/en/featured/${d.year}/${"%02d".format(d.monthValue)}/${"%02d".format(d.dayOfMonth)}")
                ?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return@mapNotNull null
            val im = o.optJSONObject("image") ?: return@mapNotNull null
            val full = im.optJSONObject("image")
            if ((full?.optInt("width") ?: 0) < (full?.optInt("height") ?: 1) * 1.2) return@mapNotNull null
            var art = im.optJSONObject("thumbnail").text("source") ?: return@mapNotNull null
            art = art.replace(Regex("/\\d+px-"), "/1920px-")
            photo(art, plain(im.optJSONObject("description").text("text")).take(120),
                listOfNotNull(plain(im.optJSONObject("artist").text("text")).takeIf { it.isNotBlank() }, im.optJSONObject("license").text("type")).joinToString(" · "))
        }
    }

    /** Space and Earth from NASA's image library (free, no key): a few searches mixed, 30 pictures. */
    private suspend fun nasa() = cached("nasa") {
        listOf("nebula", "galaxy hubble", "earth from space station", "aurora from space", "james webb").flatMap { q ->
            val o = get("https://images-api.nasa.gov/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&media_type=image&page_size=40")
                ?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            o?.optJSONObject("collection")?.optJSONArray("items").objects().mapNotNull { it.optJSONArray("data")?.optJSONObject(0) }
        }.filter { it.text("nasa_id") != null }.shuffled().take(30).mapNotNull { d ->
            val id = d.text("nasa_id")!!
            val files = get("https://images-api.nasa.gov/asset/${java.net.URLEncoder.encode(id, "UTF-8")}")?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
                ?.optJSONObject("collection")?.optJSONArray("items").objects().mapNotNull { it.text("href")?.replace("http:", "https:") }
            val art = files.firstOrNull { Regex("(?i)~large\\.jpe?g$").containsMatchIn(it) } ?: files.firstOrNull { Regex("(?i)~orig\\.jpe?g$").containsMatchIn(it) }
                ?: files.firstOrNull { Regex("(?i)~medium\\.jpe?g$").containsMatchIn(it) } ?: return@mapNotNull null
            photo(art, plain(d.text("title")).take(120), d.text("center")?.let { "NASA $it" } ?: "NASA")
        }
    }

    /** A TMDB list as titles (two pages), with the app's own TMDB key. */
    private suspend fun tmdb(key: String, src: String, path: String, type: MediaType, extra: String = "") = cached(src) {
        val bearer = key.contains('.')
        (1..2).flatMap { page ->
            val url = "https://api.themoviedb.org/3$path?language=en-GB&page=$page$extra" + if (bearer) "" else "&api_key=$key"
            get(url, if (bearer) mapOf("Authorization" to "Bearer $key") else emptyMap())?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
                ?.optJSONArray("results").objects()
        }.mapNotNull { o ->
            val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val back = o.text("backdrop_path") ?: return@mapNotNull null
            MediaItem(key = "tmdb:${type.name}:$id", type = type, title = o.text("title") ?: o.text("name") ?: return@mapNotNull null,
                year = (o.text("release_date") ?: o.text("first_air_date"))?.take(4)?.toIntOrNull(),
                backdrop = "https://image.tmdb.org/t/p/w1280$back", overview = o.text("overview"), tmdbId = id, origin = "TMDB")
        }
    }

    /** The online photos' addresses: loaded without the picture loader's disk cache, so none is saved to the box. */
    private val photoUrls = java.util.Collections.synchronizedSet(HashSet<String>())
    fun isPhoto(url: String) = url in photoUrls

    // ---- Your own photos (a folder Android knows of: the box's storage or a USB drive) ----
    val permission get() = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed(c: Context) = androidx.core.content.ContextCompat.checkSelfPermission(c, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private val images get() = if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL)
        else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    /** The folders with pictures in them: id, name and how many. */
    suspend fun folders(c: Context): List<Triple<String, String, Int>> = withContext(Dispatchers.IO) {
        if (!allowed(c)) return@withContext emptyList()
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        runCatching {
            c.contentResolver.query(images, arrayOf(android.provider.MediaStore.Images.Media.BUCKET_ID, android.provider.MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                null, null, android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cur ->
                while (cur.moveToNext()) {
                    val id = cur.getString(0) ?: continue
                    val name = cur.getString(1) ?: "Pictures"
                    counts[id] = name to ((counts[id]?.second ?: 0) + 1)
                }
            }
        }
        counts.map { (id, v) -> Triple(id, v.first, v.second) }
    }

    var folderName by mutableStateOf<String?>(null)
        private set
    fun readFolder(c: Context) { folderName = prefs(c).getString("wall_folder_name", null) }
    fun setFolder(c: Context, id: String, name: String) {
        prefs(c).edit().putString("wall_folder", id).putString("wall_folder_name", name).apply()
        folderName = name; version++
    }
    /** The folder is being chosen (Customise home screen → Wallpaper → Photos folder). */
    var choosing by mutableStateOf(false)
    private var version by mutableStateOf(0)

    private suspend fun own(c: Context): List<Photo> = withContext(Dispatchers.IO) {
        val folder = prefs(c).getString("wall_folder", null) ?: return@withContext emptyList()
        if (!allowed(c)) return@withContext emptyList()
        val out = ArrayList<Photo>()
        runCatching {
            c.contentResolver.query(images, arrayOf(android.provider.MediaStore.Images.Media._ID),
                android.provider.MediaStore.Images.Media.BUCKET_ID + " = ?", arrayOf(folder),
                android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cur ->
                while (cur.moveToNext() && out.size < 500) out += Photo(android.content.ContentUris.withAppendedId(images, cur.getLong(0)).toString(), null, null)
            }
        }
        out
    }

    /** What the chosen sources add: films and shows, and photos. Looked at again every 6 hours and on any change. */
    class Extra(val titles: List<MediaItem>, val photos: List<Photo>)

    @Composable
    fun extra(context: Context, tmdbKey: suspend () -> String?): Extra {
        var got by remember { mutableStateOf(Extra(emptyList(), emptyList())) }
        val p = AppColors.palette
        val wants = listOf(UiOpts.HOME_WALL_PHOTOS, UiOpts.HOME_WALL_SPACE, UiOpts.HOME_WALL_SOON, UiOpts.HOME_WALL_TOP, UiOpts.HOME_WALL_GENRE, UiOpts.HOME_WALL_OWN)
            .map { p.opt(it) }
        LaunchedEffect(wants, version, HomeLook.changing) {
            while (true) {
                if (!HomeLook.changing) { got = Extra(emptyList(), emptyList()); return@LaunchedEffect }
                val titles = ArrayList<MediaItem>(); val photos = ArrayList<Photo>()
                if (on(UiOpts.HOME_WALL_PHOTOS)) { photos += bing(); photos += wiki() }
                if (on(UiOpts.HOME_WALL_SPACE)) photos += nasa()
                if (on(UiOpts.HOME_WALL_OWN)) photos += own(context)
                val key = tmdbKey()
                if (key != null) {
                    if (on(UiOpts.HOME_WALL_SOON)) titles += tmdb(key, "soon", "/movie/upcoming", MediaType.Movie, "&region=GB")
                    if (on(UiOpts.HOME_WALL_TOP)) { titles += tmdb(key, "top-movie", "/movie/top_rated", MediaType.Movie); titles += tmdb(key, "top-tv", "/tv/top_rated", MediaType.Show) }
                    GENRES.getOrNull(AppColors.palette.opt(UiOpts.HOME_WALL_GENRE) - 1)?.let { g ->
                        titles += tmdb(key, "genre-${g.second}", "/discover/movie", MediaType.Movie, "&with_genres=${g.second}&sort_by=popularity.desc&vote_count.gte=200")
                    }
                }
                got = Extra(titles, photos)
                delay(KEEP_MS)
            }
        }
        return got
    }
}
