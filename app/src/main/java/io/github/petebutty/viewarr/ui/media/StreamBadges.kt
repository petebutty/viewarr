package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.media.StreamOption
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stream badges (Settings → Playback → Stream badges; 2026-12-17): small pictures on each stream in the lists of
 * streams the addons find, for what its name and file name say it is (4K, Dolby Vision, Atmos, REMUX, cached…).
 * From a badge pack in the format other apps share ("Fusion" badges): a list of rules, each a pattern and a picture.
 * The packs are other people's, MIT licensed; each is fetched once and kept in the app's files, so a pack that goes
 * missing later still works. Off (the first choice): no badges, the lists as they were.
 */
object StreamBadges {
    private const val KIT = "https://raw.githubusercontent.com/jyotiprakash101/nuvio-badge-kit/main/"
    private const val FR = "https://raw.githubusercontent.com/farizmohd70/FR-Badges/main/"
    /** The choices: a name and its pack's address (the first, Off, none). */
    val packs = listOf("Off" to "", "Cinema" to KIT + "cinema.json", "Neon" to KIT + "neon.json", "Obsidian" to KIT + "obsidian.json",
        "Glass" to FR + "badges-glass-vibrant.json", "Minimal" to FR + "badges-minimal.json", "Light" to FR + "badges-light.json")
    /** The most badges on one stream: the first ones the pack lists (it puts the most telling first). */
    private const val MOST = 6

    private class Rule(val pattern: Regex, val image: String)
    private var rules by mutableStateOf<List<Rule>>(emptyList())
    @Volatile private var loaded: String? = null

    private fun parse(text: String): List<Rule> = runCatching {
        val all = org.json.JSONObject(text).optJSONArray("filters") ?: return@runCatching emptyList()
        (0 until all.length()).mapNotNull { i ->
            val f = all.optJSONObject(i) ?: return@mapNotNull null
            if (!f.optBoolean("isEnabled", true)) return@mapNotNull null
            val image = f.optString("imageURL").trim().takeIf { it.startsWith("https://") && it.length < 400 } ?: return@mapNotNull null
            val pattern = f.optString("pattern").takeIf { it.isNotBlank() && it.length < 2000 } ?: return@mapNotNull null
            runCatching { Rule(Regex(pattern), image) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    /** The pack in use, from the app's files, else fetched (once a run when it isn't kept yet). */
    private suspend fun load(context: android.content.Context, url: String) {
        if (loaded == url) return
        loaded = url
        rules = withContext(Dispatchers.IO) {
            val file = java.io.File(context.filesDir, "stream_badges_" + url.hashCode().toUInt() + ".json")
            val kept = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
            kept?.let { return@withContext parse(it) }
            runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                try {
                    if (c.responseCode != 200) return@runCatching emptyList<Rule>()
                    val text = c.inputStream.use { it.readBytes() }.takeIf { it.size < 1_000_000 }?.toString(Charsets.UTF_8) ?: return@runCatching emptyList<Rule>()
                    parse(text).also { if (it.isNotEmpty()) file.writeText(text) }
                } finally { c.disconnect() }
            }.getOrDefault(emptyList())
        }
    }

    /** The chosen pack, loaded (true once it has rules); false with badges off. */
    @Composable
    fun ready(): Boolean {
        val url = packs.getOrNull(AppColors.palette.opt(UiOpts.STREAM_BADGES))?.second.orEmpty()
        if (url.isEmpty()) return false
        val context = LocalContext.current
        LaunchedEffect(url) { load(context, url) }
        return rules.isNotEmpty()
    }

    /** The pack's picture for one quality word ("4K", "Dolby Vision", "Dolby Atmos", "5.1"…), or null. */
    fun imageFor(text: String): String? = rules.firstOrNull { it.pattern.containsMatchIn(text) }?.image

    /** A stream's badges for a list row, or null with badges off or none matching. */
    @Composable
    fun row(s: StreamOption): (@Composable () -> Unit)? {
        val url = packs.getOrNull(AppColors.palette.opt(UiOpts.STREAM_BADGES))?.second.orEmpty()
        if (url.isEmpty()) return null
        val context = LocalContext.current
        LaunchedEffect(url) { load(context, url) }
        val text = listOfNotNull(s.name, s.description, s.file).joinToString("\n")
        // (Worked out once per stream and pack: a pack has a few hundred rules.)
        val all = rules
        val hits = androidx.compose.runtime.remember(text, all) { all.filter { it.pattern.containsMatchIn(text) }.map { it.image }.distinct().take(MOST) }
        if (hits.isEmpty()) return null
        return {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                hits.forEach { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(18.dp).widthIn(max = 60.dp)) }
            }
        }
    }
}
