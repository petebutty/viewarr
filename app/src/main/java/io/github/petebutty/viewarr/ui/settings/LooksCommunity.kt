package io.github.petebutty.viewarr.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.settings.Looks
import io.github.petebutty.viewarr.data.settings.LooksCloud
import io.github.petebutty.viewarr.data.settings.LooksFull
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Community looks (2026-12-10): the gallery (every approved look, with its screenshots), a look's screenshots full
 * screen, trying a look ("Keep this theme?", back by itself after 20 seconds), and sharing yours with everyone (named,
 * screenshots taken by the app and checked by you, then it waits for approval).
 */
object LooksCommunity {
    /** The gallery is open. */
    var open by mutableStateOf(false)
    var popular by mutableStateOf(false)
    var list by mutableStateOf<List<LooksCloud.Entry>?>(null)
    var note by mutableStateOf<String?>(null)
    /** The look whose screenshots are up. */
    var viewing by mutableStateOf<LooksCloud.Entry?>(null)
    /** The gallery is coming back from a theme's screenshots (so it isn't fetched again). */
    var fromViewer = false

    /** A look on, being tried: what was here before it ([before]), to go back to. */
    class Trial(val name: String, val by: String, val values: JsonObject, val before: JsonObject, val withHome: Boolean, val id: String?)
    var trial by mutableStateOf<Trial?>(null)

    // Sharing with everyone: the steps, then what's being sent.
    sealed interface Share {
        data object Name : Share
        data class By(val name: String) : Share
        data class Parts(val name: String, val by: String) : Share
        data class Ready(val name: String, val by: String, val withHome: Boolean) : Share
        data class Taking(val name: String) : Share
        data class Check(val name: String, val by: String, val withHome: Boolean, val pictures: List<ByteArray>) : Share
        data class Sending(val name: String) : Share
        data class Done(val name: String) : Share
        data class Failed(val message: String) : Share
    }
    var share by mutableStateOf<Share?>(null)

    fun load(popular: Boolean) {
        this.popular = popular
        list = null; note = null
        LooksUi.scope.launch { LooksCloud.gallery(popular).fold({ list = it }, { note = it.message }) }
    }

    /** Puts [values] on to try: your setup kept first (for Back to my own setup), then "Keep this theme?". */
    fun tryLook(context: android.content.Context, name: String, by: String, values: JsonObject, withHome: Boolean, id: String?) {
        LooksUi.scope.launch {
            LooksFull.keepOwn(context)
            val before = LooksFull.snapshot(context, withHome)
            LooksFull.apply(context, values, withHome)
            trial = Trial(name, by, values, before, withHome, id)
            if (withHome) recreate(context)
        }
    }

    /** The home screen read again (a whole home layout went on). */
    fun recreate(context: android.content.Context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        (c as? android.app.Activity)?.recreate()
    }
}

/** Everything community looks shows over the app (from LooksHost). */
@Composable
fun CommunityHost() {
    if (LookShots.capturing) return
    LooksCommunity.trial?.let { TrialBox(it); return }
    LooksCommunity.share?.let { ShareSteps(it); return }
    LooksCommunity.viewing?.let { Viewer(it); return }
    if (LooksCommunity.open) Gallery()
}

