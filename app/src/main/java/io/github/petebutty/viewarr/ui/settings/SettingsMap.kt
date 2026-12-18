package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import io.github.petebutty.viewarr.ui.common.NewsViewModel

/**
 * Where every setting lives. The settings themselves are built where they always were (appearanceCategories,
 * playbackCategories, navigationCategories: each "source" with its own sections); this map says which page and
 * section of Settings each one is listed in, by "Source/Section/Title". The pages and Search settings both read it,
 * so they always agree.
 *
 * - "Source/Section/" + "*" (all): everything in that section not placed anywhere else by name.
 * - Anything the map doesn't place at all still shows: in a "More" section on its source's own page (so a new setting
 *   is never lost, it just isn't tidied away yet).
 *
 * Appearance is how things look, Live TV and Playback how they behave, Menu & navigation where things are.
 */
object SettingsMap {
    class Section(val name: String, val blurb: String, val refs: List<String>)
    class Page(val id: String, val title: String, val sections: List<Section>)

    private const val A = "Appearance"
    private const val P = "Playback"
    private const val N = "Navigation"
    private const val L = "Links"
    private fun r(source: String, section: String, vararg titles: String) = titles.map { "$source/$section/$it" }
    private fun all(source: String, section: String) = listOf("$source/$section/*")

    const val APPEARANCE = "appearance"
    const val LIVE = "live"
    const val PLAYBACK = "playback"
    const val NAVIGATION = "navigation"
    const val SYSTEM = "system"
    const val ADVANCED = "advanced"
    const val ACCOUNTS = "accounts"
    /** A plugin's own settings: opened from its tile under System → Plugins, not from the Settings menu. */
    const val TUBE = "tube"

    /** The warning that starts every section of the Advanced page. */
    private const val CARE = "Careful: leave these alone unless you've been asked to change one or know why."

    /** Previewarr's layout (the home screen, no side menu): its pages are named and filled for it. */
    private val modern get() = io.github.petebutty.viewarr.ui.launcher.Launcher.enabled

