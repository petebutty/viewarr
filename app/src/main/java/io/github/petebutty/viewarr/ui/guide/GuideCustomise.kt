package io.github.petebutty.viewarr.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.ViewarrPopup
import io.github.petebutty.viewarr.ui.common.trapFocus
import io.github.petebutty.viewarr.ui.settings.PlainChoice
import io.github.petebutty.viewarr.ui.settings.SettingItem
import io.github.petebutty.viewarr.ui.settings.settingsPool
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame

/**
 * Customise guide (2026-11-30): the TV guide's look, changed on the guide itself. A panel down the right-hand side,
 * over the real guide, which redraws behind it with every change: no more changing a setting, going back to look,
 * and back into Settings for the next. The rows are the same settings as Settings → Appearance (built by the same
 * code), so there's one stored choice and one description for each.
 */
object GuideCustomise {
    var open by mutableStateOf(false)

    /**
     * The rows, by "Section/Title" in Appearance's settings; one that isn't there in this layout is skipped. Previewarr's
     * guide has colours of its own (Live TV's); Viewarr's guide wears the app's colours, so there the rows are the app's
     * background and highlight, and how see-through the guide is over a wallpaper.
     */
    internal val rows = listOf(
        // (Previewarr: not the app's Background / Highlight colour, which its guide doesn't wear: two "Background colour"
        // rows, 2026-11-30.)
        // (Previewarr's three are Live TV's; Viewarr's two are the app's. Each app has only its own.)
        "Colours" to listOf("Live TV/Background colour", "Live TV/Highlight colour", "Live TV/Selection colour",
            "Colours & text/Background colour", "Colours & text/Highlight colour", "Colours & text/Highlight dimming", "Transparency/Guide transparency",
            "Live TV/Channel groups: colour tint", "Live TV/Channel groups: colour edge"),
        "Layout" to listOf("Live TV/Channel rows", "Live TV/Hours shown", "Live TV/Channel numbers", "Live TV/Channel logos", "Live TV/Programme corners"),
        "Programmes" to listOf("Live TV/Guide progress bars", "Live TV/Episode numbers", "Live TV/Programme pictures", "Live TV/Programme picture shows as",
            "Live TV/Upcoming programmes", "Live TV/Film ratings", "Live TV/Catch-up icons", "Live TV/Shade time already passed", "Live TV/Badges at the top"),
    )

    /**
     * The same rows as "Appearance/Section/Title" keys: Settings doesn't list these itself on a TV (SettingsMap), they're
     * changed here only (2026-12-01: each was in two places).
     */
    val keys: Set<String> by lazy { rows.flatMap { it.second }.map { "Appearance/$it" }.toSet() }
}

/**
 * Customise the info bar (2026-12-01): the same idea over full-screen live TV, with the info bar held up. Its rows are
 * the info bar's settings, the film player's controls among them (the film bar is the same bar); Settings lists none
 * of them itself on a TV, just the row that opens this.
 */
object InfoBarCustomise {
    var open by mutableStateOf(false)
    /** "Buttons on the bar" was chosen: the bar's own buttons editor is up (PlayerOsd), the panel out of its way meanwhile. */
    var editButtons by mutableStateOf(false)

    internal const val BUTTONS = "Custom/Buttons on the bar"
    /** By "Source/Section/Title". */
    internal val rows = listOf(
        "Look" to listOf("Appearance/Live TV/Info bar style", "Appearance/Live TV/Info bar size", "Appearance/Live TV/Info bar width",
            "Appearance/Live TV/Info bar corners", "Appearance/Live TV/Clock on the info bar"),
        "What it shows" to listOf("Appearance/Live TV/Info bar: channel number", "Appearance/Live TV/Info bar: episode numbers",
            "Appearance/Live TV/Info bar: picture quality", "Appearance/Live TV/Info bar: source", "Appearance/Live TV/Info bar: frame rate"),
        "Buttons and rows" to listOf(BUTTONS, "Appearance/Live TV/Rows under the info bar", "Appearance/Live TV/Preview cards"),
        "Films and episodes" to listOf("Playback/Player/Time left / end time", "Playback/Player/Controls stay up for", "Playback/Player/Seek-bar previews"),
    )
    val keys: Set<String> by lazy { rows.flatMap { it.second }.toSet() }
    /** Also left out of Settings on a TV: each button's own row (the bar's buttons editor has them). */
    const val BUTTON_ROWS = "Appearance/Info bar buttons/"
}