@Composable
private fun Gallery() {
    // Fetched again every time it opens (the server's list is at most 5 minutes old): kept from the first open, a theme
    // approved since never showed until the app restarted (2026-12-10). Coming back from a theme's screenshots isn't
    // a new open: the gallery stays as it was.
    LaunchedEffect(Unit) { if (LooksCommunity.list == null || !LooksCommunity.fromViewer) LooksCommunity.load(LooksCommunity.popular); LooksCommunity.fromViewer = false }
    val first = remember { FocusRequester() }
    // Its own window (ViewarrPopup), like the other pop-ups: drawn in the main window, the Settings page behind kept the
    // remote (2026-12-10). Back closes it.
    io.github.petebutty.viewarr.ui.common.ViewarrPopup(onClose = { LooksCommunity.open = false }) {
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0D14))) { // (solid: the Settings page showed through)
        Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Community themes", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.width(24.dp))
                listOf(false to "Newest", true to "Popular").forEach { (pop, label) ->
                    MenuItem(text = label, selected = LooksCommunity.popular == pop, compact = true, modifier = Modifier.width(130.dp)
                        .then(if (!pop) Modifier.focusRequester(first) else Modifier), onClick = { LooksCommunity.load(pop) })
                }
            }
            Text("Themes other people made and shared. OK: see its screenshots and try it. Your own setup is kept: Settings → Appearance → Themes → Back to my own setup.",
                fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            val list = LooksCommunity.list
            when {
                list == null -> Text(LooksCommunity.note ?: "Loading…", fontSize = 16.sp, color = AppColors.TextSecondary)
                list.isEmpty() -> Text("No themes shared yet: be the first (Themes → Share with everyone).", fontSize = 16.sp, color = AppColors.TextSecondary)
                else -> LazyVerticalGrid(GridCells.Fixed(6), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 6.dp, bottom = 24.dp)) { // (6 across: 4 was too big)
                    itemsIndexed(list, key = { _, e -> e.id }) { _, e ->
                        Column {
                            FocusCard(onClick = { LooksCommunity.viewing = e }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = RoundedCornerShape(10.dp)) {
                                if (e.pics > 0) AsyncImage(e.pic(0), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Box(Modifier.fillMaxSize().background(AppColors.Panel))
                            }
                            Text(e.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            Text(listOfNotNull(e.by.ifBlank { null }?.let { "by $it" }, if (e.app == "previewarr") "Previewarr" else "Viewarr",
                                if (e.hasHome) "with home layout" else null, if (e.used > 0) "${e.used} using it" else null).joinToString(" · "),
                                fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    }
}

/** A look's screenshots full screen (Left / Right), then Try it. */
@Composable
private fun Viewer(e: LooksCloud.Entry) {
    val context = LocalContext.current
    var page by remember(e.id) { mutableIntStateOf(0) }
    var values by remember(e.id) { mutableStateOf<JsonObject?>(null) }
    var problem by remember(e.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(e.id) { LooksCloud.look(e.id).fold({ values = it.second }, { problem = it.message }) }
    val first = remember { FocusRequester() }
    val pics = e.pics.coerceAtLeast(0)
    // Its own window too (see Gallery). Back goes back to the gallery.
    io.github.petebutty.viewarr.ui.common.ViewarrPopup(onClose = { LooksCommunity.fromViewer = true; LooksCommunity.viewing = null }) {
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { k ->
        if (k.type != KeyEventType.KeyDown || pics < 2) return@onPreviewKeyEvent false
        when (k.key) {
            Key.DirectionLeft -> { page = (page - 1 + pics) % pics; true }
            Key.DirectionRight -> { page = (page + 1) % pics; true }
            else -> false
        }
    }) {
        if (pics > 0) AsyncImage(e.pic(page), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)))))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 40.dp, vertical = 22.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(e.name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(listOfNotNull(e.by.ifBlank { null }?.let { "by $it" }, e.about.ifBlank { null }).joinToString(" · "), fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 2)
                val missing = values?.let { LooksFull.missingApps(context, it) }.orEmpty()
                Text((if (pics > 1) "Screenshot ${page + 1} of $pics · Left / Right for more. " else "") +
                    (problem ?: if (missing.isNotEmpty()) "Its home layout has ${missing.size} app${if (missing.size == 1) "" else "s"} not on this box: left out." else ""),
                    fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
            }
            Column(Modifier.width(300.dp)) {
                val v = values
                MenuItem(text = if (e.hasHome) "Try the whole theme" else "Try it", selected = false, compact = true, modifier = Modifier.focusRequester(first), onClick = {
                    if (v != null) { LooksCommunity.viewing = null; LooksCommunity.open = false; LooksCommunity.tryLook(context, e.name, e.by, v, e.hasHome, e.id) }
                })
                if (e.hasHome) MenuItem(text = "Try just its style", selected = false, compact = true, onClick = {
                    if (v != null) { LooksCommunity.viewing = null; LooksCommunity.open = false; LooksCommunity.tryLook(context, e.name, e.by, v, false, e.id) }
                })
                MenuItem(text = "Back", selected = false, compact = true, onClick = { LooksCommunity.fromViewer = true; LooksCommunity.viewing = null })
            }
        }
    }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    }
}

/** "Keep this theme?": Keep, Keep and save, or Go back; back by itself after 20 seconds. */
@Composable
private fun TrialBox(t: LooksCommunity.Trial) {
    val context = LocalContext.current
    var left by remember(t) { mutableIntStateOf(20) }
    fun goBack() = LooksUi.scope.launch {
        LooksFull.apply(context, t.before, t.withHome)
        LooksCommunity.trial = null
        if (t.withHome) LooksCommunity.recreate(context)
    }
    fun keep() {
        LooksCommunity.trial = null
        t.id?.let { id -> LooksUi.scope.launch { LooksCloud.used(context, id) } }
    }
    LaunchedEffect(t) { while (left > 0) { delay(1_000); left-- }; goBack() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    PopupPanel(onClose = { goBack() }, width = Tokens.PopupStandard) {
        PopupTitle("Keep ${t.name}?", t.by.ifBlank { null }?.let { "By $it" })
        Text("It's on now, behind this box. Going back by itself in $left s. (Your own setup is always one press away: Themes → Back to my own setup.)",
            fontSize = 14.sp, color = AppColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        MenuItem(text = "Keep it", selected = false, compact = true, modifier = Modifier.focusRequester(first), onClick = { keep() })
        MenuItem(text = "Keep it and save to my themes", selected = false, compact = true, onClick = {
            keep()
            LooksUi.scope.launch {
                Looks.save(context, Looks.Look(t.name, LooksFull.styleOf(t.values), by = t.by))
                LooksUi.saved = Looks.saved(context)
                Toast.makeText(context, "Saved to your themes", Toast.LENGTH_SHORT).show()
            }
        })
        MenuItem(text = "Go back", selected = false, compact = true, onClick = { goBack() })
    }
}

/** Share with everyone: name, your name, what to include, the screenshots (checked), sent. */
@Composable
private fun ShareSteps(s: LooksCommunity.Share) {
    val context = LocalContext.current
    val close = { LooksCommunity.share = null }
    when (s) {
        LooksCommunity.Share.Name -> io.github.petebutty.viewarr.ui.report.TextEntryDialog(
            title = "Share with everyone", subtitle = "A name for your theme, like Cinema Night or Clean Blue.", placeholder = "Name", initial = "", optional = false,
            onDone = { n -> LooksCommunity.share = if (n.isBlank()) null else LooksCommunity.Share.By(n.trim().take(40)) }, onClose = close)
        is LooksCommunity.Share.By -> io.github.petebutty.viewarr.ui.report.TextEntryDialog(
            title = "Your name (optional)", subtitle = "Shown as \"by …\" under the theme. Leave it empty to stay anonymous.", placeholder = "Name", initial = "", optional = true,
            onDone = { b -> LooksCommunity.share = LooksCommunity.Share.Parts(s.name, b.trim().take(30)) }, onClose = close)
        is LooksCommunity.Share.Parts -> Choose("What to share", "Style: colours, font, glass, the layout of cards, rows, the guide and info bars, the tile style. " +
            "Home layout as well: your home screen's tiles, apps and rows, their order and sizes, the icon pack and the Films / Shows rows (no addresses, accounts or library names).",
            listOf("Style and home layout", "Style only"), close) { i -> LooksCommunity.share = LooksCommunity.Share.Ready(s.name, s.by, i == 0) }
        is LooksCommunity.Share.Ready -> Choose("Screenshots",
            if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled)
                "The app now shows your home screen, Films, Shows and the TV guide for a few seconds each and takes a picture of each, " +
                    "with made-up channel names and nothing personal (no Continue watching, no library names). About 15 seconds: please don't press anything."
            else "Your theme goes without screenshots from here.",
            listOf(if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) "Start" else "Next"), close) {
            LooksCommunity.share = LooksCommunity.Share.Taking(s.name)
            LooksUi.scope.launch {
                val pics = LookShots.take(context)
                LooksCommunity.share = LooksCommunity.Share.Check(s.name, s.by, s.withHome, pics)
            }
        }
        is LooksCommunity.Share.Taking -> Unit // (the screenshots are being taken: nothing over them)
        is LooksCommunity.Share.Check -> Check(s, close)
        is LooksCommunity.Share.Sending -> Info("Sending ${s.name}…", "A moment.", close)
        is LooksCommunity.Share.Done -> Info("${s.name} is sent", "It's waiting for approval, then everyone can find it in Community themes. Themes → My shared themes shows how it's getting on.", close)
        is LooksCommunity.Share.Failed -> Info("Couldn't share it", s.message, close)
    }
}

@Composable
private fun Check(s: LooksCommunity.Share.Check, close: () -> Unit) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    val bitmaps = remember(s) { s.pictures.mapNotNull { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() }.getOrNull() } }
    PopupPanel(onClose = close, width = 720.dp) {
        PopupTitle("Check the screenshots", "These go with ${s.name}. Make sure nothing private shows (names, pictures you don't want shared).")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            bitmaps.forEach { b ->
                androidx.compose.foundation.Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)))
            }
            if (bitmaps.isEmpty()) Text("No screenshots: it'll go without.", fontSize = 14.sp, color = AppColors.TextSecondary)
        }
        Spacer(Modifier.height(12.dp))
        MenuItem(text = "Send to Community themes", selected = false, compact = true, modifier = Modifier.focusRequester(first), onClick = {
            LooksCommunity.share = LooksCommunity.Share.Sending(s.name)
            LooksUi.scope.launch {
                val look = LooksFull.snapshot(context, s.withHome)
                LooksCommunity.share = LooksCloud.send(context, true, s.name, s.by, "", if (s.withHome) listOf("style", "home") else listOf("style"), look, s.pictures)
                    .fold({ id -> LooksCloud.remember(context, id, s.name); LooksCommunity.Share.Done(s.name) }, { LooksCommunity.Share.Failed(it.message ?: "Couldn't send it.") })
            }
        })
        MenuItem(text = "Take them again", selected = false, compact = true, onClick = {
            LooksCommunity.share = LooksCommunity.Share.Taking(s.name)
            LooksUi.scope.launch { LooksCommunity.share = s.copy(pictures = LookShots.take(context)) }
        })
        MenuItem(text = "Cancel", selected = false, compact = true, onClick = close)
    }
}

@Composable
private fun Choose(title: String, about: String, options: List<String>, close: () -> Unit, pick: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    PopupPanel(onClose = close, width = Tokens.PopupStandard) {
        PopupTitle(title, null)
        Text(about, fontSize = 14.sp, color = AppColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        options.forEachIndexed { i, o -> MenuItem(text = o, selected = false, compact = true, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier, onClick = { pick(i) }) }
        MenuItem(text = "Cancel", selected = false, compact = true, onClick = close)
    }
}

@Composable
private fun Info(title: String, text: String, close: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    PopupPanel(onClose = close, width = Tokens.PopupStandard) {
        PopupTitle(title, null)
        Text(text, fontSize = 14.sp, color = AppColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        MenuItem(text = "OK", selected = false, compact = true, modifier = Modifier.focusRequester(first), onClick = close)
    }
}
