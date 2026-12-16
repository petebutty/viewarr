package io.github.petebutty.viewarr.ui.arr

import java.text.Normalizer
import java.util.Locale

/**
 * Finding a film / show by what was typed or said, forgivingly: capitals, accents and punctuation don't count
 * ("amelie", "wall e", "spiderman"), nor does a leading "the", nor the order of the words; a number can be a digit,
 * a word or a Roman numeral ("ocean's 11", "rocky 2"), a digit standing in for a letter is read as the letter
 * ("seven" finds "Se7en"), a year narrows it ("alien 1979"), and a long word may be a letter or two out (what the
 * mic mishears). The last word is taken as the start of a word, so the list narrows while it's still being typed.
 */
internal object ArrMatch {
    private val marks = Regex("\\p{Mn}+")
    private val notWord = Regex("[^a-z0-9]+")
    private val apostrophes = Regex("['’‘`]")
    private val articles = setOf("the", "a", "an")
    private val numbers = mapOf(
        "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10",
        "eleven" to "11", "twelve" to "12", "thirteen" to "13", "twenty" to "20", "thirty" to "30", "hundred" to "100",
        "i" to "1", "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10",
    )
    private val lookAlike = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 'v', '8' to 'b')

    /** A name as it's compared: [bare] without a leading "the", [compact] without its spaces, [words] with each word's other spellings, [more] its studio / network and genres. */
    class Key(val plain: String, val bare: String, val compact: String, val words: List<String>, val year: Int?, val more: List<String>)

    /** What's looked for, the same way. */
    class Query(val plain: String, val bare: String, val compact: String, val tokens: List<String>)

    /** Lower case, no accents, "&" as "and", everything that isn't a letter or digit a space. */
    fun plain(s: String): String {
        val low = s.lowercase(Locale.ROOT).replace("&", " and ").replace(apostrophes, "")
            .replace("ø", "o").replace("æ", "ae").replace("œ", "oe").replace("ß", "ss").replace("ł", "l").replace("đ", "d")
        return Normalizer.normalize(low, Normalizer.Form.NFD).replace(marks, "").replace(notWord, " ").trim()
    }

    private fun bare(p: String): String {
        val first = p.substringBefore(' ')
        return if (first in articles && p.length > first.length) p.substring(first.length + 1) else p
    }

    /** "se7en" as "seven": only a word of letters and digits mixed. */
    private fun letters(w: String): String? =
        if (w.any { it.isDigit() } && w.any { it.isLetter() }) String(CharArray(w.length) { n -> lookAlike[w[n]] ?: w[n] }) else null

    fun key(title: String, original: String?, year: Int?, more: List<String>): Key {
        val p = plain(title)
        val all = (p.split(' ') + (original?.let { plain(it).split(' ') } ?: emptyList())).filter { it.isNotEmpty() }
        val words = LinkedHashSet<String>()
        for (w in all) {
            words.add(w)
            numbers[w]?.let { words.add(it) }
            letters(w)?.let { words.add(it) }
        }
        return Key(p, bare(p), p.replace(" ", ""), words.toList(), year, more.flatMap { plain(it).split(' ') }.filter { it.isNotEmpty() })
    }

    fun query(text: String): Query {
        val p = plain(text)
        val b = bare(p)
        return Query(p, b, p.replace(" ", ""), b.split(' ').filter { it.isNotEmpty() })
    }

    private fun isYear(t: String) = t.length == 4 && (t.startsWith("19") || t.startsWith("20")) && t.all { it.isDigit() }

    /** One word looked for is in the name: the start of one of its words, the same number spelt another way, or its year. */
    private fun hit(t: String, k: Key): Boolean {
        if (isYear(t) && t.toIntOrNull() == k.year) return true
        if (k.words.any { it.startsWith(t) }) return true
        val number = numbers[t] ?: return false
        return k.words.any { it == number }
    }

    /** The same, a letter out (two in a long word). */
    private fun near(t: String, k: Key): Boolean {
        if (t.length < 5) return false
        val slack = if (t.length >= 8) 2 else 1
        return k.words.any { w -> w.length >= t.length - slack && apart(t, if (w.length > t.length) w.substring(0, t.length) else w) <= slack }
    }

    /** How many letters changed, added or dropped turn [a] into [b]. */
    private fun apart(a: String, b: String): Int {
        var before = IntArray(b.length + 1) { it }
        var now = IntArray(b.length + 1)
        for (i in 1..a.length) {
            now[0] = i
            for (j in 1..b.length) now[j] = minOf(before[j] + 1, now[j - 1] + 1, before[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            val swap = before; before = now; now = swap
        }
        return before[b.length]
    }

    /**
     * How well [k] answers [q], 0 not at all: 100 the very name, 90 / 85 it starts with it, 80 / 70 every word is in
     * it, 60 it's in the name run together ("spiderman"), 40 a near miss, 30 it's the studio, network or genre.
     */
    fun score(q: Query, k: Key): Int {
        if (q.tokens.isEmpty()) return 1
        if (k.bare == q.bare || k.plain == q.plain) return 100
        if (k.bare.startsWith(q.bare + " ") || k.plain.startsWith(q.plain + " ")) return 90
        if (k.bare.startsWith(q.bare) || k.plain.startsWith(q.plain)) return 85
        if (q.tokens.all { hit(it, k) }) return if (k.bare.startsWith(q.tokens[0])) 80 else 70
        if (q.compact.length >= 3 && k.compact.contains(q.compact)) return 60
        if (q.tokens.all { hit(it, k) || near(it, k) }) return 40
        if (q.bare.length >= 3 && k.more.isNotEmpty() && q.tokens.all { t -> k.more.any { it.startsWith(t) } }) return 30
        return 0
    }
}