/** The next (+1) or previous (-1) choice of a setting: a slider stops at its ends, a list goes round. */
private fun step(item: SettingItem, by: Int) {
    val n = item.choices.size
    if (item.locked != null || n < 2) return
    val i = item.choices.indexOf(item.current).coerceAtLeast(0)
    val j = if (item.slider) (i + by).coerceIn(0, n - 1) else ((i + by) % n + n) % n
    if (j != i) item.onSelect(item.choices[j])
}

@Composable
internal fun GuideCustomisePanel() = CustomisePanel("Customise guide", GuideCustomise.rows.map { (h, titles) -> h to titles.map { "Appearance/$it" } }, setOf("Appearance")) { GuideCustomise.open = false }

/** Over full-screen live TV: a shorter panel at the top right, so the whole info bar shows under it. */
@Composable
internal fun InfoBarCustomisePanel() = CustomisePanel(
    "Customise info bar", InfoBarCustomise.rows, setOf("Appearance", "Playback"), bottomClear = 250.dp,
    extra = mapOf(InfoBarCustomise.BUTTONS to SettingItem("Buttons on the bar", "Which buttons the info bar has, and their order: OK puts one on or takes it off, hold OK moves it. (Also: hold OK on any button of the bar.)",
        emptyList(), PlainChoice("OK: edit"), action = { InfoBarCustomise.editButtons = true }, onSelect = {})),
) { InfoBarCustomise.open = false }

/**
 * A screen's settings in a panel over that screen, which redraws behind it with every change. [rows]: headings with
 * their settings by "Source/Section/Title" (one that isn't there in this app is skipped); [extra]: rows of the panel's
 * own, by the key they're listed under; [bottomClear]: room left free under the panel.
 */
@Composable
private fun CustomisePanel(title: String, rows: List<Pair<String, List<String>>>, sources: Set<String>, bottomClear: androidx.compose.ui.unit.Dp = 0.dp,
    extra: Map<String, SettingItem> = emptyMap(), close: () -> Unit) {
    val pool = settingsPool(sources = sources)
    val byTitle = pool.associate { it.key to it.item } + extra
    var about by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); awaitFrame(); runCatching { first.requestFocus() } }
    BackHandler(onBack = close)
    // (Its own window, with no backdrop drawn: the guide stays in full view beside the panel.)
    ViewarrPopup(onClose = close) {
        Box(Modifier.fillMaxSize().padding(14.dp).padding(bottom = bottomClear), contentAlignment = Alignment.CenterEnd) {
            Column(
                // (Solid: at the pop-ups' usual see-through the guide's text showed through the rows. 2026-11-30.)
                Modifier.width(340.dp).fillMaxHeight()
                    .background(AppColors.tinted(AppColors.Background), RoundedCornerShape(Tokens.PopupRadius))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(Tokens.PopupRadius))
                    .padding(horizontal = 16.dp, vertical = 14.dp).trapFocus(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text("Left / Right or OK changes it  ·  Back closes", fontSize = 11.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    var firstDone = false
                    rows.forEach { (heading, titles) ->
                        val items = titles.mapNotNull { byTitle[it] }
                        if (items.isEmpty()) return@forEach
                        Text(heading.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Accent, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        items.forEach { item ->
                            val isFirst = !firstDone
                            firstDone = true
                            MenuItem(
                                text = item.title, trailing = if (item.action != null) item.current.label else "‹ ${item.current.label} ›", selected = false, compact = true, dim = item.locked != null,
                                // (A row that opens something, the buttons editor or the rows chooser: OK opens it.)
                                onClick = { item.action?.invoke() ?: step(item, 1) },
                                modifier = (if (isFirst) Modifier.focusRequester(first) else Modifier)
                                    .onFocusChanged { if (it.isFocused) about = item.locked ?: item.description }
                                    .onPreviewKeyEvent { e ->
                                        if (item.action != null || (e.key != Key.DirectionLeft && e.key != Key.DirectionRight)) return@onPreviewKeyEvent false
                                        if (e.type == KeyEventType.KeyDown) step(item, if (e.key == Key.DirectionRight) 1 else -1)
                                        true
                                    },
                            )
                        }
                    }
                }
                // What the highlighted row does, as Settings says it.
                Text(about, fontSize = 11.sp, lineHeight = 15.sp, color = AppColors.TextSecondary, maxLines = 5, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
