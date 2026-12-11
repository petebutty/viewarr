package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption

/**
 * Quick settings (2026-12-11): the box's own settings people go to most, from the icon by the clock: the network
 * (and whether it's connected), Bluetooth and remotes, sound, display, the screensaver, storage (how much is free),
 * apps (clear an app's cache) and the rest of Android's settings. Each opens Android's own page for it.
 */
object QuickSettings {
    var open by mutableStateOf(false)

    private fun go(c: Context, vararg actions: String) {
        for (a in actions) if (runCatching { c.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        android.widget.Toast.makeText(c, "This box doesn't have that page", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** "Wi-Fi", "Ethernet" or "Not connected". */
    private fun network(c: Context): String = runCatching {
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Not connected"
        when {
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            else -> "Connected"
        }
    }.getOrDefault("—")

    /** "12.4 GB free of 32 GB". */
    private fun storage(): String = runCatching {
        val s = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        fun gb(b: Long) = "%.1f".format(b / 1e9)
        "${gb(s.availableBytes)} GB free of ${gb(s.totalBytes).removeSuffix(".0")} GB"
    }.getOrDefault("")

    @Composable
    fun Panel() {
        if (!open) return
        val c = androidx.compose.ui.platform.LocalContext.current
        val net = remember { network(c) }
        val space = remember { storage() }
        fun opt(label: String, vararg actions: String) = PopupOption(label) { open = false; go(c, *actions) }
        OptionsPopup(
            title = "Quick settings",
            description = "This box's own settings.",
            options = listOf(
                opt("Network & internet  ·  $net", Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS),
                opt("Bluetooth & remotes", Settings.ACTION_BLUETOOTH_SETTINGS),
                opt("Sound", Settings.ACTION_SOUND_SETTINGS),
                opt("Display & picture", Settings.ACTION_DISPLAY_SETTINGS),
                opt("Screensaver", Settings.ACTION_DREAM_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS),
                opt("Storage  ·  $space", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
                opt("Apps (clear cache, stop an app)", Settings.ACTION_APPLICATION_SETTINGS),
                opt("Date & time", Settings.ACTION_DATE_SETTINGS),
                PopupOption("All settings") { open = false; Launcher.openAndroidSettings(c) },
            ),
            onClose = { open = false },
        )
    }
}
