package io.github.petebutty.viewarr.ui.homeassistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.homeassistant.HaConfig
import io.github.petebutty.viewarr.data.homeassistant.HaHome
import io.github.petebutty.viewarr.data.homeassistant.HaStore
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Home page (2026-12-03): your home from the sofa, read from Home Assistant. Rows: your pinned things first, then
 * scenes and scripts, each robot vacuum (its status, Vacuum / Vacuum & mop / Stop / Home, and each of its rooms), then
 * each area (all its lights at once, and each thing on its own), and anything not in an area. OK switches; hold OK:
 * pin to the top, hide, and brightness for a light. Brought up to date every 30 s while it's open, and after a press.
 * Off to start with: Settings → Home Assistant → Home page puts its tile on Previewarr's home screen.
 */
object HaHomeScreen {
    var open by mutableStateOf(false)
        private set
    /** Its tile shows: Home Assistant set up on this TV and the Home page switched on. */
    val available: Boolean get() = HaStore.config.value.let { it.ready && it.homePage }
    fun show() { open = true }
    fun close() { open = false }
}

@Composable
fun HaHomePage() {
    val cfg by HaStore.config.collectAsState()
    var model by remember { mutableStateOf<HaHome.Model?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<HaHome.Thing?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    var everything by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(cfg.address, tick, everything) {
        // (Home Assistant isn't asked more than it needs to be, 2026-12-03: once as the page opens, then every 30 s
        // while it stays open, and after something's pressed (a moment later, and once more for things that take a
        // few seconds to change). It was every 4 s.)
        while (true) {
            val m = HaHome.load(cfg, everything)
            if (m != null) { model = m; failed = false } else if (model == null) failed = true
            delay(30_000)
        }
    }
    BackHandler { if (menuFor != null) menuFor = null else HaHomeScreen.close() }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun act(block: suspend () -> Boolean) = scope.launch {
        if (!block()) android.widget.Toast.makeText(context, "Home Assistant didn't answer", android.widget.Toast.LENGTH_SHORT).show()
        delay(700); tick++
        delay(3_000); tick++
    }
    // (Music or a radio station in the small bar: hold Back as on the home screen, MusicKeys.)
    Box(Modifier.fillMaxSize().background(AppColors.Background).then(io.github.petebutty.viewarr.ui.music.MusicKeys.onKeys)) {
        Column(Modifier.fillMaxSize().padding(start = Tokens.Gutter, top = 26.dp)) {
            Text("Home", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
            Text("From Home Assistant  ·  OK switches  ·  Hold OK: pin to the top, hide, brightness", fontSize = 13.sp, color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
            val m = model
            when {
                m == null && failed -> Text("Couldn't reach Home Assistant. Check it in Settings → Home Assistant.", fontSize = 15.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 20.dp))
                m == null -> Text("Loading your home…", fontSize = 15.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 20.dp))
                else -> HomeRows(m, cfg, showHidden, onShowHidden = { showHidden = !showHidden }, everything, onEverything = { everything = !everything }, more, onMore = { more = !more }, act = ::act, onMenu = { menuFor = it })
            }
        }
        menuFor?.let { t -> ThingMenu(t, cfg, onClose = { menuFor = null }, act = { b -> act(b); menuFor = null }) }
    }
}

@Composable
private fun HomeRows(m: HaHome.Model, cfg: HaConfig, showHidden: Boolean, onShowHidden: () -> Unit, everything: Boolean, onEverything: () -> Unit, more: Boolean, onMore: () -> Unit, act: (suspend () -> Boolean) -> Unit, onMenu: (HaHome.Thing) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); awaitFrame(); runCatching { first.requestFocus() } }
    fun shown(t: HaHome.Thing) = showHidden || t.id !in cfg.homeHidden
    val pinned = cfg.homePinned.mapNotNull { m.byId[it] }.sortedBy { it.name.lowercase() }
    var firstUsed = false
    fun firstMod(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(first) } else Modifier
    // (Room for the highlighted tile's glow round the list, pulled back so the rows stay put.)
    LazyColumn(Modifier.offset(x = (-10).dp, y = (-10).dp), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // (The page as it opens: your quick things, each room's main lights, and the vacuum. More: everything else.)
        val top = pinned.ifEmpty { m.quick.filter(::shown) }
        if (top.isNotEmpty()) item(key = "pinned") { val fm = firstMod(); ThingRow(if (pinned.isEmpty()) "Quick (hold OK on one: pin it here; then only pinned ones show)" else "Quick", top, cfg, act, onMenu, fm) }
        val main = m.mainLights.filter(::shown)
        if (main.isNotEmpty()) item(key = "lights") { val fm = firstMod(); ThingRow("Lights", main, cfg, act, onMenu, fm) }
        m.vacuums.filter { shown(it.thing) }.forEach { v -> item(key = "vac:" + v.thing.id) { val fm = firstMod(); VacuumRow(v, cfg, act, onMenu, fm) } }
        item(key = "more") {
            MenuItem(text = if (more) "Less" else "More: every room, scenes and scripts", selected = false, onClick = onMore, modifier = Modifier.width(420.dp).then(firstMod()))
        }
        if (more) {
            val quickAll = (m.scenes + m.scripts).filter(::shown)
            if (quickAll.isNotEmpty()) item(key = "quick") { ThingRow("Scenes & scripts", quickAll, cfg, act, onMenu, Modifier) }
            m.rooms.forEach { r ->
                val things = r.things.filter(::shown)
                if (things.isNotEmpty()) item(key = "room:" + r.id) { RoomRow(r, things, cfg, act, onMenu, Modifier) }
            }
            val rest = m.elsewhere.filter(::shown)
            if (rest.isNotEmpty()) item(key = "elsewhere") { ThingRow("Not in a room", rest, cfg, act, onMenu, Modifier) }
        }
        if (more) item(key = "everything") {
            MenuItem(text = if (everything) "Just the everyday things" else "Show everything (speakers, devices' own settings)", selected = false, onClick = onEverything,
                modifier = Modifier.width(420.dp))
        }
        if (cfg.homeHidden.isNotEmpty()) item(key = "hidden") {
            MenuItem(text = if (showHidden) "Hide the hidden ones again" else "Show hidden (${cfg.homeHidden.size})", selected = false, onClick = onShowHidden,
                modifier = Modifier.width(320.dp))
        }
    }
}

