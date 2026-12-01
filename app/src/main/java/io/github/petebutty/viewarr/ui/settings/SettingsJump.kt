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
    /** Set by LauncherSettings: signed in to a Dispatcharr server (Backup & sync can show), and as an admin (plugins). */
    var canSync by mutableStateOf(false)
    var admin by mutableStateOf(false)
}
