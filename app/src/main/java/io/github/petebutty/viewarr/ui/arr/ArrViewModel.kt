package io.github.petebutty.viewarr.ui.arr

import kotlinx.coroutines.ensureActive
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.accounts.AccountStore
import io.github.petebutty.viewarr.data.accounts.ArrAuth
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * What the Radarr and Sonarr pages show (ui/arr/ArrPage) and do: each one's library, downloads, what's missing, its
 * history and what it says of itself, read when its page asks and no oftener than that; and everything that can be
 * done to a film / show there, each giving back the words to tell the person. Its own, not the title pages' view
 * model: none of this is about a title page.
 */
@HiltViewModel
class ArrViewModel @Inject constructor(private val store: AccountStore, private val arr: ArrService) : ViewModel() {
    /** One service's side: what's been read (null: not yet), and whether the last read got no answer. */
    class Side {
        val library = MutableStateFlow<List<ArrService.Item>?>(null)
        val downloads = MutableStateFlow<List<ArrService.Download>?>(null)
        val missing = MutableStateFlow<Pair<Int, List<ArrService.Wanted>>?>(null)
        val upgrades = MutableStateFlow<Pair<Int, List<ArrService.Wanted>>?>(null)
        val calendar = MutableStateFlow<List<ArrService.Wanted>?>(null)
        val history = MutableStateFlow<List<ArrService.Event>?>(null)
        val blocked = MutableStateFlow<Pair<Int, List<ArrService.Blocked>>?>(null)
        val system = MutableStateFlow<ArrService.Sys?>(null)
        val tasks = MutableStateFlow<List<ArrService.Task>>(emptyList())
        val profiles = MutableStateFlow<Map<Int, String>>(emptyMap())
        val folders = MutableStateFlow<List<ArrService.Folder>>(emptyList())
        val failed = MutableStateFlow(false)
        /** The jobs being followed and the ones just ended, by what they are about ([follow]). */
        val jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
        /** For a show's cover, asked of Sonarr with its key. */
        var auth: ArrAuth? = null
        var libraryAt = 0L
    }

    private val sides = mapOf(Kind.Radarr to Side(), Kind.Sonarr to Side())
    fun side(kind: Kind): Side = sides.getValue(kind)

    private suspend fun auth(kind: Kind): ArrAuth? = store.current().let { if (kind == Kind.Radarr) it.radarr else it.sonarr }.also { side(kind).auth = it }

    /** A read that says whether it was answered. */
    private suspend fun <T> read(kind: Kind, into: MutableStateFlow<T?>, get: suspend (ArrAuth) -> T?) {
        val a = auth(kind) ?: return
        val got = runCatching { get(a) }.getOrNull()
        // (A read cut short by moving on isn't a server that didn't answer: "didn't answer just now" flashed up.)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        side(kind).failed.value = got == null
        if (got != null) into.value = got
    }

    /** The library, from what's kept (ten minutes) or read again with [force] (not within 30 seconds of the last read). */
    suspend fun loadLibrary(kind: Kind, force: Boolean = false) {
        val s = side(kind)
        val a = auth(kind) ?: return
        val again = force && System.currentTimeMillis() - s.libraryAt > 30_000
        read(kind, s.library) { arr.library(it, kind, again) }
        if (s.library.value != null) s.libraryAt = System.currentTimeMillis()
        if (s.profiles.value.isEmpty()) s.profiles.value = arr.profileNames(a)
        if (s.folders.value.isEmpty()) s.folders.value = arr.folders(a)
    }

    suspend fun loadDownloads(kind: Kind) = read(kind, side(kind).downloads) { arr.queue(it, kind) }
    suspend fun loadMissing(kind: Kind) = read(kind, side(kind).missing) { arr.missing(it, kind) }
    suspend fun loadUpgrades(kind: Kind) = read(kind, side(kind).upgrades) { arr.missing(it, kind, upgrades = true) }
    suspend fun loadCalendar(kind: Kind) = read(kind, side(kind).calendar) { arr.calendar(it, kind) }
    suspend fun loadHistory(kind: Kind) = read(kind, side(kind).history) { arr.history(it, kind) }
    suspend fun loadBlocked(kind: Kind) = read(kind, side(kind).blocked) { arr.blocklist(it, kind) }
    suspend fun loadSystem(kind: Kind) {
        read(kind, side(kind).system) { arr.system(it) }
        auth(kind)?.let { side(kind).tasks.value = arr.tasks(it) }
    }

