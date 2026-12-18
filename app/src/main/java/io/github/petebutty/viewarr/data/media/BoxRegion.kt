package io.github.petebutty.viewarr.data.media

/**
 * Which country the box is in, for country-specific facts such as when a film is out at home (2026-12-17). From the
 * town set for the weather first (where the box really is), then the box's time zone, then its language setting,
 * else the US. Boxes are often left on "GMT" and US English wherever they are, so the town comes first.
 */
object BoxRegion {
    /** The weather town's country (its two-letter code), set by the home screen's weather; empty when none is set. */
    @Volatile var town: String = ""

    val country: String get() {
        town.takeIf { it.length == 2 }?.let { return it.uppercase() }
        runCatching { android.icu.util.TimeZone.getRegion(java.util.TimeZone.getDefault().id) }.getOrNull()
            ?.takeIf { it.length == 2 && it.all(Char::isLetter) }?.let { return it.uppercase() }
        java.util.Locale.getDefault().country.takeIf { it.length == 2 }?.let { return it.uppercase() }
        return "US"
    }
}
