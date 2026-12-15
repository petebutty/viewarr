package io.github.petebutty.viewarr.data.remote.services

import io.github.petebutty.viewarr.data.accounts.ArrAuth
import io.github.petebutty.viewarr.data.media.MediaType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Radarr and Sonarr (2026-12-15): what they're downloading, as they tell it themselves (Seerr only passes it on
 * when its "Enable Scan" is on, and only for what was requested through it), with what's gone wrong (stalled, failed,
 * finished but not imported and why); searching again for a title; taking a download off, or off and never again
 * (so another release is picked). Each is set up with its address and API key (Settings → Sign-ins), and is an
 * admin's tool: it changes what's on the server.
 */
@Singleton
class ArrService @Inject constructor(private val http: HttpJson) {
    enum class Kind(val label: String, val port: Int, val type: MediaType) {
        Radarr("Radarr", 7878, MediaType.Movie), Sonarr("Sonarr", 8989, MediaType.Show)
    }

    private fun h(a: ArrAuth) = mapOf("X-Api-Key" to a.apiKey)

    /** The addresses to try for what was typed: as it is, then with its usual port. */
    private fun candidates(kind: Kind, input: String): List<String> {
        val raw = input.trim().trimEnd('/')
        val withScheme = if (raw.contains("://")) listOf(raw) else listOf("http://$raw", "https://$raw")
        val hostOnly = !raw.substringAfter("://").contains(':') && !raw.substringAfter("://").contains('/')
        return withScheme + if (hostOnly) withScheme.map { "$it:${kind.port}" } else emptyList()
    }

    suspend fun connect(kind: Kind, input: String, apiKey: String): Result<ArrAuth> {
        if (input.isBlank()) return Result.failure(IllegalStateException("Enter your ${kind.label} address."))
        if (apiKey.isBlank()) return Result.failure(IllegalStateException("Enter your ${kind.label} API key (${kind.label} → Settings → General)."))
        var refused = false
        var other: String? = null
        for (url in candidates(kind, input)) {
            val r = runCatching { http.get("$url/api/v3/system/status", mapOf("X-Api-Key" to apiKey.trim())) }.getOrNull() ?: continue
            if (r.code == 401) { refused = true; continue }
            if (!r.ok) continue
            val app = r.body.str("appName")
            if (app != null && !app.equals(kind.label, ignoreCase = true)) { other = app; continue }
            return Result.success(ArrAuth(url, apiKey.trim()))
        }
        return Result.failure(IllegalStateException(when {
            other != null -> "That address is $other, not ${kind.label}."
            refused -> "${kind.label} didn't accept that API key."
            else -> "Couldn't reach ${kind.label} at that address. Check it (${kind.label} usually uses port ${kind.port})."
        }))
    }

    enum class State { Problem, Downloading, Importing, Queued, Paused }

    /**
     * What's coming down for one film or one show (a show's episodes together: [count] of them). [titleId]: the
     * film's / show's id in Radarr / Sonarr; [queueIds]: its entries in the queue. [problem]: why it's stuck, in
     * Radarr's / Sonarr's own words.
     */
    data class Download(
        val kind: Kind, val titleId: Int, val queueIds: List<Int>, val tmdbId: Int?, val tvdbId: Int?, val title: String, val year: Int?, val poster: String?,
        val count: Int, val percent: Int?, val minutes: Int?, val state: State, val problem: String?,
    )

    /** "00:14:32", days first when over a day ("1.02:00:00"), as minutes. */
    private fun minutes(left: String?): Int? {
        left ?: return null
        val days = if (left.substringBefore(':').contains('.')) left.substringBefore('.').toIntOrNull() ?: 0 else 0
        val clock = (if (left.substringBefore(':').contains('.')) left.substringAfter('.') else left).split(':').mapNotNull { it.substringBefore('.').toIntOrNull() }
        return if (clock.size < 3) null else days * 1440 + clock[0] * 60 + clock[1]
    }

