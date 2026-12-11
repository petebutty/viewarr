package io.github.petebutty.viewarr.data.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.compose.ui.graphics.toArgb
import io.github.petebutty.viewarr.BuildConfig
import io.github.petebutty.viewarr.data.report.ReportSender
import io.github.petebutty.viewarr.data.sync.SettingsShare
import io.github.petebutty.viewarr.ui.theme.GlassTints
import io.github.petebutty.viewarr.ui.theme.GuideColours
import io.github.petebutty.viewarr.ui.theme.LiveColours
import io.github.petebutty.viewarr.ui.theme.ThemePresets
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.Calendar

/**
 * Looks (Settings → Appearance → Looks, 2026-12-08): the app's look (colours, glass, borders, corners, the info bar's
 * style, the guide's colours, the font) saved under a name, switched in one go, shared as a code ("VLT-aB12c") and
 * browsed in the community gallery (looks/index.json in the app's GitHub repository: codes are only kept 3 days, so
 * approved looks are copied there for good). Night look: a look of your choice from one time to another, your own look
 * put back after.
 *
 * A look is only the keys in [OPTS] and [OTHER]: nothing about what shows, how things behave, servers or people. Saved
 * looks live in the appearance store (they go with Back up / settings codes); what's needed to undo a look or end the
 * night stays on this TV (its own prefs), so another TV never "ends" a night it didn't start.
 */
object Looks {
    /** The display settings that are a look (UiOpts names). */
    val OPTS: List<String> = UiOpts.run {
        listOf(FONT, GLASS_TINT, LIVE_BG, LIVE_ACCENT, LIVE_SELECT, MENU_EDGE, MENU_TINT, INFOBAR_STYLE, INFOBAR_CORNERS, INFOBAR_WIDTH,
            INFOBAR_SIZE, POPUP_GLASS, POPUP_SEE, PANEL_SEE, PANEL_COLOUR, BORDER_COLOUR, BANNER_BORDER, WALL_SHADE, GUIDE_SHADE,
            GUIDE_DETAILS_BOX, GUIDE_DETAILS_COLOUR, GUIDE_CELL_COLOUR, GUIDE_CHANNEL_COLOUR, GUIDE_LINE_COLOUR, GUIDE_PROGRESS_COLOUR,
            GUIDE_TEXT_COLOUR, CHLIST_PROGRESS_COLOUR, HIGHLIGHT_STRENGTH, HIGHLIGHT_GLOW, POSTER_DIM)
    }
    private enum class Kind { INT, FLOAT, BOOL }
    /** The look's other appearance keys (ThemeStore's), by type. */
    private val OTHER = mapOf(
        "main" to Kind.INT, "highlight" to Kind.INT, "menu_transparency" to Kind.FLOAT, "guide_transparency" to Kind.FLOAT,
        "square_corners" to Kind.BOOL, "wallpaper" to Kind.INT, "wallpaper_style" to Kind.INT, "wallpaper_dim" to Kind.FLOAT,
    )

    private const val SAVED = "looks_v1"
    private const val NIGHT = "night_look"
    private const val NIGHT_FROM = "night_from"
    private const val NIGHT_TO = "night_to"
    const val BUILT_IN = "builtin:"
    const val FILE = "look.txt"
    /** The community gallery: approved looks, kept for good (tools/looks/add.py adds one from its code). */
    const val GALLERY = "https://raw.githubusercontent.com/petebutty/viewarr/main/looks/index.json"
    /** Where a look is put forward for the gallery (an issue form asking for its name and code). */
    const val SUBMIT = "github.com/petebutty/viewarr/issues/new?template=look.yml"

    data class Look(val name: String, val values: JsonObject, val by: String = "", val about: String = "")

    private fun local(context: Context) = context.getSharedPreferences("looks_local", Context.MODE_PRIVATE)

    // ---- the look itself ----

    /** This TV's look now. */
    suspend fun current(context: Context): JsonObject = read(context.appearanceStore.data.first())