    /**
     * The tree (2026-11-30: one logical clean-up). Each page is a menu, each section a submenu. Everything about how
     * things LOOK is on Appearance and nowhere else; the other pages are how things behave. No "Customise" fold and no
     * separate Advanced page: the settings best left alone are the last submenu of the page they belong to, with the
     * warning. A section only one layout has settings for is simply empty in the other, and left out.
     */
    val pages by lazy { listOf(
        // Previewarr only (built from "Links": entries that open a screen of their own, or a pop-up).
        Page(ACCOUNTS, "Accounts & sources", listOf(
            Section("Sign-ins", "Your live TV (Dispatcharr or IPTV), Plex, Jellyfin, Emby, Trakt, addons and music.", all(L, "Sign-ins")),
            Section("Watchlist", "Which watchlist Add / Remove and \"Your watchlist\" use.", all(L, "Watchlist")),
            Section("Backup & sync", "Your setup saved on your Dispatcharr server, and restored on another TV.", all(L, "Backup & sync")),
            Section("Sign out", "Signs this TV out of all your accounts and sources.", all(L, "Sign out")),
        )),
        Page(APPEARANCE, "Appearance", listOfNotNull(
            // The screens whose look is changed on the screen itself: each row opens it with its Customise panel beside
            // it. All in one place, first (2026-12-01: they were four sections of one row each, down the list).
            Section(CUSTOMISE, "Change how a screen looks on the screen itself: each of these opens it with a panel beside it, so you see every change as you make it.", all(L, CUSTOMISE)),
            Section("Themes", "The whole theme in one go: save how it looks now, switch between your themes, try built-in and community ones, share yours with a code, and a different theme at night.", all(A, "Themes")),
            Section("General", "Text, the highlight's glow, the clock, and how dates and times show.",
                r(A, "Colours & text", "Text size", "Font", "Highlight glow", "Clock", "Date format", "Time format")),
            // The colours and the TV guide's look: changed on the guide itself, in its Customise panel (GuideCustomise), so
            // each change is seen as it's made. On a TV only the row that opens it is listed: the settings named here are
            // left out (onGuide), so nothing is in two places. (A phone has no panel: there they're listed as usual.)
            Section("Colours & TV guide", "The app's colours and how the TV guide looks, changed on the guide itself so you see each change as you make it.",
                r(A, "Live TV", "Background colour", "Highlight colour", "Selection colour") +
                    r(A, "Colours & text", "Highlight dimming") +
                    r(A, "Live TV", "Channel numbers", "Channel logos", "Channel rows", "Hours shown", "Guide progress bars", "Episode numbers", "Programme pictures",
                        "Upcoming programmes", "Film ratings", "Catch-up icons", "Programme corners", "Shade time already passed", "Badges at the top")),
            Section("Transparency", "The glass: how much shows through the menus, the guide, the info bar and pop-ups (Left / Right on the sliders), and its colour.",
                r(A, "Transparency", "Menu and channel list transparency", "Guide transparency") + r(A, "Live TV", "Pop-up transparency", "Glass border", "Border colour") + all(A, "Transparency")),
            Section("Home screen", "Which tiles the home screen shows. (Hold OK on a tile there to move or hide it. Sizes, wallpaper and weather: Customise → Home screen.)", all(L, "Home screen")),
            // (Previewarr has no side menu: the settings for its channel groups list are under Channel list.)
            if (modern) null else Section("Menu", "How the menu on the left looks: headings, colours, hints and marks.",
                r(A, "Main menu", "List headings", "Colour edge", "Colour tint", "Left / Right hints", "TV mark on channel groups")),
            Section("Channel list", "The channel list over live TV (Left while watching), and the channel groups beside the guide.",
                // (Previewarr's channel groups list settings are in the guide's panel: GuideCustomise.GROUPS.)
                r(A, "Live TV", "Channel list width", "Channel list progress", "Highlighted progress colour")),
            // The info bar, its buttons and the film player's controls (the same bar): changed with the bar on screen over a still picture,
            // up, in its Customise panel. As Colours & TV guide: on a TV only the row that opens it is listed.
            Section("Info bar & player controls", "The bar over live TV and films (when you change channel or press OK / Info): its style and size, what it shows, its buttons and the rows under it. Changed with the bar on screen, so you see each change as you make it.",
                r(A, "Live TV", "Info bar style", "Info bar size", "Info bar width", "Info bar corners", "Clock on the info bar",
                    "Info bar: channel number", "Info bar: episode numbers", "Info bar: picture quality", "Info bar: source", "Info bar: frame rate", "Rows under the info bar", "Preview cards") +
                    all(A, "Info bar buttons") + r(P, "Player", "Time left / end time", "Controls stay up for", "Seek-bar previews")),
            Section("Movies & shows", "The look of Movies, Shows and the networks' pages, what's drawn on posters, and the badges on the streams your addons find.",
                all(A, "Browsing style") + all(A, "Posters") + r(P, "Player", "Badge style")),
            Section("Title pages & ratings", "What a film's or show's page shows, and which ratings show (there and in the Movies / Shows header), in your order. Anything off isn't fetched either, so pages open with less to do.",
                all(A, "Title pages") + all(A, "Ratings")),
            Section("News ticker", "Scrolling headlines along the bottom: where they show, which feeds, and each one's look.", all(A, "News ticker")),
            Section("Music", "Now Playing: the artwork, lyrics (and where they come from), the visualiser and the screensaver.", all(P, "Music")),
            Section("Advanced", "$CARE The whole picture shrunk for a TV that cuts off the edges, and how lists scroll.",
                r(A, "Colours & text", "Overscan correction", "List scrolling")),
        )),
        Page(LIVE, "Live TV", listOf(
            Section("Watching", "Full-screen live TV: what Up / Down do, how quickly channels change, pausing and rewinding, and the best source.",
                r(P, "Live TV", "Up / Down buttons", "Browse: change after", "Channel change delay", "Best stream first", "Time shift", "Inactivity timeout", "Select the mini player")),
            Section("TV guide", "The guide's times, what happens at the end of a list, where the guide comes from, and loading it again.",
                r(P, "Live TV", "TV guide time offset") + r(A, "Live TV", "List wrap-around") + r(P, "Live TV", "TV guide sources") + all(L, "TV guide")),
            Section("Channel groups", "The channel groups: the \"All channels\" group, tidier names, and event channels.",
                r(P, "Live TV", "\"All channels\" group", "Tidy group names", "Event channels: only with a listing")),
            Section("Group name clean-up", "With Tidy group names on: the marks left out of channel group names. Switch one off to keep it.",
                all(P, "Group name clean-up")),
            Section("Sport", "Your teams and leagues, and what 📡 Live now shows: empty, everything live; or add teams, leagues and sports to show only those. OK on one removes it.",
                all(L, "Sport") + all(P, "Live now")),
            Section("Live now groups", "The channel groups 📡 Live now looks through for live sport. Switch on a group it missed, or off one you don't want.",
                all(P, "Live now groups")),
            Section("Server", "Your Dispatcharr server: reports from your TVs, and its plugins (admins).",
                r(P, "Live TV", "Reports") + all(L, "Server")),
            Section("TV home screen rows", "Channel groups as rows of channels on your TV's own home screen (Projectivy and other launchers): each card opens that channel.",
                all(P, "Home screen rows")),
            Section("Advanced", "$CARE How far the guide reaches and how often it's fetched.",
                r(P, "Live TV", "TV guide days ahead", "TV guide refresh")),
        )),
        Page(PLAYBACK, "Playback", listOf(
            Section("Player", "Carrying on where you stopped.", r(P, "Player", "Resume")),
            Section("Picture", "Smooth motion, and how the picture fills the screen.", r(P, "Video", "Auto frame rate", "Aspect ratio")),
            Section("Sound", "Language, surround sound, volume and clearer speech.",
                r(P, "Audio", "Audio language", "Audio passthrough", "Downmix to stereo", "Night mode", "Volume boost")),
            Section("Subtitles", "When subtitles show, their language and how they look.", all(P, "Subtitles")),
            Section("Source priority", "Where Play looks for a film or episode, in your order: Plex and your other servers, in your house and outside it, IPTV and addons. Switch any off; hold OK to move one.",
                all(P, "Play order")),
            Section("Streams", "Addon streams, and copies from servers outside your house.",
                r(P, "Streams", "Addon streams", "Cached streams only", "Try the next stream", "Addon quality limit", "Remote server quality limit")),
            Section("Stream selection rules", "Which addon stream plays when it's picked for you: rules sorted by importance.", all(P, "Auto-play match")),
            Section("Episodes", "Skipping intros and credits, the next episode, and what happens after a film.", all(P, "Episodes")),
            Section("Trailers", "YouTube trailers for films and shows, and YouTube in search.", all(P, "Trailers")),
            Section("Watch history", "What's connected for your watch history (Trakt, your servers, Dispatcharr), sending plays to Trakt and sharing IPTV progress between TVs.",
                all(P, "Watch progress")),
            Section("Advanced", "$CARE Which player plays films, how the picture and sound are sent to your TV, quality when converting, and how much is loaded ahead.",
                r(P, "Player", "Player", "Video output", "Video decoding (mpv)", "Tunnelled playback") + r(P, "Video", "Deinterlacing", "Sound after a frame-rate switch") + r(P, "Audio", "Audio sync") +
                    r(P, "Streams", "Plex conversion quality", "Buffer size", "Remote playback signal")),
        )),
        // (One name for each page in both apps, 2026-12-02: Viewarr's were "Menu & navigation" and "Troubleshooting".)
        Page(NAVIGATION, "Navigation & notifications", listOf(
            Section("Menu", "Hints: what the buttons do on each screen.", r(N, "Menu", "Button hints")),
            Section("What the menu lists", "What's listed in the menu on the left. Live TV and Settings are always there; streaming services appear once your addons' rows have loaded.",
                all(A, "Main menu")),
            Section("Poster rows", "Moving around the rows of posters on Movies, Shows and title pages.", all(N, "Poster rows")),
            Section("Notifications", "Everything that pops up by itself: switch it all off, or choose each kind.", all(P, "Notifications")),
        )),
        Page(SYSTEM, "System", listOf(
            // App opens on, in both apps here (Viewarr's was under Navigation → Start): each app's own choices.
            Section("Start", "What shows when the app opens.", r(P, "Live TV", "App opens on") + all(N, "Start")),
            Section("Updates", "New versions: checking for one, and installing it.", all(L, "Updates")),
            Section("Plugins", "Extras that aren't part of the app itself, for those who want them: installed on this TV, kept up to date and removed here. Each installed plugin's own settings are here too.", all(L, "Plugins")),
            Section("Home Assistant", "Optional: tell Home Assistant what's playing (for lights and scenes), and show its pop-ups, like a doorbell camera.", all(L, "Home Assistant")),
            Section("Troubleshooting", "Tools for when something doesn't play right, or the box struggles.",
                r(P, "Troubleshooting", "Playback statistics", "Low-memory mode", "Touch controls", "Send a report", "Send a note")),
            Section("Settings codes", "A short code that copies your settings to another TV, or someone else's to this one.", all(P, "Troubleshooting")),
            Section("About", "Version, this TV, what's stored (and clearing it), and your live TV sources.", all(L, "About")),
        )),
        // (Each installed plugin's settings: a page of its own, opened from its tile under System → Plugins.)
        Page(TUBE, "Viewarr Tube", listOf(
            Section("Viewarr Tube", "YouTube videos played here: their resolution, and skipping sponsors and the other parts the SponsorBlock community marked.", all(P, "YouTube")),
        )),
        // (Its settings are back with their topics, as each page's last section. Kept, empty, so an old link to it opens nothing rather than crashing.)
        Page(ADVANCED, "Advanced", emptyList()),
    ) }

