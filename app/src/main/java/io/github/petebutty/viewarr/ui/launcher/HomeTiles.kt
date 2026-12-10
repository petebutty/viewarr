package io.github.petebutty.viewarr.ui.launcher

import android.content.Context

/**
 * The home screen's tiles that are hidden (hold OK on a tile → Hide, or Settings → Home screen tiles), and every tile
 * the home screen has had (for that Settings page, which can't work them out itself), kept on this box.
 */
internal object HomeTiles {
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun hidden(c: Context): Set<String> = prefs(c).getStringSet("hidden_tiles", emptySet()).orEmpty()

    // The home screen's rows (Play next, Recently added, each service…): your order and the ones you've hidden (Left
    // at the start of a row there). By the row's key; a row not placed yet keeps its usual place after the placed ones.
    fun rowOrder(c: Context): List<String> = prefs(c).getString("row_order", "").orEmpty().split('\n').filter { it.isNotEmpty() }
    fun setRowOrder(c: Context, keys: List<String>): List<String> { prefs(c).edit().putString("row_order", keys.joinToString("\n")).apply(); return keys }
    fun hiddenRows(c: Context): Set<String> = prefs(c).getStringSet("hidden_rows", emptySet()).orEmpty()
    fun setRowHidden(c: Context, key: String?, hide: Boolean): Set<String> {
        // (key null: every hidden row back.)
        val now = if (key == null) emptySet() else hiddenRows(c).toMutableSet().apply { if (hide) add(key) else remove(key) }
        prefs(c).edit().putStringSet("hidden_rows", now).apply()
        return now
    }

    /** Hides or shows [icon]; the new hidden set. */
    fun setHidden(c: Context, icon: String, hide: Boolean): Set<String> {
        val now = hidden(c).toMutableSet().apply { if (hide) add(icon) else remove(icon) }
        prefs(c).edit().putStringSet("hidden_tiles", now).apply()
        return now
    }

    /** Every tile the home screen showed (or could show) last: icon and name, in its order. */
    fun known(c: Context): List<Pair<String, String>> =
        prefs(c).getString("known_tiles", "").orEmpty().split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }

    fun remember(c: Context, tiles: List<Pair<String, String>>) {
        val text = tiles.joinToString("\n") { "${it.first}\t${it.second}" }
        if (prefs(c).getString("known_tiles", "") != text) prefs(c).edit().putString("known_tiles", text).apply()
    }

    // Each row's size (the tiles along the top: "tiles"; a row: its key), as a percentage of the usual size: Settings →
    // Home screen, a slider each. Kept on this box; read on the home screen as state, so a change shows at once.
    val SIZES = (70..150 step 10).toList()
    private val sizes = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    private var sizesRead = false
    private fun readSizes(c: Context) {
        if (sizesRead) return
        sizesRead = true
        prefs(c).getString("row_sizes", "").orEmpty().split('\n').forEach { l ->
            val f = l.split('\t'); if (f.size == 2) f[1].toIntOrNull()?.let { sizes[f[0]] = it }
        }
    }
    /** Read again from the prefs (a look put a whole home layout on: Looks). */
    fun reload() { sizesRead = false; sizes.clear() }
    // (Two sizes since 2026-12-10: the tiles along the top, and one for every row below them. Peter: "a slider for the
    // top tiles, and a slider for every other row". Any key but "tiles" is a row.)
    private fun group(key: String) = if (key == "tiles") "tiles" else "rows"
    fun size(c: Context, key: String): Int { readSizes(c); return sizes[group(key)] ?: 100 }
    /** [key]'s size as a multiplier (1 = usual); call [size] once first so they're read. */
    fun scale(key: String): Float = (sizes[group(key)] ?: 100) / 100f
    fun setSize(c: Context, key: String, percent: Int) {
        readSizes(c)
        if (percent == 100) sizes.remove(group(key)) else sizes[group(key)] = percent
        prefs(c).edit().putString("row_sizes", sizes.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }
    /** Every size back to 100%. */
    fun resetSizes(c: Context) { readSizes(c); sizes.clear(); prefs(c).edit().remove("row_sizes").apply() }

    /** The rows the home screen had last: key and name, in its order (for Settings, which can't work them out). */
    fun knownRows(c: Context): List<Pair<String, String>> =
        prefs(c).getString("known_rows", "").orEmpty().split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }
    fun rememberRows(c: Context, rows: List<Pair<String, String>>) {
        val text = rows.joinToString("\n") { "${it.first}\t${it.second.replace('\t', ' ').replace('\n', ' ')}" }
        if (prefs(c).getString("known_rows", "") != text) prefs(c).edit().putString("known_rows", text).apply()
    }

    /** A library (or several merged into one) pinned to the home screen's tiles from the Library page. */
    class Pin(val key: String, val name: String, val type: io.github.petebutty.viewarr.data.media.MediaType, val sources: String, val members: List<String>) {
        val icon get() = "lib:$key"
    }

    fun pins(c: Context): List<Pin> = prefs(c).getString("pinned_libraries", "").orEmpty().split('\n').mapNotNull { l ->
        val f = l.split('\t').takeIf { it.size == 5 } ?: return@mapNotNull null
        val type = runCatching { io.github.petebutty.viewarr.data.media.MediaType.valueOf(f[2]) }.getOrNull() ?: return@mapNotNull null
        Pin(f[0], f[1], type, f[3], f[4].split('|').filter { it.isNotEmpty() })
    }

    fun isPinned(c: Context, key: String) = pins(c).any { it.key == key }

    /** Pins or unpins a library tile; the pins now. */
    fun setPinned(c: Context, pin: Pin, on: Boolean): List<Pin> {
        val now = pins(c).filterNot { it.key == pin.key } + if (on) listOf(pin) else emptyList()
        fun clean(t: String) = t.replace('\t', ' ').replace('\n', ' ')
        prefs(c).edit().putString("pinned_libraries", now.joinToString("\n") {
            listOf(it.key, clean(it.name), it.type.name, clean(it.sources), it.members.joinToString("|")).joinToString("\t")
        }).apply()
        return now
    }
}
