package io.github.petebutty.viewarr.data.media

import android.util.LruCache
import io.github.petebutty.viewarr.data.accounts.AccountStore
import io.github.petebutty.viewarr.data.remote.services.HttpJson
import io.github.petebutty.viewarr.data.remote.services.TmdbService
import io.github.petebutty.viewarr.data.remote.services.array
import io.github.petebutty.viewarr.data.remote.services.child
import io.github.petebutty.viewarr.data.remote.services.int
import io.github.petebutty.viewarr.data.remote.services.str
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Artwork for a TV guide programme: its show's (or film's) backdrop from TMDB, found by title. Only a close name
 * match counts, so news and one-offs keep the channel logo rather than a stranger's picture. Answers are cached.
 */
@Singleton
class ProgramArt @Inject constructor(
    private val http: HttpJson,
    private val tmdb: TmdbService,
    private val store: AccountStore,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) {
    // The answers kept on the box too (2026-11-18: the guide's pictures and title logos were looked up again
    // after every start): "guide_art.json" {"p|<title>" or "l|<title>": [url or "" (none), day]}, 14 days (none: 3).
    private val kept = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    @Volatile private var keptLoaded = false
    private val keptScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private var keptSave: kotlinx.coroutines.Job? = null
    private val keptFile get() = java.io.File(appContext.filesDir, "guide_art.json")
    private fun today() = System.currentTimeMillis() / 86_400_000L
    private fun keptGet(k: String): String? {
        if (!keptLoaded) {
            keptLoaded = true
            runCatching {
                val o = kotlinx.serialization.json.Json.parseToJsonElement(keptFile.readText()) as? kotlinx.serialization.json.JsonObject
                o?.forEach { (key, v) ->
                    val a = v as? JsonArray ?: return@forEach
                    val url = (a.getOrNull(0) as? JsonPrimitive)?.content ?: return@forEach
                    val day = (a.getOrNull(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@forEach
                    if (today() - day <= (if (url.isEmpty()) 3 else 14)) kept.putIfAbsent(key, url to day)
                }
            }
        }
        return kept[k]?.first
    }
    private fun keptPut(k: String, url: String?) {
        kept[k] = url.orEmpty() to today()
        keptSave?.cancel()
        keptSave = keptScope.launch {
            kotlinx.coroutines.delay(5_000)
            runCatching {
                val keep = kept.entries.sortedByDescending { it.value.second }.take(4_000)
                val o = kotlinx.serialization.json.buildJsonObject {
                    keep.forEach { (key, v) -> put(key, kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(v.first)); add(JsonPrimitive(v.second)) }) }
                }
                val tmp = java.io.File(appContext.filesDir, "guide_art.json.tmp")
                tmp.writeText(o.toString()); tmp.renameTo(keptFile)
            }
        }
    }

    private val cache = LruCache<String, Any>(300) // title → Match, or NONE
    private val logos = LruCache<String, Any>(300) // "tv:123" → logo url, or NONE
    private object None
    /** A guide title matched to TMDB: tv or movie, its id, and its backdrop. */
    private data class Match(val type: String, val id: Int, val backdrop: String?, val logoMatch: Match? = null, val poster: String? = null, val name: String? = null)

    /** The programme's show / film on TMDB, by a close name match only (cached, hits and misses). */
    private suspend fun match(rawTitle: String): Match? {
        val title = clean(rawTitle)
        if (title.length < 2) return null
        cache.get(title)?.let { return it as? Match }
        val key = store.current().tmdbKey ?: return null
        // (Whether TMDB answered at all: a miss is only remembered then. No key yet, a timeout or an error was kept as
        // "no picture" for three days.)
        var answered = false
        val found = withTimeoutOrNull(6_000) {
            runCatching {
                val r = http.get(tmdb.url("/search/multi", key, mapOf("query" to title, "include_adult" to "false", "language" to "en-GB")), tmdb.headers(key))
                if (!r.ok) return@runCatching null
                answered = true
                val want = norm(title)
                val same = r.body.array("results")
                    .filter { it.str("media_type") == "tv" || it.str("media_type") == "movie" }
                    .filter { j -> norm(j.str("name") ?: j.str("title") ?: "") == want }
                fun m(j: JsonElement) = j.int("id")?.let { Match(j.str("media_type")!!, it, j.str("backdrop_path"), poster = j.str("poster_path"), name = j.str("name") ?: j.str("title")) }
                // For the title logo, stricter (a wrong logo is worse than the name): a UK / Irish / US show, or the
                // only film with that name. ("Breakfast": five films and a Philippine show, so no logo.)
                val tvOk = same.firstOrNull { j -> j.str("media_type") == "tv" && (j.child("origin_country") as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.content in setOf("GB", "IE", "US") } }
                val films = same.filter { it.str("media_type") == "movie" }
                val logoPick = tvOk ?: films.singleOrNull()
                // The picture: one with a picture first, else any (as before).
                (same.firstOrNull { it.str("backdrop_path") != null } ?: same.firstOrNull())
                    ?.let(::m)?.copy(logoMatch = logoPick?.let(::m))
            }.getOrNull()
        }
        if (found != null || answered) cache.put(title, found ?: None)
        return found
    }
    /**
     * [rawTitle]'s lookup got an answer from TMDB (so "no picture" is worth remembering): the answer itself is in the
     * cache then. A timeout or an error leaves nothing there. (It was one flag shared by every lookup, 2026-12-03: two
     * at once, and one's timeout could be kept as the other's "no picture" for days.)
     */
    private fun answered(rawTitle: String): Boolean = clean(rawTitle).let { it.length < 2 || cache.get(it) != null }

    /**
     * A recording's (or any programme's) show or film on TMDB, by the same close name match as the guide's pictures:
     * "tv" or "movie", its id, its name there, poster and backdrop. Null: no close match (news, sport, one-offs).
     */
    suspend fun tmdbFor(rawTitle: String): TmdbTag? = match(rawTitle)?.let { m ->
        TmdbTag(m.type, m.id, m.name, m.poster?.let { "https://image.tmdb.org/t/p/w342$it" }, m.backdrop?.let { "https://image.tmdb.org/t/p/w780$it" })
    }

    /** An episode's own name on TMDB (null: unknown). */
    suspend fun episodeName(showId: Int, season: Int, episode: Int): String? {
        val key = store.current().tmdbKey ?: return null
        return withTimeoutOrNull(6_000) {
            runCatching {
                http.get(tmdb.url("/tv/$showId/season/$season/episode/$episode", key, mapOf("language" to "en-GB")), tmdb.headers(key))
                    .takeIf { it.ok }?.body?.str("name")?.takeIf { n -> n.isNotBlank() && !n.matches(Regex("(?i)episode \\d+")) }
            }.getOrNull()
        }
    }

    suspend fun imageFor(rawTitle: String): String? {
        val k = "p|" + norm(clean(rawTitle))
        keptGet(k)?.let { return it.ifEmpty { null } }
        val m = match(rawTitle)
        return m?.backdrop?.let { "https://image.tmdb.org/t/p/w780$it" }.also { if (it != null || (m != null || answered(rawTitle)) && store.current().tmdbKey != null) keptPut(k, it) }
    }

    /** A guide programme matched to one film (or TV film / mini-series) on TMDB. */
    private class FilmPick(val tv: Boolean, val id: Int, val rating: Double?, val year: String?)
    private val picks = LruCache<String, Any>(200) // title + what was known about the showing → FilmPick, or None

    /**
     * Which film a guide programme is. A name alone isn't enough: "It" is the 2017 film and the 1990 mini-series, and
     * the guide's 1990 showing got the new film's cast (2026-11-30). In turn:
     *  1. a year in the guide's title ("Heat (1995)"): that year's film, else that year's TV film; nothing else;
     *  2. a year in its description, if a film or TV film of that name is from then;
     *  3. the cast: among the best-known few of that name, the one whose actors the description names;
     *  4. the length: a film longer than the slot it's shown in isn't it (then a TV film of that name, if there is one);
     *  5. else the one most people have rated. Under 20 votes never counts.
     * [hint]: the programme's episode title and description; [slotMin]: how long it's on for.
     */
    private suspend fun pickFilm(rawTitle: String, hint: String?, slotMin: Int): FilmPick? {
        val title = clean(rawTitle)
        if (title.length < 2) return null
        val want = norm(title)
        val text = hint.orEmpty()
        val titleYear = Regex("\\((\\d{4})\\)\\s*$").find(rawTitle)?.groupValues?.get(1)
        val textYear = Regex("\\b(19[2-9]\\d|20[0-4]\\d)\\b").find(text)?.groupValues?.get(1)
        val ck = "$want|${titleYear.orEmpty()}|$slotMin|${text.hashCode()}"
        picks.get(ck)?.let { return it as? FilmPick }
        val key = store.current().tmdbKey ?: return null
        var answered = false
        fun yearOf(j: JsonElement) = (j.str("release_date") ?: j.str("first_air_date"))?.take(4)?.ifEmpty { null }
        fun near(j: JsonElement, y: String): Boolean {
            val a = yearOf(j)?.toIntOrNull() ?: return false
            val b = y.toIntOrNull() ?: return false
            return kotlin.math.abs(a - b) <= 1
        }
        fun pick(j: JsonElement, tv: Boolean) = j.int("id")?.let { FilmPick(tv, it, (j.child("vote_average") as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { v -> v > 0 }, yearOf(j)) }
        val found = withTimeoutOrNull(15_000) {
            runCatching {
                suspend fun search(kind: String): List<JsonElement> {
                    val r = http.get(tmdb.url("/search/$kind", key, mapOf("query" to title, "include_adult" to "false", "language" to "en-GB")), tmdb.headers(key))
                    if (!r.ok) return emptyList()
                    answered = true
                    return r.body.array("results").filter { norm(it.str("title") ?: it.str("name") ?: "") == want && (it.int("vote_count") ?: 0) >= 20 }
                        .sortedByDescending { it.int("vote_count") ?: 0 }
                }
                suspend fun runtime(id: Int): Int? = http.get(tmdb.url("/movie/$id", key, mapOf("language" to "en-GB")), tmdb.headers(key)).takeIf { it.ok }?.body?.int("runtime")?.takeIf { it > 0 }
                val films = search("movie")
                var shows: List<JsonElement>? = null
                suspend fun tv(): List<JsonElement> = shows ?: search("tv").also { shows = it }
                // 1. The guide's own year: that film, or that TV film, or nothing.
                if (titleYear != null) return@runCatching films.firstOrNull { near(it, titleYear) }?.let { pick(it, false) } ?: tv().firstOrNull { near(it, titleYear) }?.let { pick(it, true) }
                // 2. A year in the description, when something of that name is from then (else it's part of the story).
                if (textYear != null) {
                    films.firstOrNull { near(it, textYear) }?.let { return@runCatching pick(it, false) }
                    tv().firstOrNull { near(it, textYear) }?.let { return@runCatching pick(it, true) }
                }
                // 3. The actors the description names.
                if (text.length > 30) {
                    val few = films.take(3).map { it to false } + tv().take(2).map { it to true }
                    if (few.size > 1) {
                        val scored = few.map { (j, isTv) -> Triple(j, isTv, j.int("id")?.let { id -> titleCast(isTv, id).count { c -> c.name.length > 5 && text.contains(c.name, ignoreCase = true) } } ?: 0) }
                        scored.maxByOrNull { it.third }?.takeIf { it.third > 0 }?.let { return@runCatching pick(it.first, it.second) }
                    }
                }
                // 4. The length: the best-known film that fits the slot; none fits: a TV film of that name.
                val fitting = films.take(3).firstOrNull { j -> j.int("id")?.let { runtime(it) }?.let { it <= slotMin + 10 } ?: true }
                if (fitting != null) return@runCatching pick(fitting, false)
                tv().firstOrNull()?.let { pick(it, true) }
            }.getOrNull()
        }
        // (No answer at all, the internet down: asked again next time.)
        if (answered) picks.put(ck, found ?: None)
        return found
    }

    /** A film in the TV guide: TMDB's score (out of 10) and its year (see [pickFilm]); null: no confident match. */
    suspend fun filmRating(rawTitle: String, hint: String?, slotMin: Int): Pair<Double, String?>? =
        pickFilm(rawTitle, hint, slotMin)?.let { p -> p.rating?.let { it to p.year } }

    private val casts = LruCache<String, List<CastMember>>(60)

    /** A film in the TV guide: its lead actors (the film [pickFilm] picks). Empty: no confident match, or no answer. */
    suspend fun filmCast(rawTitle: String, hint: String?, slotMin: Int): List<CastMember> =
        pickFilm(rawTitle, hint, slotMin)?.let { titleCast(it.tv, it.id) }.orEmpty()

    /**
     * The lead actors of a film or show you're playing, by its TMDB id (no guessing by name): for the Cast row under
     * the film players' info bar (2026-11-30). A show: everyone across its seasons, by how many episodes they're in.
     */
    suspend fun titleCast(show: Boolean, tmdbId: Int): List<CastMember> {
        val k = (if (show) "tv:" else "movie:") + tmdbId
        casts.get(k)?.let { return it }
        val key = store.current().tmdbKey ?: return emptyList()
        val found = withTimeoutOrNull(8_000) {
            runCatching {
                val c = http.get(tmdb.url(if (show) "/tv/$tmdbId/aggregate_credits" else "/movie/$tmdbId/credits", key, mapOf("language" to "en-GB")), tmdb.headers(key))
                if (!c.ok) return@runCatching null
                c.body.array("cast").take(12).mapNotNull { j ->
                    val name = j.str("name") ?: return@mapNotNull null
                    val character = j.str("character") ?: (j.child("roles") as? JsonArray)?.firstOrNull()?.str("character")
                    CastMember(name, character?.ifBlank { null }, j.str("profile_path")?.let { "https://image.tmdb.org/t/p/w185$it" }, j.int("id"))
                }
            }.getOrNull()
        }
        if (found != null) casts.put(k, found)
        return found.orEmpty()
    }

    /** "New: Bridge of Lies", "Film: Heat (1995)", "Arsenal v Chelsea ᴸᶦᵛᵉ" → the name to look up. */
    private fun clean(t: String) = t
        .replace(Regex("^(New|Live|Film|Premiere|Movie)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), "")
        .replace(Regex("[ᴬ-ᵛ]+"), "")
        .replace(Regex("\\.?\\s*S\\d+\\s*E\\d+$", RegexOption.IGNORE_CASE), "")
        .trim().trimEnd('.')

    private fun norm(s: String) = s.lowercase().replace("&", "and").replace(Regex("[^a-z0-9]"), "")
}

/** A programme matched on TMDB: its kind ("tv" / "movie"), id, name there, and pictures (full addresses). */
data class TmdbTag(val type: String, val id: Int, val name: String?, val poster: String?, val backdrop: String?)
