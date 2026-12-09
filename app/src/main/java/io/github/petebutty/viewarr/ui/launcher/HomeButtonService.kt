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
 * screen → Use as launcher takes you there; it shows as "Previewarr launcher"). It reads nothing on screen: key events only.
 */
class HomeButtonService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        // (Opened on the release; the press is kept too, so the box's own launcher never sees either.)
        if (event.action == KeyEvent.ACTION_UP) runCatching {
            startActivity(Intent(ACTION).setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        return true
    }

    companion object {
        const val ACTION = "io.github.petebutty.viewarr.HOME_BUTTON"

        /** Whether the service is switched on in Android's Accessibility settings. */
        fun on(c: Context): Boolean {
            val list = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.split(':').any { it.startsWith(c.packageName + "/") && it.endsWith("HomeButtonService") }
        }
    }
}