@Composable
private fun RowTitle(s: String) = Text(s, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, modifier = Modifier.padding(bottom = 6.dp))

@Composable
private fun ThingRow(title: String, things: List<HaHome.Thing>, cfg: HaConfig, act: (suspend () -> Boolean) -> Unit, onMenu: (HaHome.Thing) -> Unit, firstMod: Modifier) {
    Column {
        RowTitle(title)
        TileRow {
            items(things.size, key = { things[it].id }) { i ->
                val t = things[i]
                ThingTile(t, cfg, act, onMenu, if (i == 0) firstMod else Modifier)
            }
        }
    }
}

@Composable
private fun RoomRow(r: HaHome.Room, things: List<HaHome.Thing>, cfg: HaConfig, act: (suspend () -> Boolean) -> Unit, onMenu: (HaHome.Thing) -> Unit, firstMod: Modifier) {
    val lights = r.things.filter { it.domain == "light" }
    val anyOn = lights.any { it.on }
    Column {
        RowTitle(r.name)
        TileRow {
            if (lights.size > 1) item(key = "all") {
                Tile("All lights", if (anyOn) "${lights.count { it.on }} of ${lights.size} on · OK: all off" else "All off · OK: all on", AppIcons.Lightbulb, anyOn,
                    onClick = { act { HaHome.roomLights(cfg, r) } }, onLongClick = null, modifier = firstMod)
            }
            items(things.size, key = { things[it].id }) { i ->
                ThingTile(things[i], cfg, act, onMenu, if (i == 0 && lights.size <= 1) firstMod else Modifier)
            }
        }
    }
}

