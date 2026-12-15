package io.github.petebutty.viewarr.data.media

import android.content.Context
import android.util.Log
import io.github.petebutty.viewarr.data.remote.services.HttpJson
import io.github.petebutty.viewarr.data.remote.services.array
import io.github.petebutty.viewarr.data.remote.services.asArray
import io.github.petebutty.viewarr.data.remote.services.child
import io.github.petebutty.viewarr.data.remote.services.int
import io.github.petebutty.viewarr.data.remote.services.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The lists a Discover page (Previewarr's Discover Movies / Discover Shows) can show as rows, each switched on or off
 * (2026-12-15). Three kinds, none needing anything set up:
 *  - Trakt's own charts: most anticipated, most watched this week, box office. On to start with.
 *  - A genre: Trakt's chart for it (most watched this week, trending or popular: one choice for every genre). Made by
 *    Trakt from what's being watched, so always current.
 *  - Curated lists: public Trakt and MDBList lists kept up by their makers. Which ones is a small file fetched from
 *    GitHub once a day ([CATALOGUE_URL]), so a list that's given up can be swapped without a new app; [BUILT_IN] until
 *    that's been read.
 *  - Lists of your own choosing ([mine]): picked from Trakt's popular or trending lists or a search there, or given
 *    by address (a public Trakt or MDBList list).
 * Trakt is read with the app's own client id (no sign-in); a public MDBList list by its address, with no key.
 * Each row is asked for at most every 12 hours and kept on the box.
 */
object DiscoverLists {
    private const val TAG = "DiscoverLists"
    private const val PREFS = "discover_lists"
    private const val CATALOGUE_URL = "https://raw.githubusercontent.com/petebutty/previewarr/main/lists.json"
    private const val FRESH_MS = 12 * 3_600_000L
    private const val TRAKT = "https://api.trakt.tv/"

    enum class Kind { Chart, Genre, List }

    /**
     * One list. [path]: Trakt's path with "{kind}" where "movies" / "shows" goes, or (MDBList) "user/slug". [by]: who
     * keeps it.
     */
    class Entry(val id: String, val name: String, val by: String, val kind: Kind, val mdblist: Boolean, val path: String,
        val movies: Boolean = true, val shows: Boolean = true) {
        fun has(type: MediaType) = if (type == MediaType.Show) shows else movies
    }

    val CHARTS = listOf(
        Entry("chart-anticipated", "Most anticipated", "Trakt", Kind.Chart, false, "{kind}/anticipated"),
        Entry("chart-watched", "Most watched this week", "Trakt", Kind.Chart, false, "{kind}/watched/weekly"),
        Entry("chart-boxoffice", "Box office", "Trakt", Kind.Chart, false, "movies/boxoffice", shows = false),
    )

    /** Trakt's genres worth a row (its slug, the row's name; films only / shows only where Trakt has it for one). */
    private val GENRE_NAMES = listOf(
        "action" to "Action", "adventure" to "Adventure", "animation" to "Animation", "anime" to "Anime", "comedy" to "Comedy",
        "crime" to "Crime", "documentary" to "Documentary", "drama" to "Drama", "family" to "Family", "fantasy" to "Fantasy",
        "history" to "History", "holiday" to "Holiday", "horror" to "Horror", "music" to "Music", "musical" to "Musical",
        "mystery" to "Mystery", "romance" to "Romance", "science-fiction" to "Science fiction", "superhero" to "Superhero",
        "thriller" to "Thriller", "war" to "War", "western" to "Western",
        "children" to "Children's", "game-show" to "Game shows", "reality" to "Reality", "talk-show" to "Talk shows",
    )
    private val SHOWS_ONLY = setOf("children", "game-show", "reality", "talk-show")
    val GENRES = GENRE_NAMES.map { (slug, name) -> Entry("genre-$slug", name, "Trakt", Kind.Genre, false, slug, movies = slug !in SHOWS_ONLY) }

    /** What a genre's row is: Trakt's chart of that name, narrowed to the genre. */
    val GENRE_MODES = listOf("Most watched this week", "Trending now", "Popular")
    private val GENRE_PATHS = listOf("{kind}/watched/weekly", "{kind}/trending", "{kind}/popular")

    private val BUILT_IN = listOf(
        Entry("imdb-top-films", "IMDb top 250 films", "Trakt", Kind.List, false, "lists/2142753/items/{kind}", shows = false),
        Entry("imdb-top-shows", "IMDb top TV shows", "Trakt", Kind.List, false, "lists/2143363/items/{kind}", movies = false),
        Entry("giladg-latest", "Latest releases", "giladg on Trakt", Kind.List, false, "users/giladg/lists/latest-releases/items/{kind}", shows = false),
        Entry("giladg-4k", "Latest 4K releases", "giladg on Trakt", Kind.List, false, "users/giladg/lists/latest-4k-releases/items/{kind}", shows = false),
        Entry("giladg-standup", "Latest stand-up comedy", "giladg on Trakt", Kind.List, false, "users/giladg/lists/latest-standup-comedy/items/{kind}", shows = false),
        Entry("giladg-never-saw", "The best film you never saw", "giladg on Trakt", Kind.List, false, "users/giladg/lists/the-best-movie-you-never-saw/items/{kind}", shows = false),
        Entry("mdb-top-watched", "Top watched films of the week", "linaspurinis on MDBList", Kind.List, true, "linaspurinis/top-watched-movies-of-the-week", shows = false),
        Entry("mdb-certified-fresh", "Latest Certified Fresh", "linaspurinis on MDBList", Kind.List, true, "linaspurinis/latest-certified-fresh-releases", shows = false),
        Entry("mdb-moviemeter", "IMDb Moviemeter top 100", "linaspurinis on MDBList", Kind.List, true, "linaspurinis/imdb-moviemeter-top-100", shows = false),
        Entry("mdb-best-new-shows", "Best new shows", "linaspurinis on MDBList", Kind.List, true, "linaspurinis/best-new-shows", movies = false),
    )

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- Which are on ----

    /** On or off; the charts are on until switched off, the rest off until switched on. */
    fun isOn(c: Context, e: Entry) = prefs(c).getBoolean("on:" + e.id, e.kind == Kind.Chart)
    fun setOn(c: Context, e: Entry, on: Boolean) { prefs(c).edit().putBoolean("on:" + e.id, on).apply(); changed() }
    fun genreMode(c: Context) = prefs(c).getInt("genre_mode", 0).coerceIn(GENRE_MODES.indices)
    fun setGenreMode(c: Context, mode: Int) { prefs(c).edit().putInt("genre_mode", mode).apply(); changed() }

    /** The pages (by kind) whose rows were asked for before the last change here: to be asked for again when next opened. */
    private val stale = HashSet<MediaType>()
    private fun changed() = synchronized(stale) { stale += MediaType.Movie; stale += MediaType.Show }
    /** [type]'s page is being (re)opened: true once after a change, when its rows should be loaded again. */
    fun takeStale(type: MediaType) = synchronized(stale) { stale.remove(type) }

    // ---- The curated lists on offer ----

    /** The curated lists: the file from GitHub as last read (asked for once a day by [refreshCatalogue]), or the built-in ones. */
    fun lists(c: Context): List<Entry> = prefs(c).getString("catalogue", null)?.let { parseCatalogue(it) }?.takeIf { it.isNotEmpty() } ?: BUILT_IN

    /** {"v":1,"lists":[{"id","name","by","source":"trakt"|"mdblist","path","kind":"movies"|"shows"|"both"}]} */
    private fun parseCatalogue(text: String): List<Entry>? = runCatching {
        val o = Json.parseToJsonElement(text)
        if (o.int("v") != 1) return null
        o.array("lists").mapNotNull { j ->
            val id = j.str("id") ?: return@mapNotNull null
            val path = j.str("path")?.takeIf { p -> !p.contains("://") && !p.contains("..") } ?: return@mapNotNull null
            val kind = j.str("kind")
            Entry(id, j.str("name") ?: return@mapNotNull null, j.str("by").orEmpty(), Kind.List, j.str("source") == "mdblist", path,
                movies = kind != "shows", shows = kind != "movies")
        }
    }.getOrNull()

    private suspend fun refreshCatalogue(c: Context, http: HttpJson) {
        val p = prefs(c)
        if (System.currentTimeMillis() - p.getLong("catalogue_at", 0) < 24 * 3_600_000L) return
        p.edit().putLong("catalogue_at", System.currentTimeMillis()).apply()
        val body = runCatching { http.get(CATALOGUE_URL) }.getOrNull()?.takeIf { it.ok }?.body?.toString() ?: return
        if (!parseCatalogue(body).isNullOrEmpty()) p.edit().putString("catalogue", body).apply()
    }

    /** The lists switched on that have something for [type], in the order their rows come: charts, lists, yours, genres. */
    fun enabled(c: Context, type: MediaType): List<Entry> = (CHARTS + lists(c) + mine(c) + GENRES).filter { it.has(type) && isOn(c, it) }

    // ---- Lists of your own ----

    /** The lists added here, oldest first (kept as the catalogue file is written). */
    fun mine(c: Context): List<Entry> = prefs(c).getString("mine", null)?.let { parseCatalogue(it) }.orEmpty()
    private fun setMine(c: Context, list: List<Entry>) {
        val text = buildJsonObject {
            put("v", 1)
            put("lists", buildJsonArray {
                list.forEach { e -> add(buildJsonObject { put("id", e.id); put("name", e.name); put("by", e.by); put("source", if (e.mdblist) "mdblist" else "trakt"); put("path", e.path); put("kind", "both") }) }
            })
        }.toString()
        prefs(c).edit().putString("mine", text).apply()
        changed()
    }
    fun isMine(c: Context, e: Entry) = mine(c).any { it.id == e.id }
    /** Added, its row on from the start. */
    fun add(c: Context, e: Entry) { if (!isMine(c, e)) setMine(c, mine(c) + e); setOn(c, e, true) }
    fun remove(c: Context, e: Entry) { setMine(c, mine(c).filter { it.id != e.id }); prefs(c).edit().remove("on:" + e.id).apply() }

    /** A list that can be added: [count], how many titles it has (where known). */
    class Found(val entry: Entry, val count: Int?)

    private fun own(mdblist: Boolean, path: String, name: String, by: String) =
        Entry("mine-" + (if (mdblist) "m" else "t") + Integer.toHexString(path.hashCode()), name, by, Kind.List, mdblist, path)

    /** A list as Trakt describes it. (By its number: that reads any public list, Trakt's official ones too.) */
    private fun traktFound(l: JsonElement?): Found? {
        val id = l.child("ids").int("trakt") ?: return null
        if (l.str("privacy")?.let { it != "public" } == true) return null
        val user = l.child("user").child("ids").str("slug")
        return Found(own(false, "lists/$id/items/{kind}", l.str("name") ?: return null, if (user == null) "Trakt" else "$user on Trakt"), l.int("item_count"))
    }

    /** Trakt's [what] lists ("popular", "trending"), or (a [query]) the ones a search there finds. Null: it didn't answer. */
    suspend fun find(http: HttpJson, traktHeaders: Map<String, String>, what: String, query: String?): List<Found>? {
        val url = if (query != null) TRAKT + "search/list?limit=40&query=" + java.net.URLEncoder.encode(query, "UTF-8") else TRAKT + "lists/$what?limit=40"
        val r = runCatching { http.get(url, traktHeaders) }.getOrNull()?.takeIf { it.ok } ?: return null
        return r.body.asArray().mapNotNull { traktFound(it.child("list")) }.filter { (it.count ?: 1) > 0 }.distinctBy { it.entry.id }
    }

    private val TRAKT_USER_LIST = Regex("(?i)trakt\\.tv/users/([^/?#\\s]+)/lists/([^/?#\\s]+)")
    private val TRAKT_LIST = Regex("(?i)trakt\\.tv/lists/(?:official/)?([^/?#\\s]+)")
    private val MDBLIST = Regex("(?i)mdblist\\.com/lists/([^/?#\\s]+)/([^/?#\\s]+)")
    private val BARE = Regex("^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$")

    /**
     * The public list at [address]: a Trakt list's page (trakt.tv/users/<name>/lists/<list>, trakt.tv/lists/<number>),
     * an MDBList one (mdblist.com/lists/<name>/<list>), or just "<name>/<list>" (looked for on Trakt, then MDBList).
     * Null: not a list's address, or there's no public list there.
     */
    suspend fun byAddress(http: HttpJson, traktHeaders: Map<String, String>, address: String): Found? {
        val a = address.trim()
        suspend fun trakt(path: String) = runCatching { http.get(TRAKT + path, traktHeaders) }.getOrNull()?.takeIf { it.ok }?.body?.let { traktFound(it) }
        suspend fun mdb(user: String, slug: String): Found? {
            val body = runCatching { http.get("https://mdblist.com/lists/$user/$slug/json") }.getOrNull()?.takeIf { it.ok }?.body ?: return null
            val n = body.asArray().size
            if (n == 0) return null
            val name = slug.replace('-', ' ').replaceFirstChar { it.uppercase() }
            return Found(own(true, "$user/$slug", name, "$user on MDBList"), n)
        }
        MDBLIST.find(a)?.let { m -> return mdb(m.groupValues[1], m.groupValues[2].removeSuffix("/json")) }
        TRAKT_USER_LIST.find(a)?.let { m -> return trakt("users/${m.groupValues[1]}/lists/${m.groupValues[2]}") }
        TRAKT_LIST.find(a)?.let { m -> return trakt("lists/${m.groupValues[1]}") }
        BARE.find(a)?.let { m -> return trakt("users/${m.groupValues[1]}/lists/${m.groupValues[2]}") ?: mdb(m.groupValues[1], m.groupValues[2]) }
        return null
    }

    // ---- Their rows ----

    /** A row's id here: "list-…" (Discover puts these on its pages only). */
    const val ROW = "list-"

    private val lock = Any()
    private var cache: MutableMap<String, Pair<Long, List<MediaItem>>>? = null
    private fun file(c: Context) = java.io.File(c.filesDir, "discover_lists.json")

    private fun loaded(c: Context): MutableMap<String, Pair<Long, List<MediaItem>>> = synchronized(lock) {
        cache ?: HashMap<String, Pair<Long, List<MediaItem>>>().also { m ->
            runCatching {
                val o = Json.parseToJsonElement(file(c).readText()) as JsonObject
                o.forEach { (url, v) ->
                    val at = v.str("at")?.toLongOrNull() ?: return@forEach
                    m[url] = at to v.array("items").mapNotNull { j ->
                        val type = if (j.str("k") == "s") MediaType.Show else MediaType.Movie
                        item(type, j.str("t"), j.int("y"), j.int("m"), j.str("i"), j.str("o").orEmpty())
                    }
                }
            }
            cache = m
        }
    }

    private fun save(c: Context) = synchronized(lock) {
        val m = cache ?: return@synchronized
        // (Rows not asked for in a week, e.g. a list switched off: dropped.)
        val cut = System.currentTimeMillis() - 7 * 86_400_000L
        m.entries.removeAll { it.value.first < cut }
        runCatching {
            val text = buildJsonObject {
                m.forEach { (url, v) ->
                    put(url, buildJsonObject {
                        put("at", v.first.toString())
                        put("items", buildJsonArray {
                            v.second.forEach { i ->
                                add(buildJsonObject {
                                    put("k", if (i.type == MediaType.Show) "s" else "m"); put("t", i.title)
                                    i.year?.let { put("y", it) }; i.tmdbId?.let { put("m", it) }; i.imdbId?.let { put("i", it) }; put("o", i.origin)
                                })
                            }
                        })
                    })
                }
            }.toString()
            val tmp = java.io.File(c.filesDir, "discover_lists.json.tmp")
            tmp.writeText(text); tmp.renameTo(file(c))
        }
    }

    private fun item(type: MediaType, title: String?, year: Int?, tmdb: Int?, imdb: String?, origin: String): MediaItem? {
        val key = tmdb?.let { "tmdb:${type.name}:$it" } ?: imdb?.let { "imdb:$it" } ?: return null
        return MediaItem(key = key, type = type, title = title ?: return null, year = year, tmdbId = tmdb, imdbId = imdb, origin = origin)
    }

    /**
     * [e]'s row for [type]'s page (its titles as Trakt / MDBList name them: no pictures yet), or null when it has none
     * or couldn't be read and there's no earlier copy. [traktHeaders]: the app's own (no sign-in).
     */
    suspend fun row(c: Context, http: HttpJson, traktHeaders: Map<String, String>, e: Entry, type: MediaType): MediaRow? {
        if (e.kind == Kind.List) runCatching { refreshCatalogue(c, http) }
        val kind = if (type == MediaType.Movie) "movies" else "shows"
        val url = when {
            e.mdblist -> "https://mdblist.com/lists/${e.path}/json"
            e.kind == Kind.Genre -> TRAKT + GENRE_PATHS[genreMode(c)].replace("{kind}", kind) + "?genres=${e.path}&limit=40"
            else -> TRAKT + e.path.replace("{kind}", kind) + "?limit=" + (if (e.kind == Kind.List) 60 else 40)
        }
        val key = if (e.mdblist) "$url#$kind" else url
        val m = loaded(c)
        val had = synchronized(lock) { m[key] }
        val now = System.currentTimeMillis()
        val items = if (had != null && now - had.first < FRESH_MS) had.second else {
            val got = runCatching { http.get(url, if (e.mdblist) emptyMap() else traktHeaders) }.getOrNull()?.takeIf { it.ok }?.body
                ?.let { if (e.mdblist) mdblistItems(it, type, e.name) else traktItems(it, type, e.name) }
            if (got == null) Log.w(TAG, "${e.id}: not read")
            // (Not read, or read as nothing: the copy from before stays, and it's asked for again next time.)
            if (got.isNullOrEmpty()) had?.second.orEmpty() else got.also { synchronized(lock) { m[key] = now to it }; save(c) }
        }
        return MediaRow("$ROW${e.id}-${type.name}", e.name, items).takeIf { items.isNotEmpty() }
    }

    /** Trakt: the titles themselves ("popular"), or each inside an entry with its count or rank ("movie": {…}). */
    private fun traktItems(body: JsonElement?, type: MediaType, origin: String): List<MediaItem> {
        val field = if (type == MediaType.Movie) "movie" else "show"
        return body.asArray().mapNotNull { e ->
            val j = e.child(field) ?: e
            val ids = j.child("ids")
            item(type, j.str("title"), j.int("year"), ids.int("tmdb"), ids.str("imdb"), origin)
        }
    }

    /** MDBList: [{"id": its TMDB id, "imdb_id", "title", "mediatype": "movie" | "show", "release_year"}]. */
    private fun mdblistItems(body: JsonElement?, type: MediaType, origin: String): List<MediaItem> {
        val want = if (type == MediaType.Movie) "movie" else "show"
        return body.asArray().filter { it.str("mediatype") == want }.take(60)
            .mapNotNull { j -> item(type, j.str("title"), j.int("release_year"), j.int("id"), j.str("imdb_id"), origin) }
    }
}
