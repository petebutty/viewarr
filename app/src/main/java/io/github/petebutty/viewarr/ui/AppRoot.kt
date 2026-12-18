@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.petebutty.viewarr.ui

import io.github.petebutty.viewarr.ui.common.remoteGestures
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.petebutty.viewarr.ui.common.followingSetting
import kotlinx.coroutines.flow.first
import io.github.petebutty.viewarr.ui.theme.appBackground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.ui.common.pictureInset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.petebutty.viewarr.data.accounts.AccountStore
import io.github.petebutty.viewarr.data.repository.AuthRepository
import io.github.petebutty.viewarr.data.repository.GuideRepository
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.data.session.SessionStore
import io.github.petebutty.viewarr.ui.home.HomeScreen
import io.github.petebutty.viewarr.ui.setup.SetupWizard
import io.github.petebutty.viewarr.ui.theme.AppColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.petebutty.viewarr.data.net.Reach
import io.github.petebutty.viewarr.data.net.SmallerImages
import io.github.petebutty.viewarr.data.profiles.AccessLoader
import io.github.petebutty.viewarr.data.profiles.House
import io.github.petebutty.viewarr.data.settings.LocalPlayback
import io.github.petebutty.viewarr.data.settings.LocalRemote
import io.github.petebutty.viewarr.data.settings.PlaybackSettings
import io.github.petebutty.viewarr.data.settings.PlaybackStore
import io.github.petebutty.viewarr.data.settings.RemoteSettings
import io.github.petebutty.viewarr.data.settings.RemoteStore
import io.github.petebutty.viewarr.data.sync.SettingsSync
import io.github.petebutty.viewarr.playback.AvSync
import io.github.petebutty.viewarr.ui.common.ButtonHint
import io.github.petebutty.viewarr.ui.common.RemoteKeys
import io.github.petebutty.viewarr.ui.common.ViewarrSplash
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.media.VodHostLayer
import io.github.petebutty.viewarr.ui.music.MusicLayer
import io.github.petebutty.viewarr.ui.music.UserActivity
import io.github.petebutty.viewarr.ui.onboarding.InvitedSetup
import io.github.petebutty.viewarr.ui.onboarding.RoleScreen
import io.github.petebutty.viewarr.ui.onboarding.Tour
import io.github.petebutty.viewarr.ui.onboarding.TourScreen
import io.github.petebutty.viewarr.ui.profiles.ProfileHost
import io.github.petebutty.viewarr.ui.profiles.ProfileUi
import io.github.petebutty.viewarr.ui.settings.InfoRowsEditor
import io.github.petebutty.viewarr.ui.settings.InfoRowsScreen
import io.github.petebutty.viewarr.ui.settings.ReportScreen
import io.github.petebutty.viewarr.ui.settings.ReportUi
import io.github.petebutty.viewarr.ui.sync.SyncOfferHost
import io.github.petebutty.viewarr.ui.theme.Dates
import io.github.petebutty.viewarr.ui.theme.UiOpts
import io.github.petebutty.viewarr.ui.theme.WallpaperLoader
import io.github.petebutty.viewarr.ui.update.ChangelogHost
import io.github.petebutty.viewarr.ui.update.UpdateHost
import io.github.petebutty.viewarr.ui.update.WhatsNewHost
import io.github.petebutty.viewarr.data.sync.WatchSync

sealed interface StartState {
    data object Loading : StartState
    data object NeedsSetup : StartState
    /** session is null when Live TV was skipped in setup. */
    data class Ready(val session: Session?) : StartState
}

