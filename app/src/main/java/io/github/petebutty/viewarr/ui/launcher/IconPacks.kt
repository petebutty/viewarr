package io.github.petebutty.viewarr.ui.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Icon packs for the home screen's app tiles (2026-12-09, as Projectivy does it): the standard Android icon-pack apps
 * (the ADW / Nova / GO format: an "appfilter" list saying which of the pack's pictures is which app's). Choose one in
 * Settings → Home screen → Icon pack and every app tile takes its picture from it by itself; an app the pack doesn't
 * cover keeps its own banner. Nothing is copied: the pictures are read from the pack app as each tile draws.
 */
internal object IconPacks {
    class Pack(val pkg: String, val label: String)

    /** The intents icon-pack apps answer to (any one of them makes it a pack). Listed in the manifest's <queries> too. */
    private val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME", "com.fede.launcher.THEME_ICONPACK")

    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** The chosen pack's app (null: none). A state, so the tiles draw again when it changes. */
    var chosen by mutableStateOf<String?>(null)
        private set
    private var loaded = false
    fun chosen(c: Context): String? { if (!loaded) { loaded = true; chosen = prefs(c).getString("icon_pack", null) }; return chosen }
    fun choose(c: Context, pkg: String?) {
        prefs(c).edit().putString("icon_pack", pkg).apply()
        loaded = true; chosen = pkg; map = null
    }

    /** Read again from the prefs (a look put a whole home layout on: Looks). */
    fun reload() { loaded = false; map = null; chosen = null }

    /** The icon packs on the box, by name. */
    fun installed(c: Context): List<Pack> {
        val pm = c.packageManager
        return ACTIONS.flatMap { a -> runCatching { pm.queryIntentActivities(Intent(a), 0) }.getOrDefault(emptyList()) }
            .map { it.activityInfo.packageName }.distinct()
            .map { p -> Pack(p, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)) }
            .sortedBy { it.label.lowercase() }
    }

    // The chosen pack's list: app → the pack's picture for it (by the app's package; a pack names an activity too, but
    // a box's YouTube and the phone's start from different activities, so the package is what's matched).
    private var map: Pair<String, Map<String, String>>? = null

    @SuppressLint("DiscouragedApi")
    private fun mapFor(c: Context, pack: String): Map<String, String> {
        map?.takeIf { it.first == pack }?.let { return it.second }
        val out = HashMap<String, String>()
        runCatching {
            val res = c.packageManager.getResourcesForApplication(pack)
            val id = res.getIdentifier("appfilter", "xml", pack)
            val parser: XmlPullParser = if (id != 0) res.getXml(id)
                else XmlPullParserFactory.newInstance().newPullParser().apply { setInput(res.assets.open("appfilter.xml"), "UTF-8") }
            var e = parser.eventType
            while (e != XmlPullParser.END_DOCUMENT) {
                if (e == XmlPullParser.START_TAG && parser.name == "item") {
                    // component="ComponentInfo{com.google.android.youtube.tv/com.google.android.apps.youtube.tv.activity.ShellActivity}"
                    val comp = parser.getAttributeValue(null, "component").orEmpty()
                    val drawable = parser.getAttributeValue(null, "drawable")
                    val pkg = comp.substringAfter('{', "").substringBefore('/', "")
                    if (pkg.isNotEmpty() && !drawable.isNullOrEmpty()) out.putIfAbsent(pkg, drawable)
                }
                e = parser.next()
            }
        }
        map = pack to out
        return out
    }

    /** Whether the chosen pack has a picture for [pkg] (reads the pack's list: call off the main thread). */
    fun covers(c: Context, pkg: String): Boolean = chosen(c)?.let { mapFor(c, it).containsKey(pkg) } == true

    /** [pkg]'s picture from the chosen pack, and whether it's wide (a TV banner) rather than an icon; null: not in it. */
    @SuppressLint("DiscouragedApi")
    fun picture(c: Context, pkg: String): Pair<ImageBitmap, Boolean>? {
        val pack = chosen(c) ?: return null
        val name = mapFor(c, pack)[pkg] ?: return null
        return runCatching {
            val res = c.packageManager.getResourcesForApplication(pack)
            val id = res.getIdentifier(name, "drawable", pack).takeIf { it != 0 } ?: res.getIdentifier(name, "mipmap", pack)
            if (id == 0) return null
            @Suppress("DEPRECATION") val d = res.getDrawable(id, null)
            val w = d.intrinsicWidth.coerceAtLeast(1); val h = d.intrinsicHeight.coerceAtLeast(1)
            val wide = w.toFloat() / h > 1.3f
            (if (wide) d.toBitmap(320, 320 * h / w) else d.toBitmap(192, 192)).asImageBitmap() to wide
        }.getOrNull()
    }
}
