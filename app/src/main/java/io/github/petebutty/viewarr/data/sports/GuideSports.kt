package io.github.petebutty.viewarr.data.sports

/**
 * Sports ESPN doesn't cover (boxing, darts, snooker…): followed in Settings → Sports like a league, their events found
 * in the user's own TV guide by title instead (SportsHub). Nothing is sent anywhere. 2026-12-07.
 */
object GuideSports {
    /** [words]: what's searched for in programme titles; [names]: what typing in the search finds it by. */
    data class GuideSport(val id: String, val label: String, val emoji: String, val words: List<String>, val names: List<String>,
                          /** Titles with these aren't the sport ("Boxing Day"). */
                          val notWords: List<String> = emptyList()) {
        /** One of [words] as a whole word. */
        val match = Regex("\\b(" + words.joinToString("|") { Regex.escape(it) } + ")\\b", RegexOption.IGNORE_CASE)
        val not = if (notWords.isEmpty()) Regex("(?!)") else Regex("\\b(" + notWords.joinToString("|") { Regex.escape(it) } + ")\\b", RegexOption.IGNORE_CASE)
    }

    val all = listOf(
        GuideSport("boxing", "Boxing", "🥊", listOf("boxing", "matchroom", "queensberry", "boxxer"), listOf("boxing", "boxer", "fight"), notWords = listOf("boxing day")),
        GuideSport("wrestling", "Wrestling", "🤼", listOf("wwe", "aew", "wrestling", "smackdown"), listOf("wrestling", "wwe", "aew")),
        GuideSport("darts", "Darts", "🎯", listOf("darts"), listOf("darts", "pdc")),
        GuideSport("snooker", "Snooker", "🎱", listOf("snooker"), listOf("snooker")),
        GuideSport("horseracing", "Horse racing", "🏇", listOf("horse racing", "live racing", "racing live"), listOf("horse racing", "horses", "racing")),
        GuideSport("cycling", "Cycling", "🚴", listOf("cycling", "tour de france", "giro d'italia", "vuelta"), listOf("cycling", "tour de france")),
        GuideSport("motogp", "MotoGP and bikes", "🏍️", listOf("motogp", "moto gp", "superbikes", "speedway"), listOf("motogp", "superbikes", "bikes", "speedway")),
    )

    const val PREFIX = "guide/"

    fun of(f: SportFollow): GuideSport? = if (f.kind == SportFollow.Kind.Guide) byId(f.id) else null
    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** The guide sports [q] names (a name it's known by, or the start of one). */
    fun named(q: String): List<GuideSport> {
        val t = q.trim().lowercase()
        if (t.length < 3) return emptyList()
        return all.filter { g -> g.names.any { it == t || it.startsWith(t) } || g.label.lowercase().startsWith(t) }
    }

    fun follow(g: GuideSport) = SportFollow(SportFollow.Kind.Guide, PREFIX + g.id, g.id, g.label, null, detail = "From your TV guide")
}
