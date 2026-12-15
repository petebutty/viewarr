package io.github.petebutty.viewarr.ui.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Previewarr as the launcher, the way Projectivy does it (2026-12-09): an accessibility service that catches the
 * remote's Home button and opens Previewarr's home screen, so the box's own launcher can stay the system's home app
 * (Google TV boxes don't let another app be that). Switched on in Android's Accessibility settings (Settings → Home
 * screen → Use as launcher takes you there; it shows as "Previewarr launcher"). It reads nothing on screen: key events, and which app is in front.
 */
class HomeButtonService : AccessibilityService() {
    // The box's own launcher coming to the front (the box has just started, an app was closed with Back, the recent
    // apps were closed) opens Previewarr instead: in launcher mode the box's launcher is never where you end up
    // (2026-12-12; before, only after the recent apps, 2026-12-10). Only the package of the app in front is looked at.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // (To the home screen, whatever "App opens on" says: an app closed with Back isn't Previewarr being opened.
        // While the box is starting it is: the box's launcher coming up then is part of the start.)
        if (pkg == homePackage()) comeBack(homeOnly = android.os.SystemClock.elapsedRealtime() >= BOOT_MS)
    }
    override fun onInterrupt() {}
    // (Kept while it runs, for the sleep timer: putting the box to sleep is something only a service like this may ask.)
    override fun onServiceConnected() {
        super.onServiceConnected()
        live = this
        // The service starting: with the box (its own launcher may already be up, so no window event will come), or
        // after Previewarr was updated while it was in front (Android closes it and shows the box's launcher).
        val justStarted = android.os.SystemClock.elapsedRealtime() < BOOT_MS
        if (justStarted || prefs().getBoolean(FRONT, false)) comeBack(homeOnly = false)
    }

    private fun prefs() = getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /**
     * Opens Previewarr in place of the box's launcher. At most [TRIES] times a minute (kept on the box, so across a
     * restart of the app too): if Previewarr can't stay open, the box's own launcher and settings must stay reachable.
     */
    private fun comeBack(homeOnly: Boolean) {
        val now = System.currentTimeMillis()
        val p = prefs()
        val recent = p.getString(OPENS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.filter { now - it in 0 until 60_000L }
        if (recent.size >= TRIES) return
        p.edit().putString(OPENS, (recent + now).joinToString(",")).putBoolean(FRONT, false).apply()
        openHome(homeOnly)
    }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        // (Opened on the release; the press is kept too, so the box's own launcher never sees either.)
        if (event.action == KeyEvent.ACTION_UP) {
            val now = android.os.SystemClock.uptimeMillis()
            // Home twice quickly: Android's own recent apps (Up / Down on one closes it), as without Previewarr: the
            // Home presses never reach the box, so it couldn't open them itself (2026-12-10: "I can't kill the apps
            // in the background without going to Android settings").
            if (now - lastHome < DOUBLE_MS) {
                lastHome = 0L
                runCatching { performGlobalAction(GLOBAL_ACTION_RECENTS) }
            } else {
                lastHome = now
                // (Home is the home screen, from any app: "App opens on" is for the box starting, not this button.)
                openHome(homeOnly = true)
            }
        }
        return true
    }
    private var lastHome = 0L
    private var home: String? = null

    private fun openHome(homeOnly: Boolean = false) {
        runCatching {
            startActivity(Intent(ACTION).setPackage(packageName).putExtra(HOME_ONLY, homeOnly)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /** The box's own launcher (Android's home app). */
    private fun homePackage(): String? = home ?: runCatching {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }.getOrNull()?.also { home = it }

    companion object {
        private var live: HomeButtonService? = null
        /** Puts the box to sleep (the sleep timer); false when the service isn't on or the box is too old (before Android 9). */
        fun sleep(): Boolean {
            val s = live ?: return false
            if (android.os.Build.VERSION.SDK_INT < 28) return false
            return runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false)
        }
        /** Opens the box's own power menu (Restart, Power off), where a restart is chosen; false when the service isn't on or the box has none. */
        fun powerMenu(): Boolean {
            val s = live ?: return false
            return runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) }.getOrDefault(false)
        }
        const val ACTION = "io.github.petebutty.viewarr.HOME_BUTTON"
        /** With [ACTION]: straight to the home screen, not what "App opens on" says. */
        const val HOME_ONLY = "home_only"
        /** Two Home presses this close together open the recent apps. */
        private const val DOUBLE_MS = 450L
        /** The service starting this soon after the box did: the box has just been switched on. */
        private const val BOOT_MS = 3 * 60_000L
        private const val TRIES = 5
        private const val OPENS = "home_auto_opens"
        private const val FRONT = "home_in_front"
        private const val WAS_ON = "home_mode_was_on"
        /** Previewarr's screen in front or not (MainActivity): closed by an update while in front, it opens again. */
        fun inFront(c: Context, yes: Boolean) {
            val p = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
            val on = on(c)
            if (on) p.edit().putBoolean(FRONT, yes).putBoolean(WAS_ON, true).apply()
            if (!yes) return
            // Launcher mode was on and isn't now (Android switches the service off after some updates, or it was switched
            // off in Accessibility settings): said under the home screen's (i) button, until OK or it's on again.
            val alerts = io.github.petebutty.viewarr.data.accounts.AccountAlerts
            if (on) alerts.working(alerts.LAUNCHER)
            else if (p.getBoolean(WAS_ON, false)) alerts.raise(alerts.LAUNCHER, "Previewarr is no longer your launcher",
                "Previewarr's Home button service has been switched off, so the remote's Home button opens the box's own launcher again. " +
                    "Android does this itself after some updates. To put it back: Settings → Home screen → Use as launcher, then switch " +
                    "\"Previewarr launcher\" on. If you switched it off yourself, press OK.")
        }

        /** Whether the service is switched on in Android's Accessibility settings. */
        fun on(c: Context): Boolean {
            val list = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.split(':').any { it.startsWith(c.packageName + "/") && it.endsWith("HomeButtonService") }
        }
    }
}
