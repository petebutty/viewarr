package io.github.petebutty.viewarr.ui.settings

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.settings.ThemeStore
import io.github.petebutty.viewarr.data.settings.PlaybackStore
import io.github.petebutty.viewarr.ui.common.BarLayout
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.theme.HighlightChoices
import io.github.petebutty.viewarr.ui.theme.MainColourChoices
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.ThemePresets
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.petebutty.viewarr.data.news.NewsFeeds
import io.github.petebutty.viewarr.data.news.TickerStyle
import io.github.petebutty.viewarr.data.settings.RemoteChoice
import io.github.petebutty.viewarr.ui.common.NewsViewModel
import io.github.petebutty.viewarr.ui.common.Ticker
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.player.RowSets
import io.github.petebutty.viewarr.ui.setup.WizardField
import io.github.petebutty.viewarr.ui.theme.TitleParts
import io.github.petebutty.viewarr.ui.theme.WallpaperModes
import io.github.petebutty.viewarr.ui.theme.WallpaperStyles
import io.github.petebutty.viewarr.ui.theme.UiOpts

@HiltViewModel
class AppearanceViewModel @Inject constructor(private val store: ThemeStore) : ViewModel() {
    fun apply(main: Color, highlight: Color) {
        viewModelScope.launch { store.save(main, highlight) }
    }

    fun setHideMedia(on: Boolean) {
        viewModelScope.launch { store.saveHideMedia(on) }
    }
    fun setMenuOrder(ids: List<String>) { viewModelScope.launch { store.saveMenuOrder(ids) } }
    fun setBarOrder(bar: String, ids: List<String>) { viewModelScope.launch { store.saveBarOrder(bar, ids) } }
    fun setRatingsOrder(ids: List<String>) { viewModelScope.launch { store.saveRatingsOrder(ids) } }

    fun setSquareCorners(on: Boolean) {
        viewModelScope.launch { store.saveSquareCorners(on) }
    }

    fun setProgressBars(mode: Int) {
        viewModelScope.launch { store.saveProgressBars(mode) }
    }

    fun setTitlePart(part: String, on: Boolean) { viewModelScope.launch { store.saveTitlePart(part, on) } }
    fun resetTitleParts() { viewModelScope.launch { store.resetTitleParts() } }
    fun setShowNumbers(on: Boolean) {
        viewModelScope.launch { store.saveShowNumbers(on) }
    }

    fun setWallpaper(mode: Int, style: Int, dim: Float) {
        viewModelScope.launch { store.saveWallpaper(mode, style, dim) }
    }

    fun setTransparency(value: Float) {
        viewModelScope.launch { store.saveTransparency(value) }
    }

    fun setGuideTransparency(value: Float) {
        viewModelScope.launch { store.saveGuideTransparency(value) }
    }
}

/** One of Previewarr's Live TV colours: its place in the list (UiOpts), with its dot. */
private class SwatchChoice(override val label: String, val index: Int, override val swatch: Color) : RemoteChoice, ColourSwatch {
    override fun equals(other: Any?) = other is SwatchChoice && other.index == index
    override fun hashCode() = index
}

/** Shown in the one colour order (ColourOrder), the first [fixed] ("Plain", "As the background"…) staying first. */
private fun List<SwatchChoice>.inOrder(fixed: Int = 1): List<SwatchChoice> =
    take(fixed) + drop(fixed).sortedWith(compareBy(io.github.petebutty.viewarr.ui.theme.ColourOrder.comparator) { it.swatch })

/** The choice saved as [index] (its place in the original list), whatever order it's shown in. */
private fun List<SwatchChoice>.saved(index: Int): SwatchChoice = firstOrNull { it.index == index } ?: first()

/**
 * Customise guide → Colours: a colour of its own for each part of the guide (ui/theme GuideColours), "as now" first.
 * Surfaces list every background and highlight colour; lines the highlight colours; names a few whites.
 */
private fun guideColourItems(opts: UiOptsViewModel, palette: io.github.petebutty.viewarr.ui.theme.Palette): List<SettingItem> {
    val lc = io.github.petebutty.viewarr.ui.theme.LiveColours; val gc = io.github.petebutty.viewarr.ui.theme.GuideColours
    fun item(title: String, about: String, name: String, all: List<SwatchChoice>): SettingItem {
        val at = palette.opt(name)
        return SettingItem(title, about, all, all.saved(at)) { c -> opts.set(name, (c as SwatchChoice).index) }.also { it.changed = at != 0; it.default = all.saved(0) }
    }
    fun surfaces(first: String) = lc.boxes.mapIndexed { i, (n, _) -> SwatchChoice(if (i == 0) first else n, i, gc.surface(i) ?: AppColors.CellFuture) }.inOrder()
    fun lines() = lc.selections.mapIndexed { i, (n, c) -> SwatchChoice(n, i, c ?: AppColors.Accent) }.inOrder()
    return listOf(
        item("Programme colour", "The colour of the programmes in the guide: a shade of your background colour, or a colour of its own. What's on now is drawn a little lighter, what's over a little fainter.", UiOpts.GUIDE_CELL_COLOUR, surfaces("As the background")),
        item("Channel column colour", "The colour of the channel column down the left of the guide: the same as the programmes' usual shade, or a colour of its own.", UiOpts.GUIDE_CHANNEL_COLOUR, surfaces("As the background")),
        item("Time line colour", "The line down the guide at the time now, and its arrow at the top: your highlight colour, or a colour of its own.", UiOpts.GUIDE_LINE_COLOUR, lines()),
        item("Progress bar colour", "The bars showing how far through a programme is, in the guide and at the top: your highlight colour, or a colour of its own.", UiOpts.GUIDE_PROGRESS_COLOUR, lines()),
        item("Guide text colour", "The colour of programme and channel names in the guide.", UiOpts.GUIDE_TEXT_COLOUR, gc.texts.mapIndexed { i, (n, c) -> SwatchChoice(n, i, c) }.inOrder(0)),
        item("Details box colour", "The colour of the details box and its border: the same shade as the guide's programmes, or any of the background and highlight colours.", UiOpts.GUIDE_DETAILS_COLOUR,
            lc.boxes.mapIndexed { i, (n, c) -> SwatchChoice(n, i, if (c == null) AppColors.CellFuture else if (i <= lc.backgrounds.size) lc.backgroundDot(c) else c) }.inOrder()),
    )
}

