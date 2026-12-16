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
        // (With the downloads Radarr / Sonarr couldn't match to a title: they're hidden unless asked for, and are the stuck ones.)
        val r = runCatching { http.get("${a.url}/api/v3/queue?page=1&pageSize=200&sortKey=timeleft&sortDirection=ascending&" +
            (if (film) "includeMovie=true&includeUnknownMovieItems=true" else "includeSeries=true&includeEpisode=false&includeUnknownSeriesItems=true"), h(a)) }.getOrNull()
            ?.takeIf { it.ok } ?: return null
        class One(val id: Int, val size: Double, val left: Double, val minutes: Int?, val state: State, val problem: String?)
        val by = LinkedHashMap<Int, MutableList<One>>()
        val titles = HashMap<Int, kotlinx.serialization.json.JsonElement?>()
        val unknown = HashMap<Int, String>()
        // (A season pack comes as a record an episode, all one download: counted, and taken off, once.)
        val seen = HashSet<String>()
        for (q in r.body.array("records")) {
            val id = q.int("id") ?: continue
            if (q.str("downloadId")?.takeIf { it.isNotBlank() }?.let { !seen.add(it) } == true) continue
            // (One not matched to a title: a line of its own, under its release name, with no title id (below 0).)
            val titleId = q.int(if (film) "movieId" else "seriesId")?.takeIf { it > 0 } ?: (-maxOf(1, kotlin.math.abs(id))).also { n -> unknown[n] = safe(q.str("title")) ?: "Unknown download" }
            if (titleId > 0) titles.getOrPut(titleId) { q.child(if (film) "movie" else "series") }
            val why = q.array("statusMessages").firstNotNullOfOrNull { m -> m.array("messages").firstNotNullOfOrNull { safe((it as? JsonPrimitive)?.content) } }
                ?: safe(q.str("errorMessage"))
            val state = stateOf(q)
            fun num(k: String) = (q.child(k) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            by.getOrPut(titleId) { ArrayList() } += One(id, num("size"), num("sizeleft"), minutes(q.str("timeleft")), state,
                if (state == State.Problem) why ?: "${kind.label} reports a problem with this download." else null)
        }
        return by.map { (titleId, ones) ->
            val t = titles[titleId]
            val size = ones.sumOf { it.size }
            val left = ones.sumOf { it.left }
            Download(kind, titleId, ones.map { it.id }, t.int("tmdbId"), t.int("tvdbId"), t.str("title") ?: unknown[titleId] ?: "Unknown title", t.int("year")?.takeIf { it > 0 },
                t.array("images").firstOrNull { it.str("coverType") == "poster" }?.let { it.str("remoteUrl") ?: it.str("url")?.takeIf { u -> u.startsWith("http") } },
                ones.size, if (size > 0) (((size - left) / size) * 100).toInt().coerceIn(0, 100) else null,
                ones.filter { it.state == State.Downloading }.mapNotNull { it.minutes }.maxOrNull(),
                ones.minOf { it.state }, ones.firstNotNullOfOrNull { it.problem } ?: "${kind.label} couldn't match this download to a ${if (film) "film" else "show"}.".takeIf { titleId < 0 })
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

    /**
     * A film / show as Radarr / Sonarr have it. [files]: what's on disk, in words. [seasons]: a show's (no specials).
     */
    data class Title(val kind: Kind, val id: Int, val title: String, val monitored: Boolean, val profile: String?, val files: String, val hasFile: Boolean, val seasons: List<Int>)

    /** Each one's quality profiles (id → name) and, for Sonarr, its shows by TMDB / TVDB id. Kept ten minutes. */
    private val profiles = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<Int, String>>>()
    /** Held back by Radarr / Sonarr, not yet with the download client. */
    private val HELD = setOf("delay", "fallback", "downloadClientUnavailable")
    private fun fresh(at: Long) = System.currentTimeMillis() - at < 10 * 60_000L

    /** Each profile's target (id → the picture height its cutoff asks for: 2160, 1080, 720…), read with their names. */
    private val targets = java.util.concurrent.ConcurrentHashMap<String, Map<Int, Int>>()

    /** The height of a profile's cutoff quality (a group's: its largest). Not the largest it allows: "Any" allows 4K but stops at SD. */
    private fun targetOf(p: kotlinx.serialization.json.JsonElement): Int {
        val cutoff = p.int("cutoff") ?: return 0
        fun height(q: kotlinx.serialization.json.JsonElement?) = q.child("quality").int("resolution") ?: 0
        for (it in p.child("items").asArray()) {
            if (it.child("quality").int("id") == cutoff) return height(it)
            if (it.int("id") == cutoff) return it.child("items").asArray().maxOfOrNull { q -> height(q) } ?: 0
        }
        return 0
    }

    /** A step up a title can be moved to: the profile [id] / [name], and the picture height it aims for. */
    data class Step(val id: Int, val name: String, val height: Int) {
        val label get() = when { height >= 2160 -> "4K"; height > 0 -> "${height}p"; else -> name }
    }

    /**
     * The quality profiles that aim higher than the one named [current] (a title's profile), lowest step first: what
     * "Upgrade to 4K" offers. Empty when its profile is already the highest, or isn't known.
     */
    suspend fun stepsAbove(a: ArrAuth, current: String?): List<Step> {
        val names = profileNames(a)
        val heights = targets[a.url].orEmpty()
        val now = names.entries.firstOrNull { it.value == current }?.key ?: return emptyList()
        val at = heights[now] ?: return emptyList()
        return names.mapNotNull { (id, name) -> (heights[id] ?: 0).takeIf { it > at }?.let { Step(id, name, it) } }.sortedWith(compareBy({ it.height }, { it.name }))
    }

    private suspend fun profileName(a: ArrAuth, id: Int?): String? {
        id ?: return null
        val known = profiles[a.url]?.takeIf { fresh(it.first) }?.second ?: run {
            val r = runCatching { http.get("${a.url}/api/v3/qualityprofile", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
            targets[a.url] = r.body.asArray().mapNotNull { p -> p.int("id")?.let { i -> i to targetOf(p) } }.toMap()
            r.body.asArray().mapNotNull { p -> p.int("id")?.let { i -> p.str("name")?.let { n -> i to n } } }.toMap().also { profiles[a.url] = System.currentTimeMillis() to it }
        }
        return known[id]
    }

    private suspend fun titleOf(a: ArrAuth, kind: Kind, j: kotlinx.serialization.json.JsonElement): Title? {
        val id = j.int("id") ?: return null
        fun gb(k: kotlinx.serialization.json.JsonElement?) = ((k as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0).let { b -> if (b <= 0) null else String.format(java.util.Locale.UK, "%.1f GB", b / 1_073_741_824.0) }
        val (files, has) = if (kind == Kind.Radarr) {
            val f = j.child("movieFile")
            if (j.child("hasFile")?.let { (it as? JsonPrimitive)?.content } == "true")
                listOfNotNull(f.child("quality").child("quality").str("name"), gb(f.child("size") ?: j.child("sizeOnDisk"))).joinToString(", ").ifBlank { "has a file" } to true
            else "no file yet" to false
        } else {
            val st = j.child("statistics")
            val got = st.int("episodeFileCount") ?: 0
            val of = st.int("episodeCount") ?: 0
            (if (got == 0) "no episodes yet" else listOfNotNull("$got of $of episodes", gb(st.child("sizeOnDisk"))).joinToString(", ")) to (got > 0)
        }
        return Title(kind, id, j.str("title") ?: "Unknown title", (j.child("monitored") as? JsonPrimitive)?.content == "true", profileName(a, j.int("qualityProfileId")), files, has,
            j.array("seasons").mapNotNull { it.int("seasonNumber") }.filter { it > 0 }.sorted())
    }

    /** The film / show with these ids, if Radarr / Sonarr has it. Null: it hasn't, or didn't answer. */
    suspend fun find(a: ArrAuth, kind: Kind, tmdbId: Int?, tvdbId: Int?): Title? {
        if (kind == Kind.Radarr) {
            tmdbId ?: return null
            val r = runCatching { http.get("${a.url}/api/v3/movie?tmdbId=$tmdbId", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
            return r.body.asArray().firstOrNull()?.let { titleOf(a, kind, it) }
        }
        if (tmdbId == null && tvdbId == null) return null
        // (Sonarr can only be asked by TVDB id; the app mostly knows a show's TMDB id, which each of Sonarr's shows carries.)
        val known = library(a, kind)?.firstOrNull { s -> (tvdbId != null && s.tvdbId == tvdbId) || (tmdbId != null && s.tmdbId == tmdbId) }?.id ?: return null
        return byId(a, kind, known)
    }

    /** The film / show by its own id there, read fresh. */
    suspend fun byId(a: ArrAuth, kind: Kind, id: Int): Title? {
        val r = runCatching { http.get("${a.url}/api/v3/${if (kind == Kind.Radarr) "movie" else "series"}/$id", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body?.let { titleOf(a, kind, it) }
    }

    /** Watched for (new and better releases are fetched) or left alone. */
    suspend fun monitor(a: ArrAuth, kind: Kind, id: Int, on: Boolean): Boolean {
        val body = buildJsonObject {
            put(if (kind == Kind.Radarr) "movieIds" else "seriesIds", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(id)) })
            put("monitored", on)
        }
        val ok = runCatching { http.put("${a.url}/api/v3/${if (kind == Kind.Radarr) "movie" else "series"}/editor", body, h(a)) }.getOrNull()?.ok == true
        // (So the kept library shows it, wherever it was changed from.)
        if (ok) item(a, kind, id)
        return ok
    }

    /**
     * One release an indexer has. [rejected]: why Radarr / Sonarr wouldn't pick it themselves (it can still be had).
     * [score]: its custom-format score there.
     */
    data class Release(
        val guid: String, val indexerId: Int, val name: String, val quality: String?, val bytes: Double, val ageDays: Int?, val indexer: String?,
        val torrent: Boolean, val seeders: Int?, val score: Int?, val languages: String?, val rejected: List<String>,
        /** [fullSeason]: a whole season in one download. [weight]: how good its quality is, as they rank it. */
        val fullSeason: Boolean = false, val weight: Int = 0,
    )

    /**
     * Has Radarr / Sonarr ask every indexer for the film, or for one season of the show, and gives what came back:
     * what they'd pick first, the ones they'd refuse last. Slow (up to a couple of minutes). Null: no answer.
     */
    suspend fun releases(a: ArrAuth, kind: Kind, titleId: Int, season: Int?, episodeId: Int? = null): List<Release>? {
        val q = if (kind == Kind.Radarr) "movieId=$titleId" else if (episodeId != null) "episodeId=$episodeId" else "seriesId=$titleId&seasonNumber=${season ?: 1}"
        val r = runCatching { http.get("${a.url}/api/v3/release?$q", h(a), slow = true) }.getOrNull()?.takeIf { it.ok } ?: return null
        class Ranked(val r: Release, val weight: Int)
        return r.body.asArray().mapNotNull { j ->
            val guid = j.str("guid") ?: return@mapNotNull null
            val indexerId = j.int("indexerId") ?: return@mapNotNull null
            Ranked(Release(guid, indexerId, j.str("title") ?: return@mapNotNull null, j.child("quality").child("quality").str("name"),
                (j.child("size") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0, j.int("age"), j.str("indexer"), j.str("protocol") == "torrent", j.int("seeders"),
                j.int("customFormatScore"), j.array("languages").mapNotNull { it.str("name") }.joinToString(", ").ifBlank { null },
                j.array("rejections").mapNotNull { (it as? JsonPrimitive)?.content ?: it.str("reason") }, flag(j, "fullSeason"), j.int("qualityWeight") ?: 0), j.int("qualityWeight") ?: 0)
        }.sortedWith(compareBy<Ranked> { it.r.rejected.isNotEmpty() }.thenByDescending { it.weight }.thenByDescending { it.r.score ?: 0 }.thenByDescending { it.r.bytes }).map { it.r }
    }

    /** Has Radarr / Sonarr download that release (one [releases] just gave: they remember it for half an hour). */
    suspend fun grab(a: ArrAuth, r: Release): Boolean {
        val body = buildJsonObject { put("guid", r.guid); put("indexerId", r.indexerId) }
        return runCatching { http.post("${a.url}/api/v3/release", body, h(a), slow = true) }.getOrNull()?.ok == true
    }

    /**
     * One film / show of the whole library, as little of it as a list line needs. [quality]: a film's file ("Bluray-1080p").
     * [episodes] / [episodesHave]: a show's aired, watched-for episodes and how many are on disk. [available]: a film that's out.
     */
    data class Item(
        val kind: Kind, val id: Int, val title: String, val sortTitle: String, val year: Int?, val tmdbId: Int?, val tvdbId: Int?, val monitored: Boolean,
        val hasFile: Boolean, val quality: String?, val bytes: Long, val profileId: Int?, val folder: String?, val added: Long?, val poster: String?,
        val episodes: Int, val episodesHave: Int, val available: Boolean,
        /** For finding, showing and ordering the library. [status]: theirs ("released", "continuing", "ended"…). [studio]: a film's studio, a show's network. [rating]: out of ten, 0 none. */
        val status: String? = null, val studio: String? = null, val runtime: Int = 0, val rating: Double = 0.0, val nextAiring: Long? = null, val seasons: Int = 0,
        val genres: List<String> = emptyList(), val originalTitle: String? = null, val certification: String? = null,
    ) {
        /** Watched for and not (all) there. */
        val missing: Boolean get() = monitored && if (kind == Kind.Radarr) !hasFile else episodesHave < episodes
    }

    private val libraries = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Item>>>()

    /**
     * Every film / show Radarr / Sonarr has. They give the lot in one answer (megabytes), so it's read as it arrives,
     * kept slim, and kept ten minutes; [force] reads it again. Null: no answer.
     */
    suspend fun library(a: ArrAuth, kind: Kind, force: Boolean = false): List<Item>? {
        if (!force) libraries[a.url]?.takeIf { fresh(it.first) }?.let { return it.second }
        val got = runCatching {
            http.stream("${a.url}/api/v3/${if (kind == Kind.Radarr) "movie" else "series"}", h(a)) { r ->
                val out = ArrayList<Item>(1200)
                r.beginArray()
                while (r.hasNext()) readItem(r, kind)?.let(out::add)
                r.endArray()
                out
            }
        }.getOrNull() ?: return null
        libraries[a.url] = System.currentTimeMillis() to got
        return got
    }

    /** One film / show read again (after something about it was changed), put into the kept library. Null: gone, or no answer. */
    suspend fun item(a: ArrAuth, kind: Kind, id: Int): Item? {
        val got = runCatching { http.stream("${a.url}/api/v3/${if (kind == Kind.Radarr) "movie" else "series"}/$id", h(a)) { r -> readItem(r, kind) } }.getOrNull() ?: return null
        libraries[a.url]?.let { (at, list) -> libraries[a.url] = at to (if (list.any { it.id == id }) list.map { if (it.id == id) got else it } else list + got) }
        return got
    }

    private fun readItem(r: android.util.JsonReader, kind: Kind): Item? {
        fun <T> orNull(read: () -> T): T? = if (r.peek() == android.util.JsonToken.NULL) { r.skipValue(); null } else read()
        var id = 0; var title: String? = null; var sort: String? = null; var year: Int? = null; var tmdb: Int? = null; var tvdb: Int? = null
        var monitored = false; var hasFile = false; var quality: String? = null; var bytes = 0L; var profile: Int? = null; var folder: String? = null
        var added: Long? = null; var poster: String? = null; var eps = 0; var have = 0; var available = true
        var status: String? = null; var studio: String? = null; var runtime = 0; var rating = 0.0; var nextAiring: Long? = null; var seasons = 0
        var original: String? = null; var certification: String? = null; val genres = ArrayList<String>(4)
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "id" -> id = orNull { r.nextInt() } ?: 0
            "title" -> title = orNull { r.nextString() }
            "sortTitle" -> sort = orNull { r.nextString() }
            "year" -> year = orNull { r.nextInt() }?.takeIf { it > 0 }
            "tmdbId" -> tmdb = orNull { r.nextInt() }?.takeIf { it > 0 }
            "tvdbId" -> tvdb = orNull { r.nextInt() }?.takeIf { it > 0 }
            "monitored" -> monitored = orNull { r.nextBoolean() } ?: false
            "hasFile" -> hasFile = orNull { r.nextBoolean() } ?: false
            "isAvailable" -> available = orNull { r.nextBoolean() } ?: true
            "sizeOnDisk" -> bytes = maxOf(bytes, orNull { r.nextLong() } ?: 0L)
            "qualityProfileId" -> profile = orNull { r.nextInt() }
            "rootFolderPath" -> folder = orNull { r.nextString() }
            "added" -> added = orNull { r.nextString() }?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
            "status" -> status = orNull { r.nextString() }
            "studio", "network" -> studio = orNull { r.nextString() }?.takeIf { it.isNotBlank() }
            "runtime" -> runtime = orNull { r.nextDouble() }?.toInt() ?: 0
            "nextAiring" -> nextAiring = orNull { r.nextString() }?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
            "originalTitle" -> original = orNull { r.nextString() }?.takeIf { it.isNotBlank() }
            "certification" -> certification = orNull { r.nextString() }?.takeIf { it.isNotBlank() }
            "ratings" -> rating = orNull { readRating(r) } ?: 0.0
            "genres" -> orNull {
                r.beginArray()
                while (r.hasNext()) { val g = orNull { r.nextString() }; if (!g.isNullOrBlank()) genres.add(g) }
                r.endArray()
            }
            // (A film's picture: TMDB's, shrunk to the size shown by the app's image loader. A show's is asked of Sonarr itself.)
            "images" -> orNull {
                r.beginArray()
                while (r.hasNext()) {
                    var type: String? = null; var url: String? = null
                    r.beginObject()
                    while (r.hasNext()) when (r.nextName()) { "coverType" -> type = orNull { r.nextString() }; "remoteUrl" -> url = orNull { r.nextString() }; else -> r.skipValue() }
                    r.endObject()
                    // (TMDB's small size: the address they give is the full-size original.)
                    if (type == "poster" && poster == null) poster = url?.replace("/t/p/original/", "/t/p/w154/")
                }
                r.endArray()
            }
            "movieFile" -> orNull {
                r.beginObject()
                while (r.hasNext()) if (r.nextName() == "quality") orNull {
                    r.beginObject()
                    while (r.hasNext()) if (r.nextName() == "quality") orNull {
                        r.beginObject()
                        while (r.hasNext()) if (r.nextName() == "name") quality = orNull { r.nextString() } else r.skipValue()
                        r.endObject()
                    } else r.skipValue()
                    r.endObject()
                } else r.skipValue()
                r.endObject()
            }
            "statistics" -> orNull {
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "episodeCount" -> eps = orNull { r.nextInt() } ?: 0
                    "episodeFileCount" -> have = orNull { r.nextInt() } ?: 0
                    "seasonCount" -> seasons = orNull { r.nextInt() } ?: 0
                    "sizeOnDisk" -> bytes = maxOf(bytes, orNull { r.nextLong() } ?: 0L)
                    else -> r.skipValue()
                }
                r.endObject()
            }
            else -> r.skipValue()
        }
        r.endObject()
        if (id <= 0) return null
        val name = title ?: return null
        return Item(kind, id, name, sort ?: name.lowercase(), year, tmdb, tvdb, monitored, if (kind == Kind.Radarr) hasFile else have > 0, quality, bytes, profile, folder, added,
            poster, eps, have, available, status = status, studio = studio, runtime = runtime, rating = rating, nextAiring = nextAiring, seasons = seasons,
            genres = genres, originalTitle = original?.takeIf { it != name }, certification = certification)
    }

    /** A film's IMDb score (TMDB's when it has none), a show's own: out of ten, 0 when there's none. */
    private fun readRating(r: android.util.JsonReader): Double {
        var own = 0.0; var imdb = 0.0; var tmdb = 0.0
        r.beginObject()
        while (r.hasNext()) {
            val name = r.nextName()
            when (r.peek()) {
                android.util.JsonToken.NUMBER -> if (name == "value") own = r.nextDouble() else r.skipValue()
                android.util.JsonToken.BEGIN_OBJECT -> {
                    var v = 0.0
                    r.beginObject()
                    while (r.hasNext()) { if (r.nextName() == "value" && r.peek() == android.util.JsonToken.NUMBER) v = r.nextDouble() else r.skipValue() }
                    r.endObject()
                    if (name == "imdb") imdb = v else if (name == "tmdb") tmdb = v
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return when { own > 0 -> own; imdb > 0 -> imdb; else -> tmdb }
    }

    /** The same score from a look-up's answer. */
    private fun ratingOf(j: kotlinx.serialization.json.JsonElement?): Double {
        fun num(e: kotlinx.serialization.json.JsonElement?) = (e.child("value") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val r = j.child("ratings")
        return listOf(num(r), num(r.child("imdb")), num(r.child("tmdb"))).firstOrNull { it > 0 } ?: 0.0
    }

    /** The quality profiles' names by id (kept ten minutes). */
    suspend fun profileNames(a: ArrAuth): Map<Int, String> { profileName(a, -1); return profiles[a.url]?.second.orEmpty() }

    /** A show's cover from Sonarr itself, 250 high (its own are full-size pictures from elsewhere). Needs the key as a header. */
    fun cover(a: ArrAuth, id: Int) = "${a.url}/api/v3/mediacover/$id/poster-250.jpg"

    /** What it says about itself: [health] (true: an error, false: a warning) in its own words, its disks, its version. */
    data class Sys(val health: List<Pair<Boolean, String>>, val disks: List<Triple<String, Long, Long>>, val version: String?)

    suspend fun system(a: ArrAuth): Sys? {
        val health = runCatching { http.get("${a.url}/api/v3/health", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        val disks = runCatching { http.get("${a.url}/api/v3/diskspace", h(a)) }.getOrNull()?.takeIf { it.ok }
        val status = runCatching { http.get("${a.url}/api/v3/system/status", h(a)) }.getOrNull()?.takeIf { it.ok }
        fun big(j: kotlinx.serialization.json.JsonElement?, k: String) = (j.child(k) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        return Sys(
            health.body.asArray().mapNotNull { j -> safe(j.str("message"))?.let { (j.str("type") == "error") to it } },
            disks?.body.asArray().mapNotNull { j -> j.str("path")?.let { Triple(it, big(j, "freeSpace"), big(j, "totalSpace")) } }.filter { it.third > 0 }
                // (The same disk seen at several paths, as in a container: once.)
                .distinctBy { it.second to it.third },
            status?.body.str("version"),
        )
    }

    private fun kb(j: kotlinx.serialization.json.JsonElement?, k: String) = (j.child(k) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
    private fun flag(j: kotlinx.serialization.json.JsonElement?, k: String) = (j.child(k) as? JsonPrimitive)?.content == "true"
    private fun time(s: String?): Long? = s?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
    private fun posterOf(j: kotlinx.serialization.json.JsonElement?): String? =
        j.array("images").firstOrNull { it.str("coverType") == "poster" }?.str("remoteUrl")?.replace("/t/p/original/", "/t/p/w154/")
    private fun base(a: ArrAuth, kind: Kind) = "${a.url}/api/v3/${if (kind == Kind.Radarr) "movie" else "series"}"
    private fun ids(vararg n: Int) = kotlinx.serialization.json.buildJsonArray { n.forEach { add(JsonPrimitive(it)) } }
    private suspend fun command(a: ArrAuth, body: kotlinx.serialization.json.JsonObject) = runCatching { http.post("${a.url}/api/v3/command", body, h(a)) }.getOrNull()?.ok == true

    /** A folder films / shows are kept in, and the room left there. */
    data class Folder(val path: String, val free: Long)

    suspend fun folders(a: ArrAuth): List<Folder> = runCatching { http.get("${a.url}/api/v3/rootfolder", h(a)) }.getOrNull()?.takeIf { it.ok }
        ?.body.asArray().mapNotNull { j -> j.str("path")?.let { Folder(it, kb(j, "freeSpace")) } }.orEmpty()

    /** A film / show their look-up found. [libraryId]: it's already in the library. [raw]: theirs, handed back to them on [add]. */
    class Found(
        val raw: kotlinx.serialization.json.JsonObject, val title: String, val year: Int?, val overview: String?, val poster: String?, val libraryId: Int?,
        /** What helps tell one from another. [studio]: a film's studio, a show's network. [rating]: out of ten, 0 none. [seasons]: a show's. */
        val status: String? = null, val studio: String? = null, val runtime: Int = 0, val rating: Double = 0.0, val seasons: Int = 0, val certification: String? = null,
        val genres: List<String> = emptyList(),
    )

    /** Looks a name up (they ask the internet): what could be added. Null: no answer. */
    suspend fun lookup(a: ArrAuth, kind: Kind, term: String): List<Found>? {
        if (term.isBlank()) return emptyList()
        val r = runCatching { http.get("${base(a, kind)}/lookup?term=${java.net.URLEncoder.encode(term.trim(), "UTF-8")}", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.asArray().take(40).mapNotNull { j ->
            val o = j as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            Found(o, o.str("title") ?: return@mapNotNull null, o.int("year")?.takeIf { it > 0 }, o.str("overview")?.takeIf { it.isNotBlank() },
                (o.str("remotePoster") ?: posterOf(o))?.replace("/t/p/original/", "/t/p/w154/"), o.int("id")?.takeIf { it > 0 },
                status = o.str("status"), studio = (o.str("studio") ?: o.str("network"))?.takeIf { it.isNotBlank() }, runtime = o.int("runtime") ?: 0, rating = ratingOf(o),
                seasons = o.child("statistics").int("seasonCount") ?: 0, certification = o.str("certification")?.takeIf { it.isNotBlank() },
                genres = o.array("genres").mapNotNull { (it as? JsonPrimitive)?.content })
        }
    }

    /**
     * How a title is added. [monitor]: a film "movieOnly" / "none"; a show Sonarr's own word ("all", "future",
     * "missing", "existing", "firstSeason", "lastSeason", "pilot", "none"). [availability]: when a film counts as out
     * ("announced", "inCinemas", "released"). [seriesType]: "standard", "daily", "anime".
     */
    data class AddChoice(val folder: String, val profileId: Int, val monitor: String, val availability: String, val seriesType: String, val seasonFolders: Boolean, val searchNow: Boolean)

    /** Adds it. Gives its new id there, or in their own words why not. */
    suspend fun add(a: ArrAuth, kind: Kind, f: Found, c: AddChoice): Pair<Int?, String?> {
        val body = kotlinx.serialization.json.JsonObject(f.raw + buildJsonObject {
            put("qualityProfileId", c.profileId); put("rootFolderPath", c.folder); put("monitored", c.monitor != "none")
            if (kind == Kind.Radarr) {
                put("minimumAvailability", c.availability)
                put("addOptions", buildJsonObject { put("monitor", c.monitor); put("searchForMovie", c.searchNow) })
            } else {
                put("seasonFolder", c.seasonFolders); put("seriesType", c.seriesType); put("monitorNewItems", "all")
                put("addOptions", buildJsonObject { put("monitor", c.monitor); put("searchForMissingEpisodes", c.searchNow); put("searchForCutoffUnmetEpisodes", false) })
            }
        })
        val r = runCatching { http.post(base(a, kind), body, h(a)) }.getOrNull() ?: return null to "no answer"
        if (!r.ok) return null to (r.body.asArray().firstNotNullOfOrNull { safe(it.str("errorMessage")) } ?: safe(r.body.str("message")) ?: "it refused (${r.code})")
        libraries[a.url]?.let { libraries[a.url] = 0L to it.second }
        return r.body.int("id") to null
    }

    /** Another quality profile, or another folder (its files are moved there). */
    suspend fun edit(a: ArrAuth, kind: Kind, id: Int, profileId: Int? = null, folder: String? = null): Boolean {
        val body = buildJsonObject {
            put(if (kind == Kind.Radarr) "movieIds" else "seriesIds", ids(id))
            profileId?.let { put("qualityProfileId", it) }
            folder?.let { put("rootFolderPath", it); put("moveFiles", true) }
        }
        return runCatching { http.put("${base(a, kind)}/editor", body, h(a)) }.getOrNull()?.ok == true
    }

    /** Takes it out of Radarr / Sonarr. [files]: and deletes its files from the disk (for good: there may be no recycle bin). */
    suspend fun delete(a: ArrAuth, kind: Kind, id: Int, files: Boolean): Boolean {
        val ok = runCatching { http.delete("${base(a, kind)}/$id?deleteFiles=$files&${if (kind == Kind.Radarr) "addImportExclusion" else "addImportListExclusion"}=false", h(a)) }.getOrNull()?.ok == true
        if (ok) libraries[a.url]?.let { (at, list) -> libraries[a.url] = at to list.filter { it.id != id } }
        return ok
    }

    /** Has its details and files on disk read again. */
    suspend fun refresh(a: ArrAuth, kind: Kind, id: Int): Boolean = command(a, buildJsonObject {
        if (kind == Kind.Radarr) { put("name", "RefreshMovie"); put("movieIds", ids(id)) } else { put("name", "RefreshSeries"); put("seriesId", id); put("seriesIds", ids(id)) }
    })

    /** One season of a show in Sonarr (0: its specials): the aired, watched-for episodes and how many are there. */
    data class Season(val number: Int, val monitored: Boolean, val episodes: Int, val have: Int, val bytes: Long)

    suspend fun seasonList(a: ArrAuth, seriesId: Int): List<Season>? {
        val r = runCatching { http.get("${a.url}/api/v3/series/$seriesId", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.array("seasons").mapNotNull { j ->
            val st = j.child("statistics")
            Season(j.int("seasonNumber") ?: return@mapNotNull null, flag(j, "monitored"), st.int("episodeCount") ?: 0, st.int("episodeFileCount") ?: 0, kb(st, "sizeOnDisk"))
        }.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }
    }

    data class Episode(val id: Int, val season: Int, val number: Int, val title: String, val aired: Long?, val hasFile: Boolean, val monitored: Boolean,
        /** Its file, when asked for with it ([episodesWithFiles]): [atTarget] false: a better copy is still wanted. */
        val quality: String? = null, val bytes: Long = 0, val atTarget: Boolean? = null)

    suspend fun episodes(a: ArrAuth, seriesId: Int, season: Int): List<Episode>? {
        val r = runCatching { http.get("${a.url}/api/v3/episode?seriesId=$seriesId&seasonNumber=$season", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.asArray().mapNotNull { j ->
            Episode(j.int("id") ?: return@mapNotNull null, season, j.int("episodeNumber") ?: 0, j.str("title") ?: "Episode", time(j.str("airDateUtc")), flag(j, "hasFile"), flag(j, "monitored"))
        }.sortedBy { it.number }
    }

    suspend fun searchSeason(a: ArrAuth, seriesId: Int, season: Int) = command(a, buildJsonObject { put("name", "SeasonSearch"); put("seriesId", seriesId); put("seasonNumber", season) })
    suspend fun searchEpisode(a: ArrAuth, episodeId: Int) = command(a, buildJsonObject { put("name", "EpisodeSearch"); put("episodeIds", ids(episodeId)) })

    suspend fun monitorEpisode(a: ArrAuth, episodeId: Int, on: Boolean): Boolean =
        runCatching { http.put("${a.url}/api/v3/episode/monitor", buildJsonObject { put("episodeIds", ids(episodeId)); put("monitored", on) }, h(a)) }.getOrNull()?.ok == true

    /**
     * A season watched for or not (its episodes follow). Sonarr has no call for one season: the show is read fresh
     * and sent back whole with that one season changed, as its own web page does.
     */
    suspend fun monitorSeason(a: ArrAuth, seriesId: Int, season: Int, on: Boolean): Boolean {
        val now = runCatching { http.get("${a.url}/api/v3/series/$seriesId", h(a)) }.getOrNull()?.takeIf { it.ok }?.body as? kotlinx.serialization.json.JsonObject ?: return false
        val seasons = kotlinx.serialization.json.JsonArray(now.array("seasons").map { s ->
            if (s is kotlinx.serialization.json.JsonObject && s.int("seasonNumber") == season) kotlinx.serialization.json.JsonObject(s + ("monitored" to JsonPrimitive(on))) else s
        })
        return runCatching { http.put("${a.url}/api/v3/series/$seriesId", kotlinx.serialization.json.JsonObject(now + ("seasons" to seasons)), h(a)) }.getOrNull()?.ok == true
    }

    /** Something watched for that isn't there: a film, or one episode ([episodeId], with [detail] "S03E10 · its name"). */
    data class Wanted(val kind: Kind, val titleId: Int, val episodeId: Int?, val title: String, val detail: String?, val year: Int?, val poster: String?, val aired: Long?)

    /** How many are missing in all, and the first hundred (a show's newest first). Null: no answer. */
    suspend fun missing(a: ArrAuth, kind: Kind, upgrades: Boolean = false): Pair<Int, List<Wanted>>? {
        val q = if (kind == Kind.Radarr) "sortKey=movieMetadata.sortTitle&sortDirection=ascending" else "sortKey=episodes.airDateUtc&sortDirection=descending&includeSeries=true"
        // ([upgrades]: there, but below the quality its profile asks for: a better copy is still wanted.)
        val r = runCatching { http.get("${a.url}/api/v3/wanted/${if (upgrades) "cutoff" else "missing"}?page=1&pageSize=100&monitored=true&$q", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        val list = r.body.array("records").mapNotNull { j ->
            val id = j.int("id") ?: return@mapNotNull null
            if (kind == Kind.Radarr) Wanted(kind, id, null, j.str("title") ?: return@mapNotNull null, null, j.int("year")?.takeIf { it > 0 }, posterOf(j), null)
            else j.child("series").let { s ->
                Wanted(kind, j.int("seriesId") ?: return@mapNotNull null, id, s.str("title") ?: "Unknown show", code(j) + (j.str("title")?.let { "  ·  $it" } ?: ""), null, posterOf(s), time(j.str("airDateUtc")))
            }
        }
        return (r.body.int("totalRecords") ?: list.size) to list
    }

    private fun code(ep: kotlinx.serialization.json.JsonElement?) = String.format(java.util.Locale.UK, "S%02dE%02d", ep.int("seasonNumber") ?: 0, ep.int("episodeNumber") ?: 0)

    /** Something they did. [bad]: true a failure, false a good end, null neither. [release]: the release's name. */
    data class Event(val id: Int, val what: String, val bad: Boolean?, val title: String, val detail: String?, val release: String?, val quality: String?, val at: Long?, val poster: String?,
        /** A few plain words more, where there are any ([titleHistory]): why it failed, why a file went, where a release came from. */
        val why: String? = null)

    /**
     * The last hundred things done. Only the plain fields are read: a record's "data" can carry a download address
     * with an indexer's key in it, and is never looked at.
     */
    suspend fun history(a: ArrAuth, kind: Kind): List<Event>? {
        val q = if (kind == Kind.Radarr) "includeMovie=true" else "includeSeries=true&includeEpisode=true"
        val r = runCatching { http.get("${a.url}/api/v3/history?page=1&pageSize=100&sortKey=date&sortDirection=descending&$q", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.array("records").mapNotNull { j ->
            val t = j.child(if (kind == Kind.Radarr) "movie" else "series")
            val type = j.str("eventType").orEmpty()
            val (what, bad) = when {
                type == "grabbed" -> "Sent to download" to null
                type.endsWith("FolderImported") -> "Added to your library" to false
                type == "downloadFailed" -> "Download failed" to true
                type.endsWith("FileDeleted") -> "File deleted" to null
                type.endsWith("FileRenamed") -> "File renamed" to null
                type == "downloadIgnored" -> "Download ignored" to null
                else -> return@mapNotNull null
            }
            Event(j.int("id") ?: return@mapNotNull null, what, bad, t.str("title") ?: "Unknown title",
                j.child("episode")?.let { e -> code(e) + (e.str("title")?.let { "  ·  $it" } ?: "") }, j.str("sourceTitle"), j.child("quality").child("quality").str("name"),
                time(j.str("date")), posterOf(t))
        }
    }

    /** Every missing one searched for at once ([upgrades]: every one a better copy is wanted of). Many indexer searches. */
    suspend fun searchAll(a: ArrAuth, kind: Kind, upgrades: Boolean) = command(a, buildJsonObject {
        put("name", if (kind == Kind.Radarr) (if (upgrades) "CutoffUnmetMoviesSearch" else "MissingMoviesSearch") else (if (upgrades) "CutoffUnmetEpisodeSearch" else "MissingEpisodeSearch"))
    })

    /** What's due in the next [days]: episodes airing, films coming out (their cinema, digital or disc date, whichever is next). */
    suspend fun calendar(a: ArrAuth, kind: Kind, days: Long = 30): List<Wanted>? {
        val from = java.time.Instant.now().minusSeconds(86_400)
        val to = from.plusSeconds((days + 1) * 86_400)
        val r = runCatching { http.get("${a.url}/api/v3/calendar?start=$from&end=$to&unmonitored=false" + if (kind == Kind.Sonarr) "&includeSeries=true" else "", h(a)) }.getOrNull()
            ?.takeIf { it.ok } ?: return null
        return r.body.asArray().mapNotNull { j ->
            val id = j.int("id") ?: return@mapNotNull null
            if (kind == Kind.Sonarr) j.child("series").let { s ->
                Wanted(kind, j.int("seriesId") ?: return@mapNotNull null, id, s.str("title") ?: "Unknown show", code(j) + (j.str("title")?.let { "  ·  $it" } ?: ""), null, posterOf(s), time(j.str("airDateUtc")))
            } else {
                val (word, at) = listOf("In cinemas" to "inCinemas", "Digital release" to "digitalRelease", "Disc release" to "physicalRelease")
                    .mapNotNull { (w, k) -> time(j.str(k))?.takeIf { it >= from.toEpochMilli() && it <= to.toEpochMilli() }?.let { w to it } }.minByOrNull { it.second } ?: return@mapNotNull null
                Wanted(kind, id, null, j.str("title") ?: return@mapNotNull null, word, j.int("year")?.takeIf { it > 0 }, posterOf(j), at)
            }
        }.sortedBy { it.aired ?: Long.MAX_VALUE }
    }

    /** A release never to be used again, and why. */
    data class Blocked(val id: Int, val title: String, val release: String, val why: String?, val at: Long?)

    suspend fun blocklist(a: ArrAuth, kind: Kind): Pair<Int, List<Blocked>>? {
        val r = runCatching { http.get("${a.url}/api/v3/blocklist?page=1&pageSize=100&sortKey=date&sortDirection=descending", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        val list = r.body.array("records").mapNotNull { j ->
            Blocked(j.int("id") ?: return@mapNotNull null, j.child(if (kind == Kind.Radarr) "movie" else "series").str("title") ?: "Unknown title", j.str("sourceTitle") ?: return@mapNotNull null,
                safe(j.str("message")), time(j.str("date")))
        }
        return (r.body.int("totalRecords") ?: list.size) to list
    }

    /** A release allowed again. */
    suspend fun unblock(a: ArrAuth, id: Int): Boolean = runCatching { http.delete("${a.url}/api/v3/blocklist/$id", h(a)) }.getOrNull()?.ok == true

    /** A download from the history marked as failed: its release is never used again and another is looked for. */
    suspend fun markFailed(a: ArrAuth, historyId: Int): Boolean = runCatching { http.post("${a.url}/api/v3/history/failed/$historyId", null, h(a)) }.getOrNull()?.ok == true

    /** A film's file deleted from the disk (the film stays in Radarr, and is looked for again if it's watched for). */
    suspend fun deleteFilmFile(a: ArrAuth, movieId: Int): Boolean {
        val file = runCatching { http.get("${a.url}/api/v3/movie/$movieId", h(a)) }.getOrNull()?.takeIf { it.ok }?.body.child("movieFile").int("id") ?: return false
        return runCatching { http.delete("${a.url}/api/v3/moviefile/$file", h(a)) }.getOrNull()?.ok == true
    }

    /** One episode's file deleted from the disk. */
    suspend fun deleteEpisodeFile(a: ArrAuth, episodeId: Int): Boolean {
        val file = runCatching { http.get("${a.url}/api/v3/episode/$episodeId", h(a)) }.getOrNull()?.takeIf { it.ok }?.body.int("episodeFileId")?.takeIf { it > 0 } ?: return false
        return runCatching { http.delete("${a.url}/api/v3/episodefile/$file", h(a)) }.getOrNull()?.ok == true
    }

    /** Its files renamed to the naming rules set in Radarr / Sonarr. */
    suspend fun rename(a: ArrAuth, kind: Kind, id: Int): Boolean = command(a, buildJsonObject {
        if (kind == Kind.Radarr) { put("name", "RenameMovie"); put("movieIds", ids(id)) } else { put("name", "RenameSeries"); put("seriesIds", ids(id)) }
    })

    /** One of their scheduled jobs ("RSS Sync"), when it last ran and runs next. [command]: what starts it now. */
    data class Task(val name: String, val command: String, val last: Long?, val next: Long?)

    suspend fun tasks(a: ArrAuth): List<Task> = runCatching { http.get("${a.url}/api/v3/system/task", h(a)) }.getOrNull()?.takeIf { it.ok }?.body.asArray()
        .mapNotNull { j -> Task(j.str("name") ?: return@mapNotNull null, j.str("taskName") ?: return@mapNotNull null, time(j.str("lastExecution")), time(j.str("nextExecution"))) }.sortedBy { it.name }

    suspend fun runTask(a: ArrAuth, t: Task) = command(a, buildJsonObject { put("name", t.command) })

    // ---- Control (2026-12-16): jobs asked after, each download on its own, what a file is, a title's own history. ----

    /**
     * Gives Radarr / Sonarr one of their own jobs by [name] ("MoviesSearch", "SeriesSearch", "SeasonSearch",
     * "EpisodeSearch", "RefreshMovie", "RefreshSeries", "RenameMovie", "RenameSeries", or any job that needs nothing
     * said with it) and returns its number there, to ask after with [commandState]. Null: not taken.
     */
    suspend fun job(a: ArrAuth, name: String, id: Int = 0, season: Int = 0): Int? {
        val body = buildJsonObject {
            put("name", name)
            // (Only with a title given: the scheduled "refresh everything" jobs carry the same names, and must say nothing.)
            if (id > 0) when (name) {
                "MoviesSearch", "RefreshMovie", "RenameMovie" -> put("movieIds", ids(id))
                "SeriesSearch" -> put("seriesId", id)
                "RefreshSeries" -> { put("seriesId", id); put("seriesIds", ids(id)) }
                "RenameSeries" -> put("seriesIds", ids(id))
                "SeasonSearch" -> { put("seriesId", id); put("seasonNumber", season) }
                "EpisodeSearch" -> put("episodeIds", ids(id))
                else -> Unit
            }
        }
        return runCatching { http.post("${a.url}/api/v3/command", body, h(a)) }.getOrNull()?.takeIf { it.ok }?.body.int("id")
    }

    /**
     * How a job stands. [status]: "queued", "started", "completed", "failed", "aborted", "cancelled", "orphaned".
     * [result]: "successful" / "unsuccessful". [message]: its own last words ("Completed search for 1 movies. 0 reports downloaded.").
     */
    data class CommandState(val status: String, val result: String?, val message: String?)

    suspend fun commandState(a: ArrAuth, id: Int): CommandState? {
        val r = runCatching { http.get("${a.url}/api/v3/command/$id", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        val status = r.body.str("status") ?: return null
        return CommandState(status, r.body.str("result"), r.body.str("message")?.takeIf { it.isNotBlank() })
    }

    /** Where one entry of the queue stands (the same reading as [queue]'s). */
    private fun stateOf(q: kotlinx.serialization.json.JsonElement): State {
        val tracked = q.str("trackedDownloadState").orEmpty()
        val health = q.str("trackedDownloadStatus").orEmpty()
        val status = q.str("status").orEmpty()
        return when {
            status in setOf("failed", "warning") || health == "error" || tracked in setOf("failed", "failedPending", "importBlocked") || (health == "warning" && tracked == "importPending") -> State.Problem
            tracked == "importing" || tracked == "importPending" || status == "completed" -> State.Importing
            status == "paused" -> State.Paused
            status in HELD || status == "queued" -> State.Queued
            else -> State.Downloading
        }
    }

    /** Words of theirs that are safe to show: one with an address in it is dropped (an indexer's address can carry its key). */
    private fun safe(s: String?): String? = s?.takeIf { it.isNotBlank() && !it.contains("http", ignoreCase = true) && !it.contains("apikey", ignoreCase = true) }

    /**
     * One download of the queue, on its own. [detail]: a show's episode ("S01E06 · its name", or "6 episodes" for a
     * season in one download). [waiting]: held back, not yet sent to the download client (it can be sent now:
     * [grabNow]). [messages]: everything Radarr / Sonarr say is wrong with it, in their own words.
     */
    data class QueueItem(
        val id: Int, val release: String, val detail: String?, val quality: String?, val bytes: Long, val left: Long, val minutes: Int?, val client: String?,
        val indexer: String?, val torrent: Boolean, val score: Int?, val state: State, val waiting: Boolean, val messages: List<String>,
    ) {
        val percent: Int? get() = if (bytes > 0) (((bytes - left) * 100) / bytes).toInt().coerceIn(0, 100) else null
    }

    /** The queue a line a download ([titleId]: one film's / show's; [only]: else just the entries with these ids). Null: no answer. */
    suspend fun queueItems(a: ArrAuth, kind: Kind, only: Set<Int>? = null, titleId: Int? = null): List<QueueItem>? {
        val r = runCatching { http.get("${a.url}/api/v3/queue?page=1&pageSize=200&sortKey=timeleft&sortDirection=ascending&" +
            (if (kind == Kind.Radarr) "includeMovie=false&includeUnknownMovieItems=true" else "includeSeries=false&includeEpisode=true&includeUnknownSeriesItems=true"), h(a)) }.getOrNull()
            ?.takeIf { it.ok } ?: return null
        fun big(q: kotlinx.serialization.json.JsonElement, k: String) = (q.child(k) as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
        // (A season that came as one download is an entry an episode at Sonarr, all with the one download id: shown once.)
        val seen = LinkedHashMap<String, MutableList<kotlinx.serialization.json.JsonElement>>()
        for (q in r.body.array("records")) {
            val id = q.int("id") ?: continue
            if (titleId != null) { if (q.int(if (kind == Kind.Radarr) "movieId" else "seriesId") != titleId) continue } else if (only != null && id !in only) continue
            seen.getOrPut(q.str("downloadId")?.takeIf { it.isNotBlank() } ?: "id$id") { ArrayList() } += q
        }
        return seen.values.map { group ->
            val q = group.first()
            val ep = q.child("episode")
            val status = q.str("status").orEmpty()
            val said = q.array("statusMessages").flatMap { m ->
                val lines = m.array("messages").mapNotNull { safe((it as? JsonPrimitive)?.content) }
                lines.ifEmpty { listOfNotNull(safe(m.str("title"))) }
            } + listOfNotNull(safe(q.str("errorMessage")))
            QueueItem(
                q.int("id") ?: 0, safe(q.str("title")) ?: "Unknown download",
                if (group.size > 1) "${group.size} episodes" else if (ep != null && kind == Kind.Sonarr) code(ep) + (ep.str("title")?.let { "  ·  $it" } ?: "") else null,
                q.child("quality").child("quality").str("name"), big(q, "size"), big(q, "sizeleft"), minutes(q.str("timeleft")), q.str("downloadClient")?.takeIf { it.isNotBlank() },
                q.str("indexer")?.takeIf { it.isNotBlank() }, q.str("protocol") == "torrent", q.int("customFormatScore"), stateOf(q),
                status in HELD, said.distinct(),
            )
        }.sortedBy { it.state }
    }

    /**
     * One download taken off the queue and out of the download client, files and all. [blocklist]: that release is
     * never used again; with [searchAgain] another is looked for, without it nothing more is fetched.
     */
    suspend fun removeOne(a: ArrAuth, id: Int, blocklist: Boolean, searchAgain: Boolean): Boolean =
        runCatching { http.delete("${a.url}/api/v3/queue/$id?removeFromClient=true&blocklist=$blocklist&skipRedownload=${!searchAgain}", h(a)) }.getOrNull()?.ok == true

    /** A download that's being held back, sent to the download client now. */
    suspend fun grabNow(a: ArrAuth, id: Int): Boolean = runCatching { http.post("${a.url}/api/v3/queue/grab/$id", null, h(a)) }.getOrNull()?.ok == true

    /**
     * As [grab], with how it was answered: the reply's number (0: none; 404: the release is no longer remembered, and
     * the search has to be made again) and, when refused, their own words. Words with an address in them are dropped:
     * an indexer's address can carry its key.
     */
    suspend fun grabAnswer(a: ArrAuth, r: Release): Pair<Int, String?> {
        val body = buildJsonObject { put("guid", r.guid); put("indexerId", r.indexerId) }
        val got = runCatching { http.post("${a.url}/api/v3/release", body, h(a), slow = true) }.getOrNull() ?: return 0 to null
        val words = got.body.str("message")?.takeIf { !got.ok && it.isNotBlank() && !it.contains("http", ignoreCase = true) && !it.contains("apikey", ignoreCase = true) }?.take(200)
        return got.code to words
    }

    /** A season's episodes with what each one's file is: its quality, size, and whether it's as good as the profile asks. */
    suspend fun episodesWithFiles(a: ArrAuth, seriesId: Int, season: Int): List<Episode>? {
        val r = runCatching { http.get("${a.url}/api/v3/episode?seriesId=$seriesId&seasonNumber=$season&includeEpisodeFile=true", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.asArray().mapNotNull { j ->
            val f = j.child("episodeFile") as? kotlinx.serialization.json.JsonObject
            Episode(j.int("id") ?: return@mapNotNull null, season, j.int("episodeNumber") ?: 0, j.str("title") ?: "Episode", time(j.str("airDateUtc")), flag(j, "hasFile"), flag(j, "monitored"),
                f.child("quality").child("quality").str("name"), kb(f, "size"), if (f == null) null else !flag(f, "qualityCutoffNotMet"))
        }.sortedBy { it.number }
    }

    /** An episode of a show that's in the queue now. */
    data class Coming(val episodeId: Int, val season: Int, val percent: Int?, val state: State)

    /** What's in the queue for one show, an entry an episode. Null: no answer. */
    suspend fun coming(a: ArrAuth, seriesId: Int): List<Coming>? {
        val r = runCatching { http.get("${a.url}/api/v3/queue/details?seriesId=$seriesId&includeEpisode=false", h(a)) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.asArray().mapNotNull { q ->
            val size = kb(q, "size")
            Coming(q.int("episodeId") ?: return@mapNotNull null, q.int("seasonNumber") ?: 0, if (size > 0) (((size - kb(q, "sizeleft")) * 100) / size).toInt().coerceIn(0, 100) else null, stateOf(q))
        }
    }

    /** A film's file: as good as its profile asks (true), or one a better copy is still wanted of (false). Null: no file, or no answer. */
    suspend fun filmAtTarget(a: ArrAuth, movieId: Int): Boolean? {
        val f = runCatching { http.get("${a.url}/api/v3/movie/$movieId", h(a)) }.getOrNull()?.takeIf { it.ok }?.body.child("movieFile") as? kotlinx.serialization.json.JsonObject ?: return null
        return !flag(f, "qualityCutoffNotMet")
    }

    /**
     * Everything done to one film / show, newest first. As [history], a record's "data" is never taken whole (it can
     * carry a download address with an indexer's key): only its named plain words are read, a failure's message, why
     * a file was deleted, which indexer a release came from. They go into [Event.why].
     */
    suspend fun titleHistory(a: ArrAuth, kind: Kind, id: Int): List<Event>? {
        // (A show's through the paged call: the one for a single show leaves out which episode each record is about.)
        val r = runCatching { http.get(if (kind == Kind.Radarr) "${a.url}/api/v3/history/movie?movieId=$id"
            else "${a.url}/api/v3/history?page=1&pageSize=100&sortKey=date&sortDirection=descending&seriesIds=$id&includeEpisode=true", h(a)) }
            .getOrNull()?.takeIf { it.ok } ?: return null
        return (if (kind == Kind.Radarr) r.body.asArray() else r.body.array("records")).mapNotNull { j ->
            val type = j.str("eventType").orEmpty()
            val (what, bad) = when {
                type == "grabbed" -> "Sent to download" to null
                type.endsWith("FolderImported") -> "Added to your library" to false
                type == "downloadFailed" -> "Download failed" to true
                type.endsWith("FileDeleted") -> "File deleted" to null
                type.endsWith("FileRenamed") -> "File renamed" to null
                type == "downloadIgnored" -> "Download ignored" to null
                else -> return@mapNotNull null
            }
            val d = j.child("data")
            val why = when {
                type == "grabbed" -> d.str("indexer")?.takeIf { it.isNotBlank() }?.let { "from $it" }
                type == "downloadFailed" || type == "downloadIgnored" -> d.str("message")?.takeIf { it.isNotBlank() && !it.contains("http", ignoreCase = true) && !it.contains("apikey", ignoreCase = true) }?.take(300)
                type.endsWith("FileDeleted") -> when (d.str("reason")) { "Upgrade" -> "replaced by a better copy"; "MissingFromDisk" -> "it was gone from the disk"; "Manual" -> "deleted by hand"; else -> null }
                else -> null
            }
            Event(j.int("id") ?: return@mapNotNull null, what, bad, "", j.child("episode")?.let { e -> code(e) + (e.str("title")?.let { "  ·  $it" } ?: "") }, j.str("sourceTitle"),
                j.child("quality").child("quality").str("name"), time(j.str("date")), null, why)
        }.sortedByDescending { it.at ?: 0L }
    }

    /**
     * What's watched for across a whole show, by Sonarr's own word: "all", "future", "missing", "existing",
     * "firstSeason", "lastSeason", "pilot", "none" (which also stops the show itself being watched for).
     */
    suspend fun monitorScheme(a: ArrAuth, seriesId: Int, scheme: String): Boolean {
        val body = buildJsonObject {
            put("series", kotlinx.serialization.json.buildJsonArray { add(buildJsonObject { put("id", seriesId); if (scheme != "none") put("monitored", true) }) })
            put("monitoringOptions", buildJsonObject { put("monitor", scheme) })
        }
        return runCatching { http.post("${a.url}/api/v3/seasonpass", body, h(a)) }.getOrNull()?.ok == true
    }
}
