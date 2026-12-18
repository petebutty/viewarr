package io.github.petebutty.viewarr.data.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * A whole setup as a look (2026-12-10, community looks: "everything that makes the app look the way it does"):
 *  - style: [Looks]' colours and glass, plus the layout ([LAYOUT]: cards, rows, the guide's and info bar's layout, the
 *    home screen's tile style and wallpaper…) and the info bars' items (bar_…);
 *  - home: the home screen's tiles, app tiles, rows, their order and sizes, the icon pack, and the Films / Shows rows.
 * Never in a look: text size and picture size (they suit the TV and the person), servers, accounts, people, channels.
 * A look written as {"style": {...}, "home": {...}}; an older look (a flat object) is a style alone.
 */
object LooksFull {
    /** Layout settings (UiOpts names): in a style, written only when the look has them (older looks keep yours). */
    val LAYOUT: List<String> = UiOpts.run {
        listOf(CARD_SIZE, ROW_CARDS, ROW_POSTERS, LIBRARY_POSTERS, HERO_STYLE, TRAILER_STYLE, TRAILER_GROW, TITLE_BG, INFOBAR_CLOCK, CLOCK,
            MENU_HEADINGS, MENU_GROUP_ICON, MENU_LIVE_MARK, MENU_HINTS, BUTTON_HINTS, CHLIST_WIDTH, CHLIST_PROGRESS, GUIDE_ROWS, GUIDE_SPAN,
            GUIDE_ART, GUIDE_ART_PLACE, GUIDE_WALL, GUIDE_NEXT, GUIDE_EPISODE_BADGE, GUIDE_CATCHUP_BADGE, GUIDE_FILM_RATING, CATCHUP_ICONS,
            CHANNEL_LOGOS, POSTER_ZOOM, HIGHLIGHT_ZOOM, SNOW, BANNER_NUMBER, BANNER_EPISODE, BANNER_BADGES, BANNER_FPS, BANNER_SOURCE,
            BADGE_SOURCE, BADGE_PROGRESS, CONTROLS_SIZE, MINI_CORNER, ANIM_FILM, AGE_RATING, FILM_TIME_RIGHT, NEWS_INFOBAR, NEWS_GUIDE,
            NEWS_PAGES, NEWS_SPEED, HOME_ROWS, TILE_STYLE, TILE_ANIMATED, HOME_WALL, HOME_WALL_EVERY, HOME_WALL_INFO, HOME_WALL_TRENDING, HOME_WALL_LIBRARY,
            HOME_WALL_RECENT, HOME_WALL_SERVICES, WEATHER, WEATHER_TEMP)
    }

    /** The home screen's own settings (prefs "launcher"): strings, sets, flags. */
    private val HOME_STR = listOf("tiles", "app_tiles", "row_order", "row_sizes", "icon_pack")
    private val HOME_SET = listOf("hidden_tiles", "hidden_rows")
    private val HOME_BOOL = listOf("classic_set", "details_view")