/** Colour tint (the channel groups list; Viewarr's side menu): off, the section's own colour ([own], as On was), or any background or highlight colour. */
private fun menuTintItem(opts: UiOptsViewModel, title: String, about: String, own: String): SettingItem {
    val lc = io.github.petebutty.viewarr.ui.theme.LiveColours
    val all = listOf(SwatchChoice("Off", 0, AppColors.CellFuture), SwatchChoice(own, 1, AppColors.Accent)) +
        lc.boxes.drop(1).mapIndexed { i, (n, c) -> SwatchChoice(n, i + 2, if (i < lc.backgrounds.size) lc.backgroundDot(c!!) else c!!) }
    val shown = all.inOrder(2)
    val at = AppColors.palette.opt(UiOpts.MENU_TINT)
    return SettingItem(title, about, shown, shown.saved(at)) { c -> opts.set(UiOpts.MENU_TINT, (c as SwatchChoice).index) }.also { it.changed = at != 0; it.default = shown.saved(0) }
}

/** A Customise panel's own colour (the row beside its transparency slider): the background, or any background or highlight colour. */
internal fun panelColourItem(opts: UiOptsViewModel): SettingItem {
    val lc = io.github.petebutty.viewarr.ui.theme.LiveColours; val gc = io.github.petebutty.viewarr.ui.theme.GuideColours
    val all = lc.boxes.mapIndexed { i, (n, _) -> SwatchChoice(if (i == 0) "As the background" else n, i, gc.surface(i) ?: AppColors.tinted(AppColors.Background)) }.inOrder()
    val at = AppColors.palette.opt(UiOpts.PANEL_COLOUR)
    return SettingItem("Panel colour", "The colour of this panel: the same as the background, or a colour of its own. The same for every Customise panel.", all, all.saved(at)) { c -> opts.set(UiOpts.PANEL_COLOUR, (c as SwatchChoice).index) }
        .also { it.changed = at != 0; it.default = all.saved(0) }
}

/** Settings → Appearance → Colours (Previewarr): its colours, used everywhere. */
private fun liveColourItems(opts: UiOptsViewModel, palette: io.github.petebutty.viewarr.ui.theme.Palette): List<SettingItem> {
    val lc = io.github.petebutty.viewarr.ui.theme.LiveColours
    fun item(title: String, about: String, name: String, list: List<Pair<String, Color?>>, fallback: Color, dot: (Color) -> Color = { it }): SettingItem {
        // (Selection colour's "Same as highlight" stays first; the rest in the one colour order.)
        val all = list.mapIndexed { i, (n, c) -> SwatchChoice(n, i, dot(c ?: fallback)) }.inOrder(if (list.firstOrNull()?.second == null) 1 else 0)
        val now = palette.opt(name)
        return SettingItem(title, about, all, all.saved(now)) { c -> opts.set(name, (c as SwatchChoice).index) }.also { it.changed = now != 0; it.default = all.saved(0) }
    }
    val accent = lc.accentChoices.getOrNull(palette.opt(UiOpts.LIVE_ACCENT))?.second ?: lc.accents[0].second
    return listOf(
        item("Background colour", "The colour behind everything: the TV guide (its programme boxes and channel list are shades of it), pages and pop-ups. Dark is the usual look.", UiOpts.LIVE_BG, lc.backgroundChoices, lc.backgrounds[0].second, lc::backgroundDot),
        item("Highlight colour", "What's selected, progress bars, buttons, times and touches of colour: the home screen, pages, the guide, the info bar, channel list and pop-ups.", UiOpts.LIVE_ACCENT, lc.accentChoices, lc.accents[0].second),
        item("Selection colour", "The guide's highlighted programme and channel: the same as the highlight colour, or a colour of its own.", UiOpts.LIVE_SELECT, lc.selections, accent),
        // (Previewarr hides the Main menu settings, it has no side menu, but the channel groups list beside the guide
        // uses these two: they were stuck as they were. 2026-11-30.)
        menuTintItem(opts, "Channel groups: colour tint", "The channel groups list (Left from the guide) tinted: faintly in Live TV's colour, or in a colour of your own.", "Live TV's colour"),
        optItem(opts, "Channel groups: colour edge", "A thin bar down the channel groups list's edge, in your accent colour.", UiOpts.MENU_EDGE),
    )
}

private class Choice(override val label: String, val value: Any) : RemoteChoice {
    override fun equals(other: Any?) = other is Choice && other.value == value
    override fun hashCode() = value.hashCode()
}

private val MainColourNames = listOf("Charcoal (Viewarr)", "Classic blue", "Graphite", "Deep teal", "Plum", "Oxblood", "Forest", "Slate", "Aubergine", "OLED black", "Ocean blue", "Sky blue")
private val HighlightNames = listOf("Cyan", "Pink", "Sky blue", "Blue", "Teal", "Lilac", "Orange", "Green", "Amber", "Rose", "Bright cyan")

// Previewarr's own guide colours: the first ones in LiveColours' lists (Viewarr's were added after them).
private const val LIVE_OWN_BACKGROUNDS = 14
private const val LIVE_OWN_ACCENTS = 14
// Previewarr's colours whose names Viewarr's lists already use for a different shade.
private val ExtraNames = mapOf("Charcoal" to "Soft charcoal", "Slate" to "Night slate", "Forest" to "Pine", "Plum" to "Dark plum",
    "Teal" to "Dark teal", "Rose" to "Dusk rose", "Sky blue" to "Light sky blue")