    /** A show's cover address at Sonarr ([Side.auth] gives its key for the header). */
    fun cover(kind: Kind, id: Int): String? = side(kind).auth?.let { arr.cover(it, id) }

    /** One title read again after something about it changed: its line shows it without the whole library being read. */
    suspend fun reread(kind: Kind, id: Int) {
        val a = auth(kind) ?: return
        val got = runCatching { arr.item(a, kind, id) }.getOrNull() ?: return
        val s = side(kind)
        s.library.value = s.library.value?.let { l -> if (l.any { it.id == id }) l.map { if (it.id == id) got else it } else l + got }
    }

    /** Does [what] and gives the words for it: [done] when it took, else that it didn't. */
    private suspend fun act(kind: Kind, name: String, done: String, what: suspend (ArrAuth) -> Boolean): String {
        val a = auth(kind) ?: return "${kind.label} isn't set up."
        return if (runCatching { what(a) }.getOrDefault(false)) "$name: $done" else "$name: ${kind.label} didn't do that."
    }

    suspend fun lookup(kind: Kind, term: String): List<ArrService.Found>? = auth(kind)?.let { a -> runCatching { arr.lookup(a, kind, term) }.getOrNull() }

    suspend fun add(kind: Kind, f: ArrService.Found, c: ArrService.AddChoice): String {
        val a = auth(kind) ?: return "${kind.label} isn't set up."
        val (id, why) = runCatching { arr.add(a, kind, f, c) }.getOrDefault(null to "no answer")
        if (id != null) reread(kind, id)
        return if (why == null) "${f.title}: added to ${kind.label}" + (if (c.searchNow && c.monitor != "none") ", and it's searching." else ".") else "${f.title}: not added. ${kind.label} says: $why"
    }

    suspend fun setProfile(i: ArrService.Item, profileId: Int, name: String) = act(i.kind, i.title, "quality profile is now $name.") { arr.edit(it, i.kind, i.id, profileId = profileId) }
    suspend fun move(i: ArrService.Item, folder: String) = act(i.kind, i.title, "moving to $folder.") { arr.edit(it, i.kind, i.id, folder = folder) }
    suspend fun refresh(i: ArrService.Item) = act(i.kind, i.title, "being read again.") { arr.refresh(it, i.kind, i.id) }
    suspend fun rename(i: ArrService.Item) = act(i.kind, i.title, "files are being renamed.") { arr.rename(it, i.kind, i.id) }
    suspend fun deleteFilmFile(i: ArrService.Item) = act(i.kind, i.title, "file deleted.") { arr.deleteFilmFile(it, i.id) }
    suspend fun delete(i: ArrService.Item, files: Boolean): String {
        val a = auth(i.kind) ?: return "${i.kind.label} isn't set up."
        if (!runCatching { arr.delete(a, i.kind, i.id, files) }.getOrDefault(false)) return "${i.title}: ${i.kind.label} didn't do that."
        val s = side(i.kind)
        s.library.value = s.library.value?.filter { it.id != i.id }
        s.missing.value = s.missing.value?.let { (n, l) -> l.filter { it.titleId != i.id }.let { kept -> (n - (l.size - kept.size)) to kept } }
        s.upgrades.value = s.upgrades.value?.let { (n, l) -> l.filter { it.titleId != i.id }.let { kept -> (n - (l.size - kept.size)) to kept } }
        s.calendar.value = s.calendar.value?.filter { it.titleId != i.id }
        return "${i.title}: " + if (files) "removed, and its files deleted." else "removed. Its files are still on the disk."
    }

