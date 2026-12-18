package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A TV's inputs (HDMI 1, HDMI 2, AV…) as home screen tiles (2026-12-16), so on a TV the home screen can be the one
 * place everything starts from. Pinned from the quick settings' Source list, beside each input; a tile switches the TV
 * to its input on OK, and moves, goes in a folder or comes off like any other tile. Kept on this TV (another TV's
 * inputs aren't the same ones). An input the TV no longer has just doesn't show; a streaming box has none.
 */
internal object InputTiles {
    class Input(val id: String, val label: String, val state: Int)

    private var saved by mutableStateOf<List<Pair<String, String>>?>(null)
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** The pinned inputs: id and the name it had when pinned. */
    fun added(c: Context): List<Pair<String, String>> = saved ?: prefs(c).getString("input_tiles", "").orEmpty().split('\n')
        .mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.also { saved = it }
    private fun set(c: Context, list: List<Pair<String, String>>) {
        saved = list
        prefs(c).edit().putString("input_tiles", list.joinToString("\n") { "${it.first}\t${it.second}" }).apply()
    }
    fun isAdded(c: Context, id: String) = added(c).any { it.first == id }
    fun add(c: Context, id: String, label: String) { if (!isAdded(c, id)) set(c, added(c) + (id to label.replace('\t', ' ').replace('\n', ' '))) }
    fun remove(c: Context, id: String) = set(c, added(c).filter { it.first != id })

    /** The TV's inputs now; none on a streaming box. */
    fun inputs(c: Context): List<Input> = runCatching {
        val tim = c.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager ?: return emptyList()
        tim.tvInputList.filter { it.isPassthroughInput && !it.isHidden(c) }
            .map { Input(it.id, (it.loadCustomLabel(c) ?: it.loadLabel(c)).toString(), tim.getInputState(it.id)) }
    }.getOrDefault(emptyList())

    private var looked: Pair<Long, List<Input>>? = null

    /** The pinned inputs this TV still has, each under its name as it is now. */
    fun tiles(c: Context): List<Pair<String, String>> {
        val pinned = added(c)
        if (pinned.isEmpty()) return emptyList()
        // (Asked of the TV at most every ten seconds: the home screen redraws far more often than inputs change.)
        val at = android.os.SystemClock.elapsedRealtime()
        val list = looked?.takeIf { at - it.first < 10_000 }?.second ?: inputs(c).also { looked = at to it }
        val now = list.associateBy { it.id }
        return pinned.mapNotNull { (id, _) -> now[id]?.let { id to it.label } }
    }

    fun open(c: Context, id: String, label: String) {
        runCatching {
            c.startActivity(Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.buildChannelUriForPassthroughInput(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { android.widget.Toast.makeText(c, "$label couldn't be opened", android.widget.Toast.LENGTH_SHORT).show() }
    }
}