private fun extraColours(list: List<Pair<String, Color>>, own: List<Choice>): List<Choice> =
    list.filter { (_, c) -> own.none { it.value == c } }.map { (n, c) -> Choice(if (own.any { it.label == n }) ExtraNames[n] ?: "$n (2)" else n, c) }

/** Settings → Appearance, full screen like the other settings pages. */
@Composable
fun appearanceCategories(vm: AppearanceViewModel = hiltViewModel(), opts: UiOptsViewModel = hiltViewModel()): List<SettingCategory> {
    val palette = AppColors.palette
    val corners = listOf(Choice("Rounded", false), Choice("Square", true))
    // (In this order: episode on/off is worth 2, catch-up on/off 1; see Badges at the top.)
    val topBadges = listOf(Choice("Episode and catch-up", 0), Choice("Episode only", 1), Choice("Catch-up only", 2), Choice("Off", 3))
    val transparencies = (0..100 step 10).map { Choice("$it%", it) }
    val currentT = ((palette.transparency * 100).roundToInt() / 10 * 10).coerceIn(0, 100)
    val currentG = ((palette.guideTransparency * 100).roundToInt() / 10 * 10).coerceIn(0, 100)
    val wallModes = WallpaperModes.map { (v, n) -> Choice(n, v) }
    val wallStyles = WallpaperStyles.mapIndexed { i, w -> Choice(w.name, i) }
    val dims = (30..90 step 10).map { Choice("$it%", it) }
    // Low-memory mode: its settings stay listed, locked, with how to get them back.
    val lowLock = if (palette.lowMemory) Locks.LOW_MEMORY else null
    // The main menu's choices: its pages and the streaming services from your addons (AIOMetadata's rows).
    val moviesM: MediaViewModel = hiltViewModel(key = "media-Movie")
    val showsM: MediaViewModel = hiltViewModel(key = "media-Show")
    val mRows by moviesM.menuRows.collectAsStateWithLifecycle()
    val sRows by showsM.menuRows.collectAsStateWithLifecycle()
    val serviceNames = (RowSets.sets(sRows.rows) + RowSets.sets(mRows.rows))
        .filter { it.startsWith("name:") }.map { it.removePrefix("name:") }.distinct()
    fun menuItem(label: String, id: String, description: String, alsoOn: () -> Unit = {}) =
        onOffItem(label, description, palette.shows(id)) { on ->
            vm.setTitlePart(id, on)
            if (on) alsoOn()
        }
    val looks = lookItems()
    val categories = listOfNotNull(
        // (Saved, built-in, community and night looks: LooksUi.)
        SettingCategory("Themes", "The whole theme in one go: save yours, use a built-in or community one, share it, and a night theme.", looks),
        SettingCategory(
            "Colours & text", "Colours, text size, the clock and how dates and times show. Changes show straight away.",
            listOf(
                // (Background and Highlight colour are under Live TV in both apps, with Selection colour: one set, 2026-12-02.)
                optSlider(opts, "Highlight dimming", "Left / Right: blends the highlight colour into the background if it looks too bright on your TV, from off (full colour) to 80%. Whatever is selected, the guide's highlighted programme and channel, buttons and progress bars all follow it.", UiOpts.HIGHLIGHT_STRENGTH, palette.opt(UiOpts.HIGHLIGHT_STRENGTH)),
                optItem(opts, "Overscan correction", "Shrinks the whole picture a little, for a TV that cuts off the edges of the screen. Pages keep exactly the same layout; video still fills the screen.", UiOpts.PICTURE_SIZE),
                optItem(opts, "Text size", "How big the words are. Only the text changes; pages, posters and the guide keep their layout. Larger text can crowd the guide's top panel.", UiOpts.TEXT_SIZE_V2),
                optItem(opts, "Font", "The lettering for all text, from the fonts built into your box (a box without one shows the standard font).", UiOpts.FONT),
                optItem(opts, "List scrolling", "How lists follow the highlight. Instant: the list moves with it in one go (no trail when you go through quickly). Smooth: it slides there. (Poster rows and library grids always glide.)", UiOpts.LIST_SCROLL),
                // (App-wide, so with the other basics, not with the posters: 2026-12-04.)
                optItem(opts, "Highlight glow", "The soft glow round whatever's highlighted, gently brightening and dimming (everywhere but the TV guide). Off: the highlight is its colour and zoom only.", UiOpts.HIGHLIGHT_GLOW),
                optItem(opts, "Clock", "The time in the top corner.", UiOpts.CLOCK),
                optItem(opts, "Date format", "How dates show across Viewarr: the guide, recordings, episodes and reviews.", UiOpts.DATE_ORDER),
                optItem(opts, "Time format", "24-hour or 12-hour times: the guide, the clock, programme times and recordings.", UiOpts.TIME_FORMAT),
            ),
        ),
        // (No Wallpaper section any more, 2026-12-01: wallpapers are gone from both TV apps.)
        // Every transparency in one place, as sliders (Left / Right).
        SettingCategory(
            "Transparency", "Left / Right on each: how much shows through, from 0% (solid) to 100% (clear). It shows most over live TV or a film; over a plain background there's little behind to see.",
            buildList {
                add(SettingItem("Menu and channel list transparency", "The menu and channel lists (the channel list over live TV, the channel groups beside the guide), on every page and over video.", transparencies,
                    transparencies.first { it.value == currentT }, slider = true) { c -> vm.setTransparency(((c as Choice).value as Int) / 100f) })
                // (Every colour, each with its dot: the 13 tints, then the guide's background and highlight colours.)
                add(io.github.petebutty.viewarr.ui.theme.GlassTints.mapIndexed { i, (n, c) -> SwatchChoice(n, i, c ?: io.github.petebutty.viewarr.ui.theme.AppColors.palette.main) }.inOrder().let { all ->
                    val now = io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(UiOpts.GLASS_TINT)
                    SettingItem("Glass colour", "A colour through the glass: the menu, the channel list, the info bar and every pop-up. Plain is the Viewarr look; then every colour, in the same order as everywhere else.", all, all.saved(now)) { c -> opts.set(UiOpts.GLASS_TINT, (c as SwatchChoice).index) }
                        .also { it.changed = now != 0; it.default = all.saved(0) }
                })
                add(SettingItem("Guide transparency", "The guide's channel names and programmes (the one you're on stays solid). Shows more of what's behind it.", transparencies,
                    transparencies.first { it.value == currentG }, slider = true) { c -> vm.setGuideTransparency(((c as Choice).value as Int) / 100f) })
            },
        ),
        SettingCategory(
            "Live TV", "The TV guide, the channel list, and the info bar over live TV (when you change channel or press OK / Info).",
            liveColourItems(opts, palette) + listOf(
                // (In the guide's Customise pop-up, Layout: changed with the guide in view. 2026-12-02.)
                optItem(opts, "Channel order", "How the TV guide and the channel list are ordered: by channel number, or by name from A to Z. Up / Down change channel in the same order. Live now keeps its own order (what's on first).", UiOpts.GUIDE_ORDER),
                onOffItem("Channel numbers", "Show each channel's number next to its name.", palette.showNumbers) { on -> vm.setShowNumbers(on) },
                SettingItem("Programme corners", "The guide's programmes and channel names: rounded, or square-cornered boxes.", corners,
                    if (palette.squareCorners) corners[1] else corners[0]) { c -> vm.setSquareCorners((c as Choice).value == true) },
                SettingItem("Guide progress bars", "The bar showing how far through each programme on now is: on every channel, only the channel you're watching, or none.", progressChoices,
                    progressChoices[palette.progressBars.coerceIn(0, 2)]) { c -> vm.setProgressBars((c as Choice).value as Int) },
                optItem(opts, "Channel list width", "How wide the channel list is over live TV (Left while watching): Medium, Narrow or Wide.", UiOpts.CHLIST_WIDTH),
                optItem(opts, "Channel list progress", "A bar under the programme in the channel list, showing how far through it is: on every channel, on the highlighted channel only, or off.", UiOpts.CHLIST_PROGRESS),
                run {
                    // (White, Black, Grey, your highlight, dark highlight first; then every colour, in the one colour order.)
                    val firsts = listOf(Color.White, Color.Black, Color(0xFF9AA0A6), AppColors.Accent, androidx.compose.ui.graphics.lerp(AppColors.Accent, Color.Black, 0.55f))
                    val names = UiOpts.choices[UiOpts.CHLIST_PROGRESS_COLOUR].orEmpty()
                    val all = names.mapIndexed { i, n -> SwatchChoice(n, i, firsts.getOrNull(i) ?: io.github.petebutty.viewarr.ui.theme.LiveColours.extraColours.getOrNull(i - 5)?.second ?: Color.White) }.inOrder(5)
                    val now = palette.opt(UiOpts.CHLIST_PROGRESS_COLOUR)
                    SettingItem("Highlighted progress colour", "The progress bar's colour on the highlighted channel in the channel list (on your highlight colour, so it shows up).", all, all.saved(now)) { c -> opts.set(UiOpts.CHLIST_PROGRESS_COLOUR, (c as SwatchChoice).index) }
                        .also { it.changed = now != 0; it.default = all.saved(0) }
                },
                optItem(opts, "Channel logos", "Logos beside the channel names.", UiOpts.CHANNEL_LOGOS),
                optItem(opts, "Info bar style", "How the info bar looks over live TV and films. Each style shows as you move through them.", UiOpts.INFOBAR_STYLE),
                optItem(opts, "Info bar corners", "How rounded the info bar's corners are (Glass).", UiOpts.INFOBAR_CORNERS),
                optItem(opts, "Info bar size", "How big the info bar is drawn over live TV and films: its text, buttons and preview rows together. Smaller covers less of the picture.", UiOpts.INFOBAR_SIZE),
                optItem(opts, "Clock on the info bar", "The time at the right of the info bar: live TV, its controls, and films.", UiOpts.INFOBAR_CLOCK),
                optItem(opts, "Info bar width", "How wide the info bar is: the whole screen, or narrower and centred at the bottom (live TV and films alike).", UiOpts.INFOBAR_WIDTH),
                optItem(opts, "Preview cards", "The size of the cards in the info bar's rows (next episodes, shortcuts).", UiOpts.CARD_SIZE),
                optItem(opts, "Episode numbers", "Series and episode numbers after programme names (\"S15E4\") in the guide and the channel list.", UiOpts.GUIDE_EPISODE),
                optItem(opts, "List wrap-around", "The TV guide, the channel list and its groups, past the last channel (or above the first). Jump to the other end: one more press goes to the top (holding the button stops at the end, so a long scroll doesn't fly round). Stop: nothing more.", UiOpts.LIST_ENDS),
                optItem(opts, "Hours shown", "How much time the TV guide shows across the screen. More time: more programmes at once, each one narrower.", UiOpts.GUIDE_SPAN),
                optItem(opts, "Catch-up icons", "The replay icon on past programmes you can watch again, and beside channels that have catch-up (or beside the highlighted channel only, so the list stays calm). Catch-up still works with it off.", UiOpts.CATCHUP_ICONS),
                optItem(opts, "Shade time already passed", "On a programme that's on now: the part that's already gone is lightly shaded up to the time line.", UiOpts.GUIDE_SHADE),
                // Low-memory mode: no programme pictures at all, so these are locked.
                optItem(opts, "Programme pictures", "The highlighted programme's picture at the top of the guide. Off: no pictures are looked up (the channel's logo shows instead).", UiOpts.GUIDE_ART).locked(lowLock),
                // (No "Programme picture shows as" any more: the banner card looked untidy; the picture shows in the box at the top left. 2026-12-01.)
                optItem(opts, "Channel rows", "How many channels the guide shows at once. More rows are thinner.", UiOpts.GUIDE_ROWS),
                optItem(opts, "Upcoming programmes", "At the top of the guide, what's on the highlighted channel next and after that. Off: just the programme's details.", UiOpts.GUIDE_NEXT),
                optItem(opts, "Film ratings", "A film's score from TMDB (out of 10) and its year, beside its times at the top of the guide. Only for programmes that look like films: no episode number, 70 minutes or more, and a film of that name on TMDB.", UiOpts.GUIDE_FILM_RATING),
                optItem(opts, "Details box", "The programme's name, times and description at the top of the guide on a panel of their own, beside the picture: filled, filled with a border, or just a border. Off: straight on the guide's background.", UiOpts.GUIDE_DETAILS_BOX),
                *guideColourItems(opts, palette).toTypedArray(),
                // (One setting for both badges, 2026-12-01: they were two switches beside Episode numbers and Catch-up icons.
                // Still stored as the two, so a choice made before is kept.)
                SettingItem("Badges at the top", "The small badges at the top right of the guide, under the upcoming programmes: the series and episode (\"S12 E4\") and \"Catch-up\" on programmes that can be replayed. The Recording badge always shows.", topBadges,
                    topBadges[(if (palette.opt(UiOpts.GUIDE_EPISODE_BADGE) == 0) 0 else 2) + (if (palette.opt(UiOpts.GUIDE_CATCHUP_BADGE) == 0) 0 else 1)]) { c ->
                    val v = (c as Choice).value as Int
                    opts.set(UiOpts.GUIDE_EPISODE_BADGE, if (v < 2) 0 else 1); opts.set(UiOpts.GUIDE_CATCHUP_BADGE, if (v % 2 == 0) 0 else 1)
                },
                // The info bar over live TV.
                // The glass: the info bar and controls, and every pop-up (next episode, skip intro, reminders, notes).
                optSlider(opts, "Pop-up transparency", "Left / Right: how see-through the info bar, the player's controls and every pop-up and notice are (record options, next episode, skip intro, reminders, notes), from solid (0%) to clear (100%).", UiOpts.POPUP_SEE, AppColors.palette.popupSee),
                optItem(opts, "Glass border", "The edge round every floating panel: the info bar, pop-ups, menus over video and the Customise panels: thin, thick, extra thick or off. (The guide's details box takes its thickness, but keeps its edge when this is off.) (Outline's edge is in your highlight colour. Full-width bar, Slim strip and the fading styles have no edge to switch.)", UiOpts.BANNER_BORDER),
                run {
                    // (Every floating panel's edge: as each had it, your highlight colour, or any colour, in the one colour order.)
                    val bc = io.github.petebutty.viewarr.ui.theme.LiveColours.borderColours
                    val all = bc.mapIndexed { i, (n, c) -> SwatchChoice(n, i, c ?: if (i == 1) AppColors.Accent else Color.White.copy(alpha = 0.5f)) }.inOrder(2)
                    val now = palette.opt(UiOpts.BORDER_COLOUR)
                    SettingItem("Border colour", "The colour of the edge round every floating panel: the info bar, pop-ups, menus over video and the Customise panels. As now is a faint white (Outline's edge your highlight colour).", all, all.saved(now)) { c -> opts.set(UiOpts.BORDER_COLOUR, (c as SwatchChoice).index) }
                        .also { it.changed = now != 0; it.default = all.saved(0) }
                },
                optItem(opts, "Info bar: channel number", "The channel's number at the left of the info bar.", UiOpts.BANNER_NUMBER),
                optItem(opts, "Info bar: episode numbers", "Series and episode numbers after programme names (\"S2026E180\") in the info bar.", UiOpts.BANNER_EPISODE),
                optItem(opts, "Info bar: picture quality", "Badges for the channel's picture (HD, FHD, 4K, or 720p, 1080p, 2160p) and 5.1 sound, from the stream itself.", UiOpts.BANNER_BADGES),
                optItem(opts, "Info bar: source", "The provider of the channel playing (with Dispatcharr: the one actually in use).", UiOpts.BANNER_SOURCE),
                optItem(opts, "Info bar: frame rate", "A badge with the stream's frames per second (25, 50…).", UiOpts.BANNER_FPS),
                infoRowsItem(),
            ),
        ),
        newsTickerCategory(opts),
    ) + listOf(
        // Browsing style (2026-11-18): one choice setting the Movies / Shows look, each part still its own
        // setting below it. Viewarr: as before. Cinema (Nuvio style): a big top panel, trailers in the poster, larger
        // posters. Lite (weaker boxes): no top panel, no trailers, smaller posters, no title logos.
        run {
            val pb = io.github.petebutty.viewarr.data.settings.LocalPlayback.current
            val playbackVm: PlaybackSettingsViewModel = hiltViewModel()
            val sources = palette.sourceBadges
            val logo = palette.shows(TitleParts.LOGO)
            val trailersOn = pb.trailerPreview == io.github.petebutty.viewarr.data.settings.TrailerPreview.On
            data class Look(val name: String, val hero: Int, val posters: Int, val inPoster: Int, val sourceBadge: Boolean, val logo: Boolean, val trailers: Boolean)
            val looks = listOf(
                Look("Viewarr", 0, 0, 0, true, true, true),
                Look("Cinema", 1, 1, 1, false, true, true),
                Look("Lite", 2, 2, 0, false, false, false),
            )
            val now = looks.firstOrNull { l ->
                palette.opt(UiOpts.HERO_STYLE) == l.hero && palette.opt(UiOpts.ROW_POSTERS) == l.posters &&
                    sources == l.sourceBadge && logo == l.logo && trailersOn == l.trailers
            }
            val styleChoices = looks.map { Choice(it.name, it) }
            SettingCategory(
                "Browsing style", "The look of Movies, Shows and the networks' pages in one go. Each part can still be changed on its own below (then it says Custom).",
                listOf(
                    SettingItem("Browsing style", "Viewarr: as standard, a top panel with the trailer in a corner window. Cinema: a bigger top panel, larger posters, trailers after 5 seconds. Lite, for weaker boxes: no top panel, no trailer previews or title logos, smaller posters, quickest to scroll.",
                        styleChoices, styleChoices.firstOrNull { (it.value as Look).name == now?.name } ?: Choice("Custom", Unit)) { c ->
                        val l = (c as Choice).value as? Look ?: return@SettingItem
                        opts.set(UiOpts.HERO_STYLE, l.hero); opts.set(UiOpts.ROW_POSTERS, l.posters)
                        opts.set(UiOpts.BADGE_SOURCE, if (l.sourceBadge) 0 else 1)
                        vm.setTitlePart(TitleParts.LOGO, l.logo)
                        playbackVm.set(io.github.petebutty.viewarr.data.settings.PlaybackStore.TRAILER_PREVIEW,
                            if (l.trailers) io.github.petebutty.viewarr.data.settings.TrailerPreview.On else io.github.petebutty.viewarr.data.settings.TrailerPreview.Off)
                        // Cinema: the trailer starts after 5 seconds on a poster. (Previews play in the window only since
                        // 2026-12-02, with a Full screen button: no poster trailers, nor the panel they grew into.)
                        if (l.name == "Cinema") {
                            playbackVm.set(io.github.petebutty.viewarr.data.settings.PlaybackStore.TRAILER_DELAY, io.github.petebutty.viewarr.data.settings.TrailerDelay.S5)
                        } else playbackVm.set(io.github.petebutty.viewarr.data.settings.PlaybackStore.TRAILER_DELAY, io.github.petebutty.viewarr.data.settings.TrailerDelay.S3) // (back to the usual 3 s)
                    },
                    optItem(opts, "Details panel", "The highlighted title's details at the top of Movies and Shows: normal, big, or off (more rows on screen).", UiOpts.HERO_STYLE),
                    optItem(opts, "Row posters", "How big the posters in the rows are.", UiOpts.ROW_POSTERS),
                ),
            )
        },
        SettingCategory(
            "Posters", "How big library posters are, and what's drawn on posters in Movies, Shows and search.",
            listOf(
                optItem(opts, "Row cards", "The rows on Movies, Shows, the services' pages and your libraries: posters, or wide pictures (16:9) with the name under them.", UiOpts.ROW_CARDS)
                    // (Previewarr starts on Wide: that's what Reset to defaults puts back there.)
                    .also { if (io.github.petebutty.viewarr.ui.launcher.LauncherLook.on) { it.default = it.choices.getOrNull(1); it.changed = it.current != it.default } },
                optItem(opts, "Library posters", "How big the posters are in a library's grid (Plex, Jellyfin, Emby, IPTV). Small is the same size as the posters in the rows; as many fit across as there's room for, with the mini player or menu beside it too.", UiOpts.LIBRARY_POSTERS),
                optItem(opts, "Server label", "The label saying which of your servers has it (e.g. \"Plex · Living room\").", UiOpts.BADGE_SOURCE),
                optItem(opts, "Progress on posters", "How far through you are, along the bottom of posters and episodes.", UiOpts.BADGE_PROGRESS),
                optSlider(opts, "Other posters faded", "Left / Right: how much the posters you're not on fade in the rows, so the highlighted one stands out. Off: all solid.", UiOpts.POSTER_DIM, palette.opt(UiOpts.POSTER_DIM)),
                optSlider(opts, "Highlight zoom", "Left / Right: how much the highlighted poster or tile grows, from off to 30% (as far as some launchers go: it overlaps the next one).", UiOpts.HIGHLIGHT_ZOOM, palette.highlightZoomStep),
            ),
        ),
        SettingCategory(
            "Title pages", "What a film's or show's page shows. Anything off isn't fetched either, so pages open with less to do.",
            TitleParts.sections.map { (id, text) ->
                onOffItem(text.first, text.second, palette.shows(id)) { on -> vm.setTitlePart(id, on) }
                    .locked(if (id == TitleParts.LOGO) lowLock else null)
            } + optItem(opts, "Age ratings", "Which country's age ratings title pages show.", UiOpts.AGE_RATING),
        ),
        // Low-memory mode fetches only TMDB's rating: the others locked.
        SettingCategory(
            "Ratings", "Which ratings show on title pages and the Movies / Shows header, and in what order. With all but TMDB off, the other ratings aren't fetched.",
            // In the order they show (hold OK → Move or Right picks one up, Up / Down move it, Right puts it down); OK switches it on / off.
            TitleParts.ratings.sortedBy { palette.ratingRank(it.first) }.let { ordered ->
                ordered.mapIndexed { i, (src, name) ->
                    val id = TitleParts.rating(src)
                    onOffItem(name, "${i + 1} of ${ordered.size}  ·  Hold OK: move", palette.shows(id),
                        reorder = { delta ->
                            val list = ordered.map { it.first }.toMutableList()
                            val j = (i + delta).coerceIn(0, list.lastIndex)
                            if (j != i) { list.add(j, list.removeAt(i)); vm.setRatingsOrder(list) }
                        },
                    ) { on -> vm.setTitlePart(id, on) }
                        .locked(if (src != "TMDB") lowLock else null)
                }
            },
        ),
        // The info bars' buttons (live TV's and the film / episode player's share one list): ticked ones are on the bar, in
        // this order. The main player buttons are always on, and can only be moved. (2026-11-17: a setting like the
        // others, not a ⋯ More menu.)
        SettingCategory(
            "Info bar buttons", "The buttons on the info bar (OK while watching) and their order; each bar's main buttons always stay. Hold OK on a button on either bar (live TV or films) to open this list.",
            BarLayout.orderedIds().filter { it in BarLayout.labels }.let { ids ->
                ids.mapIndexed { i, id ->
                    val where = when (id) { in BarLayout.liveOnly -> " (live TV)"; in BarLayout.filmOnly -> " (films)"; else -> "" }
                    onOffItem(
                        // (A Home Assistant button that's set up: by its own name. Settings → Home Assistant → Info bar buttons.)
                        ((if (id.startsWith("ha") && id.length == 3) io.github.petebutty.viewarr.data.homeassistant.HaQuickSwitch.button(id.last().digitToInt())?.name?.let { "$it (Home Assistant)" } else null)
                            ?: BarLayout.labels.getValue(id)) + where,
                        "${i + 1} of ${ids.size}  ·  Hold OK: move" + (BarLayout.lockNote(id)?.let { "  ·  $it" } ?: ""),
                        BarLayout.shown(id),
                        reorder = { delta -> BarLayout.moved(ids, id, delta)?.let { vm.setBarOrder("all", it) } },
                    ) { on -> BarLayout.setShown(id, on, vm::setTitlePart) }
                }
            },
        ),
        // What the main menu lists (Live TV and Settings are always there).
        SettingCategory(
            "Main menu", "What's listed in the menu on the left. Live TV and Settings are always there; streaming services appear once your addons' rows have loaded.",
            listOf(
                optItem(opts, "List headings", "A heading at the top of each list in the menu (\"LIVE TV · CHANNEL GROUPS\", \"MOVIES\", \"SETTINGS\"…), or the path to it (\"Live TV › Channel groups\"), so the guide's channel groups are never mistaken for your libraries.", UiOpts.MENU_HEADINGS),
                optItem(opts, "Source in the Live TV heading", "With more than one Live TV source: its name in the heading (\"LIVE TV · DISPATCHARR\").", UiOpts.MENU_HEAD_SOURCE),
                optItem(opts, "TV mark on channel groups", "A small 📺 before each channel group's name.", UiOpts.MENU_GROUP_ICON),
                optItem(opts, "Colour edge", "A thin bar down the edge of each list in your highlight colour.", UiOpts.MENU_EDGE),
                menuTintItem(opts, "Colour tint", "The menu's glass tinted: faintly in each section's colour, or in one colour of your own for every list.", "Each section's colour"),
                // (No "LIVE mark" any more: a red LIVE after "All channels" that said nothing about what was live. 2026-12-01.)
                optItem(opts, "Hidden groups row", "A \"Hidden groups\" row at the end of the channel groups. Off: hold OK on any group → Show hidden groups.", UiOpts.MENU_HIDDEN),
                optItem(opts, "Left / Right hints", "Small hints in the list: what Left and Right do there, and how to move or hide an entry.", UiOpts.MENU_HINTS),
                menuItem("Sports", "menu:Sports", "Your teams' and leagues' games: what's on, coming up and results, and where to watch them."),
                menuItem("Movies", "menu:Movies", "Your films: libraries, catalogues and rows.") { vm.setHideMedia(false) },
                menuItem("Shows", "menu:Shows", "Your TV shows: libraries, catalogues and rows.") { vm.setHideMedia(false) },
                menuItem("Music", "menu:Music", "Your music (when a music source is connected)."),
                menuItem("Recordings", "menu:Recordings", "Recorded and scheduled programmes on Dispatcharr."),
                menuItem("Search", "menu:Search", "Search everything (the search button on the remote works either way)."),
            ) + serviceNames.map { n -> menuItem(n, "menu:svc:$n", "$n's rows (Popular, New, Top rated…) under Shows in the menu.") },
        ),
    )
    return categories
}

