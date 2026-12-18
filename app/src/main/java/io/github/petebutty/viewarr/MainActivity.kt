package io.github.petebutty.viewarr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import io.github.petebutty.viewarr.data.settings.ThemeStore
import io.github.petebutty.viewarr.ui.AppRoot
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.ViewarrTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject
import io.github.petebutty.viewarr.data.media.DeepLink
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.common.A11yTrim
import io.github.petebutty.viewarr.ui.common.HeldOk

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var themeStore: ThemeStore

    private var okDown = false
    private var okHeld = false
    private var okHoldEndedAt = 0L

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // What the remote sent, in the log (a report shows it): before anything here drops or changes a press.
        io.github.petebutty.viewarr.ui.common.KeyLog.note(event)
        // (Any button: the screensaver's idle time starts again. Screensaver.kt.)
        if (BuildConfig.LAUNCHER) io.github.petebutty.viewarr.ui.launcher.Screensaver.poke()
        // A shared look's screenshots being taken (LookShots): the app is showing its screens by itself, presses wait.
        if (io.github.petebutty.viewarr.ui.settings.LookShots.capturing) return true
        // The music screensaver: any button ends it and does nothing else. Here, not on its screen: nothing on that
        // screen can hold the highlight while it shows, so the presses went to the page underneath and it stayed up.
        io.github.petebutty.viewarr.ui.music.UserActivity.touch()
        if (io.github.petebutty.viewarr.ui.music.MusicSaver.on) {
            if (event.action == android.view.KeyEvent.ACTION_UP) io.github.petebutty.viewarr.ui.music.MusicSaver.end()
            return true
        }
        // A stuttering remote's extra presses (KeyBounce), when that's switched on: dropped before anything sees them.
        if (io.github.petebutty.viewarr.ui.common.KeyBounce.drop(event)) return true
        // A held arrow's repeats that waited while the app was busy: dropped, so a list stops when the button's let go
        // instead of working through the backlog (KeyLag).
        if (io.github.petebutty.viewarr.ui.common.KeyLag.stale(event)) return true
        // Holding OK on some boxes (Ugoos: the remote repeats the hold over infrared, and the box's remote service turns
        // an infrared OK hold into a Search key) opened voice search over the hold-OK menu (2026-11-19). A Search /
        // Assist key that arrives while OK is down, or just after a hold, is the hold, not a search.
        val isOk = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (isOk) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) { okDown = true; if (event.repeatCount > 0) okHeld = true }
            else if (event.action == android.view.KeyEvent.ACTION_UP) { okDown = false; if (okHeld) okHoldEndedAt = android.os.SystemClock.uptimeMillis(); okHeld = false }
        }
        // Previewarr: the search button chosen in Remote buttons starts the mic, as the remote's own mic button does (the
        // voice bar, over whatever's on screen). The home screen had no check for it, so it did nothing there; then it
        // opened the search bar without the mic. (2026-12-18, a colour button sent as MUSIC, passed on by the launcher service.)
        if (BuildConfig.LAUNCHER) {
            val chosen = getSharedPreferences("launcher", MODE_PRIVATE).getInt(io.github.petebutty.viewarr.data.settings.RemoteStore.SEARCH_KEY_MIRROR, 0)
            if (chosen != 0 && event.keyCode == chosen) {
                if (event.action == android.view.KeyEvent.ACTION_UP) io.github.petebutty.viewarr.ui.launcher.VoiceBar.ask()
                return true
            }
        }
        if (event.keyCode == android.view.KeyEvent.KEYCODE_SEARCH || event.keyCode == android.view.KeyEvent.KEYCODE_ASSIST || event.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (okDown || android.os.SystemClock.uptimeMillis() - okHoldEndedAt < 1_500) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN) android.util.Log.i("RemoteKeys", "dropped a ${android.view.KeyEvent.keyCodeToString(event.keyCode)} that came with an OK hold")
                return true
            }
        }
        // Holding OK opens things (record options, an episode's menu): the hold is decided on its first repeat, so the
        // release that ends it means nothing. It's still delivered, marked (HeldOk.releasePending): dropped here, a TV
        // Surface that had noted its long click never forgot it, and skipped the next tap's click (every row with a
        // hold-OK menu). Pop-ups ignore the release themselves (ignoreHeldOk); the guide forgets its OK on the repeat;
        // a handler acting on OK's release checks HeldOk.
        if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) {
            when {
                event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 -> HeldOk.releasePending = false
                event.action == android.view.KeyEvent.ACTION_DOWN -> HeldOk.releasePending = true
                event.action == android.view.KeyEvent.ACTION_UP && HeldOk.releasePending -> {
                    val handled = super.dispatchKeyEvent(event)
                    HeldOk.releasePending = false
                    return handled
                }
            }
        }
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            val host = VodHost
            // The rest of a hold that just sent the film to the corner.
            // (A fresh press, not a repeat of that hold, is never eaten: if the hold's release went missing, the flag
            // stayed set and swallowed the next Back.)
            if (host.swallowBack && event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) host.swallowBack = false
            if (host.swallowBack) {
                if (event.action == android.view.KeyEvent.ACTION_UP) host.swallowBack = false
                return true
            }
            // (Holding Back with the film in the corner used to bring it full screen here. Since 0.28.3 a hold closes it
            // and a tap enlarges it, timed in HomeState.onRootKey: this fought that, flashing it full screen first.)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // viewarr://pause, play, playpause (Home Assistant, ADB): one press of that key, as from the remote.
        io.github.petebutty.viewarr.data.media.DeepLink.keySink = { code ->
            val t = android.os.SystemClock.uptimeMillis()
            dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, code, 0))
            dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_UP, code, 0))
        }
        // Touch (tablets, phones): swipes and taps on key-driven parts arrive as the remote's keys.
        io.github.petebutty.viewarr.ui.common.RemoteTouch.send = { dispatchKeyEvent(it) }
        io.github.petebutty.viewarr.ui.common.TouchScreen.measure(this)
        // (Only a fresh start: Android hands a restored app its original link again, which replayed it on every restart.)
        if (savedInstanceState == null) { DeepLink.handle(intent?.data); voiceRequest(intent); fromAccessibility(intent); youTubeCard(intent) }
        if (intent?.getBooleanExtra(io.github.petebutty.viewarr.ui.launcher.HomeButtonService.HOME_ONLY, false) == true) io.github.petebutty.viewarr.ui.launcher.Launcher.stayHome()
        // (Previewarr: Live TV's own colours while it's on screen.)
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(themeStore.palette, androidx.compose.runtime.snapshotFlow { io.github.petebutty.viewarr.ui.launcher.LauncherLook.liveUp }) { p, live ->
                io.github.petebutty.viewarr.ui.launcher.LauncherLook.fix(p, live)
            }.collect {
                AppColors.palette = it
                io.github.petebutty.viewarr.data.repository.GuideOrder.byName.value = it.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_ORDER) == 1
            }
        }
        hideSystemBars()
        setContent {
            ViewarrTheme { AppRoot() }
        }
        // No screen reader on: skip Compose's screen-reader bookkeeping (a launcher's button-catching accessibility
        // service switched it on for everything). See A11yTrim.
        A11yTrim.install(this)
    }

    // On screen or not: Previewarr Mobile's repeating jobs wait while it isn't (AppVisible).
    override fun onStart() { super.onStart(); AppVisible.visible.value = true; AppVisible.onScreen = true }
    override fun onStop() { AppVisible.visible.value = false; AppVisible.onScreen = false; super.onStop() }

    // Compose refreshes its accessibility state when its view attaches and the window gains focus: apply again after.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { A11yTrim.refresh(this); hideSystemBars() }
    }

    /**
     * Tablets and phones: the whole screen, without Android's status bar and navigation bar (a white strip along the
     * bottom of a tablet). A swipe in from the edge shows them for a moment. A TV has neither, so nothing changes there.
     */
    private fun hideSystemBars() {
        if (!io.github.petebutty.viewarr.ui.common.TouchScreen.on) return
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Viewarr opening one of Android's screens itself isn't leaving: no small window for it (AndroidPip.ownLaunch). */
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: Bundle?) {
        io.github.petebutty.viewarr.ui.home.AndroidPip.ownLaunch(this)
        super.startActivityForResult(intent, requestCode, options)
    }

    /** Back from one of Android's screens (or anywhere): the small window allowed again if something plays. */
    override fun onResume() {
        super.onResume()
        io.github.petebutty.viewarr.ui.home.AndroidPip.update(this)
        if (BuildConfig.LAUNCHER) io.github.petebutty.viewarr.ui.launcher.HomeButtonService.inFront(this, true)
        if (BuildConfig.LAUNCHER) io.github.petebutty.viewarr.ui.launcher.HomeButtonService.front = this
        io.github.petebutty.viewarr.ui.launcher.QuickSettings.inFront = true
        io.github.petebutty.viewarr.data.youtube.YouTubeEngine.look(this)
        if (BuildConfig.LAUNCHER) io.github.petebutty.viewarr.ui.plugins.PluginPage.look(this)
    }
    override fun onPause() {
        io.github.petebutty.viewarr.ui.launcher.QuickSettings.inFront = false
        if (BuildConfig.LAUNCHER) io.github.petebutty.viewarr.ui.launcher.HomeButtonService.inFront(this, false)
        if (io.github.petebutty.viewarr.ui.launcher.HomeButtonService.front === this) io.github.petebutty.viewarr.ui.launcher.HomeButtonService.front = null
        super.onPause()
    }

    /** Home pressed while something plays: it carries on in Android's small window (AndroidPip). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        io.github.petebutty.viewarr.ui.home.AndroidPip.enter(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        android.util.Log.i("AndroidPip", "in the window: $isInPictureInPictureMode")
        io.github.petebutty.viewarr.ui.home.AndroidPip.active = isInPictureInPictureMode
    }

    /** Already running: a Watch Next card opens its title here; a viewarr://channel link changes channel. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // (Previewarr as the box's home app: the remote's Home button, while it's open, goes to its home screen.)
        if (BuildConfig.LAUNCHER && (intent.action == io.github.petebutty.viewarr.ui.launcher.HomeButtonService.ACTION ||
                (intent.action == android.content.Intent.ACTION_MAIN && intent.hasCategory(android.content.Intent.CATEGORY_HOME)))) {
            if (intent.getBooleanExtra(io.github.petebutty.viewarr.ui.launcher.HomeButtonService.HOME_ONLY, false)) io.github.petebutty.viewarr.ui.launcher.Launcher.stayHome()
            io.github.petebutty.viewarr.ui.launcher.Launcher.homeButton()
            return
        }
        if (fromAccessibility(intent)) return
        if (youTubeCard(intent)) return
        DeepLink.handle(intent.data)
        voiceRequest(intent)
    }

    /** A YouTube card on the TV home screen (Viewarr Tube's channels, Previewarr's launcher only): a video plays here, or the YouTube page opens on its tab. */
    private fun youTubeCard(intent: android.content.Intent?): Boolean {
        if (!BuildConfig.LAUNCHER || intent?.action != "io.github.petebutty.viewarr.YOUTUBE") return false
        val video = intent.getStringExtra("video")
        if (video != null) io.github.petebutty.viewarr.ui.youtube.YouTubePlayer.play(this, video, intent.getStringExtra("title").orEmpty().ifBlank { "YouTube" })
        else io.github.petebutty.viewarr.ui.youtube.YouTubePage.show(tab = intent.getIntExtra("tab", 0))
        return true
    }

    /** Android's Accessibility → Previewarr → Settings (the HomeButtonSettings alias): Previewarr's Settings. */
    private fun fromAccessibility(intent: android.content.Intent?): Boolean {
        if (!BuildConfig.LAUNCHER || intent?.component?.className?.endsWith(".HomeButtonSettings") != true) return false
        io.github.petebutty.viewarr.ui.launcher.Launcher.openSettings()
        return true
    }

    /**
     * The remote's mic / search button, when Viewarr is the app chosen for voice search (see the manifest): Viewarr's
     * search opens listening, or searching for the words when the request already carries them.
     */
    private fun voiceRequest(intent: android.content.Intent?) {
        val action = intent?.action ?: return
        if (action != "android.speech.action.WEB_SEARCH" && action != android.content.Intent.ACTION_ASSIST &&
            action != android.content.Intent.ACTION_VOICE_COMMAND && action != android.content.Intent.ACTION_SEARCH_LONG_PRESS) return
        val words = intent.getStringExtra(android.app.SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
        // (Previewarr: the mic listens in a small bar over what's on screen, ui/launcher/VoiceBar.)
        if (words == null && BuildConfig.LAUNCHER) { io.github.petebutty.viewarr.ui.launcher.VoiceBar.ask(); return }
        DeepLink.pendingCommand.value = if (words != null) DeepLink.Command("search", words) else DeepLink.Command("voice")
    }
}
