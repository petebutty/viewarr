@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.petebutty.viewarr.ui.guide

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import kotlinx.coroutines.launch
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
            "Live TV/Programme colour", "Live TV/Channel column colour", "Live TV/Time line colour", "Live TV/Progress bar colour", "Live TV/Guide text colour"),
        "Layout" to listOf("Live TV/Channel order", "Live TV/Channel rows", "Live TV/Hours shown", "Live TV/Channel numbers", "Live TV/Channel logos", "Live TV/Programme corners", "Live TV/Details box", "Live TV/Details box colour"),
        "Programmes" to listOf("Live TV/Guide progress bars", "Live TV/Episode numbers", "Live TV/Programme pictures",
            "Live TV/Upcoming programmes", "Live TV/Film ratings", "Live TV/Catch-up icons", "Live TV/Shade time already passed", "Live TV/Badges at the top"),
        // The channel groups list (Left from the guide): on these rows the list is opened beside the guide, so the
        // change shows ([showGroups]). (Previewarr: in Viewarr the headings and marks are its side menu's, under Menu.)
        GROUPS to listOf("Live TV/Channel groups: colour tint", "Live TV/Channel groups: colour edge") +
            (if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) listOf("Main menu/List headings",
                "Main menu/TV mark on channel groups", "Main menu/Hidden groups row", "Main menu/Left / Right hints") else emptyList()),
    )
    internal const val GROUPS = "Channel groups list"
    /** A row of [GROUPS] is highlighted: the channel groups list is shown beside the guide meanwhile. */
    var showGroups by mutableStateOf(false)
    /** The groups list is up because the panel opened it (until the panel has closed it again): the panel stays meanwhile. */
    var groupsUp by mutableStateOf(false)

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
            "Appearance/Live TV/Info bar corners", "Appearance/Live TV/Pop-up transparency", "Appearance/Transparency/Glass colour", "Appearance/Live TV/Glass border", "Appearance/Live TV/Border colour",
            "Appearance/Live TV/Clock on the info bar"),
        "What it shows" to listOf("Appearance/Live TV/Info bar: channel number", "Appearance/Live TV/Info bar: episode numbers",
            "Appearance/Live TV/Info bar: picture quality", "Appearance/Live TV/Info bar: source", "Appearance/Live TV/Info bar: frame rate"),
        "Buttons and rows" to listOf(BUTTONS, "Appearance/Live TV/Rows under the info bar", "Appearance/Live TV/Preview cards"),
        "Films and episodes" to listOf("Playback/Player/Time left / end time", "Playback/Player/Controls stay up for", "Playback/Player/Seek-bar previews"),
    )
    // (The glass settings are the film controls' and every pop-up's too: they're changed here, on the bar, and listed
    // nowhere else. The plan, 2026-12-01: the look is changed in these panels, not in Settings' pages.)
    val keys: Set<String> by lazy { rows.flatMap { it.second }.toSet() }
    /** Also left out of Settings on a TV: each button's own row (the bar's buttons editor has them). */
    const val BUTTON_ROWS = "Appearance/Info bar buttons/"
}

/**
 * Customise the channel list (2026-12-01): the channel list (Left while watching) drawn over a still picture, its
 * settings in the panel beside it. [keys]: Settings lists those here only. (Episode numbers is the guide's panel's too.)
 */
object ChannelListCustomise {
    var open by mutableStateOf(false)
    internal val rows = listOf(
        "Look" to listOf("Appearance/Live TV/Channel list width", "Appearance/Transparency/Menu and channel list transparency"),
        "What it shows" to listOf("Appearance/Live TV/Channel list progress", "Appearance/Live TV/Highlighted progress colour", "Appearance/Live TV/Episode numbers"),
    )
    val keys = setOf("Appearance/Live TV/Channel list width", "Appearance/Live TV/Channel list progress", "Appearance/Live TV/Highlighted progress colour",
        "Appearance/Transparency/Menu and channel list transparency")
}

/** On the right, the channel list in full view on the left. */
@Composable
internal fun ChannelListCustomisePanel() = CustomisePanel("Customise channel list", ChannelListCustomise.rows, setOf("Appearance")) { ChannelListCustomise.open = false; io.github.petebutty.viewarr.ui.settings.SettingsJump.panelClosed() }

private const val THIS_PANEL = "This panel"

/** The next (+1) or previous (-1) choice of a setting: a slider stops at its ends, a list goes round. */

private fun step(item: SettingItem, by: Int) {
    val n = item.choices.size
    if (item.locked != null || n < 2) return
    val i = item.choices.indexOf(item.current).coerceAtLeast(0)
    val j = if (item.slider) (i + by).coerceIn(0, n - 1) else ((i + by) % n + n) % n
    if (j != i) item.onSelect(item.choices[j])
}