/**
 * The display settings (UiOpts) the Appearance page lists, section by section as SettingsMap lays it out (keep the two
 * in step). Settings on other pages (End of a list, the menu's own entries) aren't here, so Reset leaves them alone.
 */
private val AppearanceOpts = UiOpts.run {
    listOf(
        PICTURE_SIZE, TEXT_SIZE_V2, FONT, CLOCK, DATE_ORDER, TIME_FORMAT, // Theme
        GLASS_TINT, POPUP_SEE, POPUP_GLASS, BANNER_BORDER, BORDER_COLOUR, // Glass & transparency (Pop-up glass's older form too)
        CHANNEL_LOGOS, GUIDE_ROWS, GUIDE_EPISODE, CHLIST_WIDTH, CHLIST_PROGRESS, CHLIST_PROGRESS_COLOUR, GUIDE_SPAN, CATCHUP_ICONS, GUIDE_SHADE, GUIDE_ART, GUIDE_ART_PLACE, WALL_SHADE, GUIDE_NEXT, GUIDE_EPISODE_BADGE, GUIDE_CATCHUP_BADGE, TITLE_BG, GUIDE_WALL, // TV guide
        INFOBAR_STYLE, INFOBAR_CORNERS, INFOBAR_SIZE, INFOBAR_CLOCK, INFOBAR_WIDTH, CARD_SIZE,
        BANNER_NUMBER, BANNER_EPISODE, BANNER_BADGES, BANNER_SOURCE, BANNER_FPS, CONTROLS_SIZE, // Info bar & controls
        MENU_HEADINGS, MENU_HEAD_SOURCE, MENU_EDGE, MENU_TINT, MENU_HINTS, MENU_GROUP_ICON, MENU_LIVE_MARK, MENU_HIDDEN, BUTTON_HINTS, // Menu
        NEWS_INFOBAR, NEWS_GUIDE, NEWS_PAGES, NEWS_SPEED, // News ticker
        HERO_STYLE, ROW_POSTERS, LIBRARY_POSTERS, ROW_CARDS, BADGE_SOURCE, BADGE_PROGRESS, POSTER_DIM, POSTER_ZOOM, HIGHLIGHT_ZOOM, HIGHLIGHT_GLOW, AGE_RATING, // Browsing style, Posters, Title pages
        MUSIC_ART, MUSIC_VIS, MUSIC_SAVER, MUSIC_LYRICS, LIST_SCROLL, // Music, Motion
        // Previewarr's colours and the guide's own (Reset left them as they were).
        LIVE_BG, LIVE_ACCENT, LIVE_SELECT, HIGHLIGHT_STRENGTH, GUIDE_FILM_RATING, GUIDE_DETAILS_BOX, GUIDE_DETAILS_COLOUR,
        GUIDE_CELL_COLOUR, GUIDE_CHANNEL_COLOUR, GUIDE_LINE_COLOUR, GUIDE_PROGRESS_COLOUR, GUIDE_TEXT_COLOUR,
    )
}

