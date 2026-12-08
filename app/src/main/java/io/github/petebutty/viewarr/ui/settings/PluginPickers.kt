package io.github.petebutty.viewarr.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.data.dvr.PluginField
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame
import kotlinx.serialization.json.JsonPrimitive

/**
 * Plugin settings made easy to set from the remote (2026-12-08: "all plugin setup from the app should be easier"):
 * every setting a drop-down instead of typing or OK stepping through choices.
 * - choices (select): the list, the current one ticked;
 * - numbers: sensible values (points in fives and tens for Best stream first), then "Type a number…";
 * - time windows ("01:00-07:00"): common windows and Never, then "Type…";
 * - channel group lists ("…_groups"): the server's channel groups, ticked on and off;
 * - one provider (measure_first): the server's providers, or none;
 * - providers' points (points_providers): each provider with its points.
 */
internal object PluginPickers {
    /** Best stream first's points: the same list in Settings → Live TV and on the plugin's page. */
    val POINTS = listOf(-200, -150, -100, -75, -50, -40, -30, -25, -20, -15, -10, -5, 0, 5, 10, 15, 20, 25, 30, 40, 50, 75, 100)

    fun pointsLabel(v: Int) = if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0"

    /** The values offered for a number setting ([now] always among them). */
    fun numbers(f: PluginField, now: Int?): List<Int> {
        val base = if (f.id.startsWith("points_")) POINTS else {
            val d = (f.default as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0
            if (d > 0) listOf(0, d / 4, d / 2, d, d * 2, d * 3, d * 5, d * 10).filter { it >= 0 }
            else listOf(0, 1, 2, 3, 5, 10, 15, 20, 30, 60, 100)
        }
        return (base + listOfNotNull(now)).distinct().sorted()
    }

    val WINDOWS = listOf("", "00:00-06:00", "01:00-07:00", "02:00-08:00", "03:00-07:00", "02:00-05:00", "23:00-07:00", "09:00-17:00")
    fun windowLabel(w: String) = if (w.isBlank()) "Never" else w.replace("-", " to ")

    fun isGroupList(f: PluginField) = f.id.endsWith("_groups")
    fun isProvider(f: PluginField) = f.id == "measure_first"
    fun isProviderPoints(f: PluginField) = f.id == "points_providers"

    /** "A, B\nC" → [A, B, C]. */
    fun names(text: String) = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
}

/** A drop-down: [options] (value to label), [current] ticked and highlighted; [extra] rows (e.g. "Type a number…") after. */
@Composable
internal fun ChoicePopup(
    title: String, subtitle: String?, options: List<Pair<String, String>>, current: String?,
    onPick: (String) -> Unit, onClose: () -> Unit, extra: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val here = remember { FocusRequester() }
    val at = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
    LaunchedEffect(Unit) { repeat(3) { awaitFrame(); runCatching { here.requestFocus() } } }
    PopupPanel(onClose = onClose, width = Tokens.PopupStandard) {
        PopupTitle(title, subtitle)
        options.forEachIndexed { i, (value, label) ->
            MenuItem(text = label, selected = value == current, compact = true, trailing = if (value == current) "✓" else null,
                modifier = if (i == at) Modifier.focusRequester(here) else Modifier, onClick = { onPick(value) })
        }
        extra.forEach { (label, run) -> MenuItem(text = label, selected = false, compact = true, onClick = run) }
    }
}

/** Ticks: [all] names, [chosen] ticked; OK ticks / unticks, Done saves (in [all]'s order). */
@Composable
internal fun TickPopup(title: String, subtitle: String?, all: List<String>, chosen: List<String>, onDone: (List<String>) -> Unit, onClose: () -> Unit) {
    var picked by remember { mutableStateOf(chosen.toSet()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(3) { awaitFrame(); runCatching { first.requestFocus() } } }
    PopupPanel(onClose = onClose, width = Tokens.PopupStandard) {
        PopupTitle(title, subtitle)
        MenuItem(text = "Done (${picked.size} chosen)", selected = false, compact = true, modifier = Modifier.focusRequester(first),
            onClick = { onDone(all.filter { it in picked } + picked.filter { it !in all }) })
        Spacer(Modifier.height(4.dp))
        all.forEach { n ->
            val on = n in picked
            MenuItem(text = n, selected = on, compact = true, trailing = if (on) "✓" else null, onClick = { picked = if (on) picked - n else picked + n })
        }
    }
}

/** Each provider with its points (Best stream first): OK on one opens its points; Done saves "Name=pts, …". */
@Composable
internal fun ProviderPointsPopup(providers: List<String>, saved: List<Pair<String, Int>>, onDone: (List<Pair<String, Int>>) -> Unit, onClose: () -> Unit) {
    var points by remember { mutableStateOf(saved.toMap()) }
    var editing by remember { mutableStateOf<String?>(null) }
    val names = providers + saved.map { it.first }.filter { n -> providers.none { it.equals(n, ignoreCase = true) } }
    fun pts(n: String) = points.entries.firstOrNull { it.key.equals(n, ignoreCase = true) }?.value ?: 0
    val e = editing
    if (e != null) {
        ChoicePopup("$e: points", "Added to each of this provider's streams.", PluginPickers.POINTS.map { it.toString() to PluginPickers.pointsLabel(it) }, pts(e).toString(),
            onPick = { v -> points = points.filterKeys { !it.equals(e, ignoreCase = true) } + (e to v.toInt()); editing = null }, onClose = { editing = null })
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(3) { awaitFrame(); runCatching { first.requestFocus() } } }
    PopupPanel(onClose = onClose, width = Tokens.PopupStandard) {
        PopupTitle("Best stream first: providers", "Points for each provider's streams. OK on one to change it.")
        MenuItem(text = "Done", selected = false, compact = true, modifier = Modifier.focusRequester(first),
            onClick = { onDone(names.map { it to pts(it) }.filter { it.second != 0 }) })
        Spacer(Modifier.height(4.dp))
        if (names.isEmpty()) MenuItem(text = "No providers found on the server", selected = false, compact = true, dim = true, onClick = {})
        names.forEach { n -> MenuItem(text = n, selected = false, compact = true, trailing = PluginPickers.pointsLabel(pts(n)), onClick = { editing = n }) }
    }
}