    private fun read(p: Preferences): JsonObject = buildJsonObject {
        OPTS.forEach { n -> p[intPreferencesKey("opt_$n")]?.let { put("opt_$n", it) } }
        OTHER.forEach { (k, kind) ->
            when (kind) {
                Kind.INT -> p[intPreferencesKey(k)]?.let { put(k, it) }
                Kind.FLOAT -> p[floatPreferencesKey(k)]?.let { put(k, it) }
                Kind.BOOL -> p[booleanPreferencesKey(k)]?.let { put(k, it) }
            }
        }
    }

    /** Puts [look] on: every look key it has, the rest of the look back to how a fresh install has it. Nothing else changes. */
    /** [write] for LooksFull. */
    internal fun writeLook(p: MutablePreferences, look: JsonObject) = write(p, look)

    private fun write(p: MutablePreferences, look: JsonObject) {
        OPTS.forEach { n ->
            // (The highlight glow is never a look's: a look turning it off left it off for every look after. 2026-12-09.)
            if (n == UiOpts.HIGHLIGHT_GLOW) return@forEach
            val key = intPreferencesKey("opt_$n")
            val v = (look["opt_$n"] as? JsonPrimitive)?.intOrNull
            when {
                v != null -> p[key] = v.coerceIn(0, 999)
                ViewarrLook[n] != null -> p[key] = ViewarrLook.getValue(n)
                else -> p.remove(key)
            }
        }
        OTHER.forEach { (k, kind) ->
            val v = look[k] as? JsonPrimitive
            when (kind) {
                Kind.INT -> v?.intOrNull?.let { p[intPreferencesKey(k)] = it } ?: p.remove(intPreferencesKey(k))
                Kind.FLOAT -> v?.floatOrNull?.let { p[floatPreferencesKey(k)] = it.coerceIn(0f, 1f) } ?: p.remove(floatPreferencesKey(k))
                Kind.BOOL -> v?.booleanOrNull?.let { p[booleanPreferencesKey(k)] = it } ?: p.remove(booleanPreferencesKey(k))
            }
        }
    }

    /** Whether [now] (this TV's look, [current]) is [look] as [write] would put it on. */
    fun matches(now: JsonObject, look: JsonObject): Boolean {
        for (n in OPTS) {
            if (n == UiOpts.HIGHLIGHT_GLOW) continue
            val want = (look["opt_$n"] as? JsonPrimitive)?.intOrNull?.coerceIn(0, 999) ?: ViewarrLook[n]
            if (want != (now["opt_$n"] as? JsonPrimitive)?.intOrNull) return false
        }
        for ((k, kind) in OTHER) {
            val a = look[k] as? JsonPrimitive; val b = now[k] as? JsonPrimitive
            when (kind) {
                Kind.INT -> if (a?.intOrNull != b?.intOrNull) return false
                Kind.FLOAT -> { val x = a?.floatOrNull?.coerceIn(0f, 1f); val y = b?.floatOrNull
                    if ((x == null) != (y == null) || (x != null && y != null && kotlin.math.abs(x - y) > 0.005f)) return false }
                Kind.BOOL -> if (a?.booleanOrNull != b?.booleanOrNull) return false
            }
        }
        return true
    }

    /** Uses [look], keeping what was here for [undo]. */
    suspend fun use(context: Context, look: JsonObject) {
        local(context).edit().putString("undo", current(context).toString()).apply()
        context.appearanceStore.edit { write(it, look) }
    }

    fun hasUndo(context: Context) = local(context).contains("undo")

    /** Puts back the look from before the last one was used. */
    suspend fun undo(context: Context): Boolean {
        val saved = local(context).getString("undo", null)?.let(::parse) ?: return false
        context.appearanceStore.edit { write(it, saved) }
        local(context).edit().remove("undo").apply()
        return true
    }