@HiltViewModel
class AppViewModel @Inject constructor(
    sessions: SessionStore,
    private val accounts: AccountStore,
    private val auth: AuthRepository,
    private val guide: GuideRepository,
    remoteStore: RemoteStore,
    playbackStore: PlaybackStore,
    private val settingsSync: SettingsSync,
    private val watchSync: WatchSync,
    private val serverSports: io.github.petebutty.viewarr.data.sync.ServerSports,
    private val gameWatch: io.github.petebutty.viewarr.data.sports.GameWatch,
    /** Wanted game recordings made by this TV while the Viewarr plugin isn't running (data/sports/TvGameRecorder). */
    private val tvGameRecorder: io.github.petebutty.viewarr.data.sports.TvGameRecorder,
    private val sportsRepo: io.github.petebutty.viewarr.data.sports.SportsRepository,
    accessLoader: AccessLoader,
    house: House,
    houseSync: io.github.petebutty.viewarr.data.report.HouseSync,
    private val followedShows: io.github.petebutty.viewarr.data.media.FollowedShows,
    private val seerrWatch: io.github.petebutty.viewarr.data.media.SeerrWatch,
) : ViewModel() {
    /** Setup was shown in this run of the app (so the tour follows it). */
    var sawSetup by androidx.compose.runtime.mutableStateOf(false)

    init {
        settingsSync.start()
        // Live now and the games' channels, worked out on Dispatcharr by the Viewarr plugin (when it's installed): a
        // small read, wanted for the guide's Live now, so straight away.
        serverSports.start()
        // The rest one after another once the first screen has settled (they all started together, 2026-11-18).
        viewModelScope.launch {
            io.github.petebutty.viewarr.ui.common.AppStart.after(8_000)
            // IPTV / addon watch progress shared between boxes through Dispatcharr (WatchSync).
            watchSync.start()
            io.github.petebutty.viewarr.ui.common.AppStart.after(14_000)
            // Live score alerts for what this user follows (from the plugin, else checked by this TV), as a banner.
            serverSports.startAlerts(sportsRepo.follows)
            io.github.petebutty.viewarr.ui.common.AppStart.after(20_000)
            // "Record all of a team's games" and pending game recordings shared with Dispatcharr (the plugin records them).
            gameWatch.startSharing()
            // Without the plugin, this TV records them itself while Viewarr is running (every 15 minutes, and after a guide update).
            tvGameRecorder.start()
            io.github.petebutty.viewarr.ui.common.AppStart.after(30_000)
            // New episodes of the shows you follow (Settings → Notifications → New episodes), every 3 hours.
            followedShows.start(viewModelScope)
            // Seerr's requests (Settings → Notifications → Requests): ready to watch, downloading, waiting for approval.
            seerrWatch.start(viewModelScope)
        }
        // What the signed-in person may do (an admin's locks on their Dispatcharr user).
        accessLoader.start(viewModelScope)
        // The house's outside addresses from the Viewarr plugin on Dispatcharr (when it's installed).
        if (ProfileUi.ENABLED) house.start(viewModelScope)
        // The plugin's house data from everyone's reports (guide offsets, changes with Undo, guides to pick), and this
        // TV's own reports sent again if a push failed (data/report).
        houseSync.start(viewModelScope)
        // Away addresses from the setup (empty: everything stays on its home address).
        viewModelScope.launch { accounts.accounts.collect { Reach.setPairs(it.away) } }
    }
    val playback = playbackStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackSettings())
    val remote = remoteStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, RemoteSettings())
    // (Previewarr: the chosen search button, where its launcher service can read it. RemoteStore.mirrorSearchKey.)
    init { if (io.github.petebutty.viewarr.BuildConfig.LAUNCHER) viewModelScope.launch { remote.collect { remoteStore.mirrorSearchKey(it) } } }

    // Installs from before optional setup steps existed have no flag: a saved session means they're set up.
    val state = combine(sessions.session, accounts.setupComplete) { session, done ->
        when {
            done == false -> StartState.NeedsSetup
            done == null && session == null -> StartState.NeedsSetup
            else -> StartState.Ready(session)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, StartState.Loading)

    /** Signs out of everything and returns to setup. */
    fun signOut() {
        viewModelScope.launch {
            guide.clear()
            accounts.clear()
            auth.signOutEverywhere()
            accounts.setSetupComplete(false)
            // Signing in again offers the saved copy rather than overwriting it with an empty setup.
            settingsSync.reset()
        }
    }
}

