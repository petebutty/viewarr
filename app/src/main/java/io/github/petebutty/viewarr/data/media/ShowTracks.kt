package io.github.petebutty.viewarr.data.media

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import java.util.Locale

/**
 * Audio & subtitles chosen on a show's page, kept for every episode of it. Each episode's file numbers its tracks its
 * own way (one release puts the forced English first, the next puts French first), so the choice is a language and a
 * kind, matched in each file as it opens: [audio] a language ("jpn"), [subs] null = as the file says, "off", or
 * "<language>|<kind>" with kind forced (only the foreign-language bits) / full / sdh.
 */
data class TrackPref(val audio: String? = null, val subs: String? = null) {
    val isEmpty get() = audio == null && subs == null
}

object ShowTracks {
    const val OFF = "off"
    private const val PREFS = "show_tracks"

    /** The show's key: its TMDB id, else IMDb id, else Viewarr's own key (the same show from any row or source). */
    fun keyOf(item: MediaItem): String = item.tmdbId?.let { "tmdb:$it" } ?: item.imdbId?.let { "imdb:$it" } ?: item.key

    fun get(context: Context, item: MediaItem): TrackPref? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val k = keyOf(item)
        return TrackPref(p.getString("$k|audio", null), p.getString("$k|subs", null)).takeUnless { it.isEmpty }
    }

    fun set(context: Context, item: MediaItem, pref: TrackPref?) {
        val k = keyOf(item)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (pref?.audio != null) putString("$k|audio", pref.audio) else remove("$k|audio")
            if (pref?.subs != null) putString("$k|subs", pref.subs) else remove("$k|subs")
        }.apply()
    }

    /** "en", "eng", "en-GB", "English" → "eng" (null: not known, "und"). */
    fun lang(code: String?): String? {
        val c = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotEmpty() && it != "und" && it != "unknown" } ?: return null
        if (c.length > 3) return Locale.getAvailableLocales().firstOrNull { it.getDisplayLanguage(Locale.ENGLISH).equals(c, true) }
            ?.let { runCatching { it.isO3Language }.getOrNull() } ?: c
        // (Bibliographic codes some files use: "fre", "ger", "chi", "dut"… → the ones Android gives.)
        return BIB[c] ?: runCatching { Locale(c).isO3Language }.getOrNull()?.ifEmpty { null } ?: c
    }
    private val BIB = mapOf("fre" to "fra", "ger" to "deu", "chi" to "zho", "dut" to "nld", "cze" to "ces", "gre" to "ell", "per" to "fas",
        "rum" to "ron", "slo" to "slk", "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "geo" to "kat", "ice" to "isl",
        "mac" to "mkd", "mao" to "mri", "may" to "msa", "tib" to "bod", "wel" to "cym")

    /** For mpv's alang / slang: both forms, "eng,en" (files carry either). */
    fun mpvCodes(lang: String): String = listOfNotNull(lang, Locale.getAvailableLocales().firstOrNull { runCatching { it.isO3Language }.getOrNull() == lang }?.language)
        .distinct().joinToString(",")

    /** A language's name ("eng" → "English"). */
    fun name(lang: String): String = Locale.getAvailableLocales().firstOrNull { runCatching { it.isO3Language }.getOrNull() == lang }
        ?.getDisplayLanguage(Locale.ENGLISH)?.ifEmpty { null } ?: lang.uppercase()

    /** A subtitle track's kind, from its flags or (files often lack them) its name. */
    fun kind(label: String?, forced: Boolean, sdh: Boolean): String {
        val l = label.orEmpty()
        return when {
            forced || l.contains("forced", true) || l.contains("foreign", true) || l.contains("signs", true) -> "forced"
            sdh || Regex("""\b(SDH|HI|CC)\b""").containsMatchIn(l) || l.contains("hearing", true) -> "sdh"
            else -> "full"
        }
    }

    fun subsLabel(subs: String?): String = when (subs) {
        null -> "As the file says"
        OFF -> "Off"
        else -> subs.split('|').let { (l, k) -> name(l) + when (k) { "forced" -> " · forced (foreign-language bits only)"; "sdh" -> " · SDH"; else -> "" } }
    }

    fun label(p: TrackPref?): String = if (p == null || p.isEmpty) "As each file says" else
        listOfNotNull(p.audio?.let { "${name(it)} audio" }, p.subs?.let { if (it == OFF) "subtitles off" else subsLabel(it) + " subtitles" }).joinToString(", ")

    /**
     * The choice applied to the file ExoPlayer opened. A subtitle kind the file hasn't got in that language: none
     * (better nothing than the full English over an English-speaking scene); a forced choice falls back to nothing too.
     */
    fun applyExo(tracks: Tracks, pref: TrackPref, b: TrackSelectionParameters.Builder) {
        fun all(type: Int) = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { g to it } }
        pref.audio?.let { want ->
            all(C.TRACK_TYPE_AUDIO).firstOrNull { (g, i) -> lang(g.getTrackFormat(i).language) == want }
                ?.let { (g, i) -> b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)) }
        }
        val subs = pref.subs ?: return
        if (subs == OFF) { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); return }
        val (want, wantKind) = subs.split('|').let { it[0] to it.getOrElse(1) { "full" } }
        fun kindOf(f: Format) = kind(f.label, f.selectionFlags and C.SELECTION_FLAG_FORCED != 0, f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0)
        val same = all(C.TRACK_TYPE_TEXT).filter { (g, i) -> lang(g.getTrackFormat(i).language) == want }
        // (Full asked for and only SDH there, or the other way round: that will do. Forced: only forced.)
        val pick = same.firstOrNull { (g, i) -> kindOf(g.getTrackFormat(i)) == wantKind }
            ?: if (wantKind != "forced") same.firstOrNull { (g, i) -> kindOf(g.getTrackFormat(i)) != "forced" } else null
        if (pick == null) { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); return }
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second))
    }

    /** The choices for the show's page, from one episode's tracks: each audio language, and each subtitle language and kind. */
    fun choices(t: TitleTracks): Pair<List<String>, List<String>> {
        val audio = t.audio.mapNotNull { it.lang }.distinct()
        val subs = t.subtitles.mapNotNull { s -> s.lang?.let { "$it|${kind(s.label, s.forced, s.sdh)}" } }.distinct()
        return audio to subs
    }
}
