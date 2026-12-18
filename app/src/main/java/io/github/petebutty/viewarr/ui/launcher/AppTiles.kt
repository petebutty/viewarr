package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android apps as home screen tiles (2026-12-09: YouTube, SmartTube… beside Live TV and the services). Added from the
 * tiles' hold-OK menu (Add an app) or Settings → Home screen → Add an app; each shows the app's own TV banner (its
 * icon and name where it has none), opens the app on OK, and moves or comes off like any tile. Kept in order of adding;
 * the tile order (HomeTiles) places them like the others. An app since uninstalled just doesn't show.
 */
internal object AppTiles {
    class App(val pkg: String, val label: String)

    /** The app picker over the home screen. */
    var picking by mutableStateOf(false)
    /** The apps on the home screen (package names), state so the tiles redraw when one's added or taken off. */
    private var saved by mutableStateOf<List<String>?>(null)

    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    fun added(c: Context): List<String> = saved ?: prefs(c).getString("app_tiles", "").orEmpty().split('\n').filter { it.isNotEmpty() }.also { saved = it }
    /** Read again from the prefs (a look put a whole home layout on: Looks). */
    fun reload() { saved = null }
    fun set(c: Context, pkgs: List<String>) { saved = pkgs; prefs(c).edit().putString("app_tiles", pkgs.joinToString("\n")).apply() }
    fun add(c: Context, pkg: String) { if (pkg !in added(c)) set(c, added(c) + pkg) }
    fun remove(c: Context, pkg: String) = set(c, added(c) - pkg)

