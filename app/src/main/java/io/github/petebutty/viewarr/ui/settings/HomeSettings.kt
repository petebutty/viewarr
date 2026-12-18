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
    // Style packs: tile pictures from a shared link (TilePacks; docs/STYLE-PACKS.md).
    run {
        androidx.compose.runtime.remember(context) { io.github.petebutty.viewarr.ui.launcher.TilePacks.readAll(context) }
        val tp = io.github.petebutty.viewarr.ui.launcher.TilePacks
        val active = tp.active
        val choices = listOf(PlainChoice("None")) + tp.packs.map { PlainChoice(it.name) } + PlainChoice("Add a pack…") + PlainChoice("Add from a file…") +
            listOfNotNull(active?.let { PlainChoice("Remove ${it.name}") })
        add(HomeSections.LAYOUT, SettingItem("Style pack", "Tile pictures made and shared by anyone, as a link to a style pack file: every tile gets the pack's picture (an animated one while highlighted, when the pack has it), and tiles the pack doesn't name get its default picture with their name on it. While a pack is chosen it takes the place of Tile style. Add a pack…: type or say its link. Add from a file…: a pack's .zip on this box (a USB stick, or copied over). A pack is kept on the box once added. How to make one: the Style packs guide on the app's GitHub page.",
            choices, choices.firstOrNull { it.label == active?.name } ?: choices[0]) { c ->
            when {
                c.label == "None" -> tp.choose(context, "")
                c.label == "Add a pack…" -> tp.asking = true
                c.label == "Add from a file…" -> tp.picking = true
                c.label.startsWith("Remove ") -> active?.let { tp.remove(context, it.url) }
                else -> tp.packs.firstOrNull { it.name == c.label }?.let { tp.choose(context, it.url) }
            }
        })
    }
    add(HomeSections.LAYOUT, optItem(opts, "Tile style", "How Previewarr's own tiles look (Live TV, Movies, TV Shows, Sports, Library, Music…). Colours: a colour and symbol each. " +
        "The others are cinematic covers made from your own films and shows, the name in film-title lettering: Clean, Blockbuster, Epic, Hero (one big scene), Poster stack, Marquee (neon sign), Film strip, " +
        "Glass (a frosted pane), Minimal (the name and a thin line), Mosaic (a grid of posters) and Spotlight (a beam on the name). " +
        "The highlighted tile moves a little. Every tile on the home screen gets the same style: services and apps with their own logo where the app has it, pinned libraries, TV inputs and plugins too.", UiOpts.TILE_STYLE))
    add(HomeSections.LAYOUT, optItem(opts, "Logo animations", "With any tile style: every tile animates while it's highlighted, its logo (or icon and name) rising out of a glow in its colour as a light passes over. Off to start with.", UiOpts.TILE_ANIMATED))
    // Icon packs (as in Projectivy): the app tiles' pictures from a pack app, matched to each app by itself.
    run {
        val packs = io.github.petebutty.viewarr.ui.launcher.IconPacks.installed(context)
        val now = io.github.petebutty.viewarr.ui.launcher.IconPacks.chosen(context)
        val choices = listOf(PlainChoice("None")) + packs.map { PlainChoice(it.label) }
        add(HomeSections.LAYOUT, SettingItem("Icon pack",
            if (packs.isEmpty()) "Pictures for the app tiles from an icon pack (the same packs other TV launchers use). None on this box yet: install one from the Play Store (search \"icon pack\"; TV banner packs suit the tiles best), then come back here."
            else "Pictures for the app tiles from an icon pack: each app gets the pack's picture for it by itself (even with a cinematic tile style), and one the pack doesn't have keeps its own banner, or the tile style's cover. None: every app's own banner.",
            choices, choices.firstOrNull { c -> packs.firstOrNull { it.pkg == now }?.label == c.label } ?: choices.first(),
            onSelect = { c -> io.github.petebutty.viewarr.ui.launcher.IconPacks.choose(context, packs.firstOrNull { it.label == c.label }?.pkg) }))
    }
    add(HomeSections.LAYOUT, optItem(opts, "Rows on screen", "All rows: the tiles and the rows under them, as many as fit. One row at a time: only the row you're on, at the foot of the screen, so the home screen is mostly wallpaper (Up / Down go to the other rows).", UiOpts.HOME_ROWS))
    add(HomeSections.LAYOUT, optItem(opts, "Libraries open as", "Rows: a library opens with Continue watching, Recently added and the like, and Browse there shows everything. Grid: it opens straight on everything in it, in the order you last sorted it; Rows, across the top, shows the rows.", UiOpts.LIBRARY_OPENS))

    // Other apps' channels as rows (AppChannels): each one on or off.
    run {
        val C = io.github.petebutty.viewarr.ui.launcher.AppChannels
        @Suppress("UNUSED_VARIABLE") val v = C.version
        androidx.compose.runtime.LaunchedEffect(C.version) { C.load(context, maxAgeMs = 0) }
        val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) C.allowedNow(context)
            else android.widget.Toast.makeText(context, "Without that, Previewarr can't see other apps' channels", android.widget.Toast.LENGTH_SHORT).show()
        }
        val on = C.chosen(context)
        val onOff = listOf(PlainChoice("On"), PlainChoice("Off"))
        if (!C.allowed(context)) add(HomeSections.CHANNELS, SettingItem("Allow app channels",
            "Apps offer rows for TV home screens (SmartTube: Subscriptions, Recommended, History; Plex, YouTube and others). OK: Android asks once whether Previewarr may see them (\"TV listings\"), as it asks other launchers.",
            emptyList(), PlainChoice("OK: allow"), action = { ask.launch(C.PERMISSION) }, onSelect = {}))
        else if (C.channels.isEmpty()) add(HomeSections.CHANNELS, SettingItem("No app channels",
            "Apps can offer rows for TV home screens (SmartTube: Subscriptions, Recommended, History; Plex, YouTube and others). None of the apps on this box offer any yet: open an app once and it usually adds its own.",
            listOf(PlainChoice("")), PlainChoice(""), action = {}, onSelect = {}))
        C.channels.forEach { ch ->
            val n = C.programs[ch.id]?.size ?: 0
            add(HomeSections.CHANNELS, SettingItem(ch.title, "A row of ${ch.app}'s ${ch.name} on the home screen" + (if (n > 0) " ($n now)" else " (empty right now)") + ". OK on a card opens it in ${ch.app}. The row can be moved or hidden like the others.",
                onOff, if (ch.key in on) onOff[0] else onOff[1]) { c -> C.set(context, ch, c.label == "On") })
        }
    }

    // Sizes: the tiles along the top, and every row below them (one size for all rows).
    val sizeChoices = HomeTiles.SIZES.map { PlainChoice("$it%") }
    fun sizeSlider(key: String, title: String, about: String) {
        val now = HomeTiles.size(context, key)
        add(HomeSections.SIZES, SettingItem(title, about, sizeChoices, PlainChoice("$now%"), slider = true) { c ->
            HomeTiles.setSize(context, key, c.label.removeSuffix("%").toInt())
        }.also { it.changed = now != 100; it.default = PlainChoice("100%") })
    }
    sizeSlider("tiles", "Tiles", "Left / Right: how big the tiles along the top of the home screen are, from 70% to 150%. Bigger tiles scroll along when they don't all fit.")
    sizeSlider("rows", "Rows", "Left / Right: how big the cards in every row below the tiles are, from 70% to 150% (all rows the same).")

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
        add(w, optItem(opts, "Coming soon", "Films coming to cinemas. (Uses the TMDB key from Setup.)", UiOpts.HOME_WALL_SOON))
        add(w, optItem(opts, "Top rated", "The best rated films and shows of all time. (Uses the TMDB key from Setup.)", UiOpts.HOME_WALL_TOP))
        add(w, optItem(opts, "A genre", "Popular films of the genre you pick. (Uses the TMDB key from Setup.)", UiOpts.HOME_WALL_GENRE))
        add(w, optItem(opts, "Photos of the day", "Landscapes, cities and wildlife: Bing's and Wikimedia's pictures of the day, new ones daily. Each photo's name and photographer show small at the bottom.", UiOpts.HOME_WALL_PHOTOS))
        add(w, optItem(opts, "Space", "Nebulas, galaxies and Earth from space, from NASA.", UiOpts.HOME_WALL_SPACE))
        add(w, optItem(opts, "Your photos", "Pictures from a folder on this box or a USB drive (choose it below). They stay on the box.", UiOpts.HOME_WALL_OWN))
        if (io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(UiOpts.HOME_WALL_OWN) == 0) {
            androidx.compose.runtime.remember(context) { io.github.petebutty.viewarr.ui.launcher.WallSources.readFolder(context) }
            add(w, SettingItem("Photos folder", "OK: choose the folder your photos come from (the app asks to see your pictures first).",
                emptyList(), PlainChoice(io.github.petebutty.viewarr.ui.launcher.WallSources.folderName ?: "Not chosen"),
                action = { io.github.petebutty.viewarr.ui.launcher.WallSources.choosing = true }, onSelect = {}))
        }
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
    add(we, optItem(opts, "Weather in the TV guide", "The weather animation behind the TV guide too. Off: only on the other pages.", UiOpts.WEATHER_GUIDE))
    add(we, optItem(opts, "Temperature by the clock", "The temperature and the weather in a word, beside the clock at the top right.", UiOpts.WEATHER_TEMP))
    return out
}

/** The home screen settings' sections (each a group in Customise home screen). */
internal object HomeSections {
    const val CHANNELS = "Home channels"
    const val LAYOUT = "Home layout"
    const val SIZES = "Home sizes"
    const val WALLPAPER = "Home wallpaper"
    const val WEATHER = "Home weather"
}