/**
 * The Appearance page's Reset: everything it lists back to how a fresh install has it (the Viewarr look the theme
 * migration in ThemeStore writes, so the font and text size don't end up a mix nobody chose). [feedIds]: the news
 * feeds listed, each back to its own on / off and look.
 */
fun appearanceReset(vm: AppearanceViewModel, opts: UiOptsViewModel, playback: PlaybackSettingsViewModel, feedIds: List<String>) {
    vm.apply(ThemePresets[0].main, ThemePresets[0].highlight)
    vm.setTransparency(0.5f); vm.setGuideTransparency(0.7f); vm.setWallpaper(3, 0, 0.7f)
    vm.setShowNumbers(false); vm.setSquareCorners(false); vm.setProgressBars(1)
    // Title pages, ratings (and their order) and title logos by group; the menu's entries are another page's.
    vm.resetTitleParts(); vm.setRatingsOrder(emptyList())
    val u = UiOpts
    opts.reset(AppearanceOpts + feedIds.flatMap { listOf(u.newsFeedKey(it), u.newsStyleKey(it)) })
    // How subtitles look is kept with the playback settings.
    playback.resetKeys(listOf(PlaybackStore.SUB_SIZE, PlaybackStore.SUB_COLOUR, PlaybackStore.SUB_BACKGROUND))
}

