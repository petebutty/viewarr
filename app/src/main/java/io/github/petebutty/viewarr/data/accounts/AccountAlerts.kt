package io.github.petebutty.viewarr.data.accounts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.ui.common.AlertBanner
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption

/**
 * A signed-in service that stopped accepting its sign-in (Trakt, Plex, Jellyfin, Emby, Dispatcharr, an IPTV
 * provider…), 2026-12-11. Without this, a broken sign-in only showed as things quietly going missing (Continue watching
 * down to two cards when Trakt's login was refused).
 *
 * A problem shows a banner once, then stays under the (i) button on the home screen (Previewarr: top right beside
 * Settings; Viewarr: beside Settings in the menu) until it's acknowledged (OK) or the service works again. One that's
 * been acknowledged doesn't come back while it's still broken; once the service has worked again, a new failure does.
 * Kept on the box, so a restart doesn't lose it.
 *
 * [id]: one per sign-in ("trakt", "plex:<server>", "dispatcharr"…); [service]: its name as people know it.
 *
 * One problem that isn't a sign-in uses the same button and banner ([LAUNCHER], 2026-12-12): Previewarr was the box's
 * launcher and its Home button service has been switched off (Android does that after some updates), which otherwise
 * only shows as the Home button quietly going back to the box's own launcher.
 */
object AccountAlerts {
    data class Alert(val id: String, val service: String, val text: String, val at: Long)

    /** Where it's fixed, unless the alert's own text says (Home Assistant: Settings → This TV). */
    private const val FIX = "Sign in to it again in Settings → Accounts & sources."

    /** Launcher mode switched off behind your back ([service] is then the whole heading). */
    const val LAUNCHER = "launcher"
    private const val PREFS = "account_alerts"
    private const val TAG = "AccountAlerts"
    private var prefs: android.content.SharedPreferences? = null

    /** The problems not yet acknowledged, oldest first. */
    var active by mutableStateOf<List<Alert>>(emptyList())
        private set
    /** Acknowledged but still broken: quiet until the service works again. */
    private val muted = HashSet<String>()

    /** The (i) list open (the button on the home screen). */
    var open by mutableStateOf(false)

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val list = ArrayList<Alert>()
        p.all.forEach { (k, v) ->
            when {
                k.startsWith("muted:") -> muted += k.removePrefix("muted:")
                k.startsWith("alert:") -> (v as? String)?.split('\t', limit = 3)?.takeIf { it.size == 3 }?.let { (s, at, t) ->
                    list += Alert(k.removePrefix("alert:"), s, t, at.toLongOrNull() ?: 0L)
                }
            }
        }
        active = list.sortedBy { it.at }
    }

    /** [id]'s sign-in was refused: listed (and a banner) unless it already is, or was acknowledged and hasn't worked since. */
    fun raise(id: String, service: String, text: String) = main {
        if (id in muted || active.any { it.id == id }) return@main
        Log.w(TAG, "$id: $text")
        val a = Alert(id, service, text, System.currentTimeMillis())
        active = active + a
        prefs?.edit()?.putString("alert:$id", "${a.service}\t${a.at}\t${a.text}")?.apply()
        // (A little later, so it isn't lost behind the splash when it's found at start-up.)
        Handler(Looper.getMainLooper()).postDelayed({
            if (active.any { it.id == id }) AlertBanner.show(if (id == LAUNCHER) "$service. Details under (i) on the home screen"
                else "$service: sign in again. Details under (i) on the home screen")
        }, 15_000)
    }

    /** [id] worked: its problem (if any) is over, and a later one will be shown again. */
    fun working(id: String) = main {
        if (id !in muted && active.none { it.id == id }) return@main
        Log.i(TAG, "$id: working again")
        muted -= id
        active = active.filter { it.id != id }
        prefs?.edit()?.remove("alert:$id")?.remove("muted:$id")?.apply()
    }

    /** Every sign-in under [prefix] ("plex:") worked or was removed (signed out of): their problems cleared. */
    fun workingAll(prefix: String) = main {
        (active.map { it.id } + muted).filter { it.startsWith(prefix) }.distinct().forEach { working(it) }
    }

    /** OK on it: off the list, and quiet while it stays broken. */
    fun acknowledge(id: String) = main {
        active = active.filter { it.id != id }
        muted += id
        prefs?.edit()?.remove("alert:$id")?.putBoolean("muted:$id", true)?.apply()
    }

    private inline fun main(crossinline f: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) f() else Handler(Looper.getMainLooper()).post { f() }
    }

    /**
     * The (i) button's pop-up: the oldest problem, with Open Settings ([onSignIn]: Accounts & sources) and OK (the next
     * one follows; it closes after the last).
     */
    @Composable
    fun Popup(onSignIn: () -> Unit) {
        val a = active.firstOrNull()
        if (!open || a == null) { if (open && a == null) open = false; return }
        val more = active.size - 1
        val context = androidx.compose.ui.platform.LocalContext.current
        OptionsPopup(
            title = if (a.id == LAUNCHER) a.service else "${a.service}: sign-in stopped working",
            subtitle = "Since " + java.text.SimpleDateFormat("EEE d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(a.at)) +
                (if (more > 0) "  ·  $more more after this" else ""),
            description = a.text + (if ("Settings →" in a.text) "" else "\n\n" + FIX) + "\n\nThis stays here until you press OK or it works again.",
            options = listOf(
                if (a.id == LAUNCHER) PopupOption("Switch it back on") { open = false; io.github.petebutty.viewarr.ui.launcher.Launcher.openAccessibility(context) }
                else PopupOption("Open Settings") { open = false; onSignIn() },
                PopupOption("OK", keepOpen = more > 0) { acknowledge(a.id) },
            ),
            onClose = { open = false },
        )
    }
}