    private fun parse(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    // ---- built in ----

    /**
     * The built-in looks (2026-12-08: "Build a bunch of themes to choose from"): Viewarr as a fresh install, then each a
     * background, highlight and glass colour with its own info bar style, corners, borders and lettering. Colours by
     * name, so a list growing never moves them. (A font a box hasn't got shows as the standard one.)
     */
    fun builtIns(): List<Look> {
        fun idx(list: List<Pair<String, *>>, name: String?) = name?.let { n -> list.indexOfFirst { it.first == n }.takeIf { it >= 0 } }
        fun look(
            name: String, about: String, bg: String? = null, accent: String? = null, tint: String? = null, text: String? = null,
            menu: Float = 0.5f, guide: Float = 0.7f, style: Int? = null, corners: Int? = null, border: Int? = null, borderColour: String? = null,
            font: Int? = null, glow: Boolean = true, square: Boolean = false, popup: Int? = null,
        ) = Look(name, buildJsonObject {
            put("main", ThemePresets[0].main.toArgb()); put("highlight", ThemePresets[0].highlight.toArgb())
            put("menu_transparency", menu); put("guide_transparency", guide)
            if (square) put("square_corners", true)
            fun opt(key: String, v: Int?) { if (v != null) put("opt_$key", v) }
            opt(UiOpts.LIVE_BG, idx(LiveColours.backgroundChoices, bg))
            opt(UiOpts.LIVE_ACCENT, idx(LiveColours.accentChoices, accent))
            opt(UiOpts.GLASS_TINT, idx(GlassTints, tint))
            opt(UiOpts.GUIDE_TEXT_COLOUR, idx(GuideColours.texts, text))
            opt(UiOpts.INFOBAR_STYLE, style); opt(UiOpts.INFOBAR_CORNERS, corners); opt(UiOpts.BANNER_BORDER, border)
            opt(UiOpts.BORDER_COLOUR, when (borderColour) { null -> null; "highlight" -> 1; else -> idx(LiveColours.borderColours, borderColour) })
            opt(UiOpts.FONT, font); opt(UiOpts.POPUP_SEE, popup)
        }, about = about)
        // Info bar styles: 0 Glass, 2 Pill, 3 Fade, 4 Full-width bar, 5 Minimal, 6 Faded glass, 8 Side fade, 9 Outline,
        // 11 Floating card, 12 Slim strip, 13 Frosted. Corners: 0 medium, 1 small, 2 large. Border: 0 thin, 1 off, 2 thick,
        // 3 extra thick. Fonts: 1 Condensed, 4 Serif, 6 Bold, 9 Typewriter.
        return listOf(
            Look("Viewarr", buildJsonObject {
                put("main", ThemePresets[0].main.toArgb()); put("highlight", ThemePresets[0].highlight.toArgb())
                put("menu_transparency", 0.5f); put("guide_transparency", 0.7f)
            }, about = "As a fresh install"),
            look("Night", "Dark and warm, for late", bg = "OLED black", accent = "Sand", tint = "Bronze", text = "Warm white", menu = 0.25f, guide = 0.3f, glow = false),
            look("High contrast", "Solid panels, bright edges, easy to read", bg = "Black", accent = "Bright cyan", text = "White", menu = 0f, guide = 0f, border = 3, borderColour = "highlight", popup = 0),
            look("Midnight", "Deep navy glass, sky-blue highlight", bg = "Navy", accent = "Sky blue", tint = "Midnight blue", guide = 0.6f),
            look("Ocean", "Frosted blue-green, rounded", bg = "Ocean", accent = "Aqua", tint = "Ocean", style = 13, corners = 2),
            look("Forest", "Deep green, soft sage, warm text", bg = "Forest", accent = "Sage", tint = "Forest", text = "Warm white", style = 6),
            look("Wine bar", "Dark red with sand and serif lettering", bg = "Wine", accent = "Sand", tint = "Ruby", font = 4, style = 11, corners = 2),
            look("Lavender", "Plum glass and lilac, pill info bar", bg = "Plum", accent = "Lavender", tint = "Violet", style = 2),
            look("Rose gold", "Rose with peach, edged in gold", bg = "Rose", accent = "Peach", tint = "Rose", corners = 2, borderColour = "Sand"),
            look("Graphite", "Plain grey, minimal", bg = "Graphite", accent = "Silver", style = 5, border = 1, glow = false),
            look("Cinema", "Black with amber, faded info bar, more solid", bg = "OLED black", accent = "Amber", style = 3, menu = 0.2f, guide = 0.2f, font = 1),
            look("Retro TV", "Classic blue box, bright cyan, square", bg = "Classic blue", accent = "Bright cyan", style = 4, corners = 1, square = true, font = 6),
            look("Neon", "Black with pink, thick glowing edges", bg = "Black", accent = "Pink", tint = "Plum", style = 9, border = 2, borderColour = "highlight"),
            look("Sunset", "Bronze and orange, warm text, side fade", bg = "Bronze", accent = "Orange", tint = "Amber", text = "Warm white", style = 8),
            look("Arctic", "Cool slate, periwinkle, frosted and light", bg = "Slate", accent = "Periwinkle", tint = "Slate", text = "Soft white", style = 13, menu = 0.6f, guide = 0.75f),
            look("Terminal", "Black and green, typewriter, square", bg = "Black", accent = "Green", tint = "Emerald", font = 9, style = 12, square = true, border = 1),
        )
    }

    // ---- my looks ----

    suspend fun saved(context: Context): List<Look> = savedFrom(context.appearanceStore.data.first())

    private fun savedFrom(p: Preferences): List<Look> =
        (p[stringPreferencesKey(SAVED)]?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            Look(name, o["look"] as? JsonObject ?: return@mapNotNull null)
        }

    private fun MutablePreferences.putSaved(list: List<Look>) {
        this[stringPreferencesKey(SAVED)] = JsonArray(list.map { buildJsonObject { put("name", it.name); put("look", it.values) } }).toString()
    }

    /** Saves this TV's look as [name] (replacing one of that name). */
    suspend fun saveCurrent(context: Context, name: String) = save(context, Look(name.trim().take(40), current(context)))

    suspend fun save(context: Context, look: Look) {
        context.appearanceStore.edit { p -> p.putSaved(savedFrom(p).filterNot { it.name.equals(look.name, ignoreCase = true) } + look) }
    }

    suspend fun delete(context: Context, name: String) {
        context.appearanceStore.edit { p -> p.putSaved(savedFrom(p).filterNot { it.name == name }) }
    }

    // ---- codes ----

    /** Uploads [look]; its code ("VLT-aB12c": the host's letter, then its id there) or an error. */
    suspend fun share(look: Look): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("v", 1); put("kind", "look"); put("name", look.name); put("app", BuildConfig.VERSION_NAME); put("look", look.values)
            }
            val (host, id) = ReportSender.uploadAny(body.toString().toByteArray(), FILE)
                ?: error("Couldn't upload the theme (no internet, or the file hosts are down).")
            "VL${host.mark}-$id"
        }
    }

    private val CODE = Regex("(?i)^vl([a-z])-([A-Za-z0-9]{3,16})$")

    /** The look behind [code]. */
    suspend fun fetch(code: String): Result<Look> = withContext(Dispatchers.IO) {
        runCatching {
            val m = CODE.find(code.filterNot { it.isWhitespace() }) ?: error("That doesn't look like a theme code (they start VL, like VLT-aB12c).")
            val host = ReportSender.HOSTS.firstOrNull { it.mark.equals(m.groupValues[1][0], ignoreCase = true) } ?: error("That doesn't look like a theme code.")
            val text = SettingsShare.get(host.file(m.groupValues[2], FILE), host.post) ?: error("No theme found for that code. Codes last 3 days: the community gallery keeps themes for good.")
            val body = parse(text) ?: error("That code isn't a Viewarr theme.")
            if ((body["kind"] as? JsonPrimitive)?.contentOrNull != "look") error("That code isn't a Viewarr theme.")
            Look((body["name"] as? JsonPrimitive)?.contentOrNull ?: "Shared theme", body["look"] as? JsonObject ?: error("That code isn't a Viewarr theme."))
        }
    }

    // ---- community gallery ----

    /** The approved looks: [{name, by, about, look}] in looks/index.json. */
    suspend fun community(): Result<List<Look>> = withContext(Dispatchers.IO) {
        runCatching {
            val text = SettingsShare.get(GALLERY) ?: error("Couldn't reach the community themes.")
            val list = (parse(text)?.get("looks") as? JsonArray) ?: error("Couldn't read the community themes.")
            list.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
                Look(s("name").ifBlank { return@mapNotNull null }, o["look"] as? JsonObject ?: return@mapNotNull null, by = s("by"), about = s("about"))
            }
        }
    }

    // ---- night look ----

    data class Night(val look: String, val from: Int, val to: Int)

    suspend fun night(context: Context): Night = context.appearanceStore.data.first().let { p ->
        Night(p[stringPreferencesKey(NIGHT)].orEmpty(), p[intPreferencesKey(NIGHT_FROM)] ?: 22 * 60, p[intPreferencesKey(NIGHT_TO)] ?: 7 * 60)
    }

    suspend fun setNight(context: Context, look: String? = null, from: Int? = null, to: Int? = null) {
        context.appearanceStore.edit { p ->
            look?.let { p[stringPreferencesKey(NIGHT)] = it }
            from?.let { p[intPreferencesKey(NIGHT_FROM)] = it }
            to?.let { p[intPreferencesKey(NIGHT_TO)] = it }
        }
        tick(context)
    }

    private fun isNight(n: Night, minute: Int) = if (n.from < n.to) minute in n.from until n.to else minute >= n.from || minute < n.to

    private suspend fun nightLook(context: Context, name: String): JsonObject? =
        if (name.startsWith(BUILT_IN)) builtIns().firstOrNull { it.name == name.removePrefix(BUILT_IN) }?.values
        else saved(context).firstOrNull { it.name == name }?.values

    /**
     * Night on or off as the clock says: at the start, this TV's look is kept and the night look put on; at the end (or
     * when Night look is switched off), the kept look goes back. (Changes made in the night last until the morning.)
     */
    suspend fun tick(context: Context) {
        val n = night(context)
        val prefs = local(context)
        val on = prefs.getString("day", null) != null
        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val want = n.look.isNotBlank() && isNight(n, now)
        if (want && !on) {
            val look = nightLook(context, n.look) ?: return
            prefs.edit().putString("day", current(context).toString()).apply()
            context.appearanceStore.edit { write(it, look) }
        } else if (!want && on) {
            prefs.getString("day", null)?.let(::parse)?.let { day -> context.appearanceStore.edit { write(it, day) } }
            prefs.edit().remove("day").apply()
        }
    }

    // ---- the night and settings sync (2026-12-08) ----
    // The night look is this TV's alone: what goes to the server (and so to the other TVs) is your own look, kept here
    // for the morning. Otherwise a TV that opened in another's night took the night look as its own all day.

    /** [prefs] (the appearance store as SettingsSync sends it, name → encoded value) with your own look in place of the
     *  night look while the night is on here. [encode]: SettingsSync's value encoding. */
    fun forUpload(context: Context, prefs: JsonObject, encode: (Any) -> JsonObject?): JsonObject {
        val day = local(context).getString("day", null)?.let(::parse) ?: return prefs
        val names = OPTS.map { "opt_$it" }.toSet() + OTHER.keys
        val out = prefs.filterKeys { it !in names }.toMutableMap()
        OPTS.forEach { n -> (day["opt_$n"] as? JsonPrimitive)?.intOrNull?.let { v -> encode(v)?.let { out["opt_$n"] = it } } }
        OTHER.forEach { (k, kind) ->
            val v = day[k] as? JsonPrimitive ?: return@forEach
            when (kind) {
                Kind.INT -> v.intOrNull?.let(encode)
                Kind.FLOAT -> v.floatOrNull?.let(encode)
                Kind.BOOL -> v.booleanOrNull?.let(encode)
            }?.let { out[k] = it }
        }
        return JsonObject(out.toSortedMap())
    }

    /** Settings just came in from the server: during the night here, the look that came is kept for the morning and the
     *  night look stays on. */
    suspend fun afterImport(context: Context) {
        val prefs = local(context)
        if (prefs.getString("day", null) == null) return
        val n = night(context)
        val look = nightLook(context, n.look) ?: return
        prefs.edit().putString("day", current(context).toString()).apply()
        context.appearanceStore.edit { write(it, look) }
    }

    /** Checks the night once a minute while the app runs (TvApp). */
    fun start(context: Context) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            while (true) {
                runCatching { tick(app) }
                delay(60_000)
            }
        }
    }

    fun clock(minute: Int) = "%02d:%02d".format(minute / 60 % 24, minute % 60)

}
