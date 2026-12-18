package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.common.ReorderAxis
import io.github.petebutty.viewarr.ui.common.rememberCarry
import io.github.petebutty.viewarr.ui.common.reorderable
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.delay

/** A home screen row for the editor: its key and name, and whether it has anything in it just now. */
internal data class HomeRowInfo(val key: String, val title: String, val filled: Boolean)

/**
 * Home screen rows (a row's gear, or the tiles' hold-OK menu; 2026-12-16): every row the home screen can show in one
 * list, the ones on it in their order and the hidden ones under them. OK hides a row or brings it back; hold OK, Left
 * or Right picks one up, ▲ ▼ place it and OK, Back or Left put it down (as the Info bar buttons list). It replaced
 * hiding one row at a time, and moving a row from the control off its left edge alone.
 * [rows]: every row in its order, hidden ones included. [onOrder]: the rows on the home screen in their new order.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeRowsEditor(
    rows: List<HomeRowInfo>, hidden: Set<String>, startOn: String?,
    onHide: (String, Boolean) -> Unit, onShowAll: () -> Unit, onOrder: (List<String>) -> Unit, onClose: () -> Unit,
) {
    val carry = rememberCarry()
    val focus = remember { HashMap<String, FocusRequester>() }
    val on = rows.filter { it.key !in hidden }
    val off = rows.filter { it.key in hidden }
    // The row to put the highlight on: the one it was opened from, then whichever changed list (its row is a new one there).
    var focusOn by remember { mutableStateOf(startOn?.takeIf { k -> rows.any { it.key == k } } ?: rows.firstOrNull()?.key) }
    LaunchedEffect(focusOn, on.size, off.size) {
        val id = focusOn ?: return@LaunchedEffect
        repeat(8) { n ->
            if (n > 0) delay(40)
            // (Done once: left set, the highlight was pulled back to that row each time the number of rows changed,
            // which it does by itself as rows load.)
            if (runCatching { focus[id]?.requestFocus() }.isSuccess && focus[id] != null) { focusOn = null; return@LaunchedEffect }
        }
    }
    // The row highlighted: it says what the buttons do there (the others just say Shown / Hidden).
    var lit by remember { mutableStateOf<String?>(null) }
    // The highlight stays where it was in its list when a row is hidden or shown: on the row that takes its place (it
    // went after the row into the other list, which read as the highlight jumping away: 2026-12-16).
    fun neighbour(list: List<HomeRowInfo>, key: String): String? {
        val at = list.indexOfFirst { it.key == key }
        return (list.getOrNull(at + 1) ?: list.getOrNull(at - 1))?.key ?: key
    }
    fun move(key: String, by: Int) {
        val keys = on.map { it.key }.toMutableList()
        val at = keys.indexOf(key); val to = at + by
        if (at < 0 || to !in keys.indices) return
        keys.removeAt(at); keys.add(to, key)
        onOrder(keys)
    }
    PopupPanel(onClose = { if (carry.active) carry.drop() else onClose() }, width = Tokens.PopupWide) {
        PopupTitle("Home screen rows", if (carry.active) "Moving a row: Up and Down place it, OK puts it down."
            else "Left or Right picks a row up to move it. OK hides it, or shows a hidden one.")
        Head("ON THE HOME SCREEN", on.isEmpty())
        on.forEach { r ->
            key(r.key) {
                val carried = carry.isCarried(r.key)
                val canMove = on.size > 1
                // A picked-up row moving past the top or bottom of the panel: the list follows it (the highlight staying
                // on the same row as it moves doesn't scroll by itself, so it went out of view).
                val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                val place = on.indexOf(r)
                LaunchedEffect(carried, place) { if (carried) { androidx.compose.runtime.withFrameNanos { }; runCatching { bring.bringIntoView() } } }
                MenuItem(
                    text = if (carried) "↕  ${r.title}" else r.title, selected = carried,
                    trailing = when {
                        carried -> "▲ ▼ move  ·  OK: put down"
                        lit == r.key -> (if (canMove) "◀ ▶ move  ·  " else "") + "OK: hide"
                        r.filled -> "✓ Shown"
                        else -> "✓ Shown · empty just now"
                    },
                    modifier = Modifier.focusRequester(focus.getOrPut(r.key) { FocusRequester() })
                        .onFocusChanged { if (it.isFocused) lit = r.key else if (lit == r.key) lit = null }
                        // (Left picks up too; put down, it's reorderable's own.)
                        .onPreviewKeyEvent { e ->
                            if (!carried && canMove && e.key == Key.DirectionLeft) { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) carry.pickUp(r.key); true } else false
                        }
                        .reorderable(carried = carried, onMove = { move(r.key, it) }, onDrop = carry::drop, axis = ReorderAxis.Vertical,
                            rightToggles = canMove, onPickUp = { carry.pickUp(r.key) })
                        .bringIntoViewRequester(bring),
                    // (Always there, and checks for itself: taken away while a row was carried, every row on the home
                    // screen was rebuilt at pick-up and put-down, and the highlight fell to the first hidden row. The
                    // same when one row was left to move: hiding the other took it from the row the highlight went to.)
                    onLongClick = { if (canMove && !carry.active) carry.pickUp(r.key) },
                    onClick = { if (!carry.active) { focusOn = neighbour(on, r.key); onHide(r.key, true) } },
                )
            }
        }
        Head("HIDDEN", off.isEmpty())
        off.forEach { r ->
            key(r.key) {
                MenuItem(text = r.title, selected = false, dim = true, trailing = if (lit == r.key) "OK: show" else "Hidden",
                    modifier = Modifier.focusRequester(focus.getOrPut(r.key) { FocusRequester() })
                        .onFocusChanged { if (it.isFocused) lit = r.key else if (lit == r.key) lit = null },
                    onClick = { focusOn = neighbour(off, r.key); onHide(r.key, false) })
            }
        }
        if (off.isNotEmpty()) MenuItem(text = "Show all", selected = false, onClick = { focusOn = on.firstOrNull()?.key ?: off.first().key; onShowAll() }, modifier = Modifier.padding(top = 16.dp))
        MenuItem(text = "Done", selected = false, onClick = onClose, modifier = Modifier.padding(top = if (off.isEmpty()) 16.dp else 0.dp))
    }
}

@Composable
private fun Head(title: String, empty: Boolean) {
    Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = AppColors.Accent,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (empty) Text("None", fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}