@Composable
fun AppRoot(vm: AppViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val remote by vm.remote.collectAsStateWithLifecycle()
    val playbackSettings by vm.playback.collectAsStateWithLifecycle()
    // Audio sync starts from Settings → Playback → Lip sync (the info bars' button changes it from there).
    androidx.compose.runtime.LaunchedEffect(playbackSettings.audioDelay) { AvSync.set(playbackSettings.audioDelay.ms) }
    // The one clock that turns the highlight's glow ring on every card (GlowHighlight).
    io.github.petebutty.viewarr.ui.common.GlowClockHost()
    // The splash: the logo's animation and a moment's hold, then it fades (StartupGate no longer holds it, 2026-12-03).
    var splashDone by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (splashDone) return@LaunchedEffect
        // (The logo's animation and a moment to see it: 2026-12-03, about 1.8 s in Previewarr (was 2.9) and 1.55 s in
        // Viewarr (was 3.8); a loading bar shows under it after that if the home screen isn't ready yet.)
        kotlinx.coroutines.delay(io.github.petebutty.viewarr.ui.common.SplashTiming.END_MS + 250)
        // (It no longer waits for the start page to have its data, 2026-12-03: "the splash screen cannot just sit and
        // wait". The page says what it's still loading itself (the guide: channels, then programmes), and the guide is
        // kept fresh in the background while the app is closed (GuideRefreshJob), so mostly it's there at once.)
        splashDone = true
    }
    val splashShown = !splashDone || state == StartState.Loading
    // The home screen is drawn once the logo's animation is done (its loading starts at once, StartupWarmUp): drawn
    // underneath from the first moment, building it took the main thread from the animation, which stuttered.
    // (Phones and tablets as before.)
    var homeDrawn by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(splashDone || io.github.petebutty.viewarr.BuildConfig.MOBILE) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (homeDrawn) return@LaunchedEffect
        kotlinx.coroutines.delay(io.github.petebutty.viewarr.ui.common.SplashTiming.END_MS)
        homeDrawn = true
    }
    val splashAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (splashShown) 1f else 0f, androidx.compose.animation.core.tween(300), label = "splash",
    )
    // Settings → Appearance → Text size: the words only (the layout is fixed at 90%, below).
    val systemDensity = androidx.compose.ui.platform.LocalDensity.current
    // Always laid out for the standard TV screen (960 × 540 units), whatever density the box's firmware picks: the
    // Shield is 960 wide already, but some boxes (Ugoos: 4K at 480 dpi = 1280 wide) would shrink the mini player
    // and stretch the guide. (Text scales with it; the system's font size setting still applies on top.)
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val baseDensity = androidx.compose.runtime.remember(config.screenWidthDp, config.screenHeightDp, systemDensity) {
        val wPx = config.screenWidthDp * systemDensity.density; val hPx = config.screenHeightDp * systemDensity.density
        val tv = minOf(wPx / 960f, hPx / 540f)
        // (The box's own font size setting still counts, within limits: beyond them pages can't hold their text.)
        val font = systemDensity.fontScale.coerceIn(0.85f, 1.15f)
        if (wPx >= 1200f && tv > 0f) androidx.compose.ui.unit.Density(tv, font) else androidx.compose.ui.unit.Density(systemDensity.density, font)
    }
    // How the app is scaled: ui/common/PictureScale.kt. The canvas is 960 x 540 at 90% (1067 x 600 units: the size every
    // page was tuned at), and Settings → Appearance → Picture size shrinks the finished picture inside the screen.
    val picture = AppColors.palette.pictureSize
    val layoutDensity = baseDensity.density * 0.9f * picture
    val screenPx = androidx.compose.ui.unit.IntSize(
        (config.screenWidthDp * systemDensity.density).toInt(), (config.screenHeightDp * systemDensity.density).toInt())
    val pictureInset = androidx.compose.runtime.remember(screenPx, picture) {
        val ix = (screenPx.width * (1f - picture) / 2f).toInt(); val iy = (screenPx.height * (1f - picture) / 2f).toInt()
        io.github.petebutty.viewarr.ui.common.PictureInset(ix, iy, androidx.compose.ui.unit.IntSize(screenPx.width - 2 * ix, screenPx.height - 2 * iy))
    }
    val canvas = androidx.compose.ui.unit.DpSize((pictureInset.canvas.width / layoutDensity).dp, (pictureInset.canvas.height / layoutDensity).dp)
    val scale = AppColors.palette.textScale
    // Buttons taught in Settings → Remote: read wherever a press is turned into an action.
    androidx.compose.runtime.SideEffect { RemoteKeys.setTaught(remote.buttons) }
    // Weak boxes get smaller pictures (Low-memory mode counts, as well as what Android says about the box).
    val lowMem = AppColors.palette.lowMemory
    val lowRam = androidx.compose.runtime.remember { (appCtx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true }
    androidx.compose.runtime.SideEffect { SmallerImages.weak = lowMem || lowRam }
    // Every list follows the highlight per Settings → Appearance → List scrolling (instant: no trail going fast).
    val baseScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val appScroll = androidx.compose.runtime.remember(baseScroll) { baseScroll.followingSetting() }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides appScroll,
        LocalRemote provides remote,
        LocalPlayback provides playbackSettings,
        // The canvas (the same units on every box and at every Picture size), with Text size moving only the words.
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(layoutDensity, baseDensity.fontScale * scale / 0.9f),
        io.github.petebutty.viewarr.ui.common.LocalCanvas provides canvas,
        io.github.petebutty.viewarr.ui.common.LocalPictureInset provides pictureInset,
        // Settings → Appearance → Font.
        androidx.tv.material3.LocalTextStyle provides androidx.tv.material3.LocalTextStyle.current.copy(fontFamily = appFont()),
        androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontFamily = appFont()),
    ) {
    // No screen reader running (the usual case): the whole app is one plain accessibility element. An accessibility
    // service of another kind (Projectivy's, for its remote buttons and Home) makes Android re-describe every element
    // on screen after each change, and that was the biggest single cost on the main thread while browsing (~1.3 s of
    // 15 s; 2026-11-19). With TalkBack (touch exploration) on, everything is described as normal.
    val screenReader = rememberScreenReader()
    Box(
        Modifier
            .fillMaxSize()
            .then(if (screenReader) Modifier else Modifier.clearAndSetSemantics { contentDescription = "Viewarr" })
            .appBackground(titleArt = io.github.petebutty.viewarr.ui.theme.Wallpaper.titleBehind)
            // Presses during the splash are swallowed rather than lost on a half-loaded page.
            // (Every press also counts as being there: the music screensaver waits for a quiet spell.)
            .onPreviewKeyEvent { UserActivity.touch(); splashShown }
            // By finger, anywhere nothing else took the swipe: the arrows (the highlight moves the way the finger does).
            // (Previewarr Mobile: every touch brings back its bar of pages over a TV page, ui/mobile.)
            .then(with(io.github.petebutty.viewarr.ui.mobile.MobileBarWatch) { Modifier.watch() })
            // (Previewarr Mobile: a swipe in from the left edge is Back, on every page and over the players.)
            .then(with(io.github.petebutty.viewarr.ui.mobile.EdgeBack) { Modifier.edgeBack() })
            // (Not over the phone and tablet screens: there a finger just scrolls and taps.)
            .then(if (io.github.petebutty.viewarr.ui.mobile.Mobile.on && io.github.petebutty.viewarr.ui.launcher.Launcher.home &&
                !io.github.petebutty.viewarr.ui.launcher.Launcher.settingsOpen && !io.github.petebutty.viewarr.ui.launcher.LauncherLibrary.open) Modifier
                else Modifier.remoteGestures(tap = false))
            // Settings → Appearance → Picture size: the pages inside the border; the background above fills the screen.
            .pictureInset(pictureInset),
    ) {
        // (After the splash: decoding pictures competed with the start page loading.)
        if (!splashShown) WallpaperLoader()
        // The Christmas wallpaper's falling snow: behind the pages, so it never falls over text (pages that paint their
        // own background, such as Settings, cover it). It stops during full-screen films and live TV.
        if (!splashShown) io.github.petebutty.viewarr.ui.theme.ChristmasSnow()

        when (val s = state) {
            StartState.Loading -> Unit
            StartState.NeedsSetup -> if (!splashShown) {
                // A new install: running your own server, or invited by someone who does.
                // (Profiles off for now: no "invited by someone" choice, straight to setting up your own.)
                var role by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(if (ProfileUi.ENABLED) null else "admin") }
                androidx.compose.runtime.LaunchedEffect(Unit) { vm.sawSetup = true }
                when (role) {
                    null -> RoleScreen(onAdmin = { role = "admin" }, onInvited = { role = "invited" })
                    "invited" -> InvitedSetup(onBack = { role = null })
                    // Running your own: first how Viewarr works (the tour), then what setting up will ask for (1-2-3),
                    // then the setup itself. (The tour's then done: it isn't shown again after setting up.)
                    else -> {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        var stage by androidx.compose.runtime.saveable.rememberSaveable {
                            androidx.compose.runtime.mutableStateOf(if (Tour.done(ctx)) "setup" else "tour")
                        }
                        // Previewarr Mobile: its own first run (a welcome, then Accounts & sources laid out for a phone);
                        // the TV's tour and 1-2-3 are about the remote and the menu (2026-11-27).
                        if (io.github.petebutty.viewarr.BuildConfig.MOBILE) {
                            io.github.petebutty.viewarr.ui.mobile.Mobile.density = systemDensity
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides systemDensity) {
                                io.github.petebutty.viewarr.ui.mobile.MobileFirstRun()
                            }
                        }
                        else when (stage) {
                            "tour" -> TourScreen(
                                onDone = { Tour.markDone(ctx); stage = "prep" },
                                finishLabel = "Next: setting up  ›",
                                onBack = { if (ProfileUi.ENABLED) role = null },
                            )
                            "prep" -> TourScreen(onDone = { stage = "setup" }, prep = true, finishLabel = "Start setup", onBack = { stage = "tour" })
                            else -> SetupWizard()
                        }
                    }
                }
                // Signed in to a Dispatcharr user another TV saved its setup to: offer it.
                SyncOfferHost()
            }
            is StartState.Ready -> {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var tourNow by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                // (Not on a phone: the tour is the TV's, about the remote and the menu.)
                androidx.compose.runtime.LaunchedEffect(vm.sawSetup) { if (vm.sawSetup && !Tour.done(ctx) && !io.github.petebutty.viewarr.BuildConfig.MOBILE) tourNow = true }
                val touring = !splashShown && (tourNow || Tour.requested)
                // Composed straight away, under the splash, so rows and the guide load while it shows. Not while the
                // tour is up: a channel playing underneath kept the remote (Left / Right there mean skip).
                // (No offscreen layer for the page while a film glides: switching it on cost one very slow frame at the
                // start of every glide, more than it saved; measured on a Formuler.)
                // (Drawn above the film while the menu is open over it: Left from the film controls' first button.)
                // Live TV's one video view, under every page: pages show it through a see-through slot where the
                // picture goes (ui/player/LiveVideo.kt), so moving between them never hands it to another view.
                io.github.petebutty.viewarr.ui.player.LiveVideoHost(hiltViewModel())
                if (!touring) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().zIndex(if (VodHost.behind) 2f else 0f)) {
                    // Previewarr's weather over the wallpaper, behind every page (2026-12-17; was the home screen's
                    // only): not over a film or live TV full screen, nor a page over full-screen TV.
                    if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled && !io.github.petebutty.viewarr.ui.mobile.Mobile.on) {
                        io.github.petebutty.viewarr.ui.launcher.HomeLook.WeatherFetcher(ctx)
                        io.github.petebutty.viewarr.ui.launcher.HomeLook.WeatherLayer(visible = !(VodHost.active && !VodHost.mini) &&
                            !io.github.petebutty.viewarr.ui.common.LiveBehind.fullScreen && !io.github.petebutty.viewarr.ui.common.LiveBehind.on &&
                            // (Settings → Customise home screen → Weather → Weather in the TV guide: Off.)
                            !(io.github.petebutty.viewarr.ui.theme.Wallpaper.guideOnScreen && AppColors.palette.opt(UiOpts.WEATHER_GUIDE) == 1))
                    }
                    // Viewarr launcher: its home screen, or Viewarr's screens opened from it (ui/launcher).
                    // (The TV guide's model made from the start, as Viewarr's home screen does under the splash: its
                    // channels, guide and sync get going straight away, not when the guide is first opened. 2026-11-25:
                    // "when opening the app live TV guide has not yet loaded".)
                    if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) androidx.hilt.navigation.compose.hiltViewModel<io.github.petebutty.viewarr.ui.guide.GuideViewModel>()
                    io.github.petebutty.viewarr.ui.launcher.LauncherLifecycle()
                    // Previewarr on a TV: Play on TV requests from Previewarr Mobile.
                    io.github.petebutty.viewarr.ui.launcher.PlayOnTvHost(s.session)
                    io.github.petebutty.viewarr.ui.launcher.NowPlayingWatch()
                    if (!homeDrawn) io.github.petebutty.viewarr.ui.common.StartupWarmUp()
                    else if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled && io.github.petebutty.viewarr.ui.launcher.Launcher.home) {
                        io.github.petebutty.viewarr.ui.common.ReadyOnceDrawn()
                        io.github.petebutty.viewarr.ui.launcher.LauncherVoice()
                        io.github.petebutty.viewarr.ui.launcher.LauncherLinks()
                        // (Its Settings: a page of its own over the home screen, not Viewarr's side menu.)
                        if (io.github.petebutty.viewarr.ui.launcher.Launcher.settingsOpen) io.github.petebutty.viewarr.ui.launcher.SafetyLock.Gated(onCancel = { io.github.petebutty.viewarr.ui.launcher.Launcher.settingsOpen = false }) {
                            io.github.petebutty.viewarr.ui.launcher.LauncherSettings(s.session, vm::signOut) }
                        // (Its Library pages: every library as a tile, and one library's wall of posters.)
                        else if (io.github.petebutty.viewarr.ui.launcher.LauncherLibrary.open) io.github.petebutty.viewarr.ui.launcher.LauncherLibraryPages()
                        // (The Requests page: what's been asked of Seerr, to follow and manage. RequestsPage.)
                        else if (io.github.petebutty.viewarr.ui.launcher.RequestsPage.open) io.github.petebutty.viewarr.ui.launcher.RequestsPageScreen()
                        // (Radarr's / Sonarr's own page: its library, downloads and health. ui/arr/ArrPage.)
                        else if (io.github.petebutty.viewarr.ui.arr.ArrPage.open != null) io.github.petebutty.viewarr.ui.arr.ArrPage.open?.let { io.github.petebutty.viewarr.ui.arr.ArrPageScreen(it) }
                        // (The Home page: Home Assistant's rooms, lights, scenes and vacuum. HaHomePage.)
                        else if (io.github.petebutty.viewarr.ui.homeassistant.HaHomeScreen.open) io.github.petebutty.viewarr.ui.homeassistant.HaHomePage()
                        // (The YouTube page, with Viewarr Tube on the box: YouTubePage.)
                        else if (io.github.petebutty.viewarr.ui.youtube.YouTubePage.open) io.github.petebutty.viewarr.ui.youtube.YouTubePageScreen()
                        // (A plugin's page, from its home screen tile: PluginPage.)
                        else if (io.github.petebutty.viewarr.ui.plugins.PluginPage.open != null) io.github.petebutty.viewarr.ui.plugins.PluginPage.open?.let { io.github.petebutty.viewarr.ui.plugins.PluginPageScreen(it) }
                        // (A phone or tablet: its own screens, made for fingers. ui/mobile.)
                        else if (io.github.petebutty.viewarr.ui.mobile.Mobile.on) io.github.petebutty.viewarr.ui.mobile.MobileRoot(s.session, systemDensity, vm::signOut)
                        else io.github.petebutty.viewarr.ui.launcher.LauncherHome()
                    }
                    else io.github.petebutty.viewarr.ui.launcher.LauncherVeil { HomeScreen(session = s.session, onSignOut = vm::signOut) }
                }
                // Films, episodes and recordings: above every page, full screen or shrunk to a corner.
                VodHostLayer()
                // A film or episode on full screen: Back makes it the mini player, holding Back closes it.
                if (VodHost.covering && !io.github.petebutty.viewarr.ui.mobile.Mobile.on) ButtonHint(
                    "film-full", "Back: mini player  ·  hold Back: close the player")
                // Music: the Now Playing screen, or the small now-playing bar while you browse.
                // (Previewarr Mobile has its own: the bar above its pages and its Now playing page.)
                if (!io.github.petebutty.viewarr.ui.mobile.Mobile.on) MusicLayer()
                // Settings → Appearance → Clock.
                // (Not on Previewarr's home screen, which has a clock of its own by the weather: one clock at a time.)
                if (!splashShown && AppColors.palette.opt(UiOpts.CLOCK) == 1 && !io.github.petebutty.viewarr.ui.launcher.Launcher.homeShowing) Clock(Modifier.align(Alignment.TopEnd))
                // Over everything: the "update available" pop-up (and the automatic check on start).
                // A poster's trailer full screen (OK while it plays in the card).
                io.github.petebutty.viewarr.ui.media.PosterTrailerHost()
                if (!splashShown && io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) io.github.petebutty.viewarr.ui.launcher.VoiceBarHost(Modifier.align(Alignment.BottomCenter))
                if (!splashShown) UpdateHost()
                // Once after an update: a few lines on what's new.
                if (!splashShown) WhatsNewHost()
                // Settings → About → Changelog, or Full changelog on the What's new card.
                ChangelogHost()
                if (!splashShown) SyncOfferHost()
                // Once on a weak box: Low-memory mode suggested (nothing changed unless chosen).
                if (!splashShown) io.github.petebutty.viewarr.ui.common.WeakBoxAdviceHost(blocked = touring)
                // Who's watching? (on start and from Settings), and the admin Users page.
                if (!splashShown) ProfileHost()
                // The tour: once, straight after setting up on this TV (and from Settings → About).
                if (touring) TourScreen(onDone = {
                    Tour.markDone(ctx); tourNow = false; Tour.requested = false
                })
            }
        }
        // Settings → Appearance → Rows under the info bar, over everything.
        InfoRowsEditor.open?.let { pl ->
            InfoRowsScreen(start = pl, onClose = { InfoRowsEditor.open = null })
        }
        // Settings → Troubleshooting → Send a report, over everything.
        if (ReportUi.open) ReportScreen(onClose = { ReportUi.open = false })
        // Settings → Troubleshooting → Share my settings / Use someone's settings.
        io.github.petebutty.viewarr.ui.settings.SettingsCodeHost()
        // Settings → Appearance → Looks: naming, codes, trying someone's look.
        io.github.petebutty.viewarr.ui.settings.LooksHost()
        // Live score alerts (the plugin), over everything but the splash.
        io.github.petebutty.viewarr.ui.common.AlertBanner.Host()
        // Home Assistant (Settings → This TV → Home Assistant): its pop-ups over everything, and what's playing sent to it.
        io.github.petebutty.viewarr.ui.homeassistant.HomeAssistantHost()
        // Report a problem (hold OK on a channel), the guide picker, Settings → Live TV → Reports and the house card.
        io.github.petebutty.viewarr.ui.report.ReportHost()
        // Settings → Live TV → Live now: its search screen and a pick's Remove pop-up.
        io.github.petebutty.viewarr.ui.settings.LiveNowHost()
        // Previewarr Mobile: the way back to its own screens from any TV page, over everything but the splash.
        if (!splashShown) io.github.petebutty.viewarr.ui.mobile.MobileBackHost(systemDensity)
        // Previewarr Mobile: the arrow that follows a swipe in from the left edge (at the device's own size).
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides systemDensity) { io.github.petebutty.viewarr.ui.mobile.EdgeBackArrow() }
        if (splashAlpha > 0f) Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha; alpha = splashAlpha }) {
            ViewarrSplash()
        }
    }
}
}

