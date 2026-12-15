package io.github.petebutty.viewarr.data.remote.services

import io.github.petebutty.viewarr.data.accounts.SeerrAuth
import io.github.petebutty.viewarr.data.media.MediaType
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Seerr (Overseerr / Jellyseerr): request a film or show so the server's Radarr / Sonarr fetch it, and see whether it's
 * already been asked for. Authenticated with the Seerr API key (Settings → General in Seerr).
 */
@Singleton
class SeerrService @Inject constructor(private val http: HttpJson) {

    /** Where a title stands on Seerr. */
    enum class Status(val label: String) {
        None("Request on Seerr"),
        Pending("Requested · waiting for approval"),
        // (Approved and handed to Radarr / Sonarr, which is looking out for it: nothing need be coming down yet, e.g.
        // a film that isn't out. It said "downloading" for all of these. 2026-12-15.)
        Processing("Requested · waiting for a release"),
        Downloading("Requested · downloading"),
        Partial("Partly available · request the rest"),
        Available("Already available"),
    }

    private fun h(a: SeerrAuth) = a.cookie?.let { mapOf("Cookie" to it) } ?: mapOf("X-Api-Key" to a.apiKey)

    /**
     * After a call that any signed-in user may make: the sign-in no longer accepted (a key Seerr refuses; a user's
     * session run out, which Seerr answers with 403) goes to the (i) button, and is cleared once it works again.
     */
    private fun check(a: SeerrAuth, code: Int) {
        if (code == 401 || (a.cookie != null && code == 403)) io.github.petebutty.viewarr.data.accounts.AccountAlerts.raise("seerr", "Seerr",
            if (a.cookie != null) "Seerr has signed this TV out (it does after about a month), so requests and their status are missing. Sign in to Seerr again."
            else "Seerr no longer accepts this TV's API key, so requests and their status are missing.")
        else if (code in 200..299) io.github.petebutty.viewarr.data.accounts.AccountAlerts.working("seerr")
    }

    /** The addresses to try for what was typed: as it is, then with Seerr's usual port. */
    private fun candidates(input: String): List<String> {
        val raw = input.trim().trimEnd('/')
        val withScheme = if (raw.contains("://")) listOf(raw) else listOf("http://$raw", "https://$raw")
        val hostOnly = !raw.substringAfter("://").contains(':') && !raw.substringAfter("://").contains('/')
        return withScheme + if (hostOnly) withScheme.map { "$it:5055" } else emptyList()
    }

    /**
     * Signs in as one of Seerr's users: a local account (email and password), else the Jellyfin / Emby account
     * Jellyseerr signs people in with (user name and password). Requests are then made, and seen, as that person.
     * The password isn't kept: only the session Seerr hands back.
     */
    suspend fun connectUser(input: String, user: String, password: String): Result<SeerrAuth> {
        if (input.isBlank()) return Result.failure(IllegalStateException("Enter your Seerr address."))
        if (user.isBlank() || password.isEmpty()) return Result.failure(IllegalStateException("Enter your Seerr user name (or email) and password, or its API key."))
        var reached = false
        for (url in candidates(input)) {
            val tries = listOf(
                "$url/api/v1/auth/local" to buildJsonObject { put("email", user.trim()); put("password", password) },
                "$url/api/v1/auth/jellyfin" to buildJsonObject { put("username", user.trim()); put("password", password) },
            )
            for ((at, body) in tries) {
                val (r, cookie) = runCatching { http.postForCookie(at, body, "connect.sid") }.getOrNull() ?: continue
                reached = true
                if (r.code in 200..299 && cookie != null) {
                    val who = r.body.str("displayName") ?: r.body.str("username") ?: r.body.str("jellyfinUsername") ?: r.body.str("email") ?: user.trim()
                    return Result.success(SeerrAuth(url, "", who, cookie))
                }
            }
            if (reached) break
        }
        return Result.failure(IllegalStateException(if (reached) "Seerr didn't accept that user name and password." else "Couldn't reach Seerr at that address. Check it (Seerr usually uses port 5055)."))
    }

    /** Seerr / Overseerr / Jellyseerr on the home network (port 5055, confirmed by its public status endpoint). */
    suspend fun discover(): List<String> = lanScan(5055) { url ->
        val r = withTimeoutOrNull(3_000) { runCatching { http.get("$url/api/v1/status") }.getOrNull() }
        url.takeIf { r?.ok == true && !r.body.str("version").isNullOrBlank() }
    }