    /**
     * What each renamed setting used to be called (2026-11-30): Search settings still finds it by the old name.
     */
    val oldNames = mapOf(
        "Highlight dimming" to "Tone down highlight", "Overscan correction" to "App scaling picture size", "Menu and channel list transparency" to "Glass",
        "Guide transparency" to "Guide glass", "Pop-up transparency" to "Pop-up glass", "Upcoming programmes" to "Next and Then", "Shade time already passed" to "Elapsed shading",
        "Hours shown" to "Timeline", "List wrap-around" to "End of a list", "Details panel" to "Top panel", "Server label" to "Where it's from",
        "Video output" to "Video view", "Video decoding (mpv)" to "mpv decoding hardware", "Time left / end time" to "Time on the right", "Auto frame rate" to "Match frame rate AFR",
        "Aspect ratio" to "Picture size zoom", "Deinterlacing" to "Deinterlace", "Audio passthrough" to "Surround passthrough", "Downmix to stereo" to "Sound channels",
        "Remote server quality limit" to "Remote quality limit Internet copies", "Remote playback signal" to "Tell the server about internet films", "Cached streams only" to "Cached only",
        "Addon quality limit" to "Maximum quality Best quality allowed", "Plex conversion quality" to "Plex quality", "Buffer size" to "Buffer", "Up / Down buttons" to "Up / Down while watching", "Browse: change after" to "Browsing channels",
        "Select the mini player" to "Highlight the corner picture", "Inactivity timeout" to "Still watching?", "Time shift" to "Live timeshift", "TV guide time offset" to "EPG offset",
        "Expand trailer after" to "Then the big panel", "Playback statistics" to "Show playback info",
        "Audio language" to "Language", "Subtitle language" to "Language", "Subtitle size" to "Size", "Subtitle colour" to "Colour",
        "Subtitle background" to "Background", "Show notifications" to "Notifications", "Where trailers play" to "Trailer previews play",
        "Trailer delay" to "Start after", "Trailer sound" to "Preview sound", "Album artwork" to "Artwork", "Guide progress bars" to "Progress bars",
        "Progress on posters" to "Progress bars", "Highlight colour" to "Accent colour", "Glass border" to "Info bar: border", "Badges at the top" to "Episode badge Catch-up badge at the top",
    )