@Composable
internal fun GuideCustomisePanel() = CustomisePanel("Customise guide", GuideCustomise.rows.map { (h, titles) -> h to titles.map { "Appearance/$it" } }, setOf("Appearance"),
    onHeading = { GuideCustomise.showGroups = it == GuideCustomise.GROUPS }) { GuideCustomise.showGroups = false; GuideCustomise.open = false; io.github.petebutty.viewarr.ui.settings.SettingsJump.panelClosed() }

/**
 * Customise Movies & shows (2026-12-01): the browsing style and the posters' look, changed on the Movies page itself.
 * Every setting of those two groups (a row ending in a star); Settings lists none of them itself on a TV ([owns]).
 */
object MediaCustomise {
    var open by mutableStateOf(false)
    private val groups = listOf("Appearance/Browsing style/", "Appearance/Posters/")
    internal val rows = listOf("Layout" to listOf(groups[0] + "*"), "Posters" to listOf(groups[1] + "*"), "Badges" to listOf("Playback/Player/Badge style"))
    fun owns(key: String) = groups.any { key.startsWith(it) }
    /** The Library posters row is highlighted: a library's grid is opened behind the panel meanwhile (it sets the grid's posters, not the rows'). */
    var showLibrary by mutableStateOf(false)
}

@Composable
// (Playback too: its Badge style row is a Playback setting. 2026-12-17: the row was listed but never found.)
internal fun MediaCustomisePanel() = CustomisePanel("Customise Movies & shows", MediaCustomise.rows, setOf("Appearance", "Playback"),
    onRow = { MediaCustomise.showLibrary = it == "Library posters" }) { MediaCustomise.showLibrary = false; MediaCustomise.open = false; io.github.petebutty.viewarr.ui.settings.SettingsJump.panelClosed() }

/**
 * Customise home screen (Previewarr, 2026-12-09): the sizes of the tiles and each row, the wallpaper and the weather,
 * changed on the home screen itself (ui/settings/HomeSettings.kt). Settings lists none of them itself on a TV ([owns]).
 */
object HomeCustomise {
    var open by mutableStateOf(false)
    /** Your town is being typed (the Weather group's Your town row). */
    var askTown by mutableStateOf(false)
    private val groups = listOf("Links/Home layout/", "Links/Home sizes/", "Links/Home wallpaper/", "Links/Home weather/", "Links/Home channels/")
    internal val rows = listOf("Layout" to listOf(groups[0] + "*"), "Sizes" to listOf(groups[1] + "*"), "Wallpaper" to listOf(groups[2] + "*"), "Weather" to listOf(groups[3] + "*"),
        "App channels" to listOf(groups[4] + "*"))
    fun owns(key: String) = groups.any { key.startsWith(it) }
}

