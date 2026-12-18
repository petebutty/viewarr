package io.github.petebutty.viewarr.ui.arr

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind

/**
 * Which of the library is listed, and in what order: kept while the app runs. What's looked for ([find]) is matched
 * forgivingly (ArrMatch) and puts the best match first; [show] is one of the states, and [profile], [folder] and
 * [genre] narrow it further, all at once.
 */
internal object ArrLibraryView {
    /** [only]: a choice for films alone, or shows alone. */
    enum class Show(val label: String, val only: Kind? = null) {
        All("everything"), Missing("missing"), Monitored("watched for"), Unwatched("not watched for"), OnDisk("on the disk"), NoFile("nothing on the disk"),
        NotOut("not out yet", Kind.Radarr), Continuing("still running", Kind.Sonarr), Ended("ended", Kind.Sonarr), ComingUp("with an episode coming up", Kind.Sonarr),
        Recent("added in the last month"),
    }
    enum class Sort(val label: String, val only: Kind? = null) {
        Name("A to Z"), NameZ("Z to A"), Newest("newest added"), Oldest("oldest added"), YearNew("newest released"), YearOld("oldest released"),
        Biggest("biggest"), Smallest("smallest"), Rated("best rated"), Longest("longest", Kind.Radarr),
        Next("next episode soonest", Kind.Sonarr), MostMissing("most episodes missing", Kind.Sonarr),
    }
    var show by mutableStateOf(Show.All)
    var sort by mutableStateOf(Sort.Name)
    var find by mutableStateOf("")
    var profile by mutableStateOf<Int?>(null)
    var folder by mutableStateOf<String?>(null)
    var genre by mutableStateOf<String?>(null)
    // Where the list was when the page was covered (a title's own page opened from it): the line at the top, how far
    // it had slid, and the line highlighted. Coming back, the list is put there again ([back]); opening the page afresh
    // from its tile starts at the top (ArrPage.show).
    var keptAt = 0
    var keptOffset = 0
    var keptId: Int? = null
    var back = false
    fun forgetPlace() { keptAt = 0; keptOffset = 0; keptId = null; back = false }

    /** Asked for by voice or the keyboard's search key: the highlight goes to the first line found, once it's there. */
    var land by mutableStateOf(false)

    val filtered: Boolean get() = show != Show.All || profile != null || folder != null || genre != null
    fun clear() { show = Show.All; profile = null; folder = null; genre = null }

    /** What narrows the list now, in words (null: nothing does). */
    fun words(profiles: Map<Int, String>): String? =
        listOfNotNull(show.label.takeIf { show != Show.All }, profile?.let { profiles[it] ?: "one quality profile" }, folder, genre).joinToString(", ").ifEmpty { null }

    fun passes(i: ArrService.Item, s: Show): Boolean = when (s) {
        Show.All -> true
        Show.Missing -> i.missing
        Show.Monitored -> i.monitored
        Show.Unwatched -> !i.monitored
        Show.OnDisk -> i.hasFile
        Show.NoFile -> !i.hasFile
        Show.NotOut -> !i.hasFile && !i.available
        Show.Continuing -> i.status == "continuing" || i.status == "upcoming"
        Show.Ended -> i.status == "ended"
        Show.ComingUp -> i.nextAiring != null
        Show.Recent -> (i.added ?: 0L) > System.currentTimeMillis() - 30L * 86_400_000L
    }

    private fun kept(i: ArrService.Item): Boolean = passes(i, show) && (profile == null || i.profileId == profile) &&
        (folder == null || i.folder?.trimEnd('/') == folder) && (genre == null || i.genres.any { it == genre })

    /** Each name as it's compared, worked out once (again only if it's renamed). */
    private val keys = HashMap<String, Pair<String, ArrMatch.Key>>()
    private fun key(i: ArrService.Item): ArrMatch.Key {
        val id = i.kind.name + i.id
        keys[id]?.takeIf { it.first == i.title }?.let { return it.second }
        return ArrMatch.key(i.title, i.originalTitle, i.year, listOfNotNull(i.studio) + i.genres).also { keys[id] = i.title to it }
    }