private val progressChoices = listOf(Choice("All channels", 0), Choice("Only what you're watching", 1), Choice("Off", 2))

/** Adding your own news feed: a name and its RSS / Atom address, checked for headlines before it's kept. */
@Composable
private fun AddNewsFeedDialog(feeds: NewsFeeds, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { first.requestFocus() } }
    // (The shared pop-up: was a raw Dialog. 2026-11-17.)
    io.github.petebutty.viewarr.ui.common.PopupPanel(onClose = onClose, width = io.github.petebutty.viewarr.ui.theme.Tokens.PopupWide) {
        Column {
            io.github.petebutty.viewarr.ui.common.PopupTitle("Add a news feed")
            WizardField(url, { url = it }, "Feed address (e.g. feeds.bbci.co.uk/news/world/rss.xml)", first, androidx.compose.ui.text.input.KeyboardType.Uri, androidx.compose.ui.text.input.ImeAction.Next, {})
            Spacer(Modifier.height(8.dp))
            WizardField(name, { name = it }, "Name on the ticker (e.g. BBC World)", null, androidx.compose.ui.text.input.KeyboardType.Text, androidx.compose.ui.text.input.ImeAction.Done, {})
            Spacer(Modifier.height(12.dp))
            MenuItem(text = if (busy) "Checking…" else "Add", selected = false, onClick = {
                if (!busy && url.isNotBlank()) { busy = true; scope.launch { msg = feeds.add(name, url); busy = false; if (msg == null) onClose() } }
            })
            MenuItem(text = "Cancel", selected = false, onClick = onClose)
            msg?.let { Text(it, fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

/** Settings → Appearance → News ticker (its own function: Appearance's list was near Android's size limit). */
@Composable
private fun newsTickerCategory(opts: UiOptsViewModel): SettingCategory {
    val newsVm: NewsViewModel = hiltViewModel()
    newsVm.feeds.version.value
    var addingFeed by remember { mutableStateOf(false) }
    if (addingFeed) AddNewsFeedDialog(newsVm.feeds) { addingFeed = false }
    return SettingCategory(
            "News ticker", "Scrolling headlines (BBC, Sky, ESPN, the Guardian, or feeds you add) along the bottom: switch on where you want them, then pick feeds and each one's look.",
            listOf(
                optItem(opts, "With the info bar", "Along the bottom while live TV's info bar is up.", UiOpts.NEWS_INFOBAR),
                optItem(opts, "In the TV guide", "Along the bottom of the guide.", UiOpts.NEWS_GUIDE),
                optItem(opts, "On Movies, Shows and Sports", "Along the bottom of those pages.", UiOpts.NEWS_PAGES),
                optItem(opts, "Speed", "How fast headlines move across.", UiOpts.NEWS_SPEED),
            // (Score alerts switched off in the Viewarr plugin: no Live scores feed to offer.)
            ) + newsVm.feeds.all().filter { it.id != io.github.petebutty.viewarr.data.news.NewsFeeds.LIVE_SCORES || io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_ALERTS) }.map { f ->
                // One row per feed: Off, or On in a chosen look (your own feeds can be removed here too).
                val looks = TickerStyle.entries
                val choices = listOf(Choice("Off", -1)) + looks.mapIndexed { i, st -> Choice("On · ${st.label}" + if (st == f.defaultStyle) " (its own)" else "", i) } +
                    (if (f.builtIn) emptyList() else listOf(Choice("Remove this feed", -2)))
                val cur = if (!Ticker.feedOn(f.id)) choices[0]
                    else choices.first { (it.value as Int) == looks.indexOf(Ticker.style(f)) }
                SettingItem(f.name, if (f.builtIn) f.url.substringAfter("://").substringBefore('/') else "Your feed · " + f.url, choices, cur) { c ->
                    when (val v = (c as Choice).value as Int) {
                        -1 -> opts.set(UiOpts.newsFeedKey(f.id), 2)
                        -2 -> newsVm.feeds.remove(f.id)
                        else -> { opts.set(UiOpts.newsFeedKey(f.id), 1); opts.set(UiOpts.newsStyleKey(f.id), v + 1) }
                    }
                }
            } + SettingItem("Add your own feed…", "Any news site's RSS or Atom feed address.", listOf(Choice("", 0)), Choice("", 0), action = { addingFeed = true }) {},
        )
}

