package io.github.petebutty.viewarr.ui.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.profiles.Access
import io.github.petebutty.viewarr.data.profiles.Lock
import io.github.petebutty.viewarr.data.repository.SyncState
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.guide.GuideViewModel
import io.github.petebutty.viewarr.ui.settings.AboutSettingsScreen
import io.github.petebutty.viewarr.ui.settings.MappedSettingsScreen
import io.github.petebutty.viewarr.ui.settings.OtherSettingsPage
import io.github.petebutty.viewarr.ui.settings.PluginsSettingsScreen
import io.github.petebutty.viewarr.ui.settings.RemoteSettingsScreen
import io.github.petebutty.viewarr.ui.settings.SettingsJump
import io.github.petebutty.viewarr.ui.settings.SettingsMap
import io.github.petebutty.viewarr.ui.settings.SettingsSearchScreen
import io.github.petebutty.viewarr.ui.settings.SportsSettingsScreen
import io.github.petebutty.viewarr.ui.setup.SetupMode
import io.github.petebutty.viewarr.ui.setup.SetupWizard
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.appBackground
import kotlinx.coroutines.android.awaitFrame

/** How much of the corner picture shows through Settings (the rest is the settings page over it). */
private const val PICTURE_SHOWS = 0.5f

/** One entry on the Settings page: [key] names the page it opens (LauncherSettings' [open]). */
private class SettingsEntry(val key: String, val title: String, val about: String)

/**
 * The launcher build's Settings (the gear on the home screen): one full page of its own, not Viewarr's side menu.
 * The menus on the left, what the highlighted one covers on the right; OK opens its page (submenus down its left,
 * laid out by SettingsMap), Back from it comes back here on it, Back here goes home.
 */
@Composable
internal fun LauncherSettings(session: Session?, onSignOut: () -> Unit) {
    // A film in the mini player: over to the top right while Settings is open, clear of the list, and see-through
    // there (2026-11-25: it covered Settings; "I want it to be transparent so I can see the settings underneath").
    // Android's standard video picture is its own layer under the app and can't be made see-through itself, so the
    // layers swap: the film plays under Settings, and Settings is see-through over the picture's rectangle only. It
    // looks the same as a half see-through picture over Settings, with either video view.
    val vod = io.github.petebutty.viewarr.ui.media.VodHost
    val filmUp = vod.active && vod.mini
    // (Or a live channel carrying on from the home screen: shown here too, drawn under Settings. 2026-11-25: it went.)
    val playback: io.github.petebutty.viewarr.playback.PlaybackViewModel = hiltViewModel()
    val liveCh by playback.channel.collectAsStateWithLifecycle()
    val liveUp = liveCh != null && !vod.active
    val miniUp = filmUp || liveUp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val view = androidx.compose.ui.platform.LocalView.current
    val slide = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(miniUp) { slide.animateTo(if (miniUp) 1f else 0f, androidx.compose.animation.core.tween(350)) }
    val cp = io.github.petebutty.viewarr.ui.theme.CornerPicture
    // (No film's artwork behind Settings: it showed whatever title was last highlighted, and through the picture in
    // the corner. Home puts its own back when it comes up again. 2026-11-28.)
    LaunchedEffect(Unit) { io.github.petebutty.viewarr.ui.theme.Wallpaper.title = null }
    fun pushNow(): Int = with(density) { ((view.width - (cp.size().first + cp.inset.first * 2).toPx()) * slide.value).toInt() }
    androidx.compose.runtime.DisposableEffect(filmUp) {
        val before = cp.pushPx
        if (filmUp) { cp.pushPx = { pushNow() }; vod.behind = true }
        onDispose { if (filmUp) { cp.pushPx = before; vod.behind = false } }
    }
    // Hold Back: stops the film or channel in the corner, as on the home screen; Settings stays open (a tap is Back
    // as usual). (2026-11-25: holding only closed Settings on the release.)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val backHold = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    var backHeld by remember { mutableStateOf(false) }
    val holdBack = Modifier.onPreviewKeyEvent { e ->
        if (e.key != androidx.compose.ui.input.key.Key.Back) return@onPreviewKeyEvent false
        val down = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
        when {
            // (A fresh press is a new press: a hold's lost release mustn't swallow it.)
            backHeld && down && e.nativeKeyEvent.repeatCount == 0 -> { backHeld = false; false }
            backHeld -> { if (!down) backHeld = false; true }
            !miniUp -> false
            down && e.nativeKeyEvent.repeatCount == 0 -> {
                backHold[0]?.cancel()
                backHold[0] = scope.launch {
                    kotlinx.coroutines.delay(500); backHeld = true
                    if (vod.active) vod.close() else playback.stop()
                }
                false
            }
            down -> backHeld
            else -> { backHold[0]?.cancel(); false }
        }
    }
    if (liveUp) LiveCorner(playback, Modifier.offset { androidx.compose.ui.unit.IntOffset(cp.inset.first.roundToPx() + pushNow(), cp.inset.second.roundToPx()) })
    // (Music or a radio station in the small bar: hold Back as on the home screen, MusicKeys.)
    Box(Modifier.fillMaxSize().then(io.github.petebutty.viewarr.ui.music.MusicKeys.onKeys).then(holdBack).then(if (!miniUp) Modifier else Modifier
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // Settings is cut away over the picture, so the film or channel shows clearly (at 60% the page's background
            // was drawn over it, and looked like a ghost on the video. 2026-11-28).
            val (w, h) = cp.size()
            // (2026-11-30: half see-through again, not cut away altogether. Cut away, the picture hid the settings rows
            // under it, the first rows of every page: "live TV covers the settings, we managed to make the mini player
            // transparent before". Half and half: the rows can be read through the picture, and the picture still seen.)
            drawRect(Color.Black.copy(alpha = slide.value * PICTURE_SHOWS),
                topLeft = androidx.compose.ui.geometry.Offset(cp.inset.first.toPx() + pushNow(), cp.inset.second.toPx()),
                size = androidx.compose.ui.geometry.Size(w.toPx(), h.toPx()),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstOut)
        })) {
        LauncherSettingsBody(session, onSignOut, miniUp)
    }
}

