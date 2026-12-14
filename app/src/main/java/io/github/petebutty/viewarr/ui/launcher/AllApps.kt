package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.ui.focus.focusRequester
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The All apps tile's page (2026-12-12): every app on the box, TV apps and phone apps alike, so a launcher's first job
 * doesn't need the box's own. OK opens an app; hold OK: on or off the home screen, the app's page in Android's
 * settings, uninstall (apps you installed). Those on the home screen are ticked. The apps opened from Previewarr lately
 * come first, as a row of their own (AppTiles.used).
 */
internal object AllApps {
    var open by mutableStateOf(false)

    private fun mine(c: Context, pkg: String) = runCatching {
        c.packageManager.getApplicationInfo(pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    }.getOrDefault(false)

    private fun start(c: Context, i: Intent) = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /** The app's page in Android's settings: the TV's own settings app first (a box with the phone one too). */
    private fun info(c: Context, pkg: String) {
        fun page() = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        if (!start(c, page().setPackage("com.android.tv.settings")) && !start(c, page()))
            android.widget.Toast.makeText(c, "This box doesn't have that page", android.widget.Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun Heading(text: String) =
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 14.dp))

    /** The apps four across: OK opens one, hold OK is [onMenu]; those on the home screen ticked. */
    @Composable
    private fun Grid(list: List<AppTiles.App>, c: Context, first: androidx.compose.ui.focus.FocusRequester? = null, onMenu: (AppTiles.App) -> Unit) {
        list.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { app ->
                    Column(Modifier.width(148.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        FocusCard(onClick = { open = false; AppTiles.open(c, app.pkg) }, onLongClick = { onMenu(app) },
                            modifier = Modifier.width(148.dp).height(84.dp)
                                .then(if (first != null && app === list.first()) Modifier.focusRequester(first) else Modifier), shape = RoundedCornerShape(10.dp), containerColor = AppColors.Panel) {
                            AppTiles.Face(app.pkg, app.label)
                            if (app.pkg in AppTiles.added(c)) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).background(AppColors.Accent, RoundedCornerShape(50)),
                                contentAlignment = Alignment.Center) { Text("✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                        Text(app.label, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }

    @Composable
    fun Page() {
        val c = androidx.compose.ui.platform.LocalContext.current
        // (Looked up again each time the page is back in front: an app uninstalled from here goes off the list.)
        var round by remember { mutableIntStateOf(0) }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) round++ }
            owner.lifecycle.addObserver(o)
            onDispose { owner.lifecycle.removeObserver(o) }
        }
        val apps by produceState<List<AppTiles.App>?>(null, round) { value = withContext(Dispatchers.IO) { AppTiles.installed(c) } }
        var menu by remember { mutableStateOf<AppTiles.App?>(null) }
        // The first app highlighted as the page opens (it opened with nothing highlighted: the first press only found it).
        val firstApp = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(apps != null) {
            if (apps.isNullOrEmpty()) return@LaunchedEffect
            kotlinx.coroutines.android.awaitFrame(); kotlinx.coroutines.android.awaitFrame()
            runCatching { firstApp.requestFocus() }
        }
        PopupPanel(onClose = { open = false }, width = 700.dp) {
            PopupTitle("All apps", "OK opens an app. Hold OK for more: put it on the home screen, its page in Android's settings, uninstall.")
            val list = apps
            if (list == null) Text("Looking…", fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 12.dp))
            else {
                // The apps opened from Previewarr lately, newest first (one row), then every app by name.
                val recent = remember(list, round) { AppTiles.used(c).mapNotNull { (pkg, _) -> list.firstOrNull { it.pkg == pkg } }.take(4) }
                if (recent.isNotEmpty()) {
                    Heading("Recently used")
                    Grid(recent, c, firstApp) { menu = it }
                    Heading("All apps")
                }
                Grid(list, c, firstApp.takeIf { recent.isEmpty() }) { menu = it }
            }
        }
        menu?.let { app ->
            val onHome = app.pkg in AppTiles.added(c)
            OptionsPopup(
                title = app.label,
                options = buildList {
                    add(PopupOption("Open") { open = false; AppTiles.open(c, app.pkg) })
                    add(PopupOption(if (onHome) "Remove from home screen" else "Add to home screen") { if (onHome) AppTiles.remove(c, app.pkg) else AppTiles.add(c, app.pkg) })
                    add(PopupOption("App info") { info(c, app.pkg) })
                    // (Android asks before it uninstalls anything.)
                    if (mine(c, app.pkg)) add(PopupOption("Uninstall", destructive = true) { start(c, Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}"))) })
                },
                onClose = { menu = null },
            )
        }
    }
}
