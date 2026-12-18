package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Style packs (Customise home screen → Style pack; 2026-12-17): tile pictures anyone can make and share as a link to a
 * small JSON file (docs/STYLE-PACKS.md). Each tile is matched by its name; "default" covers the rest, with the tile's
 * name written over it, so no tile is left out. A pack's file and every picture are downloaded when it's added and
 * kept in the app's own files: it keeps working if its links go away. While a pack is chosen it takes the place of
 * Tile style.
 */
internal object TilePacks {
    class Entry(val image: String?, val focus: String?, val named: Boolean)
    class Pack(val url: String, val name: String, val author: String?, val tiles: Map<String, Entry>, val default: Entry?)

    var packs by mutableStateOf<List<Pack>>(emptyList())
        private set
    var activeUrl by mutableStateOf("")
        private set
    val active: Pack? get() = activeUrl.takeIf { it.isNotEmpty() }?.let { u -> packs.firstOrNull { it.url == u } }
    /** A pack's link is being typed (Customise home screen's dialog). */
    var asking by mutableStateOf(false)
    @Volatile private var read = false
    @Volatile private var loader: ImageLoader? = null

    private const val MAX_JSON = 512 * 1024
    private const val MAX_PICTURE = 4 * 1024 * 1024
    private const val MAX_TILES = 80

    private fun prefs(c: android.content.Context) = c.getSharedPreferences("tile_packs", android.content.Context.MODE_PRIVATE)
    private fun dirOf(c: android.content.Context, url: String) = File(File(c.filesDir, "tile_packs"), url.hashCode().toUInt().toString())
    private fun fileFor(dir: File, url: String) = File(dir, url.hashCode().toUInt().toString() + "_" + url.length)
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** The packs kept on the box, read once a run. */
    fun readAll(c: android.content.Context) {
        if (read) return
        read = true
        val p = prefs(c)
        packs = p.getString("urls", "").orEmpty().split('\n').filter { it.isNotBlank() }.mapNotNull { url ->
            val dir = dirOf(c, url)
            runCatching { parse(url, File(dir, "pack.json").readText(), dir) }.getOrNull()
        }
        activeUrl = p.getString("active", "").orEmpty()
    }

    private fun parse(url: String, text: String, dir: File?): Pack? {
        val j = JSONObject(text)
        val tiles = j.optJSONObject("tiles") ?: return null
        fun local(u: String?): String? {
            val v = u?.trim()?.takeIf { it.isNotEmpty() && it.length < 500 } ?: return null
            // A pack from a file: its pictures beside it in the .zip, by name ("live-tv.webp", "tiles/music.png").
            if (!v.startsWith("https://")) {
                if (dir == null || v.contains("..") || v.startsWith("/")) return null
                return File(dir, v).takeIf { it.isFile }?.absolutePath
            }
            if (v.any(Char::isWhitespace)) return null
            return dir?.let { fileFor(it, v) }?.takeIf { it.exists() }?.absolutePath ?: v
        }
        val out = LinkedHashMap<String, Entry>()
        var default: Entry? = null
        tiles.keys().asSequence().take(MAX_TILES + 1).forEach { k ->
            val e = tiles.optJSONObject(k) ?: return@forEach
            val entry = Entry(local(e.optString("image").ifEmpty { null }), local(e.optString("focus").ifEmpty { null }), named = k.equals("default", true) || e.optBoolean("showName", false))
            if (entry.image == null && entry.focus == null) return@forEach
            if (k.equals("default", true)) default = entry else out[norm(k)] = entry
        }
        if (out.isEmpty() && default == null) return null
        return Pack(url, j.optString("name").trim().take(40).ifEmpty { "Style pack" }, j.optString("author").trim().take(40).ifEmpty { null }, out, default)
    }

    /** Adds the pack at [url] (its file and pictures kept on the box) and chooses it. Returns what to tell the user. */
    suspend fun add(c: android.content.Context, url: String): String = withContext(Dispatchers.IO) {
        val link = url.trim()
        if (!link.startsWith("https://")) return@withContext "That isn't an https:// link"
        val text = runCatching { fetch(link, MAX_JSON)?.toString(Charsets.UTF_8) }.getOrNull() ?: return@withContext "Couldn't get the pack from that link"
        val first = runCatching { parse(link, text, null) }.getOrNull() ?: return@withContext "That link isn't a style pack"
        val dir = dirOf(c, link).apply { mkdirs() }
        // Every picture kept on the box.
        val pictures = (first.tiles.values + listOfNotNull(first.default)).flatMap { listOfNotNull(it.image, it.focus) }.distinct()
        var missing = 0
        pictures.forEach { u ->
            val f = fileFor(dir, u)
            if (f.exists()) return@forEach
            val bytes = runCatching { fetch(u, MAX_PICTURE) }.getOrNull()
            if (bytes == null) missing++ else f.writeBytes(bytes)
        }
        File(dir, "pack.json").writeText(text)
        val pack = parse(link, text, dir) ?: return@withContext "That link isn't a style pack"
        withContext(Dispatchers.Main) {
            packs = packs.filter { it.url != link } + pack
            activeUrl = link
            save(c)
        }
        "${pack.name} added" + if (missing > 0) " ($missing picture${if (missing == 1) "" else "s"} couldn't be fetched)" else ""
    }