    /** The queue, a line a title, what needs looking at first. Null: it didn't answer. */
    suspend fun queue(a: ArrAuth, kind: Kind): List<Download>? {
        val film = kind == Kind.Radarr
        val r = runCatching { http.get("${a.url}/api/v3/queue?page=1&pageSize=200&" + (if (film) "includeMovie=true" else "includeSeries=true&includeEpisode=false"), h(a)) }.getOrNull()
            ?.takeIf { it.ok } ?: return null
        class One(val id: Int, val size: Double, val left: Double, val minutes: Int?, val state: State, val problem: String?)
        val by = LinkedHashMap<Int, MutableList<One>>()
        val titles = HashMap<Int, kotlinx.serialization.json.JsonElement?>()
        for (q in r.body.array("records")) {
            val titleId = q.int(if (film) "movieId" else "seriesId") ?: continue
            val id = q.int("id") ?: continue
            titles.getOrPut(titleId) { q.child(if (film) "movie" else "series") }
            val tracked = q.str("trackedDownloadState").orEmpty()
            val health = q.str("trackedDownloadStatus").orEmpty()
            val status = q.str("status").orEmpty()
            val why = q.array("statusMessages").firstNotNullOfOrNull { m -> m.array("messages").firstNotNullOfOrNull { (it as? JsonPrimitive)?.content?.takeIf { s -> s.isNotBlank() } } }
                ?: q.str("errorMessage")?.takeIf { it.isNotBlank() }
            val state = when {
                status in setOf("failed", "warning") || tracked in setOf("failed", "failedPending", "importBlocked") || (health in setOf("warning", "error") && tracked == "importPending") -> State.Problem
                tracked == "importing" || tracked == "importPending" || status == "completed" -> State.Importing
                status == "paused" -> State.Paused
                status in setOf("queued", "delay") -> State.Queued
                else -> State.Downloading
            }
            fun num(k: String) = (q.child(k) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            by.getOrPut(titleId) { ArrayList() } += One(id, num("size"), num("sizeleft"), minutes(q.str("timeleft")), state,
                if (state == State.Problem) why ?: "${kind.label} reports a problem with this download." else null)
        }
        return by.map { (titleId, ones) ->
            val t = titles[titleId]
            val size = ones.sumOf { it.size }
            val left = ones.sumOf { it.left }
            Download(kind, titleId, ones.map { it.id }, t.int("tmdbId"), t.int("tvdbId"), t.str("title") ?: "Unknown title", t.int("year")?.takeIf { it > 0 },
                t.array("images").firstOrNull { it.str("coverType") == "poster" }?.let { it.str("remoteUrl") ?: it.str("url")?.takeIf { u -> u.startsWith("http") } },
                ones.size, if (size > 0) (((size - left) / size) * 100).toInt().coerceIn(0, 100) else null,
                ones.filter { it.state == State.Downloading }.mapNotNull { it.minutes }.maxOrNull(),
                ones.minOf { it.state }, ones.firstNotNullOfOrNull { it.problem })
        }.sortedBy { it.state }
    }

    /** Has Radarr / Sonarr look for the film / show again, by its own rules. */
    suspend fun search(a: ArrAuth, kind: Kind, titleId: Int): Boolean {
        val body = buildJsonObject {
            if (kind == Kind.Radarr) { put("name", "MoviesSearch"); put("movieIds", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(titleId)) }) }
            else { put("name", "SeriesSearch"); put("seriesId", titleId) }
        }
        return runCatching { http.post("${a.url}/api/v3/command", body, h(a)) }.getOrNull()?.ok == true
    }

    /**
     * Takes a title's downloads off the queue and out of the download client, files and all. [blocklist]: that
     * release is never grabbed again, and another is looked for. Returns how many came off.
     */
    suspend fun remove(a: ArrAuth, queueIds: List<Int>, blocklist: Boolean): Int {
        var done = 0
        // (One at a time, and no more than 60: a whole show's season packs.)
        for (id in queueIds.take(60)) {
            val r = runCatching { http.delete("${a.url}/api/v3/queue/$id?removeFromClient=true&blocklist=$blocklist&skipRedownload=false", h(a)) }.getOrNull()
            if (r?.ok == true) done++
        }
        return done
    }
}