    /** The address as typed, then with Seerr's usual port: the first one that answers with this key wins. */
    suspend fun connect(input: String, apiKey: String): Result<SeerrAuth> {
        val raw = input.trim().trimEnd('/')
        if (raw.isEmpty()) return Result.failure(IllegalStateException("Enter your Seerr address."))
        if (apiKey.isBlank()) return Result.failure(IllegalStateException("Enter your Seerr API key, or a Seerr user name and password."))
        val withScheme = if (raw.contains("://")) listOf(raw) else listOf("http://$raw", "https://$raw")
        val hostOnly = !raw.substringAfter("://").contains(':') && !raw.substringAfter("://").contains('/')
        val candidates = withScheme + if (hostOnly) withScheme.map { "$it:5055" } else emptyList()
        var refused = false
        for (url in candidates) {
            val r = runCatching { http.get("$url/api/v1/auth/me", mapOf("X-Api-Key" to apiKey.trim())) }.getOrNull() ?: continue
            when {
                r.code in 200..299 -> {
                    val who = r.body.str("displayName") ?: r.body.str("username") ?: r.body.str("email")
                    return Result.success(SeerrAuth(url, apiKey.trim(), who))
                }
                r.code == 401 || r.code == 403 -> refused = true
            }
        }
        return Result.failure(IllegalStateException(if (refused) "Seerr didn't accept that API key. Copy it from Seerr → Settings → General." else "Couldn't reach Seerr at that address. Check it (Seerr usually uses port 5055)."))
    }

    suspend fun status(a: SeerrAuth, type: MediaType, tmdbId: Int): Status {
        val path = if (type == MediaType.Movie) "movie" else "tv"
        val r = runCatching { http.get("${a.url}/api/v1/$path/$tmdbId", h(a)) }.getOrNull() ?: return Status.None
        // (An API key: 401 only, a 403 on requests is a Seerr permission, not the key. The (i) button.)
        check(a, r.code)
        if (r.code !in 200..299) return Status.None
        val info = r.body.child("mediaInfo") ?: return Status.None
        return statusOf(info.int("status")).takeIf { it != Status.None }
            ?: if ((info.child("requests") as? JsonArray)?.isNotEmpty() == true) Status.Pending else Status.None
    }

    /**
     * Where a title stands on Seerr in each quality: [hd] the ordinary copy (1080p), [uhd] the 4K one; [uhd] null when
     * this Seerr has no 4K server for that kind of title (Seerr → Settings → Radarr / Sonarr: a 4K server).
     */
    data class Both(val hd: Status, val uhd: Status?)

