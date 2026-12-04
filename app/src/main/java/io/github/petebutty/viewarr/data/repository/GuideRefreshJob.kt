package io.github.petebutty.viewarr.data.repository

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import io.github.petebutty.viewarr.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the TV guide saved on the box fresh while the app is closed, so it's there at once when the app opens
 * (2026-12-03: "these things should be fetched and cached in the background while the app is not in use, maybe early
 * morning"). Android wakes this about once an hour (with a network); it checks the time and the guide's age and
 * mostly does nothing: between 03:00 and 06:00 it updates a guide more than 6 hours old, and at any other time only
 * one more than a day old (the box was off in the early morning). Never while the app is on screen (the app keeps its
 * own guide fresh then), not without live TV (GuideRepository.sync checks), and not with TV guide refresh set to Only
 * when I ask. Survives a restart of the box.
 */
@AndroidEntryPoint
class GuideRefreshJob : JobService() {
    @Inject lateinit var guide: GuideRepository
    @Inject lateinit var sessions: SessionStore
    @Inject lateinit var accounts: io.github.petebutty.viewarr.data.accounts.AccountStore
    @Inject lateinit var settings: io.github.petebutty.viewarr.data.settings.ThemeStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (io.github.petebutty.viewarr.AppVisible.onScreen) return false
        running = scope.launch {
            runCatching {
                val session = sessions.session.first() ?: return@runCatching
                // (A box set up away from home reaches the server by its away address: only the app's screens loaded
                // that, so here every request went to the home address and timed out. 2026-12-03.)
                io.github.petebutty.viewarr.data.net.Reach.setPairs(accounts.current().away)
                // (TV guide refresh set to Only when I ask: left alone.)
                if (settings.palette.first().guideRefreshMs == null) return@runCatching
                val hour = java.time.LocalTime.now().hour
                val maxAge = if (hour in EARLY) EARLY_MAX_AGE_MS else LATE_MAX_AGE_MS
                Log.i("GuideRefreshJob", "checking at $hour:00, updating if older than ${maxAge / 3_600_000} h")
                guide.syncIfStale(session, maxAge)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { running?.cancel(); return true }

    companion object {
        private const val ID = 4121
        private val EARLY = 3..5
        private const val EARLY_MAX_AGE_MS = 6 * 3_600_000L
        private const val LATE_MAX_AGE_MS = 24 * 3_600_000L

        fun schedule(context: Context) {
            // (Phones and tablets: not kept busy in a pocket; they update the guide when opened.)
            if (io.github.petebutty.viewarr.BuildConfig.MOBILE) return
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (js.getPendingJob(ID) != null) return
            runCatching {
                js.schedule(
                    JobInfo.Builder(ID, ComponentName(context, GuideRefreshJob::class.java))
                        .setPeriodic(60 * 60_000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}
