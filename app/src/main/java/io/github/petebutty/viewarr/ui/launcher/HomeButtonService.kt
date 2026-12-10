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
    // After the recent apps were opened: closing them (Back, or the last app swiped away) went to the box's own launcher,
    // as Android's home app. Its window coming up then opens Previewarr instead; another app (one picked there) or
    // Previewarr itself ends the watch. Only the package of the app in front is looked at. (2026-12-10)
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (recentsAt == 0L || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (android.os.SystemClock.uptimeMillis() - recentsAt > RECENTS_WATCH_MS) { recentsAt = 0L; return }
        when {
            pkg == packageName -> recentsAt = 0L
            pkg == homePackage() -> { recentsAt = 0L; openHome() }
            pkg == "com.android.systemui" || pkg.startsWith("com.android.systemui.") -> Unit // the recent apps themselves
            else -> recentsAt = 0L
        }
    }
    override fun onInterrupt() {}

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
                if (runCatching { performGlobalAction(GLOBAL_ACTION_RECENTS) }.getOrDefault(false)) recentsAt = now
            } else {
                lastHome = now
                recentsAt = 0L
                openHome()
            }
        }
        return true
    }
    private var lastHome = 0L
    private var recentsAt = 0L
    private var home: String? = null

    private fun openHome() {
        runCatching {
            startActivity(Intent(ACTION).setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /** The box's own launcher (Android's home app). */
    private fun homePackage(): String? = home ?: runCatching {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }.getOrNull()?.also { home = it }

    companion object {
        const val ACTION = "io.github.petebutty.viewarr.HOME_BUTTON"
        /** Two Home presses this close together open the recent apps. */
        private const val DOUBLE_MS = 450L
        /** How long after opening the recent apps closing them still comes back to Previewarr. */
        private const val RECENTS_WATCH_MS = 10 * 60_000L

        /** Whether the service is switched on in Android's Accessibility settings. */
        fun on(c: Context): Boolean {
            val list = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.split(':').any { it.startsWith(c.packageName + "/") && it.endsWith("HomeButtonService") }
        }
    }
}