    /** The page each source's unplaced settings go to ("More"). */
    private val home = mapOf(A to APPEARANCE, P to PLAYBACK, N to NAVIGATION, L to SYSTEM)

    fun page(id: String) = pages.first { it.id == id }

    /** One setting from a source, where it was built. */
    class Entry(val source: String, val section: String, val item: SettingItem) {
        val key get() = "$source/$section/${item.title}"
    }

    /** Every ref placed by name, and every "all" ref's prefix (fixed: worked out once, not per page shown). */
    private val named by lazy { pages.flatMap { p -> p.sections.flatMap { it.refs } }.filterNot { it.endsWith("/*") }.toSet() }
    private val wild by lazy { pages.flatMap { p -> p.sections.flatMap { it.refs } }.filter { it.endsWith("/*") }.map { it.removeSuffix("*") }.toSet() }

    /** The sources [id] lists settings from (its refs', and its own "More"): only these need building to show it. */
    fun sources(id: String): Set<String> =
        page(id).sections.flatMap { sec -> sec.refs.map { it.substringBefore('/') } }.toSet() + home.filterValues { it == id }.keys

    /** [id]'s sections, filled from [pool] (empty sections left out). */
    /** Changed in the guide's Customise panel only, on a TV: not listed here (nor under "More"). */
    private fun onGuide(e: Entry) = panelOf(e) != null

    /** The section whose row opens the panel [e] is changed in (null: listed in Settings as usual). */
    private fun panelOf(e: Entry): String? = when {
        io.github.petebutty.viewarr.ui.mobile.Mobile.on -> null
        e.key in io.github.petebutty.viewarr.ui.guide.GuideCustomise.keys -> CUSTOMISE
        e.key in io.github.petebutty.viewarr.ui.guide.InfoBarCustomise.keys || e.key.startsWith(io.github.petebutty.viewarr.ui.guide.InfoBarCustomise.BUTTON_ROWS) -> CUSTOMISE
        e.key in io.github.petebutty.viewarr.ui.guide.ChannelListCustomise.keys -> CUSTOMISE
        io.github.petebutty.viewarr.ui.guide.MediaCustomise.owns(e.key) -> CUSTOMISE
        io.github.petebutty.viewarr.ui.guide.HomeCustomise.owns(e.key) -> CUSTOMISE
        else -> null
    }

    fun categories(id: String, all: List<Entry>): List<SettingCategory> {
        val pool = all.filterNot(::onGuide)
        val page = page(id)
        val out = page.sections.mapNotNull { sec ->
            val items = sec.refs.flatMap { ref ->
                if (ref.endsWith("/*")) {
                    val prefix = ref.removeSuffix("*")
                    pool.filter { it.key.startsWith(prefix) && it.key !in named }.map { it.item }
                } else pool.filter { it.key == ref }.map { it.item }
            }
            if (items.isEmpty()) null else SettingCategory(sec.name, sec.blurb, items)
        }.map { c ->
            // One title once per section (a repeat is left out and logged). Not per page: Playback rightly has a
            // "Language" under Audio and another under Subtitles, and a page-wide rule hid the second (2026-11-20).
            val seen = HashSet<String>()
            val keep = c.items.filter { seen.add(it.title).also { ok -> if (!ok) android.util.Log.w("SettingsMap", "\"${it.title}\" twice in ${c.name} on $id: left out") } }
            if (keep.size == c.items.size) c else SettingCategory(c.name, c.blurb, keep)
        }
        // Not placed anywhere: listed on its source's page so it's never lost.
        val more = pool.filter { e -> home[e.source] == id && e.key !in named && wild.none { e.key.startsWith(it) } }.map { it.item }
        return if (more.isEmpty()) out else out + SettingCategory("More", "Other settings.", more)
    }