    private fun launcher(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private fun strs(set: Collection<String>) = JsonArray(set.sorted().map { JsonPrimitive(it) })
    private fun JsonObject.strList(k: String) = (this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    private fun default(n: String) = ViewarrLook[n] ?: UiOpts.defaults[n] ?: 0

    fun styleOf(look: JsonObject): JsonObject = look["style"] as? JsonObject ?: look
    fun homeOf(look: JsonObject): JsonObject? = look["home"] as? JsonObject

    // ---- reading this TV's setup ----

    /** This TV's whole style: [Looks.current] plus the layout and the info bars. */
    suspend fun style(c: Context): JsonObject {
        val p = c.appearanceStore.data.first()
        val base = Looks.current(c)
        return buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            LAYOUT.forEach { n -> put("opt_$n", p[intPreferencesKey("opt_$n")] ?: default(n)) }
            p.asMap().forEach { (k, v) -> if (k.name.startsWith("bar_") && v is String) put(k.name, v) }
        }
    }

    /** This TV's home layout (Previewarr's home screen and the Films / Shows rows). */
    suspend fun home(c: Context): JsonObject {
        val l = launcher(c)
        val rows = c.rowLayoutStore.data.first()
        val menu = c.appearanceStore.data.first()[stringPreferencesKey("menu_order")]
        return buildJsonObject {
            HOME_STR.forEach { k -> l.getString(k, null)?.let { put(k, it) } }
            HOME_SET.forEach { k -> l.getStringSet(k, null)?.let { put(k, strs(it)) } }
            HOME_BOOL.forEach { k -> if (l.contains(k)) put(k, l.getBoolean(k, false)) }
            menu?.let { put("menu_order", it) }
            put("rows", buildJsonObject {
                rows.asMap().forEach { (k, v) ->
                    when (v) {
                        is String -> put(k.name, v)
                        is Set<*> -> put(k.name, strs(v.filterIsInstance<String>()))
                        is Int -> put(k.name, v)
                        is Boolean -> put(k.name, v)
                    }
                }
            })
        }
    }

    /** This TV's setup as a look: the style, and the home layout when [withHome]. */
    suspend fun snapshot(c: Context, withHome: Boolean): JsonObject = buildJsonObject {
        put("style", style(c))
        if (withHome) put("home", home(c))
    }

    // ---- putting a look on ----

    /** The apps a look's home layout has tiles for that aren't on this box (they're left out). */
    fun missingApps(c: Context, look: JsonObject): List<String> {
        val apps = (homeOf(look)?.get("app_tiles") as? JsonPrimitive)?.contentOrNull.orEmpty().split('\n').filter { it.isNotEmpty() }
        return apps.filter { runCatching { c.packageManager.getPackageInfo(it, 0) }.isFailure }
    }

    /** Puts [look] on: its style, and its home layout when it has one and [withHome]. */
    suspend fun apply(c: Context, look: JsonObject, withHome: Boolean) {
        val style = styleOf(look)
        c.appearanceStore.edit { p -> Looks.writeLook(p, style); writeLayout(p, style) }
        val home = homeOf(look)
        if (withHome && home != null) writeHome(c, home)
    }

    private fun writeLayout(p: MutablePreferences, style: JsonObject) {
        LAYOUT.forEach { n -> (style["opt_$n"] as? JsonPrimitive)?.intOrNull?.let { p[intPreferencesKey("opt_$n")] = it.coerceIn(0, 999) } }
        style.forEach { (k, v) -> if (k.startsWith("bar_")) (v as? JsonPrimitive)?.contentOrNull?.let { p[stringPreferencesKey(k)] = it } }
    }

    private suspend fun writeHome(c: Context, home: JsonObject) {
        val missing = missingApps(c, buildJsonObject { put("home", home) }).toSet()
        launcher(c).edit().apply {
            HOME_STR.forEach { k ->
                var v = (home[k] as? JsonPrimitive)?.contentOrNull
                if (k == "app_tiles" && v != null) v = v.split('\n').filter { it.isNotEmpty() && it !in missing }.joinToString("\n")
                if (k == "icon_pack" && v != null && runCatching { c.packageManager.getPackageInfo(v!!, 0) }.isFailure) v = null
                if (v != null) putString(k, v) else remove(k)
            }
            HOME_SET.forEach { k -> home.strList(k)?.let { putStringSet(k, it.toSet()) } ?: remove(k) }
            HOME_BOOL.forEach { k -> (home[k] as? JsonPrimitive)?.booleanOrNull?.let { putBoolean(k, it) } ?: remove(k) }
        }.apply()
        (home["menu_order"] as? JsonPrimitive)?.contentOrNull?.let { m -> c.appearanceStore.edit { it[stringPreferencesKey("menu_order")] = m } }
        (home["rows"] as? JsonObject)?.let { rows ->
            c.rowLayoutStore.edit { p ->
                p.clear()
                rows.forEach { (k, v) ->
                    when {
                        v is JsonArray -> p[stringSetPreferencesKey(k)] = v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
                        v is JsonPrimitive && v.isString -> p[stringPreferencesKey(k)] = v.content
                        v is JsonPrimitive && v.booleanOrNull != null -> p[booleanPreferencesKey(k)] = v.booleanOrNull!!
                        v is JsonPrimitive && v.intOrNull != null -> p[intPreferencesKey(k)] = v.intOrNull!!
                    }
                }
            }
        }
        // (The home screen keeps some of these in memory: read again.)
        io.github.petebutty.viewarr.ui.launcher.HomeTiles.reload()
        io.github.petebutty.viewarr.ui.launcher.AppTiles.reload()
        io.github.petebutty.viewarr.ui.launcher.IconPacks.reload()
    }

    // ---- your own setup, kept from before the first look you tried ----

    private fun local(c: Context) = c.getSharedPreferences("looks_local", Context.MODE_PRIVATE)
    fun hasOwn(c: Context) = local(c).contains("own")

    /** Before a look goes on: your setup as it is now (style and home), kept until "Back to my own setup" (only the first time). */
    suspend fun keepOwn(c: Context) {
        if (!hasOwn(c)) local(c).edit().putString("own", snapshot(c, withHome = true).toString()).apply()
    }

    /** Your own setup back, as it was before the first look you tried. */
    suspend fun backToOwn(c: Context): Boolean {
        val own = local(c).getString("own", null)?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return false
        apply(c, own, withHome = true)
        local(c).edit().remove("own").remove("undo").apply()
        return true
    }
}