    private fun order(): Comparator<ArrService.Item> = when (sort) {
        Sort.Name -> compareBy<ArrService.Item> { it.sortTitle }
        Sort.NameZ -> compareByDescending<ArrService.Item> { it.sortTitle }
        Sort.Newest -> compareByDescending<ArrService.Item> { it.added ?: 0L }
        Sort.Oldest -> compareBy<ArrService.Item> { it.added ?: Long.MAX_VALUE }
        Sort.YearNew -> compareByDescending<ArrService.Item> { it.year ?: 0 }
        Sort.YearOld -> compareBy<ArrService.Item> { it.year ?: Int.MAX_VALUE }
        Sort.Biggest -> compareByDescending<ArrService.Item> { it.bytes }
        Sort.Smallest -> compareBy<ArrService.Item> { it.bytes }
        Sort.Rated -> compareByDescending<ArrService.Item> { it.rating }
        Sort.Longest -> compareByDescending<ArrService.Item> { it.runtime }
        Sort.Next -> compareBy<ArrService.Item> { it.nextAiring ?: Long.MAX_VALUE }
        Sort.MostMissing -> compareByDescending<ArrService.Item> { (it.episodes - it.episodesHave).coerceAtLeast(0) }
    }.thenBy { it.sortTitle }

    /** The list as it's shown. [filters] false: everything that answers [find], whatever Show is set to. */
    fun of(all: List<ArrService.Item>, filters: Boolean = true): List<ArrService.Item> {
        val kept = if (filters) all.filter { kept(it) } else all
        val order = order()
        val q = ArrMatch.query(find)
        if (q.tokens.isEmpty()) return kept.sortedWith(order)
        val scored = kept.mapNotNull { i -> ArrMatch.score(q, key(i)).takeIf { it > 0 }?.let { it to i } }
        val best = scored.maxOfOrNull { it.first } ?: return emptyList()
        // (The near misses only when nothing has the name properly: beside real matches they're noise.)
        return scored.filter { best < 60 || it.first >= 60 || it.first == 30 }
            .sortedWith(compareByDescending<Pair<Int, ArrService.Item>> { it.first }.thenBy(order) { it.second }).map { it.second }
    }

    /** What a line is filed under in this order (its letter, its decade, the year it was added…), for jumping to. Null: this order has no such thing. */
    private fun mark(i: ArrService.Item): String? = when (sort) {
        Sort.Name, Sort.NameZ -> i.sortTitle.firstOrNull()?.let { if (it.isLetter()) it.uppercaseChar().toString() else "#" } ?: "#"
        Sort.YearNew, Sort.YearOld -> i.year?.let { "${it / 10 * 10}s" } ?: "No year"
        Sort.Newest, Sort.Oldest -> i.added?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).year.toString() }
        Sort.Rated -> if (i.rating > 0) "${i.rating.toInt()}+" else "None"
        else -> null
    }

    /** Where each letter (decade, year…) starts in [list], in its order. None while something is being looked for: that's best match first. */
    fun marks(list: List<ArrService.Item>): List<Pair<String, Int>> {
        if (find.isNotBlank()) return emptyList()
        val out = ArrayList<Pair<String, Int>>()
        var last: String? = null
        list.forEachIndexed { n, i ->
            val m = mark(i)
            if (m != null && m != last) { out.add(m to n); last = m }
        }
        return out
    }
}

/** Their word for where a film / show stands, in plain words. */
internal fun arrStatus(status: String?): String? = when (status) {
    "continuing" -> "still running"; "ended" -> "ended"; "upcoming" -> "not started yet"
    "announced" -> "announced"; "inCinemas" -> "in cinemas"; "released" -> "released"
    else -> null
}

internal fun arrMinutes(n: Int): String? = if (n <= 0) null else if (n < 60) "$n min" else "${n / 60}h ${n % 60}m"

internal fun arrStars(rating: Double): String? = if (rating <= 0) null else "★ " + String.format(java.util.Locale.UK, "%.1f", rating)