    /** Whether each Seerr (by address) takes 4K requests for films / shows, asked once while the app runs. */
    private val fourK = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Boolean>>()
    private suspend fun has4k(a: SeerrAuth, type: MediaType): Boolean {
        val got = fourK[a.url] ?: run {
            val r = runCatching { http.get("${a.url}/api/v1/settings/public", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return false
            fun on(key: String) = (r.body.child(key) as? JsonPrimitive)?.content == "true"
            (on("movie4kEnabled") to on("series4kEnabled")).also { fourK[a.url] = it }
        }
        return if (type == MediaType.Movie) got.first else got.second
    }

    /** As [status], for the ordinary copy and (where this Seerr has 4K) the 4K one. Seerr is asked: it knows what's on the server it looks after. */
    suspend fun statusBoth(a: SeerrAuth, type: MediaType, tmdbId: Int): Both {
        val uhdOn = has4k(a, type)
        val none = Both(Status.None, if (uhdOn) Status.None else null)
        val path = if (type == MediaType.Movie) "movie" else "tv"
        val r = runCatching { http.get("${a.url}/api/v1/$path/$tmdbId", h(a)) }.getOrNull() ?: return none
        check(a, r.code)
        if (r.code !in 200..299) return none
        val info = r.body.child("mediaInfo") ?: return none
        // (Asked for but not yet picked up: the status is still "unknown", the request is in its list.)
        fun asked(uhd: Boolean) = info.array("requests").any { ((it.child("is4k") as? JsonPrimitive)?.content == "true") == uhd }
        // (Downloading: only when Seerr lists something coming down for it, from Radarr's / Sonarr's queue.)
        fun coming(uhd: Boolean) = info.array(if (uhd) "downloadStatus4k" else "downloadStatus").isNotEmpty()
        fun of(code: Int?, uhd: Boolean) = statusOf(code).takeIf { it != Status.None }?.let { if (it == Status.Processing && coming(uhd)) Status.Downloading else it }
            ?: if (asked(uhd)) Status.Pending else Status.None
        return Both(of(info.int("status"), false), if (uhdOn) of(info.int("status4k"), true) else null)
    }

    /** Seerr media status: 1 unknown, 2 pending, 3 processing, 4 partly available, 5 available. */
    private fun statusOf(code: Int?) = when (code) {
        5 -> Status.Available
        4 -> Status.Partial
        3 -> Status.Processing
        2 -> Status.Pending
        else -> Status.None
    }

    /** A show's seasons on Seerr: number, name, episodes, and whether each is already there or asked for. */
    data class Season(val number: Int, val name: String, val episodes: Int, val status: Status)

    suspend fun seasons(a: SeerrAuth, tmdbId: Int): List<Season> {
        val r = runCatching { http.get("${a.url}/api/v1/tv/$tmdbId", h(a)) }.getOrNull()?.takeIf { it.code in 200..299 } ?: return emptyList()
        val have = r.body.child("mediaInfo").array("seasons").associate { (it.int("seasonNumber") ?: -1) to (it.int("status") ?: 1) }
        return r.body.array("seasons").mapNotNull { s ->
            val n = s.int("seasonNumber")?.takeIf { it > 0 } ?: return@mapNotNull null
            Season(n, s.str("name") ?: "Season $n", s.int("episodeCount") ?: 0, statusOf(have[n]))
        }
    }

    /** Asks Seerr for the title (shows: [seasons], or every season). Returns a message to show. */
    suspend fun request(a: SeerrAuth, type: MediaType, tmdbId: Int, seasons: List<Int>? = null, uhd: Boolean = false): Pair<Boolean, String> {
        val body = buildJsonObject {
            put("mediaType", if (type == MediaType.Movie) "movie" else "tv")
            put("mediaId", tmdbId)
            if (uhd) put("is4k", true)
            if (type == MediaType.Show) {
                if (seasons.isNullOrEmpty()) put("seasons", JsonPrimitive("all"))
                else put("seasons", buildJsonArray { seasons.forEach { add(JsonPrimitive(it)) } })
            }
        }
        val r = runCatching { http.post("${a.url}/api/v1/request", body, h(a)) }.getOrNull()
            ?: return false to "Couldn't reach Seerr."
        return when {
            r.code in 200..299 -> true to (if (uhd) "Requested in 4K on Seerr." else "Requested on Seerr.")
            r.code == 409 -> true to (if (uhd) "Already requested in 4K on Seerr." else "Already requested on Seerr.")
            r.code == 403 -> false to "Seerr says this user can't make requests."
            else -> false to (r.body.str("message") ?: "Seerr couldn't make the request (${r.code}).")
        }
    }

    // ------------------------------------------------------------------ the requests made

    /**
     * One request on Seerr: what was asked for ([uhd]: its 4K copy), by whom, and where it stands ([state]: Pending
     * waiting for approval, Processing waiting for a release, Downloading with [percent] done, Partial / Available
     * arrived).
     */
    data class Asked(
        val id: Int, val type: MediaType, val tmdbId: Int, val uhd: Boolean, val state: Status, val by: String?, val percent: Int?,
        /** While downloading, how long is left as the download client reckons ("14 min left"); null when it doesn't say. */
        val left: String?,
        val title: String, val year: Int?, val releaseDate: String?, val poster: String?, val backdrop: String?, val overview: String?,
        /** When it was asked for (ms); null when Seerr doesn't say. */
        val at: Long? = null,
        /** The title's own id in Radarr / Sonarr, once Seerr has sent it there (for searching again). */
        val serviceId: Int? = null,
        val tvdbId: Int? = null,
    )

    private class Title(val title: String, val date: String?, val poster: String?, val backdrop: String?, val overview: String?)
    /** Titles' names and pictures as Seerr gave them, kept while the app runs (a request only carries the TMDB id). */
    private val titles = java.util.concurrent.ConcurrentHashMap<String, Title>()

    private suspend fun titleOf(a: SeerrAuth, type: MediaType, tmdbId: Int): Title? {
        val key = "${type.name}:$tmdbId"
        titles[key]?.let { return it }
        val r = runCatching { http.get("${a.url}/api/v1/${if (type == MediaType.Movie) "movie" else "tv"}/$tmdbId", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        fun img(path: String?, size: String) = path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/$size$it" }
        val name = r.body.str("title") ?: r.body.str("name") ?: return null
        return Title(name, (r.body.str("releaseDate") ?: r.body.str("firstAirDate"))?.takeIf { it.length >= 10 }?.take(10),
            img(r.body.str("posterPath"), "w500"), img(r.body.str("backdropPath"), "w1280"), r.body.str("overview")).also { titles[key] = it }
    }

    /**
     * The newest 40 requests this sign-in may see (its API key or an admin: everyone's; a user: their own), declined
     * ones left out. Null: Seerr didn't answer.
     */
    suspend fun requests(a: SeerrAuth): List<Asked>? {
        val r = runCatching { http.get("${a.url}/api/v1/request?take=40&skip=0&sort=added&filter=all", h(a)) }.getOrNull() ?: return null
        check(a, r.code)
        if (!r.ok) return null
        val limit = kotlinx.coroutines.sync.Semaphore(6)
        return kotlinx.coroutines.coroutineScope {
            r.body.array("results").map { q ->
                async {
                    val media = q.child("media")
                    val type = if (media.str("mediaType") == "tv") MediaType.Show else MediaType.Movie
                    val tmdb = media.int("tmdbId") ?: return@async null
                    val id = q.int("id") ?: return@async null
                    val uhd = (q.child("is4k") as? JsonPrimitive)?.content == "true"
                    // (The request itself: 1 waiting for approval, 2 approved, 3 declined.)
                    val asked = q.int("status")
                    if (asked == 3) return@async null
                    val coming = media.array(if (uhd) "downloadStatus4k" else "downloadStatus")
                    val size = coming.sumOf { (it.child("size") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0 }
                    val left = coming.sumOf { (it.child("sizeLeft") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0 }
                    // Something on its way always shows as downloading, whatever else Seerr says of the title (2026-12-15):
                    // a show with some episodes in ("partly available"), or one Seerr counts as available because
                    // another server has it, while this request's copy is still coming down.
                    val state = when {
                        asked == 1 -> Status.Pending
                        coming.isNotEmpty() -> Status.Downloading
                        else -> when (statusOf(media.int(if (uhd) "status4k" else "status"))) {
                            Status.Available -> Status.Available
                            Status.Partial -> Status.Partial
                            else -> Status.Processing
                        }
                    }
                    // (Radarr's / Sonarr's "timeLeft": "00:14:32", days first when over a day, "1.02:00:00". The longest of its parts.)
                    val minutes = coming.mapNotNull { c ->
                        val t = c.str("timeLeft")?.substringBefore('.', "")?.let { d -> if (d.isEmpty() || d.contains(':')) null else d.toIntOrNull() }
                        val clock = c.str("timeLeft")?.let { s -> if (s.substringBefore(':').contains('.')) s.substringAfter('.') else s }?.split(':')?.mapNotNull { it.substringBefore('.').toIntOrNull() }
                        if (clock == null || clock.size < 3) null else (t ?: 0) * 1440 + clock[0] * 60 + clock[1]
                    }.maxOrNull()
                    val leftText = minutes?.takeIf { state == Status.Downloading }?.let { m -> 
                        // (Over a week: a stalled or queued download's guess, not worth showing.)
                        if (m < 1) "under a minute left" else if (m < 60) "$m min left" else if (m < 48 * 60) "${m / 60} h ${m % 60} min left"
                        else if (m <= 7 * 1440) "${m / 1440} days left" else null }
                    val t = limit.withPermit { titleOf(a, type, tmdb) } ?: return@async null
                    val by = q.child("requestedBy").let { u -> u.str("displayName") ?: u.str("username") ?: u.str("jellyfinUsername") ?: u.str("plexUsername") }
                    Asked(id, type, tmdb, uhd, state, by, if (state == Status.Downloading && size > 0) (((size - left) / size) * 100).toInt().coerceIn(0, 100) else null, leftText,
                        t.title, t.date?.take(4)?.toIntOrNull(), t.date, t.poster, t.backdrop, t.overview)
                        .copy(at = q.str("createdAt")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() },
                            serviceId = media.int(if (uhd) "externalServiceId4k" else "externalServiceId"), tvdbId = media.int("tvdbId"))
                }
            }.mapNotNull { it.await() }
        }
    }

    /** Approves, declines or cancels (deletes) request [id]. Returns a message to show. */
    suspend fun act(a: SeerrAuth, id: Int, what: String): Pair<Boolean, String> {
        val r = runCatching {
            if (what == "cancel") http.delete("${a.url}/api/v1/request/$id", h(a)) else http.post("${a.url}/api/v1/request/$id/$what", null, h(a))
        }.getOrNull() ?: return false to "Couldn't reach Seerr."
        return when {
            r.code in 200..299 -> true to when (what) { "approve" -> "Approved."; "decline" -> "Declined."; else -> "Request cancelled." }
            r.code == 403 -> false to "Seerr says this sign-in isn't allowed to do that."
            else -> false to (r.body.str("message") ?: "Seerr couldn't do that (${r.code}).")
        }
    }
}