@Composable
internal fun HomeCustomisePanel() {
    CustomisePanel("Customise home screen", HomeCustomise.rows, setOf("Links")) { HomeCustomise.open = false; io.github.petebutty.viewarr.ui.settings.SettingsJump.panelClosed() }
    // Style pack → Add from a file…: the box's own file picker, for a pack's .zip.
    run {
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            io.github.petebutty.viewarr.ui.launcher.TilePacks.picking = false
            if (uri != null) scope.launch {
                android.widget.Toast.makeText(context, "Adding the style pack…", android.widget.Toast.LENGTH_SHORT).show()
                val said = io.github.petebutty.viewarr.ui.launcher.TilePacks.addFile(context, uri)
                android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        androidx.compose.runtime.LaunchedEffect(io.github.petebutty.viewarr.ui.launcher.TilePacks.picking) {
            if (!io.github.petebutty.viewarr.ui.launcher.TilePacks.picking) return@LaunchedEffect
            // (A box with no real file picker (some only have a placeholder): said so, rather than nothing happening.)
            val ok = runCatching { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }.isSuccess
            if (!ok) {
                io.github.petebutty.viewarr.ui.launcher.TilePacks.picking = false
                android.widget.Toast.makeText(context, "This box has no file picker: add the pack by its link instead", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    // Style pack → Add a pack…: its link typed or said.
    if (io.github.petebutty.viewarr.ui.launcher.TilePacks.asking) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        io.github.petebutty.viewarr.ui.report.TextEntryDialog("Add a style pack", "The link to a style pack file (https://…). Its pictures are downloaded and kept on the box.", "https://",
            "", optional = false,
            onDone = { link ->
                io.github.petebutty.viewarr.ui.launcher.TilePacks.asking = false
                android.widget.Toast.makeText(context, "Getting the style pack…", android.widget.Toast.LENGTH_SHORT).show()
                scope.launch {
                    val said = io.github.petebutty.viewarr.ui.launcher.TilePacks.add(context, link)
                    android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_LONG).show()
                }
            },
            onClose = { io.github.petebutty.viewarr.ui.launcher.TilePacks.asking = false })
    }
    if (HomeCustomise.askTown) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        io.github.petebutty.viewarr.ui.report.TextEntryDialog("Your town", "Where the weather is for: a town or city.", "Town or city",
            io.github.petebutty.viewarr.ui.launcher.HomeLook.place?.first?.substringBefore(',').orEmpty(), optional = false,
            onDone = { town ->
                HomeCustomise.askTown = false
                scope.launch {
                    val found = io.github.petebutty.viewarr.ui.launcher.HomeLook.setTown(context, town)
                    android.widget.Toast.makeText(context, if (found != null) "Weather for $found" else "Couldn't find \"$town\"", android.widget.Toast.LENGTH_SHORT).show()
                }
            }, onClose = { HomeCustomise.askTown = false })
    }
    if (io.github.petebutty.viewarr.ui.launcher.WallSources.choosing) WallFolderChooser()
}

/** Customise home screen → Wallpaper → Photos folder: asks to see the box's pictures, then lists the folders with some. */
@Composable
private fun WallFolderChooser() {
    val W = io.github.petebutty.viewarr.ui.launcher.WallSources
    val context = androidx.compose.ui.platform.LocalContext.current
    var allowed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(W.allowed(context)) }
    var folders by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<Triple<String, String, Int>>?>(null) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (!ok) { W.choosing = false; android.widget.Toast.makeText(context, "The app can't see your pictures without that", android.widget.Toast.LENGTH_SHORT).show() }
    }
    androidx.compose.runtime.LaunchedEffect(allowed) {
        if (!allowed) ask.launch(W.permission) else folders = W.folders(context)
    }
    val list = folders ?: return
    io.github.petebutty.viewarr.ui.common.OptionsPopup(
        title = "Photos folder",
        description = if (list.isEmpty()) "No pictures found on this box. Copy some to it, or plug in a USB drive with some, then try again." else "Where the wallpaper's photos come from.",
        options = list.map { (id, name, n) -> io.github.petebutty.viewarr.ui.common.PopupOption("$name ($n)") { W.setFolder(context, id, name) } },
        onClose = { W.choosing = false },
    )
}

/** Over full-screen live TV: a shorter panel at the top right, so the whole info bar shows under it. */
@Composable
internal fun InfoBarCustomisePanel() = CustomisePanel(
    "Customise info bar", InfoBarCustomise.rows, setOf("Appearance", "Playback"), bottomClear = 250.dp,
    extra = mapOf(InfoBarCustomise.BUTTONS to SettingItem("Buttons on the bar", "Which buttons the info bar has, and their order: OK puts one on or takes it off, hold OK moves it. (Also: hold OK on any button of the bar.)",
        emptyList(), PlainChoice("OK: edit"), action = { InfoBarCustomise.editButtons = true }, onSelect = {})),
) { InfoBarCustomise.open = false; io.github.petebutty.viewarr.ui.settings.SettingsJump.panelClosed() }

/**
 * A screen's settings in a panel over that screen, which redraws behind it with every change. [rows]: headings with
 * their settings by "Source/Section/Title" (one that isn't there in this app is skipped); [extra]: rows of the panel's
 * own, by the key they're listed under; [bottomClear]: room left free under the panel.
 */