    /** Every setting with its page and section, for Search settings. */
    fun index(pool: List<Entry>): List<Hit> = pages.flatMap { p ->
        categories(p.id, pool).flatMap { c -> c.items.map { Hit(p.id, p.title, c.name, it.title, it.description) } }
    } +
        // (Found by name all the same: each opens Appearance on the row that opens the guide's panel.)
        pool.mapNotNull { e -> panelOf(e)?.let { Hit(APPEARANCE, page(APPEARANCE).title, it, e.item.title, e.item.description, open = panelRow(e)) } }

    /** The Customise row that opens the panel [e] is changed in. */
    private fun panelRow(e: Entry): String = when {
        e.key in io.github.petebutty.viewarr.ui.guide.GuideCustomise.keys -> "TV guide & colours"
        e.key in io.github.petebutty.viewarr.ui.guide.ChannelListCustomise.keys -> "Channel list"
        io.github.petebutty.viewarr.ui.guide.MediaCustomise.owns(e.key) -> "Movies & shows"
        io.github.petebutty.viewarr.ui.guide.HomeCustomise.owns(e.key) -> "Home screen"
        else -> "Info bar & player controls"
    }

    /** [open]: the row to land on when it isn't the setting itself (one changed in a Customise panel: the panel's row). */
    class Hit(val page: String, val pageTitle: String, val section: String, val title: String, val description: String, val open: String? = null) {
        /** What Search settings matches names against: the name, its section, and what it used to be called. */
        val words get() = title + " " + section + " " + oldNames[title].orEmpty()
    }
}

/**
 * Every setting, from where each is built (the catalogue the map places). [sources]: just these (a page shows one or
 * two; the rest aren't built). Fixed for a screen, so the calls below stay put.
 */
@Composable
fun settingsPool(
    appearance: AppearanceViewModel = hiltViewModel(),
    playback: PlaybackSettingsViewModel = hiltViewModel(),
    remote: RemoteViewModel = hiltViewModel(),
    opts: UiOptsViewModel = hiltViewModel(),
    sources: Set<String> = setOf("Appearance", "Playback", "Navigation", "Links"),
): List<SettingsMap.Entry> {
    fun from(source: String, cats: List<SettingCategory>) = cats.flatMap { c -> c.items.map { SettingsMap.Entry(source, c.name, it) } }
        // (Viewarr launcher: no theme or wallpaper choices; its one look, LauncherLook.)
        .filterNot { io.github.petebutty.viewarr.ui.launcher.LauncherLook.hides(it.key) }
        // (Previewarr Mobile: the TV-only ones too.)
        .filterNot { io.github.petebutty.viewarr.ui.mobile.MobileSettingsFilter.hides(it.key) }
    return (if ("Appearance" in sources) from("Appearance", appearanceCategories(appearance, opts)) else emptyList()) +
        (if ("Playback" in sources) from("Playback", playbackCategories(playback, opts)) else emptyList()) +
        (if ("Navigation" in sources) from("Navigation", navigationCategories(remote, opts)) else emptyList()) +
        // (Previewarr on a TV only: Viewarr's side menu and the phone's Settings list open these screens themselves.)
        (if ("Links" in sources && io.github.petebutty.viewarr.ui.launcher.Launcher.enabled && !io.github.petebutty.viewarr.ui.mobile.Mobile.on) linkEntries() else emptyList()) +
        // (Both TV apps: Customise on the guide.)
        (if ("Links" in sources && !io.github.petebutty.viewarr.ui.mobile.Mobile.on) customiseLinks() else emptyList())
}

/**
 * Customise on the guide (both TV apps, 2026-11-30): Settings closes and the guide opens with its panel
 * (ui/guide/GuideCustomise.kt), so each change is seen as it's made. Listed first under each of Appearance's guide
 * sections. Previewarr: its Settings is a page of its own, so the guide's screens are opened and the panel asked for
 * once they're up. Viewarr: its Settings is in the side menu over those screens, which the panel closes.
 */
/** Appearance's first section: the rows that open a Customise panel, all in one place. */
private const val CUSTOMISE = "Customise"