/** The time, small, in the top corner (Settings → Appearance → Clock). */
@Composable
private fun Clock(modifier: Modifier) {
    var now by remember { androidx.compose.runtime.mutableStateOf(Dates.time(System.currentTimeMillis())) }
    androidx.compose.runtime.LaunchedEffect(AppColors.palette) {
        while (true) { now = Dates.time(System.currentTimeMillis()); kotlinx.coroutines.delay(5_000) }
    }
    androidx.tv.material3.Text(
        now, fontSize = 15.sp, color = Color.White,
        modifier = modifier.padding(top = 10.dp, end = 18.dp)
            .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Settings → Appearance → Font: one of the fonts every Android TV box has (null: the standard one). */
@Composable
private fun appFont(): androidx.compose.ui.text.font.FontFamily? {
    val i = AppColors.palette.opt(UiOpts.FONT)
    return androidx.compose.runtime.remember(i) {
        when (i) {
            1 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))
            2 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL))
            3 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
            4 -> androidx.compose.ui.text.font.FontFamily.Serif
            5 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL))
            6 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL))
            7 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed-light", android.graphics.Typeface.NORMAL))
            8 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL))
            9 -> androidx.compose.ui.text.font.FontFamily.Monospace
            10 -> androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-smallcaps", android.graphics.Typeface.NORMAL))
            11 -> androidx.compose.ui.text.font.FontFamily.Cursive
            else -> null
        }
    }
}


/** Whether a screen reader (touch exploration, e.g. TalkBack) is on now; follows it being switched on or off. */
@androidx.compose.runtime.Composable
private fun rememberScreenReader(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val am = androidx.compose.runtime.remember { context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager }
    var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(am?.isTouchExplorationEnabled == true) }
    androidx.compose.runtime.DisposableEffect(am) {
        val l = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        am?.addTouchExplorationStateChangeListener(l)
        onDispose { am?.removeTouchExplorationStateChangeListener(l) }
    }
    return on
}
