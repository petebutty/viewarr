package io.github.petebutty.viewarr.ui.guide

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The guide's text styles, made once for the whole guide (not once per row): programme names (plain, on the highlight,
 * over and gone) and the channel tiles' names and numbers (plain and highlighted).
 */
internal class GuideStyles(
    val cell: TextStyle,
    val cellOnAccent: TextStyle,
    val cellGone: TextStyle,
    val name: TextStyle,
    val nameSelected: TextStyle,
    val number: TextStyle,
    val numberSelected: TextStyle,
) {
    companion object {
        const val CELL = 0
        const val CELL_ON_ACCENT = 1
        const val CELL_GONE = 2
        const val NAME = 3
        const val NAME_SELECTED = 4
        const val NUMBER = 5
        const val NUMBER_SELECTED = 6
    }

    fun of(kind: Int): TextStyle = when (kind) {
        CELL -> cell
        CELL_ON_ACCENT -> cellOnAccent
        CELL_GONE -> cellGone
        NAME -> name
        NAME_SELECTED -> nameSelected
        NUMBER -> number
        else -> numberSelected
    }
}

/**
 * Every name the guide draws, laid out once and kept for the whole guide (programme names and channel names / numbers),
 * so a row coming into view, or coming back, draws names already laid out. (Measured on a slower box, 2026-12-08:
 * laying names out again was the biggest single cost of moving in the guide, and a cache per row didn't help, since
 * each row coming into view started with an empty one.) A new one is made when the styles change.
 */
internal class GuideTexts(private val measurer: TextMeasurer, val styles: GuideStyles) {
    private data class Key(val id: Long, val text: String, val width: Int, val kind: Int)

    private val kept = object : LinkedHashMap<Key, TextLayoutResult>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, TextLayoutResult>?) = size > 2_000
    }

    /**
     * [text] laid out on one line in style [kind] (GuideStyles), at most [width] pixels wide with an ellipsis (or cut
     * off, [clip]); a [width] below 0: its full width, nothing cut. [id] is the programme's or the channel's.
     */
    fun get(id: Long, text: String, width: Int, kind: Int, clip: Boolean = false): TextLayoutResult {
        val key = Key(id, text, width, kind)
        kept[key]?.let { return it }
        val layout = if (width < 0) measurer.measure(text = text, style = styles.of(kind), maxLines = 1, softWrap = false)
        else measurer.measure(
            text = text, style = styles.of(kind), maxLines = 1,
            overflow = if (clip) TextOverflow.Clip else TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = width),
        )
        kept[key] = layout
        return layout
    }
}

/**
 * Channel logos for the guide's tiles, drawn straight onto the tile (a picture component on every row cost more to set
 * up than the rest of the tile, each time a row came into view). Kept while the app runs, the most recent few hundred.
 */
internal object GuideLogos {
    private val kept = LruCache<String, MutableState<ImageBitmap?>>(400)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Logos that couldn't be had, and when: asked again a minute later at the soonest (not on every redraw). */
    private val failedAt = HashMap<String, Long>()

    /** The logo at [url], or null while it loads (whoever asked is drawn again once it's in) or if it can't be had. */
    fun get(context: Context, url: String, width: Int, height: Int): ImageBitmap? {
        kept.get(url)?.let { have ->
            val failed = failedAt[url]
            if (failed == null || android.os.SystemClock.uptimeMillis() - failed < 60_000) return have.value
            failedAt.remove(url)
        }
        val logo = mutableStateOf<ImageBitmap?>(null)
        kept.put(url, logo)
        val app = context.applicationContext
        scope.launch {
            val result = runCatching {
                app.imageLoader.execute(
                    ImageRequest.Builder(app).data(url).size(width.coerceAtLeast(1), height.coerceAtLeast(1))
                        .scale(Scale.FIT).allowHardware(false).build(),
                )
            }.getOrNull()
            val bitmap = (result as? SuccessResult)?.drawable?.let { d -> runCatching { d.toBitmap().asImageBitmap() }.getOrNull() }
            if (bitmap != null) logo.value = bitmap else failedAt[url] = android.os.SystemClock.uptimeMillis()
        }
        return logo.value
    }
}
