package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A settings page asking for another one to open over it (the menu's settings list opens it). */
object SettingsJump {
    /** Settings → Sports (follow a team or league), e.g. from the Sports page. */
    var sports by mutableStateOf(false)
    /** Settings → Live TV → Reports (ui/report/ReportsScreen), over everything. */
    var reports by mutableStateOf(false)

    /**
     * Previewarr: a settings row that opens a screen of its own (accounts, sports, plugins, updates, about) or a
     * pop-up (backup, signout). LauncherSettings opens it, and Back from it returns to the row ([from]: its section
     * and title on the page it's on).
     */
    var open by mutableStateOf<String?>(null)
    var from: Pair<String, String>? = null

    /**
     * A Customise panel opened from its Settings row (2026-12-01): Back from the panel returns to Settings, on that
     * row. [resume]: the page and the row (section, title) Previewarr's Settings opens on next; [reopenMenu]: Viewarr's
     * side menu is asked to open on Settings again (HomeScreen). A panel opened from its own screen (hold OK in the
     * guide) sets none of this, and closes back to that screen.
     */
    private var panelFromSettings = false
    var resume: Pair<String, Pair<String, String>>? = null
    var reopenMenu by mutableStateOf(false)
    fun panelOpenedFrom(section: String, title: String) { panelFromSettings = true; resume = SettingsMap.APPEARANCE to (section to title) }
    fun panelClosed() {
        if (!panelFromSettings) return
        panelFromSettings = false
        if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) io.github.petebutty.viewarr.ui.launcher.Launcher.openSettings()
        else { resume = null; reopenMenu = true }
    }
    /** Set by LauncherSettings: signed in to a Dispatcharr server (Backup & sync can show), and as an admin (plugins). */
    var canSync by mutableStateOf(false)
    var admin by mutableStateOf(false)
}