private fun customiseLinks(): List<SettingsMap.Entry> {
    val launcher = io.github.petebutty.viewarr.ui.launcher.Launcher
    // (Previewarr's own Settings, over its home screen: the guide's screens are opened, and the panel asked for once
    // they're up. From a settings page inside those screens (Viewarr always; Previewarr never now) they're already up:
    // opening them again covered the page for good, the blank screen of 2026-11-30.)
    fun go(page: io.github.petebutty.viewarr.ui.home.Page = io.github.petebutty.viewarr.ui.home.Page.Tv, ask: () -> Unit) {
        if (launcher.enabled && launcher.home) {
            launcher.settingsOpen = false
            launcher.open(page, action = { _ -> ask() })
        } else ask()
    }
    // (Previewarr's Home screen first: the screen it opens on. 2026-12-09.)
    return (if (!launcher.enabled) emptyList() else listOf(
        // (Previewarr only: its home screen, with the panel over it. Settings is closed and the home screen is under it.)
        SettingsMap.Entry("Links", CUSTOMISE, SettingItem("Home screen", "Shows the home screen with a panel beside it: how big the tiles and each row are, the wallpaper (changing pictures from Trending and your library), and the weather over it. You see each change as you make it.",
            emptyList(), PlainChoice("OK: open"), action = {
                SettingsJump.panelOpenedFrom(CUSTOMISE, "Home screen")
                launcher.settingsOpen = false; launcher.goHome()
                io.github.petebutty.viewarr.ui.guide.HomeCustomise.open = true
            }, onSelect = {})),
    )) + listOf(
        SettingsMap.Entry("Links", CUSTOMISE, SettingItem("TV guide & colours", "Opens the TV guide with a panel beside it: the colours, the guide's layout and what each programme shows. You see each change as you make it. (Also in the guide: hold OK on a programme → Customise guide.)",
            emptyList(), PlainChoice("OK: open"), action = { SettingsJump.panelOpenedFrom(CUSTOMISE, "TV guide & colours"); go { io.github.petebutty.viewarr.ui.guide.GuideCustomise.open = true } }, onSelect = {})),
        SettingsMap.Entry("Links", CUSTOMISE, SettingItem("Info bar & player controls", "Shows the info bar over a still picture with a panel beside it (nothing is played): its style, size and width, what it shows, its buttons and the rows under it, and the film player's controls. You see each change as you make it.",
            emptyList(), PlainChoice("OK: open"), action = { SettingsJump.panelOpenedFrom(CUSTOMISE, "Info bar & player controls"); go { io.github.petebutty.viewarr.ui.guide.InfoBarCustomise.open = true } }, onSelect = {})),
        SettingsMap.Entry("Links", CUSTOMISE, SettingItem("Channel list", "Shows the channel list (Left while watching) over a still picture with a panel beside it (nothing is played): its width, how see-through it is, and what each channel shows. You see each change as you make it.",
            emptyList(), PlainChoice("OK: open"), action = { SettingsJump.panelOpenedFrom(CUSTOMISE, "Channel list"); go { io.github.petebutty.viewarr.ui.guide.ChannelListCustomise.open = true } }, onSelect = {})),
        SettingsMap.Entry("Links", CUSTOMISE, SettingItem("Movies & shows", "Opens the Movies page with a panel beside it: the browsing style, the details panel, and the posters' size and what's drawn on them. You see each change as you make it.",
            emptyList(), PlainChoice("OK: open"), action = { SettingsJump.panelOpenedFrom(CUSTOMISE, "Movies & shows"); go(io.github.petebutty.viewarr.ui.home.Page.Movies) { io.github.petebutty.viewarr.ui.guide.MediaCustomise.open = true } }, onSelect = {})),
    )
}

private data class NamedChoice(override val label: String, val id: String) : io.github.petebutty.viewarr.data.settings.RemoteChoice

/**
 * "Links": the rows that aren't a stored choice of their own page: a screen of its own (Accounts & sources, Sports,
 * plugins, Updates, About), a pop-up (Backup & sync, Home Assistant, Sign out), something done now (Refresh), and the
 * home screen's tiles. Each has its place in the map like any setting, so every menu is one page with its submenus
 * (2026-11-30). The section here is the map's section, which is where Back from the screen returns to.
 */
