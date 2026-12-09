package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import io.github.petebutty.viewarr.ui.launcher.HomeLook
import io.github.petebutty.viewarr.ui.launcher.HomeTiles
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * Previewarr's home screen settings changed in Customise home screen (ui/guide/GuideCustomise.kt HomeCustomise): each
 * row's size, the wallpaper and the weather. Every part can be switched off on its own.
 */
@Composable
internal fun homeLookEntries(): List<SettingsMap.Entry> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val opts: UiOptsViewModel = hiltViewModel()
    val out = ArrayList<SettingsMap.Entry>()
    fun add(section: String, item: SettingItem) { out += SettingsMap.Entry("Links", section, item) }

    // Layout.
    add(HomeSections.LAYOUT, optItem(opts, "Rows on screen", "All rows: the tiles and the rows under them, as many as fit. One row at a time: only the row you're on, at the foot of the screen, so the home screen is mostly wallpaper (Up / Down go to the other rows).", UiOpts.HOME_ROWS))

    // Sizes: a slider each (the tiles along the top first, then the rows as the home screen last had them).
    val sizeChoices = HomeTiles.SIZES.map { PlainChoice("$it%") }
    fun sizeSlider(key: String, title: String, about: String) {
        val now = HomeTiles.size(context, key)
        add(HomeSections.SIZES, SettingItem(title, about, sizeChoices, PlainChoice("$now%"), slider = true) { c ->
            HomeTiles.setSize(context, key, c.label.removeSuffix("%").toInt())
        }.also { it.changed = now != 100; it.default = PlainChoice("100%") })
    }
    sizeSlider("tiles", "Tiles", "Left / Right: how big the tiles along the top of the home screen are, from 70% to 150%. Bigger tiles scroll along when they don't all fit.")
    HomeTiles.knownRows(context).forEach { (key, title) -> sizeSlider(key, title, "Left / Right: how big the cards in the $title row are, from 70% to 150%.") }

    // Wallpaper.
    val w = HomeSections.WALLPAPER
    add(w, optItem(opts, "Wallpaper", "Changing pictures: while you're on the tiles, the background is a film or show from the sources below, a new one every so often. A film or show you highlight is the background either way. Highlighted only: just that.", UiOpts.HOME_WALL))
    if (HomeLook.changing) {
        add(w, optItem(opts, "New picture every", "How often the changing wallpaper moves on to the next film or show.", UiOpts.HOME_WALL_EVERY))
        add(w, optItem(opts, "Title and story", "The wallpaper's film or show named in the banner with its story, and a More info button (Up from the tiles) that opens its page. Off: the picture alone.", UiOpts.HOME_WALL_INFO))
        add(w, optItem(opts, "Trending", "Films and shows everyone's watching this week.", UiOpts.HOME_WALL_TRENDING))
        add(w, optItem(opts, "Your library", "Films and shows on your Plex, Jellyfin or Emby.", UiOpts.HOME_WALL_LIBRARY))
        add(w, optItem(opts, "Recently added", "What's new on your servers.", UiOpts.HOME_WALL_RECENT))
        add(w, optItem(opts, "Streaming services", "What's new on the streaming services you've chosen.", UiOpts.HOME_WALL_SERVICES))
    }

    // Weather.
    val we = HomeSections.WEATHER
    androidx.compose.runtime.remember(context) { HomeLook.readPlace(context) }
    add(we, optItem(opts, "Weather", "The weather where you are drawn over the wallpaper, behind the tiles and rows: rain, snow, a storm's flashes, fog, clouds, sun or stars. Subtle or Full: how much it shows. (From Open-Meteo, free: needs your town below.)", UiOpts.WEATHER))
    add(we, SettingItem("Your town", "Where the weather is for. OK: type your town or city (or say it). Only the town is sent to Open-Meteo, to find the weather there.",
        emptyList(), PlainChoice(HomeLook.place?.first ?: "Not set"), action = { io.github.petebutty.viewarr.ui.guide.HomeCustomise.askTown = true }, onSelect = {}))
    val tries = HomeLook.previews.map { PlainChoice(it.first) }
    add(we, SettingItem("Try the weather", "Left / Right: see each kind of weather over the wallpaper now, whatever it's doing outside: rain, a storm, snow, fog, clouds, sun or a clear night. Live weather: back to the real thing (it goes back by itself when the app is next opened).",
        tries, tries[HomeLook.previews.indexOfFirst { it.second == HomeLook.preview }.coerceAtLeast(0)]) { c ->
        HomeLook.preview = HomeLook.previews.firstOrNull { it.first == c.label }?.second
    })
    add(we, optItem(opts, "Temperature by the clock", "The temperature and the weather in a word, beside the clock at the top right.", UiOpts.WEATHER_TEMP))
    return out
}

/** The home screen settings' sections (each a group in Customise home screen). */
internal object HomeSections {
    const val LAYOUT = "Home layout"
    const val SIZES = "Home sizes"
    const val WALLPAPER = "Home wallpaper"
    const val WEATHER = "Home weather"
}