@Composable
private fun LauncherSettingsBody(session: Session?, onSignOut: () -> Unit, miniUp: Boolean) {
    // ([miniUp]: a film or a live channel in the corner, over at the top right: what's beside the list starts under it.)
    // (Back from a Customise panel opened from its row here: Settings opens on that page and row again.)
    val resume = remember { SettingsJump.resume.also { SettingsJump.resume = null } }
    var open by remember { mutableStateOf<String?>(resume?.first) }
    var start by remember { mutableStateOf<Pair<String, String>?>(resume?.second) }
    // (Opening Settings again: on the page used last, not the top. 2026-12-08.)
    var returnTo by remember { mutableStateOf<String?>(resume?.first ?: io.github.petebutty.viewarr.ui.settings.SettingsPlace.menu) }
    // A row on a menu's page that opened a screen of its own (Sports from Live TV, About from System…): the page it
    // is on and the row, which Back from that screen returns to.
    var cameFrom by remember { mutableStateOf<Pair<String, Pair<String, String>?>?>(null) }
    var askSignOut by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun req(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun close() {
        val back = cameFrom
        cameFrom = null
        if (back != null && back.first != open) { start = back.second; open = back.first }
        else { returnTo = open; open = null; start = null }
    }
    val canAccounts = Access.can(Lock.ACCOUNTS)
    val canSettings = Access.can(Lock.SETTINGS)
    val canSignOut = Access.can(Lock.SIGNOUT)
    val onServer = session != null && !session.isDirect
    val admin = onServer && io.github.petebutty.viewarr.ui.profiles.isAdmin()
    androidx.compose.runtime.SideEffect { SettingsJump.canSync = onServer; SettingsJump.admin = admin }
    // The rows that open a screen or a pop-up (SettingsMap's links).
    val jump = SettingsJump.open
    LaunchedEffect(jump) {
        when (jump) {
            null -> return@LaunchedEffect
            "signout" -> askSignOut = true
            "backup" -> showBackup = true
            else -> { cameFrom = open?.let { it to SettingsJump.from }; start = null; open = jump }
        }
        SettingsJump.open = null
    }
    if (askSignOut) OptionsPopup(
        title = "Sign out of everything?",
        description = "This TV is signed out of all your accounts and sources.",
        options = listOf(PopupOption("Sign out") { Launcher.settingsOpen = false; onSignOut() }),
        onClose = { askSignOut = false },
    )
    if (showBackup) io.github.petebutty.viewarr.ui.sync.BackupSyncPopup { showBackup = false }
    io.github.petebutty.viewarr.ui.settings.HomeAssistantPopupHost()

    val page = open
    if (page != null) {
        SettingsSubPage(page, start, ::close, onOpen = { key, s -> cameFrom = null; start = s; open = key })
        return
    }
    BackHandler(enabled = !askSignOut && !showBackup) { Launcher.settingsOpen = false }
    val vm: GuideViewModel = hiltViewModel()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val entries = settingsMenus(canAccounts || canSignOut, canSettings)
    var about by remember { mutableStateOf("") }
    // On the entry you came back from; else the first.
    LaunchedEffect(Unit) {
        awaitFrame(); awaitFrame()
        val key = returnTo?.takeIf { k -> entries.any { it.key == k } } ?: entries.firstOrNull()?.key
        key?.let { runCatching { req(it).requestFocus() } }
    }

    Row(Modifier.fillMaxSize().appBackground(titleArt = true).padding(start = 56.dp, top = 40.dp, end = 56.dp)) {
        Column(Modifier.width(360.dp).fillMaxHeight()) {
            Text("Settings", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            Text(session?.let { "Signed in as ${it.username}  ·  ${it.serverUrl}" } ?: "Live TV not set up", fontSize = 13.sp,
                color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            when (val s = sync) { is SyncState.Running -> s.message; is SyncState.Failed -> s.message; SyncState.Idle -> null }?.let {
                Text(it, fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.offset(x = (-10).dp, y = (-10).dp).verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                entries.forEach { e ->
                    MenuItem(text = e.title, selected = false, onClick = { returnTo = e.key; open = e.key; io.github.petebutty.viewarr.ui.settings.SettingsPlace.menu = e.key },
                        modifier = Modifier.focusRequester(req(e.key)).onFocusChanged { if (it.isFocused) about = e.about })
                }
            }
        }
        // What the highlighted menu covers, large, beside the list.
        // (Under the mini player, over at the top right, while a film plays.)
        Box(Modifier.padding(start = 56.dp, top = if (miniUp) 210.dp else 120.dp).width(420.dp)) {
            Text(about, fontSize = 18.sp, lineHeight = 26.sp, color = AppColors.TextPrimary.copy(alpha = 0.9f))
        }
    }
}

/**
 * The Settings page's menus (2026-11-30: seven, each one page with its submenus down the left; it was eighteen
 * entries in six groups). What each covers is said beside the list, so anything can be found from here.
 */
private fun settingsMenus(accounts: Boolean, canSettings: Boolean): List<SettingsEntry> = listOfNotNull(
    if (canSettings) SettingsEntry("search", "Search settings", "Find any setting by name: type a word (frame rate, subtitles, buttons…) and OK opens it. Old names are found too.") else null,
    if (accounts) SettingsEntry(SettingsMap.ACCOUNTS, "Accounts & sources", "Your sign-ins: live TV (Dispatcharr or IPTV), Plex, Jellyfin, Emby, Trakt, addons and music.\n\nYour watchlist, Backup & sync, and signing out.") else null,
    if (canSettings) SettingsEntry(SettingsMap.APPEARANCE, "Appearance", "Everything about how things look, in one place.\n\nText and dates, the home screen's tiles, the TV guide and its colours, the channel list, the info bar and its buttons, the player's controls, and music.") else null,
    if (canSettings) SettingsEntry(SettingsMap.LIVE, "Live TV", "How live TV behaves.\n\nUp / Down and changing channel, pausing and rewinding, the TV guide (time offset, sources, refresh), channel groups, sport and Live now, your server's reports and plugins.") else null,
    if (canSettings) SettingsEntry(SettingsMap.PLAYBACK, "Playback", "How films and shows play.\n\nPicture and sound, subtitles, where Play looks and which stream it picks, episodes, trailers and your watch history.") else null,
    if (canSettings) SettingsEntry("remote", "Remote", "Every button on your remote, and what it does in the guide, on live TV, in films and shows.\n\nSkip length, the search button and extra buttons.") else null,
    if (canSettings) SettingsEntry(SettingsMap.NAVIGATION, "Navigation & notifications", "Button hints, moving round poster rows, and everything that pops up by itself (new episodes, live games, reminders…).") else null,
    if (canSettings) SettingsEntry(SettingsMap.SYSTEM, "System", "This TV and the app itself.\n\nWhat it opens on, updates, Home Assistant, troubleshooting, settings codes, and About.")
    else SettingsEntry("about", "About", "Version, this TV, what's stored (and clearing it), and your live TV sources."),
)

/** The page an entry opens, full screen; [close]: Back from it. Search settings opens the others ([onOpen]). */
@Composable
private fun SettingsSubPage(key: String, start: Pair<String, String>?, close: () -> Unit, onOpen: (String, Pair<String, String>?) -> Unit) {
    when (key) {
        "search" -> SettingsSearchScreen(
            onBack = close,
            onOpen = { page, sec, title -> onOpen(page, sec to title) },
            others = listOf(
                OtherSettingsPage("Remote", "buttons remote presets classic skip length size search button colour extra spare learn back hold") { onOpen("remote", null) },
            ),
        )
        "signins" -> SetupWizard(mode = SetupMode.Manage, onClose = close)
        "remote" -> RemoteSettingsScreen(onBack = close)
        "sports" -> SportsSettingsScreen(onBack = close)
        "plugins" -> PluginsSettingsScreen(onBack = close)
        "updates" -> io.github.petebutty.viewarr.ui.settings.UpdatesSettingsScreen(onBack = close)
        "boxplugins" -> io.github.petebutty.viewarr.ui.settings.BoxPluginsScreen(onBack = close)
        "about" -> AboutSettingsScreen(onBack = close)
        else -> MappedSettingsScreen(key, onBack = close, startSection = start?.first, startItem = start?.second)
    }
}