@Composable
private fun linkEntries(): List<SettingsMap.Entry> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val out = ArrayList<SettingsMap.Entry>()
    fun add(section: String, item: SettingItem) { out += SettingsMap.Entry("Links", section, item) }
    fun link(section: String, title: String, about: String, key: String) =
        add(section, SettingItem(title, about, emptyList(), PlainChoice("OK: open"), action = { SettingsJump.from = section to title; SettingsJump.open = key }, onSelect = {}))
    val canSignOut = io.github.petebutty.viewarr.data.profiles.Access.can(io.github.petebutty.viewarr.data.profiles.Lock.SIGNOUT)
    if (io.github.petebutty.viewarr.data.profiles.Access.can(io.github.petebutty.viewarr.data.profiles.Lock.ACCOUNTS)) link("Sign-ins", "Accounts & sources", "Add, change or remove a sign-in: your live TV (Dispatcharr or IPTV), Plex, Jellyfin, Emby, Trakt, Seerr, addons and music.", "signins")
    val watch: WatchlistViewModel = hiltViewModel()
    val accounts by watch.accounts.collectAsStateWithLifecycle()
    val lists = watch.choices(accounts).map { id ->
        NamedChoice(when (id) { "trakt" -> "Trakt"; "plex" -> "Plex"; "jellyfin" -> "Jellyfin favourites"; "emby" -> "Emby favourites"; else -> id }, id)
    }
    if (lists.isNotEmpty()) add("Watchlist", SettingItem("Watchlist", "Which watchlist Add / Remove and \"Your watchlist\" use: Trakt, Plex, Jellyfin or Emby favourites (the ones you're signed in to).",
        lists, lists.firstOrNull { it.id == watch.current(accounts) } ?: lists[0]) { c -> watch.set((c as NamedChoice).id) })
    if (canSignOut && SettingsJump.canSync) link("Backup & sync", "Backup & sync", "Keeps this TV's setup on your Dispatcharr server, so another TV (or this one after a reinstall) can restore it.", "backup")
    if (canSignOut) link("Sign out", "Sign out of everything", "Signs this TV out of all your accounts and sources. It asks first.", "signout")
    // The home screen's sizes, wallpaper and weather (changed in Customise home screen: HomeSettings.kt).
    out += homeLookEntries()
    add("Home screen", SettingItem("Add an app", "Android apps (YouTube, SmartTube…) as tiles on the home screen, beside Live TV and the services. OK shows the home screen with every app on the box to pick from. (Also: hold OK on any tile → Add an app.)",
        emptyList(), PlainChoice("OK: choose"), action = {
            io.github.petebutty.viewarr.ui.launcher.Launcher.settingsOpen = false; io.github.petebutty.viewarr.ui.launcher.Launcher.goHome(); io.github.petebutty.viewarr.ui.launcher.AppTiles.picking = true
        }, onSelect = {}))
    add("Home screen", SettingItem("Android settings", "The box's own settings: Wi-Fi and network, display and sound, apps, remotes and accessories. (Also Quick settings: the sliders button at the top right of the home screen.)",
        emptyList(), PlainChoice("OK: open"), action = { io.github.petebutty.viewarr.ui.launcher.Launcher.openAndroidSettings(context) }, onSelect = {}))
    // Previewarr as the box's home app (the one the remote's Home button goes to).
    // (As Projectivy does it: an accessibility service that catches the Home button, HomeButtonService. Works on Google TV too.)
    val homeOn = io.github.petebutty.viewarr.ui.launcher.HomeButtonService.on(context)
    add("Home screen", SettingItem("Use as launcher", "Makes Previewarr your launcher: the remote's Home button opens Previewarr's home screen instead of the box's own, and Previewarr opens when the box starts or whenever its own launcher would show. OK opens Android's Accessibility settings: " +
        "pick \"Previewarr launcher\" there and switch it on (it only listens for the Home button; nothing on screen is read). Switch it off there to use Previewarr as an ordinary app again.",
        emptyList(), PlainChoice(if (homeOn) "On" else "OK: switch on"),
        action = { io.github.petebutty.viewarr.ui.launcher.Launcher.openAccessibility(context) }, onSelect = {}))
    // The screensaver (Screensaver.kt): Previewarr's own after an idle time, and as the box's.
    run {
        val S = io.github.petebutty.viewarr.ui.launcher.Screensaver
        val choices = S.MINUTES.map { PlainChoice(if (it == 0) "Off" else "After $it minutes") }
        val now = S.minutes(context)
        add("Home screen", SettingItem("Screensaver", "The home screen's wallpaper pictures full screen, one after another, with the clock and the weather: after this long with no button pressed on the home screen and nothing playing. Any button ends it.",
            choices, choices[S.MINUTES.indexOf(now).coerceAtLeast(0)], onSelect = { c -> S.setMinutes(context, S.MINUTES[choices.indexOf(c).coerceAtLeast(0)]) }))
        add("Home screen", SettingItem("Box screensaver", "Previewarr as the box's own screensaver too, for when other apps are left: OK opens Android's screensaver settings; pick Previewarr there. (Some Google TV boxes hide that setting.)",
            emptyList(), PlainChoice("OK: open"), action = {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_DREAM_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { android.widget.Toast.makeText(context, "This box doesn't have screensaver settings", android.widget.Toast.LENGTH_SHORT).show() }
            }, onSelect = {}))
    }
    // The safety lock (SafetyLock.kt): a PIN for Settings, the Customise panels and changing the home screen.
    run {
        val L = io.github.petebutty.viewarr.ui.launcher.SafetyLock
        androidx.compose.runtime.LaunchedEffect(Unit) { L.read(context) }
        var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val onOff = listOf(PlainChoice("On"), PlainChoice("Off"))
        add("Home screen", SettingItem("Safety lock", "A 4-digit PIN asked for before Settings, the Customise panels or changing the home screen (moving or hiding tiles and rows, folders, adding apps), so children can't change things by accident. Watching is never locked. Once given, it stays open 10 minutes.",
            onOff, if (L.isSet) onOff[0] else onOff[1], onSelect = { c -> if (c.label == "On") asking = true else L.set(context, null) }))
        if (asking) io.github.petebutty.viewarr.ui.launcher.PinDialog("Set the PIN", "Choose 4 digits. Keep them somewhere safe: forgetting them means clearing Previewarr's data.", onCancel = { asking = false }) { pin ->
            L.set(context, pin); asking = false
            android.widget.Toast.makeText(context, "Safety lock on", android.widget.Toast.LENGTH_SHORT).show(); true
        }
    }
    // The home screen's tiles, each on or off (the same as Hide / Show on the tile itself).
    var hidden by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(io.github.petebutty.viewarr.ui.launcher.HomeTiles.hidden(context)) }
    io.github.petebutty.viewarr.ui.launcher.HomeTiles.known(context).forEach { (icon, label) ->
        add("Home screen", onOffItem(label, "The $label tile on the home screen.", icon !in hidden) { on -> hidden = io.github.petebutty.viewarr.ui.launcher.HomeTiles.setHidden(context, icon, !on) })
    }
    val guide: io.github.petebutty.viewarr.ui.guide.GuideViewModel = hiltViewModel()
    add("TV guide", SettingItem("Refresh channels & guide", "Loads the channel list and TV guide again now.", emptyList(), PlainChoice("OK: refresh"), action = { guide.refresh() }, onSelect = {}))
    link("Sport", "Teams and leagues", "Follow your teams and leagues: their games, and the channel showing each.", "sports")
    if (SettingsJump.admin) link("Server", "Dispatcharr plugins", "The plugins on your Dispatcharr server: switch them on or off and change their settings (admins only).", "plugins")
    link("Updates", "Updates", "Check for a new version and install it, check automatically, and test versions.", "updates")
    // (Previewarr on a TV only: what the plugins add, the YouTube page so far, is drawn there.)
    if (io.github.petebutty.viewarr.BuildConfig.LAUNCHER && !io.github.petebutty.viewarr.BuildConfig.MOBILE) {
        link("Plugins", "Install plugins", "Install, update or remove a plugin: Viewarr Tube for YouTube inside Previewarr, mpv as a second player, and Viewarr Radio for internet radio.", "boxplugins")
        if (io.github.petebutty.viewarr.data.youtube.YouTubeEngine.here) {
            link("Plugins", "Viewarr Tube", "Its settings: the resolution YouTube videos start in, and skipping sponsors and the other parts the SponsorBlock community marked.", SettingsMap.TUBE)
        }
    }
    add("Home Assistant", SettingItem("Home Assistant", "Its address and access token, a test, and the two switches: tell it what's playing, and show its pop-ups.", emptyList(), PlainChoice("OK: open"),
        action = { HaSettings.open = true }, onSelect = {}))
    link("About", "About", "Version and changelog, the tour, this TV, what's stored (and clearing it), and your live TV sources.", "about")
    return out
}