@Composable
private fun VacuumRow(v: HaHome.Vacuum, cfg: HaConfig, act: (suspend () -> Boolean) -> Unit, onMenu: (HaHome.Thing) -> Unit, firstMod: Modifier) {
    val modes = HaHome.modes(v)
    val battery = v.thing.attr("battery_level")?.let { " · battery $it%" }.orEmpty()
    Column {
        RowTitle(v.thing.name)
        TileRow {
            item(key = "status") {
                Tile(v.thing.state.replaceFirstChar { it.uppercase() } + battery, "Status · hold OK: hide", AppIcons.Home, v.thing.on,
                    onClick = {}, onLongClick = { onMenu(v.thing) }, modifier = firstMod)
            }
            val vacuumOnly = modes.firstOrNull { it.equals("Vacuum", true) }
            val vacuumMop = modes.firstOrNull { it.equals("Vacuum and mop", true) }
            item(key = "start") { Tile("Vacuum", "The whole house", AppIcons.Home, false, onClick = { act { HaHome.vacuumStart(cfg, v, vacuumOnly) } }, onLongClick = null) }
            if (vacuumMop != null) item(key = "mop") { Tile("Vacuum & mop", "The whole house", AppIcons.Home, false, onClick = { act { HaHome.vacuumStart(cfg, v, vacuumMop) } }, onLongClick = null) }
            item(key = "stop") { Tile("Stop", "Stops where it is", AppIcons.Stop, false, onClick = { act { HaHome.vacuum(cfg, v, "stop") } }, onLongClick = null) }
            item(key = "dock") { Tile("Send home", "Back to its dock", AppIcons.Home, false, onClick = { act { HaHome.vacuum(cfg, v, "return_to_base") } }, onLongClick = null) }
            items(v.rooms.size, key = { "room:" + v.rooms[it].first }) { i ->
                val (id, name) = v.rooms[i]
                Tile(name.replaceFirstChar { it.uppercase() }, "Clean this room", AppIcons.Home, false, onClick = { act { HaHome.vacuumRoom(cfg, v, id, name) } }, onLongClick = null)
            }
        }
    }
}

@Composable
private fun TileRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    // (Room either side for a highlighted tile: it grows (Highlight zoom) and glows, and 10 dp cut its glow off.)
    LazyRow(Modifier.offset(x = (-24).dp), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp), content = content)
}

@Composable
private fun ThingTile(t: HaHome.Thing, cfg: HaConfig, act: (suspend () -> Boolean) -> Unit, onMenu: (HaHome.Thing) -> Unit, modifier: Modifier) {
    val state = when {
        t.gone -> "Not reachable"
        t.domain == "scene" -> "Scene · OK to set"
        t.domain == "script" -> "Script · OK to run"
        t.domain == "light" && t.on -> "On" + (t.brightnessPct?.let { " · $it%" } ?: "")
        t.domain == "media_player" -> t.state.replaceFirstChar { it.uppercase() } + " · OK: play / pause"
        else -> t.state.replaceFirstChar { it.uppercase() }
    } + if (t.id in cfg.homeHidden) " · hidden" else ""
    val icon = when (t.domain) { "light" -> AppIcons.Lightbulb; "scene", "script" -> AppIcons.Style; "media_player" -> AppIcons.Tv; else -> AppIcons.Home }
    Tile(t.name, state, icon, t.on && t.domain != "media_player", onClick = { act { HaHome.press(cfg, t) } }, onLongClick = { onMenu(t) }, modifier = modifier)
}

@Composable
private fun Tile(name: String, sub: String, icon: ImageVector, on: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    FocusCard(onClick = onClick, onLongClick = onLongClick, modifier = modifier.width(200.dp).height(86.dp), shape = RoundedCornerShape(12.dp),
        containerColor = if (on) AppColors.Accent.copy(alpha = 0.32f) else AppColors.Panel, focusedScale = AppColors.palette.posterZoom) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(if (on) Color(0xFFFFC94D) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(icon, null, tint = if (on) Color(0xFF3A2A00) else AppColors.TextSecondary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Hold OK on a thing: pin to the top or unpin, hide or show, and a light's brightness. */
@Composable
private fun ThingMenu(t: HaHome.Thing, cfg: HaConfig, onClose: () -> Unit, act: (suspend () -> Boolean) -> Unit) {
    PopupPanel(onClose = onClose, width = Tokens.PopupWide) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
        PopupTitle(t.name, null)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val pinned = t.id in cfg.homePinned
            MenuItem(text = if (pinned) "Unpin from the top" else "Pin to the top", selected = false, onClick = { HaStore.setHomePinned(t.id, !pinned); onClose() }, modifier = Modifier.focusRequester(first))
            val hidden = t.id in cfg.homeHidden
            MenuItem(text = if (hidden) "Show it again" else "Hide it", selected = false, onClick = { HaStore.setHomeHidden(t.id, !hidden); onClose() })
            if (t.domain == "light") for (pct in listOf(10, 30, 50, 75, 100)) {
                MenuItem(text = "Brightness $pct%", selected = false, onClick = { act { HaHome.brightness(cfg, t.id, pct) } })
            }
            MenuItem(text = "Close", selected = false, onClick = onClose)
        }
    }
}
