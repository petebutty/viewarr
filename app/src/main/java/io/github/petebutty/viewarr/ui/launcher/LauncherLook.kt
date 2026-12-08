package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.petebutty.viewarr.BuildConfig
import io.github.petebutty.viewarr.ui.theme.Palette
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * The launcher build's one look: no themes or wallpapers to choose. A dark background with the highlighted title's
 * artwork in the top-right corner, faded into it, behind every page (appBackground); the orange highlight unless
 * another is chosen. The wallpaper settings aren't listed; whatever was chosen in them is ignored.
 */
internal object LauncherLook {
    val on: Boolean get() = BuildConfig.LAUNCHER
    private val Background = Color(0xFF0B0E14)
    private val Highlight = Color(0xFFF97316)

    /**
     * Settings Previewarr leaves out because they do nothing in it ("Source/Section/Title"). 2026-11-30: every other
     * setting Viewarr has is listed here too (they had been hidden to keep pages short; most of them work the same).
     */
    private val hidden = setOf(
        // It has no wallpaper: the highlighted title's artwork is its background.
        "Appearance/Transparency/Wallpaper dimming",
        // Listed as "Channel groups: colour tint / edge" under Channel list already.
        "Appearance/Main menu/Colour edge", "Appearance/Main menu/Colour tint",
    )

    /** Whole sections it leaves out: the wallpaper (see above), and the page the app opens on (its own: System → Start). */
    private val hiddenSections = listOf("Appearance/Wallpaper/", "Navigation/Start/")

    /** Of Main menu's settings, the ones for the channel groups list beside the guide; the rest pick what Viewarr's side menu lists, which Previewarr hasn't got. */
    private val groupsList = setOf("List headings", "Source in the Live TV heading", "TV mark on channel groups", "Hidden groups row", "Left / Right hints")

    fun hides(key: String): Boolean = on && (key in hidden || hiddenSections.any { key.startsWith(it) } ||
        (key.startsWith("Appearance/Main menu/") && key.removePrefix("Appearance/Main menu/") !in groupsList))

    /** The TV guide is up (Live TV, not full screen): HomeScreen says so. */
    var tvPage by androidx.compose.runtime.mutableStateOf(false)
    /** The guide is what's on screen: its Selection colour then (Settings → Appearance → Colours). */
    // (Both apps since 2026-12-02: one colour set, Selection colour included.)
    val liveUp: Boolean get() = tvPage && !Launcher.home

    /** The chosen look, with the launcher's in place of the theme and wallpaper parts (Viewarr: as chosen). */
    fun fix(p: Palette, live: Boolean = false): Palette {
        // One colour set in both apps (2026-12-02): Background, Highlight and Selection colour from the same lists
        // (LiveColours, which has every Viewarr colour too). Viewarr's colours chosen before (saved as the theme's two
        // colours) are carried over as the same shade in the list until one is picked here.
        val lc = io.github.petebutty.viewarr.ui.theme.LiveColours
        val bg = p.opts[UiOpts.LIVE_BG] ?: if (on) 0 else lc.nearest(lc.backgrounds, p.main)
        val acc = p.opts[UiOpts.LIVE_ACCENT] ?: if (on) 0 else lc.nearest(lc.accents, p.highlight)
        return fixed(p.copy(
            main = lc.backgroundChoices.getOrNull(bg)?.second ?: Background,
            highlight = lc.accentChoices.getOrNull(acc)?.second ?: Highlight,
            selection = if (live) lc.selections.getOrNull(p.opt(UiOpts.LIVE_SELECT))?.second else null,
            opts = p.opts + (UiOpts.LIVE_BG to bg) + (UiOpts.LIVE_ACCENT to acc),
        ))
    }

    private fun fixed(p: Palette): Palette = if (!on) p.copy(
        // Viewarr: no wallpapers any more (2026-12-01: Previewarr never had them, and the colours and the Customise
        // panels are choice enough). A wallpaper chosen before is simply not drawn; what went with it is as it starts.
        wallpaper = 0,
        opts = p.opts - UiOpts.TITLE_BG - UiOpts.WALL_SHADE - UiOpts.GUIDE_WALL - UiOpts.SNOW,
    ) else p.copy(
        wallpaper = 0,
        // (Its rows wide, 16:9, as its home screen, unless Posters is chosen: Customise Movies & shows → Row cards. The
        // choice was Viewarr's alone until 2026-12-01; on trial here, to be taken out again if posters look untidy.)
        opts = p.opts - UiOpts.TITLE_BG - UiOpts.WALL_SHADE - UiOpts.GUIDE_WALL - UiOpts.SNOW +
            (UiOpts.ROW_CARDS to (p.opts[UiOpts.ROW_CARDS] ?: 1)),
    )
}

/** Previewarr: the guide's own colours while it's up ([onTv]), and not once Viewarr's screens are gone. */
@androidx.compose.runtime.Composable
internal fun LiveColoursOn(onTv: Boolean) {
    androidx.compose.runtime.SideEffect { LauncherLook.tvPage = onTv }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { LauncherLook.tvPage = false } }
}
