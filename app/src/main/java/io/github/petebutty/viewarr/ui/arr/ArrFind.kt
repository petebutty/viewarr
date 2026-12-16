package io.github.petebutty.viewarr.ui.arr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.common.SearchField
import io.github.petebutty.viewarr.ui.common.VoiceButton
import io.github.petebutty.viewarr.ui.common.rememberVoiceSearch
import io.github.petebutty.viewarr.ui.common.typeOnTap
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The search box of the Radarr / Sonarr pages, on the page itself (no pop-up to go through): the mic first (one OK
 * and it listens), then the box (OK opens the keyboard; what's typed is acted on as it's typed), then ✕ to empty it.
 * [onHeard]: what the mic heard. [onSearch]: the keyboard's own search key. [down]: Down from the box, true when it
 * moved the highlight itself (to the first line found).
 */
@Composable
internal fun ArrFindBar(
    value: String, onChange: (String) -> Unit, placeholder: String, field: FocusRequester, modifier: Modifier = Modifier,
    onHeard: (String) -> Unit, onSearch: () -> Unit, down: () -> Boolean,
) {
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val voice = rememberVoiceSearch(
        onResult = { heard -> onHeard(heard) },
        onKeyboard = { runCatching { field.requestFocus() }; editing = true; scope.launch { awaitFrame(); keyboard?.show() } },
    )
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VoiceButton(onClick = { voice.toggle() }, listening = voice.listening, level = voice.level, size = 36.dp)
        SearchField(
            value = value, onValueChange = { onChange(it.take(80)) }, placeholder = placeholder, compact = true, readOnly = !editing, listening = voice.listening,
            keyboardActions = KeyboardActions(onAny = { editing = false; keyboard?.hide(); onSearch() }),
            // OK opens the keyboard (not just landing on the box); Down goes to what's found; Back stops typing first.
            modifier = Modifier.weight(1f).height(36.dp).focusRequester(field).typeOnTap { editing = true }
                .onFocusChanged { if (!it.isFocused) { editing = false; keyboard?.hide() } }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (editing) false else { editing = true; scope.launch { awaitFrame(); keyboard?.show() }; true }
                        Key.DirectionDown -> { editing = false; keyboard?.hide(); down() }
                        Key.Back -> if (editing) { editing = false; keyboard?.hide(); true } else false
                        else -> false
                    }
                },
        )
        // (The highlight goes to the box first: the ✕ is gone once the box is empty.)
        if (value.isNotEmpty()) AppPill("✕", selected = false, height = 36.dp, onClick = { runCatching { field.requestFocus() }; onChange("") })
    }
}

/**
 * A pick-list pop-up: one of [choices] (what it is, and its words), the one chosen now ticked and highlighted first.
 * [onPick] is given the choice; closing is the caller's.
 */
@Composable
internal fun <T> ArrPick(
    title: String, choices: List<Pair<T, String>>, current: T?, onPick: (T) -> Unit, onClose: () -> Unit, subtitle: String? = null, width: Dp = Tokens.PopupStandard,
) {
    val start = remember { FocusRequester() }
    val at = choices.indexOfFirst { it.first == current }.coerceAtLeast(0)
    LaunchedEffect(Unit) { awaitFrame(); runCatching { start.requestFocus() } }
    PopupPanel(onClose = onClose, width = width) {
        PopupTitle(title, subtitle)
        choices.forEachIndexed { n, choice ->
            val chosen = choice.first == current
            MenuItem(text = choice.second, selected = chosen, compact = true, trailing = if (chosen) "✓" else null,
                modifier = if (n == at) Modifier.focusRequester(start) else Modifier, onClick = { onPick(choice.first) })
        }
        MenuItem(text = "Cancel", selected = false, compact = true, modifier = if (choices.isEmpty()) Modifier.focusRequester(start) else Modifier, onClick = onClose)
    }
}

/**
 * Jump to a place in a long list: [marks] (a letter, a decade, a year… and the line it starts at) as a grid to move
 * about in, then the top and the end. [onPick] is given the line.
 */
@Composable
internal fun ArrJump(marks: List<Pair<String, Int>>, last: Int, subtitle: String?, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { start.requestFocus() } }
    // (Single letters seven to a row; decades and years, being wider, four.)
    val wide = marks.any { it.first.length > 2 }
    PopupPanel(onClose = onClose, width = Tokens.PopupStandard) {
        PopupTitle("Jump to", subtitle)
        marks.chunked(if (wide) 4 else 7).forEachIndexed { r, row ->
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { c, mark ->
                    AppPill(mark.first, selected = false, onClick = { onPick(mark.second) },
                        modifier = (if (r == 0 && c == 0) Modifier.focusRequester(start) else Modifier).width(if (wide) 88.dp else 48.dp))
                }
            }
        }
        MenuItem(text = "The top", selected = false, compact = true, modifier = if (marks.isEmpty()) Modifier.focusRequester(start) else Modifier, onClick = { onPick(0) })
        MenuItem(text = "The end", selected = false, compact = true, onClick = { onPick(last) })
        MenuItem(text = "Cancel", selected = false, compact = true, onClick = onClose)
    }
}

/**
 * Puts the highlight on a line of a long list that may not be on screen yet: the list is moved there, and the line,
 * once it's drawn, takes the highlight (it carries [focus] while [at] is its place in the list).
 */
internal class ArrSpot(private val list: LazyListState, private val scope: CoroutineScope) {
    val focus = FocusRequester()
    var at by mutableStateOf(-1)
        private set

    /** [scrollTo]: the line brought to the top, when that isn't [n] itself. */
    fun go(n: Int, scrollTo: Int = n) {
        scope.launch {
            at = n
            // (A moment first: a pop-up that asked for this is still closing.)
            delay(120)
            runCatching { list.scrollToItem(scrollTo.coerceAtLeast(0)) }
            awaitFrame(); awaitFrame()
            runCatching { focus.requestFocus() }
        }
    }
}