/** A page of Settings as the map lays it out ([startSection] / [startItem]: open there, that setting highlighted). */
@Composable
fun MappedSettingsScreen(pageId: String, onBack: () -> Unit, startSection: String? = null, startItem: String? = null) {
    val appearance: AppearanceViewModel = hiltViewModel()
    val playback: PlaybackSettingsViewModel = hiltViewModel()
    val opts: UiOptsViewModel = hiltViewModel()
    val news: NewsViewModel = hiltViewModel()
    // Only the sources this page lists from (Playback's page doesn't build Appearance's or Navigation's settings).
    val pool = settingsPool(appearance = appearance, playback = playback, opts = opts, sources = remember(pageId) { SettingsMap.sources(pageId) })
    val page = SettingsMap.page(pageId)
    val reset: (() -> Unit)? = when (pageId) {
        SettingsMap.APPEARANCE -> ({ appearanceReset(appearance, opts, playback, news.feeds.all().map { it.id }) })
        SettingsMap.PLAYBACK -> ({ playbackReset(playback, opts, appearance) })
        SettingsMap.ADVANCED -> ({ advancedReset(playback, opts) })
        else -> null
    }
    SettingsPage(title = page.title, allCategories = SettingsMap.categories(pageId, pool), onBack = onBack, onReset = reset,
        startSection = startSection, startItem = startItem)
}

/** Settings → Advanced → Reset to defaults: just the settings on that page. */
fun advancedReset(vm: PlaybackSettingsViewModel, opts: UiOptsViewModel) {
    val k = io.github.petebutty.viewarr.data.settings.PlaybackStore.Companion
    val u = io.github.petebutty.viewarr.ui.theme.UiOpts
    vm.resetKeys(listOf(k.ENGINE, k.VIDEO_VIEW, k.MPV_DECODING, k.PICTURE_SIZE, k.DEINTERLACE, k.PASSTHROUGH, k.DOWNMIX, k.AUDIO_DELAY, k.MAX_RES, k.PLEX_QUALITY, k.BUFFER))
    opts.reset(listOf(u.AFR_SOUND_DELAY, u.PICTURE_SIZE, u.LIST_SCROLL, u.GUIDE_ROWS, u.INFOBAR_SIZE, u.INFOBAR_WIDTH, u.INFOBAR_CORNERS, u.CARD_SIZE,
        u.CONTROLS_SIZE, u.HERO_STYLE, u.ROW_POSTERS, u.LIBRARY_POSTERS, u.GUIDE_DAYS, u.GUIDE_REFRESH, u.EVENT_ONLY_LISTED))
}