    suspend fun seasons(seriesId: Int): List<ArrService.Season>? = auth(Kind.Sonarr)?.let { a -> runCatching { arr.seasonList(a, seriesId) }.getOrNull() }
    suspend fun episodes(seriesId: Int, season: Int): List<ArrService.Episode>? = auth(Kind.Sonarr)?.let { a -> runCatching { arr.episodes(a, seriesId, season) }.getOrNull() }
    suspend fun searchSeason(name: String, seriesId: Int, season: Int) = act(Kind.Sonarr, name, "Sonarr is searching.") { arr.searchSeason(it, seriesId, season) }
    suspend fun searchEpisode(name: String, episodeId: Int) = act(Kind.Sonarr, name, "Sonarr is searching.") { arr.searchEpisode(it, episodeId) }
    suspend fun searchFilm(name: String, movieId: Int) = act(Kind.Radarr, name, "Radarr is searching.") { arr.search(it, Kind.Radarr, movieId) }
    suspend fun monitorSeason(name: String, seriesId: Int, season: Int, on: Boolean) =
        act(Kind.Sonarr, name, if (on) "watched for." else "no longer watched for.") { arr.monitorSeason(it, seriesId, season, on) }
    suspend fun monitorEpisode(name: String, episodeId: Int, on: Boolean) =
        act(Kind.Sonarr, name, if (on) "watched for." else "no longer watched for.") { arr.monitorEpisode(it, episodeId, on) }
    suspend fun deleteEpisodeFile(name: String, episodeId: Int) = act(Kind.Sonarr, name, "file deleted.") { arr.deleteEpisodeFile(it, episodeId) }

    suspend fun searchAll(kind: Kind, upgrades: Boolean) = act(kind, kind.label, "searching for all of them. This takes a while.") { arr.searchAll(it, kind, upgrades) }
    suspend fun unblock(kind: Kind, b: ArrService.Blocked) = act(kind, b.title, "that release can be used again.") { arr.unblock(it, b.id) }.also { loadBlocked(kind) }
    suspend fun markFailed(kind: Kind, e: ArrService.Event) = act(kind, e.title, "marked as failed. If ${kind.label} is set to, it looks for another release.") { arr.markFailed(it, e.id) }.also { loadHistory(kind) }
    suspend fun runTask(kind: Kind, t: ArrService.Task) = act(kind, t.name, "started.") { arr.runTask(it, t) }

    // ---- Control (2026-12-16): what's done from the pages runs here, so it outlives the menu that started it. ----

    enum class JobState { Running, Done, Nothing, Failed }

    /** A job given to Radarr / Sonarr and followed: [words] say where it stands, then how it ended. */
    data class Job(val name: String, val state: JobState, val words: String)

    private fun setJob(kind: Kind, key: String, job: Job?) {
        val f = side(kind).jobs
        f.value = if (job == null) f.value - key else f.value + (key to job)
    }

    /**
     * Does [what], tells its words ([tell]), then [after] (reading a list again). In this view model's scope: run in
     * a menu's own scope, the call was dropped half-way when the menu closed on the choice being made.
     */
    fun perform(tell: (String) -> Unit, after: suspend () -> Unit = {}, what: suspend () -> String) {
        viewModelScope.launch {
            tell(runCatching { what() }.getOrDefault("That didn't work."))
            runCatching { after() }
        }
    }

    /**
     * Gives Radarr / Sonarr a job ([start]: its number there, null when it wasn't taken) and follows it to its end:
     * asked after every 3 seconds, 40 times at most (two minutes), and not again once an ask goes unanswered. While
     * it runs and for a short while after, it's in [Side.jobs] under [key] ("t12" a title, "s12:3" a season, "e345"
     * an episode…), for its line and the page's strip to show. [result]: the ending in words, from the job's own last
     * message. [tell] is given the start and the ending; [after] then reads the lists again.
     */
    fun follow(
        kind: Kind, key: String, name: String, doing: String, tell: (String) -> Unit, after: suspend () -> Unit = {},
        result: (String?) -> Pair<JobState, String> = { JobState.Done to "done." }, start: suspend (ArrService, ArrAuth) -> Int?,
    ) {
        viewModelScope.launch {
            val a = auth(kind)
            if (a == null) { tell("${kind.label} isn't set up."); return@launch }
            if (side(kind).jobs.value[key]?.state == JobState.Running) { tell("$name: that's already running."); return@launch }
            setJob(kind, key, Job(name, JobState.Running, doing))
            tell("$name: $doing")
            val id = runCatching { start(arr, a) }.getOrNull()
            var end: Pair<JobState, String>? = if (id == null) JobState.Failed to "${kind.label} didn't take that." else null
            var asks = 0
            while (end == null && id != null && asks < 40) {
                kotlinx.coroutines.delay(3_000)
                asks++
                val s = runCatching { arr.commandState(a, id) }.getOrNull()
                end = when {
                    s == null -> JobState.Failed to "lost touch with ${kind.label}. It may still be running there."
                    s.status == "completed" -> if (s.result == "unsuccessful") JobState.Failed to "${kind.label} couldn't finish it." else result(s.message)
                    s.status in setOf("failed", "aborted", "cancelled", "orphaned") -> JobState.Failed to "${kind.label} couldn't finish it."
                    else -> null
                }
                if (end == null && s?.status == "queued" && asks == 2) setJob(kind, key, Job(name, JobState.Running, "waiting its turn at ${kind.label}…"))
            }
            val ended = end ?: (JobState.Nothing to "still running at ${kind.label} after two minutes. Look again in a while.")
            val last = Job(name, ended.first, ended.second)
            setJob(kind, key, last)
            tell("$name: ${ended.second}")
            runCatching { after() }
            // (Its ending stays on show for a while, then its line goes back to what it says of itself.)
            kotlinx.coroutines.delay(25_000)
            if (side(kind).jobs.value[key] === last) setJob(kind, key, null)
        }
    }