    /** Choosing a pack's .zip from the box's storage (Add from a file…). */
    var picking by mutableStateOf(false)

    /**
     * Adds a pack from a .zip on the box (Add from a file…): its .json file and its pictures, which the file names by
     * their names in the .zip. Unpacked into the app's own files and chosen. Returns what to tell the user.
     */
    suspend fun addFile(c: android.content.Context, uri: android.net.Uri): String = withContext(Dispatchers.IO) {
        val id = "file:" + uri.toString().hashCode().toUInt()
        val dir = dirOf(c, id)
        runCatching { dir.deleteRecursively() }
        dir.mkdirs()
        var json: String? = null
        var total = 0L
        val ok = runCatching {
            c.contentResolver.openInputStream(uri)?.use { raw ->
                java.util.zip.ZipInputStream(raw.buffered()).use { zip ->
                    var n = 0
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        if (++n > 300) break
                        val name = e.name.replace('\\', '/').trimStart('/')
                        if (name.contains("..") || name.startsWith("__MACOSX")) continue
                        val bytes = readUpTo(zip, if (name.endsWith(".json", true)) MAX_JSON else MAX_PICTURE) ?: continue
                        total += bytes.size
                        if (total > 80L * 1024 * 1024) break
                        if (name.endsWith(".json", true)) { if (json == null || name.substringAfterLast('/') == "pack.json") json = bytes.toString(Charsets.UTF_8) }
                        else File(dir, name).apply { parentFile?.mkdirs() }.writeBytes(bytes)
                    }
                }
            } != null
        }.getOrDefault(false)
        val text = json
        if (!ok || text == null) { runCatching { dir.deleteRecursively() }; return@withContext "That file isn't a style pack (a .zip with the pack's .json file and its pictures)" }
        val pack = runCatching { parse(id, text, dir) }.getOrNull()
        if (pack == null) { runCatching { dir.deleteRecursively() }; return@withContext "That file isn't a style pack" }
        File(dir, "pack.json").writeText(text)
        withContext(Dispatchers.Main) {
            packs = packs.filter { it.url != id } + pack
            activeUrl = id
            save(c)
        }
        "${pack.name} added"
    }

    private fun readUpTo(input: java.io.InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }

    fun choose(c: android.content.Context, url: String) { activeUrl = url; save(c) }

    fun remove(c: android.content.Context, url: String) {
        packs = packs.filter { it.url != url }
        if (activeUrl == url) activeUrl = ""
        save(c)
        runCatching { dirOf(c, url).deleteRecursively() }
    }

    private fun save(c: android.content.Context) {
        prefs(c).edit().putString("urls", packs.joinToString("\n") { it.url }).putString("active", activeUrl).apply()
    }

    private fun fetch(url: String, max: Int): ByteArray? {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 15000
        try {
            if (conn.responseCode != 200) return null
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) return null
                }
                return out.toByteArray()
            }
        } finally { conn.disconnect() }
    }

    /** The chosen pack's picture for [t], or null (no pack, or the pack covers nothing for it). */
    fun entryFor(t: Tile): Entry? {
        val p = active ?: return null
        if (t.icon == "playing") return null
        val keys = listOfNotNull(t.label, t.label.substringBefore(" · "), t.icon.substringAfter(':'), t.pin?.name)
        return keys.firstNotNullOfOrNull { p.tiles[norm(it)] } ?: p.default
    }

    // (The app's own loader with animated pictures added, as the tiles' other pictures use.)
    private fun loaderFor(context: android.content.Context): ImageLoader = loader ?: synchronized(this) {
        loader ?: coil.Coil.imageLoader(context).let { base ->
            base.newBuilder().components(base.components.newBuilder().apply {
                if (android.os.Build.VERSION.SDK_INT >= 28) add(coil.decode.ImageDecoderDecoder.Factory()) else add(coil.decode.GifDecoder.Factory())
            }.build()).build()
        }.also { loader = it }
    }

    private fun model(s: String): Any = if (s.startsWith("/")) File(s) else s

    /** [t]'s face from the pack: its picture, its animated one while highlighted (after a moment), its name over a default. */
    @Composable
    fun Face(e: Entry, label: String, lit: Boolean) {
        val context = LocalContext.current
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0C10))) {
            e.image?.let { AsyncImage(model = model(it), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            var show by remember(label) { mutableStateOf(false) }
            LaunchedEffect(lit) { if (lit) { delay(350); show = true } else show = false }
            if (show && e.focus != null) AsyncImage(ImageRequest.Builder(context).data(model(e.focus)).crossfade(true).build(), null,
                imageLoader = loaderFor(context), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (e.named) Text(label.substringBefore(" · "), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 2f), 10f)),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 10.dp))
        }
    }

}