    /** The apps the box can open: its TV apps, then phone apps not already there. Previewarr itself left out. */
    fun installed(c: Context): List<App> {
        val pm = c.packageManager
        fun of(cat: String) = runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0) }.getOrDefault(emptyList())
        return (of(Intent.CATEGORY_LEANBACK_LAUNCHER) + of(Intent.CATEGORY_LAUNCHER))
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != c.packageName }
            .distinctBy { it.first }.map { App(it.first, it.second) }.sortedBy { it.label.lowercase() }
    }

    fun label(c: Context, pkg: String): String? = runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()

    fun open(c: Context, pkg: String) {
        val pm = c.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (i == null || runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
            android.widget.Toast.makeText(c, "That app couldn't be opened", android.widget.Toast.LENGTH_SHORT).show()
        else markUsed(c, pkg)
    }

    /**
     * When each app was last opened from Previewarr (its tiles, All apps), newest first: All apps' "Recently used".
     * Kept here, not asked of Android (its own record needs a special permission few TV boxes offer a page for); an
     * app opened some other way (a remote's Netflix button) isn't counted.
     */
    fun used(c: Context): List<Pair<String, Long>> = prefs(c).getString("app_used", "").orEmpty().split('\n')
        .mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { p -> p[1].toLongOrNull()?.let { p[0] to it } } }
        .sortedByDescending { it.second }
    private fun markUsed(c: Context, pkg: String) {
        val list = (listOf(pkg to System.currentTimeMillis()) + used(c).filter { it.first != pkg }).take(30)
        prefs(c).edit().putString("app_used", list.joinToString("\n") { "${it.first}\t${it.second}" }).apply()
    }

    private fun clearBanner(pm: android.content.pm.PackageManager, pkg: String): ImageBitmap? = runCatching {
        val res = pm.getResourcesForApplication(pkg)
        val id = res.getIdentifier("banner_clear", "drawable", pkg)
        if (id == 0) null else androidx.core.content.res.ResourcesCompat.getDrawable(res, id, null)?.toBitmap(320, 180)?.asImageBitmap()
    }.getOrNull()

    /** The app's TV banner (wide), else null. */
    private fun banner(c: Context, pkg: String): ImageBitmap? = runCatching {
        val pm = c.packageManager
        // Viewarr and Previewarr: their see-through banner (banner_clear), made for tiles like these; the banner the TV's
        // own home shows has a dark background (2026-12-10).
        if (pkg.startsWith("io.github.petebutty.viewarr")) clearBanner(pm, pkg)?.let { return it }
        val d = pm.getLeanbackLaunchIntentForPackage(pkg)?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(pkg) ?: return null
        d.toBitmap(320, 180).asImageBitmap()
    }.getOrNull()

    private fun icon(c: Context, pkg: String): ImageBitmap? = runCatching { c.packageManager.getApplicationIcon(pkg).toBitmap(128, 128).asImageBitmap() }.getOrNull()

    /** The app's icon at [w]×[h] (fitted), for the built-in logo animation of an app the app has no logo of. */
    fun iconMark(pkg: String): @Composable (androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp) -> Unit = { w, h ->
        val c = androidx.compose.ui.platform.LocalContext.current
        val i by produceState<ImageBitmap?>(null, pkg) { value = withContext(Dispatchers.IO) { icon(c, pkg) } }
        i?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.size(minOf(w, h))) }
    }

    /** An app's tile as a cinematic cover (Customise home screen → Tile style): its name, in its icon's colour. */
    @Composable
    fun CoverFace(pkg: String, label: String, lit: Boolean) {
        val c = androidx.compose.ui.platform.LocalContext.current
        // (An icon pack with a picture for it wins: choosing a pack should show, whatever the tile style.)
        val pack = IconPacks.chosen(c)
        val packed by produceState<Boolean?>(null, pkg, pack) { value = withContext(Dispatchers.IO) { IconPacks.covers(c, pkg) } }
        if (packed == true) { Face(pkg, label); return }
        val colour by produceState<androidx.compose.ui.graphics.Color?>(null, pkg) { value = withContext(Dispatchers.IO) {
            runCatching { LauncherCovers.colourOf(c.packageManager.getApplicationIcon(pkg).toBitmap(96, 96)) }.getOrNull()
                ?: LauncherCovers.colourFor(label)
        } }
        // (An app whose logo the app has, YouTube Music's say: the logo, not its name lettered.)
        LauncherCovers.Face(LauncherCovers.style, label, colour ?: LauncherCovers.colourFor(label), emptyList(), null, lit, logo = LauncherBrands.coverMark(label, null))
    }

    /** A tile's face: the banner filling it, else the icon and name. */
    @Composable
    fun Face(pkg: String, label: String) {
        val c = androidx.compose.ui.platform.LocalContext.current
        // (The chosen icon pack's picture first (IconPacks): wide fills the tile as a banner would, an icon shows with the
        // name; not in the pack, the app's own banner, else its icon.)
        val pack = IconPacks.chosen(c)
        val pics by produceState<Pair<ImageBitmap?, ImageBitmap?>?>(null, pkg, pack) { value = withContext(Dispatchers.IO) {
            IconPacks.picture(c, pkg)?.let { (pic, wide) -> if (wide) pic to null else null to pic }
                ?: banner(c, pkg).let { b -> b to (if (b == null) icon(c, pkg) else null) }
        } }
        val (b, i) = pics ?: (null to null)
        if (b != null) Image(b, label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            i?.let { Image(it, null, modifier = Modifier.size(if (pack != null) 44.dp else 36.dp)) }
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    /** Pick an app to add: every app on the box, those already on the home screen ticked (OK again takes it off). */
    @Composable
    fun Picker(
        /** Closed after taking an app off: its tile may have been the highlighted one, and nothing was highlighted. */
        onTookOff: () -> Unit = {},
    ) {
        val c = androidx.compose.ui.platform.LocalContext.current
        val apps by produceState<List<App>?>(null) { value = withContext(Dispatchers.IO) { installed(c) } }
        // The first app highlighted as it opens (as All apps: it opened with nothing highlighted).
        val firstApp = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(apps != null) {
            if (apps.isNullOrEmpty()) return@LaunchedEffect
            kotlinx.coroutines.android.awaitFrame(); kotlinx.coroutines.android.awaitFrame()
            runCatching { firstApp.requestFocus() }
        }
        var tookOff by remember { mutableStateOf(false) }
        io.github.petebutty.viewarr.ui.common.PopupPanel(onClose = { picking = false; if (tookOff) onTookOff() }, width = 700.dp) {
            io.github.petebutty.viewarr.ui.common.PopupTitle("Apps on the home screen", "OK adds an app as a tile; OK on a ticked one takes it off. Hold OK on a tile there to move it.")
            val list = apps
            if (list == null) Text("Looking…", fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 12.dp))
            else list.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { app ->
                        val on = app.pkg in added(c)
                        Column(Modifier.width(148.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            FocusCard(onClick = { if (on) { remove(c, app.pkg); tookOff = true } else add(c, app.pkg) },
                                modifier = Modifier.width(148.dp).height(84.dp).then(if (app === list.first()) Modifier.focusRequester(firstApp) else Modifier),
                                shape = RoundedCornerShape(10.dp), containerColor = AppColors.Panel) {
                                Face(app.pkg, app.label)
                                if (on) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).background(AppColors.Accent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                                    Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                            Text(app.label, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}