    /** The lists a finished job may have changed, read again (the ones already on hand only). */
    suspend fun rereadLists(kind: Kind) {
        val s = side(kind)
        loadDownloads(kind)
        if (s.missing.value != null) loadMissing(kind)
        if (s.upgrades.value != null) loadUpgrades(kind)
    }

    suspend fun queueItems(kind: Kind, only: Set<Int>?, titleId: Int?): List<ArrService.QueueItem>? = auth(kind)?.let { a -> runCatching { arr.queueItems(a, kind, only, titleId) }.getOrNull() }
    suspend fun removeOne(kind: Kind, q: ArrService.QueueItem, blocklist: Boolean, searchAgain: Boolean) = act(
        kind, q.release, if (!blocklist) "download removed." else if (searchAgain) "removed and blocked. ${kind.label} looks for another release." else "removed and blocked. Nothing else is fetched in its place.",
    ) { arr.removeOne(it, q.id, blocklist, searchAgain) }
    suspend fun grabNow(kind: Kind, q: ArrService.QueueItem) = act(kind, q.release, "sent to the download client now.") { arr.grabNow(it, q.id) }

    /** Has a chosen release downloaded: the answer's number (0: none; 404: the search has to be made again) and their words when refused. */
    suspend fun grab(kind: Kind, r: ArrService.Release): Pair<Int, String?> = auth(kind)?.let { a -> runCatching { arr.grabAnswer(a, r) }.getOrNull() } ?: (0 to null)

    suspend fun episodesWithFiles(seriesId: Int, season: Int): List<ArrService.Episode>? = auth(Kind.Sonarr)?.let { a -> runCatching { arr.episodesWithFiles(a, seriesId, season) }.getOrNull() }
    suspend fun coming(seriesId: Int): List<ArrService.Coming>? = auth(Kind.Sonarr)?.let { a -> runCatching { arr.coming(a, seriesId) }.getOrNull() }
    suspend fun stepsAbove(kind: Kind, profile: String?): List<ArrService.Step> = auth(kind)?.let { a -> runCatching { arr.stepsAbove(a, profile) }.getOrNull() }.orEmpty()
    suspend fun filmAtTarget(movieId: Int): Boolean? = auth(Kind.Radarr)?.let { a -> runCatching { arr.filmAtTarget(a, movieId) }.getOrNull() }
    suspend fun titleHistory(kind: Kind, id: Int): List<ArrService.Event>? = auth(kind)?.let { a -> runCatching { arr.titleHistory(a, kind, id) }.getOrNull() }
    suspend fun monitorScheme(name: String, seriesId: Int, scheme: String, words: String) = act(Kind.Sonarr, name, words) { arr.monitorScheme(it, seriesId, scheme) }
    /** Watched for or not, by the title's id alone (a line that isn't a library line: a download, a missing film). */
    suspend fun monitorTitle(kind: Kind, name: String, id: Int, on: Boolean) = act(kind, name, if (on) "watched for." else "no longer watched for.") { arr.monitor(it, kind, id, on) }
}
