package io.github.petebutty.viewarr.data.media

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.petebutty.viewarr.data.accounts.AccountStore
import io.github.petebutty.viewarr.data.remote.services.SeerrService
import io.github.petebutty.viewarr.data.remote.services.SeerrService.Status
import io.github.petebutty.viewarr.ui.common.AlertBanner
import io.github.petebutty.viewarr.ui.common.Notify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Seerr's requests watched while the app runs, for Settings → Notifications (2026-12-15): a banner when something
 * asked for is ready to watch, has started downloading, or (for a sign-in that sees other people's) is waiting for
 * approval. Seerr is asked every 2 minutes, only while one of those is switched on. Where each request stood is kept
 * on the box, so one that arrived while the box was off is told the next time the app runs; the first look tells
 * nothing (everything there is old news).
 */
@Singleton
class SeerrWatch @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: AccountStore,
    private val seerr: SeerrService,
) {
    private var started = false
    private fun prefs() = context.getSharedPreferences("seerr_watch", Context.MODE_PRIVATE)

    fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        scope.launch(Dispatchers.IO) {
            while (true) {
                runCatching { look() }
                delay(120_000)
            }
        }
    }

    private suspend fun look() {
        if (!Notify.seerrReady && !Notify.seerrDownloading && !Notify.seerrPending) return
        val a = store.current().seerr ?: return
        val now = seerr.requests(a) ?: return
        val p = prefs()
        // (Which Seerr and sign-in the kept states are for: another one starts afresh, telling nothing.)
        val whose = a.url + "|" + (a.userName ?: "")
        val before = if (p.getString("whose", null) == whose) p.getString("states", null)?.split('\n')?.mapNotNull { l ->
            val (id, st) = l.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            (id.toIntOrNull() ?: return@mapNotNull null) to st
        }?.toMap() else null
        p.edit().putString("whose", whose).putString("states", now.joinToString("\n") { "${it.id}=${it.state.name}" }).apply()
        if (before == null) return
        val tell = ArrayList<String>()
        fun name(r: SeerrService.Asked) = r.title + if (r.uhd) " (4K)" else ""
        for (r in now) {
            val was = before[r.id]
            val arrived = r.state == Status.Available || r.state == Status.Partial
            when {
                arrived && was != null && was != Status.Available.name && was != Status.Partial.name -> if (Notify.seerrReady) tell += "${name(r)} is ready to watch"
                r.state == Status.Downloading && was != Status.Downloading.name -> if (Notify.seerrDownloading) tell += "${name(r)} has started downloading"
                // (Someone else's request, new since the last look. A user's own sign-in sees only their own: nothing to approve.)
                r.state == Status.Pending && was == null && r.by != null && r.by != a.userName ->
                    if (Notify.seerrPending) tell += "${r.by} asked for ${name(r)}: waiting for approval"
            }
        }
        // (One after another, each for the banner's 7 seconds; a pile of them, e.g. a season pack: the first three.)
        tell.take(3).forEach { text -> withContext(Dispatchers.Main) { AlertBanner.show(text, io.github.petebutty.viewarr.R.drawable.logo_seerr) }; delay(7_500) }
    }
}