@Composable
private fun CustomisePanel(title: String, rows: List<Pair<String, List<String>>>, sources: Set<String>, bottomClear: androidx.compose.ui.unit.Dp = 0.dp,
    extra: Map<String, SettingItem> = emptyMap(), onHeading: (String) -> Unit = {}, onRow: (String) -> Unit = {}, close: () -> Unit) {
    val pool = settingsPool(sources = sources)
    val optsVm: io.github.petebutty.viewarr.ui.settings.UiOptsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val byTitle = pool.associate { it.key to it.item } + extra
    var about by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); awaitFrame(); runCatching { first.requestFocus() } }
    val done: () -> Unit = close
    // How solid the Customise panels are: their own Panel transparency slider (This panel), for these panels only.
    // (2026-12-17: a fade to clear at each change, which had replaced the slider, came back out.)
    val panelAlpha = AppColors.palette.panelAlpha
    BackHandler(onBack = done)
    // (Its own window, with no backdrop drawn: the guide stays in full view beside the panel.)
    ViewarrPopup(onClose = done) {
        Box(Modifier.fillMaxSize().padding(14.dp).padding(bottom = bottomClear), contentAlignment = Alignment.CenterEnd) {
            Column(
                // (Solid: at the pop-ups' usual see-through the guide's text showed through the rows. 2026-11-30.)
                Modifier.width(340.dp).fillMaxHeight()
                    // (Its own slider and colour, Panel transparency and Panel colour, at the foot of the list.)
                    .background((io.github.petebutty.viewarr.ui.theme.GuideColours.surface(AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.PANEL_COLOUR)) ?: AppColors.tinted(AppColors.Background)).copy(alpha = panelAlpha), RoundedCornerShape(Tokens.PopupRadius))
                    // (Its edge: Glass border's, as every floating panel's: thin, thick, extra thick or off.)
                    .then(io.github.petebutty.viewarr.ui.common.glassBorderWidth()?.let { Modifier.border(it, io.github.petebutty.viewarr.ui.common.glassBorderColour(Color.White.copy(alpha = 0.22f)), RoundedCornerShape(Tokens.PopupRadius)) } ?: Modifier)
                    .padding(horizontal = 16.dp, vertical = 14.dp).trapFocus(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text("Left / Right or OK changes it  ·  Back closes", fontSize = 11.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    var firstDone = false
                    // (Every row shown, for Reset to defaults below.)
                    val shown = ArrayList<SettingItem>()
                    // (A row ending in a star: every setting of that section.)
                    (rows.map { (h, titles) -> h to titles.flatMap { k -> if (k.endsWith("/*")) pool.filter { it.key.startsWith(k.dropLast(1)) }.map { it.item } else listOfNotNull(byTitle[k]) } } +
                        (THIS_PANEL to listOf(io.github.petebutty.viewarr.ui.settings.panelColourItem(optsVm),
                            io.github.petebutty.viewarr.ui.settings.optSlider(optsVm, "Panel transparency", "Left / Right: how see-through this panel is, from solid (0%) to 80%. " +
                                "The same for every Customise panel, and only them: Settings and the other panels keep their own.", io.github.petebutty.viewarr.ui.theme.UiOpts.PANEL_SEE,
                                AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.PANEL_SEE).coerceIn(0, 8))))).forEach { (heading, items) ->
                        if (items.isEmpty()) return@forEach
                        if (heading != THIS_PANEL) shown += items
                        // (Not the highlight colour: a dark or dimmed highlight left the headings unreadable.)
                        Text(heading.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        items.forEach { item ->
                            val isFirst = !firstDone
                            firstDone = true
                            // (The highlighted row is always scrolled fully into view: the last one was left cut off.)
                            val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                            val scope = androidx.compose.runtime.rememberCoroutineScope()
                            MenuItem(
                                text = item.title, trailing = if (item.action != null) item.current.label else "‹ ${item.current.label} ›", selected = false, compact = true, dim = item.locked != null,
                                // (A row that opens something, the buttons editor or the rows chooser: OK opens it.)
                                onClick = { item.action?.invoke() ?: run { step(item, 1) } },
                                modifier = (if (isFirst) Modifier.focusRequester(first) else Modifier)
                                    .bringIntoViewRequester(bring)
                                    .onFocusChanged { if (it.isFocused) { about = item.locked ?: item.description; onHeading(heading); onRow(item.title); scope.launch { awaitFrame(); runCatching { bring.bringIntoView() } } } }
                                    .onPreviewKeyEvent { e ->
                                        if (item.action != null || (e.key != Key.DirectionLeft && e.key != Key.DirectionRight)) return@onPreviewKeyEvent false
                                        if (e.type == KeyEventType.KeyDown) { step(item, if (e.key == Key.DirectionRight) 1 else -1) }
                                        true
                                    },
                            )
                        }
                    }
                    // Reset to defaults: every row of this panel that knows its default, put back. Two presses, so one
                    // by mistake doesn't undo a look that took a while to get right.
                    var armed by remember { mutableStateOf(false) }
                    val changed = shown.filter { it.locked == null && it.default != null && it.current != it.default }
                    Spacer(Modifier.height(8.dp))
                    MenuItem(
                        text = "Reset to defaults", trailing = if (changed.isEmpty()) "Nothing changed" else if (armed) "OK again to reset" else "OK", selected = false, compact = true, dim = changed.isEmpty(),
                        onClick = { if (changed.isNotEmpty()) { if (armed) { changed.forEach { it.onSelect(it.default!!) }; armed = false } else armed = true } },
                        modifier = Modifier.onFocusChanged {
                            if (it.isFocused) about = "Puts every setting in this panel back as it came" + (if (changed.isEmpty()) "." else ": ${changed.size} changed. Press OK twice.") else armed = false
                        },
                    )
                }
                // What the highlighted row does, as Settings says it.
                // (Always five lines' room: a longer description grew, the list above shrank, and the row just moved to,
                // the last one, was left cut off below the list's edge.)
                Text(about, fontSize = 11.sp, lineHeight = 15.sp, color = AppColors.TextSecondary, minLines = 5, maxLines = 5, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
