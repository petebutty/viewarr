package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.AppIcons
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Quick settings (2026-12-12; a list of shortcuts in a pop-up the day before): the sliders button by the clock opens
 * a widget under it, on the home screen itself (nothing dimmed behind). Each tile shows how things are now (the
 * network and its address, remotes and headphones connected, the display, storage, memory), and what an app is
 * allowed to change is changed right there: the sleep timer, closing background apps, starting the screensaver, and
 * on a TV its inputs (Source). Choosing a Wi-Fi network, pairing a remote and the resolution are the box's own
 * launcher's alone on Android, so OK on those tiles opens that one Android page (Back comes back).
 * Restart Previewarr closes the app and opens it again; Restart box opens the box's own power menu, where Restart is.
 * It closes with Back, or when the highlight leaves it (Up to the buttons).
 */
object QuickSettings {
    var open by mutableStateOf(false)
        private set
    /** The sliders button: the highlight goes back to it when the strip closes with Back. */
    val button = FocusRequester()
    /** The TV's inputs in place of the tiles (OK on Source). */
    private var pickingSource by mutableStateOf(false)
    /** What the sleep timer stops when it runs out (the home screen sets it: the film, the channel). */
    var stopPlayback: () -> Unit = {}
    /** Previewarr's screen in front (MainActivity). */
    var inFront = false

    fun toggle() { pickingSource = false; open = !open }
    private fun close(refocus: Boolean) {
        if (refocus) runCatching { button.requestFocus() }
        open = false; pickingSource = false
    }

    // ---- The sleep timer: kept going with the strip closed, and off the home screen.
    private val SLEEP_STEPS = listOf(0, 15, 30, 45, 60, 90, 120)
    private var sleepMinutes by mutableIntStateOf(0)
    private var sleepAt by mutableLongStateOf(0L)
    private var sleepJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun nextSleep() = SLEEP_STEPS[(SLEEP_STEPS.indexOf(sleepMinutes) + 1) % SLEEP_STEPS.size]
    private fun cycleSleep(c: Context) {
        val app = c.applicationContext
        val m = nextSleep()
        sleepJob?.cancel()
        sleepMinutes = m
        sleepAt = if (m == 0) 0L else android.os.SystemClock.elapsedRealtime() + m * 60_000L
        if (m > 0) sleepJob = scope.launch {
            delay(m * 60_000L)
            sleepMinutes = 0; sleepAt = 0L
            runCatching { stopPlayback() }
            runCatching { io.github.petebutty.viewarr.playback.MusicPlayer.stop() }
            // (The box itself goes to sleep only with Previewarr as the launcher, whose service may ask for that;
            // otherwise playback stops and the screensaver comes up, if the home screen it's drawn on is showing: set
            // anywhere else, it was popping up hours later on coming home.)
            if (!HomeButtonService.sleep() && inFront && Launcher.home) Screensaver.start(app)
        }
    }
    private fun sleepLeft(): Int = (((sleepAt - android.os.SystemClock.elapsedRealtime()) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)

    // ---- What the tiles show.
    private fun toast(c: Context, text: String) = android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_SHORT).show()
    private const val TV_SETTINGS = "com.android.tv.settings"
    /**
     * Opens the first of [actions] the box has a page for: the TV's own settings app first, then any app. (A box that
     * also carries the phone settings app answered Display with the phone's page, and asked which app for others.)
     * An action written "tv:…" is only tried in the TV's settings app.
     */
    private fun go(c: Context, vararg actions: String) {
        fun open(action: String, pkg: String?) = runCatching {
            c.startActivity(Intent(action).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        for (a in actions) {
            val action = a.removePrefix("tv:")
            if (open(action, TV_SETTINGS) || (!a.startsWith("tv:") && open(action, null))) return
        }
        toast(c, "This box doesn't have that page")
    }
    private fun gb(b: Long) = "%.1f".format(b / 1e9).removeSuffix(".0")

    private class Net(val wired: Boolean, val value: String, val sub: String)
    /** The connection: "Wi-Fi · Strong" / "Ethernet" / "Not connected", and the box's address under it. */
    private fun network(c: Context): Net = runCatching {
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
        val n = cm.activeNetwork ?: return Net(false, "Not connected", "OK: network settings")
        val caps = cm.getNetworkCapabilities(n) ?: return Net(false, "Not connected", "OK: network settings")
        val ip = cm.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress
        val wired = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        val kind = when {
            wired -> "Ethernet"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi" + (signal(c, caps)?.let { " · $it" } ?: "")
            else -> "Connected"
        }
        val online = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        Net(wired, kind, if (!online) "No internet" else ip ?: "Connected")
    }.getOrDefault(Net(false, "Network", "OK: network settings"))

    /** The Wi-Fi signal in a word, or null when the box doesn't say. */
    private fun signal(c: Context, caps: android.net.NetworkCapabilities): String? {
        var rssi = if (android.os.Build.VERSION.SDK_INT >= 29) caps.signalStrength else Int.MIN_VALUE
        if (rssi !in -110..-1) rssi = runCatching {
            @Suppress("DEPRECATION")
            (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).connectionInfo.rssi
        }.getOrDefault(Int.MIN_VALUE)
        return when {
            rssi !in -110..-1 -> null
            rssi >= -60 -> "Strong"
            rssi >= -72 -> "Good"
            else -> "Weak"
        }
    }

    /** Remotes, controllers and keyboards connected, and Bluetooth headphones or speakers playing the sound. */
    private fun accessories(c: Context): List<String> = runCatching {
        val names = LinkedHashSet<String>()
        if (android.os.Build.VERSION.SDK_INT >= 29) for (id in android.view.InputDevice.getDeviceIds()) {
            val d = android.view.InputDevice.getDevice(id) ?: continue
            if (d.isVirtual || !d.isExternal) continue
            val buttons = android.view.InputDevice.SOURCE_KEYBOARD or android.view.InputDevice.SOURCE_DPAD or android.view.InputDevice.SOURCE_GAMEPAD
            if (d.sources and buttons != 0 && d.name.isNotBlank()) names += d.name
        }
        val am = c.getSystemService(android.media.AudioManager::class.java)
        for (o in am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
            val bt = o.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (android.os.Build.VERSION.SDK_INT >= 31 && (o.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || o.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER))
            if (bt && !o.productName.isNullOrBlank()) names += o.productName.toString()
        }
        names.toList()
    }.getOrDefault(emptyList())

    /** "60 Hz · HDR" and the screen's size as Android has it. */
    private fun display(c: Context): Pair<String, String>? = runCatching {
        @Suppress("DEPRECATION")
        val d = (if (android.os.Build.VERSION.SDK_INT >= 30) c.display else null)
            ?: (c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        val m = d.mode
        (("${Math.round(m.refreshRate)} Hz") + (if (d.isHdr) " · HDR" else "")) to "${m.physicalWidth} × ${m.physicalHeight}"
    }.getOrNull()

    /** Free and total space, and how full it is (0..1). */
    private fun storage(): Triple<String, String, Float>? = runCatching {
        val s = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        Triple("${gb(s.availableBytes)} GB free", "of ${gb(s.totalBytes)} GB", 1f - s.availableBytes.toFloat() / s.totalBytes.coerceAtLeast(1L))
    }.getOrNull()

    private fun freeMemory(c: Context): Long = runCatching {
        val info = android.app.ActivityManager.MemoryInfo()
        c.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
        info.availMem
    }.getOrDefault(0L)

    /** Apps waiting in the background are closed (not one that's playing something, nor Previewarr). */
    private fun closeApps(c: Context, done: () -> Unit) {
        val app = c.applicationContext
        val before = freeMemory(app)
        val am = app.getSystemService(android.app.ActivityManager::class.java)
        AppTiles.installed(app).forEach { runCatching { am.killBackgroundProcesses(it.pkg) } }
        scope.launch {
            delay(700)
            val freed = (freeMemory(app) - before) / 1_000_000L
            toast(app, if (freed >= 20) "Background apps closed: $freed MB freed" else "Background apps closed")
            done()
        }
    }

    private class Source(val id: String, val label: String, val state: Int)
    /** A TV's inputs (HDMI 1, HDMI 2, AV…); none on a streaming box. */
    private fun sources(c: Context): List<Source> = runCatching {
        val tim = c.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager ?: return emptyList()
        tim.tvInputList.filter { it.isPassthroughInput && !it.isHidden(c) }
            .map { Source(it.id, (it.loadCustomLabel(c) ?: it.loadLabel(c)).toString(), tim.getInputState(it.id)) }
    }.getOrDefault(emptyList())

    private fun switchTo(c: Context, s: Source) {
        runCatching {
            c.startActivity(Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.buildChannelUriForPassthroughInput(s.id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast(c, "${s.label} couldn't be opened") }
    }

    private class Qs(val key: String, val icon: ImageVector, val label: String, val value: String = "", val sub: String? = null,
        val bar: Float? = null, val onClick: () -> Unit)

    /** The widget's rows, as things are now: a TV's Source across the top, the tiles two to a row, the small buttons last. */
    private fun rows(c: Context, refresh: () -> Unit): List<List<Qs>> {
        val out = ArrayList<List<Qs>>()
        val src = sources(c)
        if (src.isNotEmpty()) out += listOf(Qs("source", AppIcons.Input, "Source", if (src.size == 1) "1 input" else "${src.size} inputs",
            src.joinToString(", ") { it.label }) { pickingSource = true })
        val net = network(c)
        val acc = accessories(c)
        out += listOf(
            Qs("net", if (net.wired) AppIcons.Ethernet else AppIcons.Wifi, "Network", net.value, net.sub) { go(c, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS) },
            Qs("devices", AppIcons.Bluetooth, "Remotes & devices", if (acc.isEmpty()) "Bluetooth" else "${acc.size} connected",
                if (acc.isEmpty()) "OK: pair or manage" else acc.joinToString(", ")) { go(c, Settings.ACTION_BLUETOOTH_SETTINGS, "com.google.android.intent.action.CONNECT_INPUT", Settings.ACTION_SETTINGS) })
        val status = ArrayList<Qs>()
        display(c)?.let { (v, s) -> status += Qs("display", AppIcons.Tv, "Display", v, s) { go(c, "tv:" + Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SETTINGS) } }
        storage()?.let { (free, total, full) -> status += Qs("storage", AppIcons.Storage, "Storage · " + total.removePrefix("of "), free, null, full) { go(c, Settings.ACTION_INTERNAL_STORAGE_SETTINGS) } }
        if (status.isNotEmpty()) out += status
        out += listOf(
            Qs("sleep", AppIcons.Bedtime, "Sleep timer", if (sleepMinutes == 0) "Off" else "${sleepLeft()} min left",
                nextSleep().let { if (it == 0) "OK: off" else "OK: $it min" }) { cycleSleep(c); refresh() },
            Qs("memory", AppIcons.Memory, "Memory", "${gb(freeMemory(c))} GB free", "OK: close apps") { closeApps(c, refresh) })
        val small = ArrayList<Qs>()
        small += Qs("saver", AppIcons.Image, "Screensaver") {
            // (After the press is let go: the screensaver ends on any button's release.)
            scope.launch { delay(350); if (!Screensaver.start(c.applicationContext)) toast(c, "No wallpaper pictures to show yet") }
        }
        // (Only Previewarr as the launcher may put the box to sleep.)
        if (HomeButtonService.on(c)) small += Qs("sleepnow", AppIcons.Bedtime, "Sleep now") { runCatching { stopPlayback() }; HomeButtonService.sleep() }
        small += Qs("restart", AppIcons.Refresh, "Restart Previewarr") { restartApp(c) }
        // (Restarting the box is the box's own to do: this opens its power menu, where Restart is. Launcher service on only.)
        if (HomeButtonService.on(c)) small += Qs("reboot", AppIcons.Power, "Restart box") {
            // (The highlight back on the sliders button: the chip went with the strip, and nothing was highlighted
            // after the power menu was dismissed.)
            close(refocus = true)
            if (!HomeButtonService.powerMenu()) toast(c, "This box didn't open its power menu")
        }
        // (The box's notifications: here always, so there's a way in before Previewarr's been allowed to see any; the
        // bell by the clock shows only while there are some.)
        small += Qs("notes", AppIcons.Bell, "Notifications") { close(refocus = true); BoxNotifications.open = true }
        small += Qs("all", AppIcons.Settings, "All settings") { Launcher.openAndroidSettings(c) }
        // (Two to a row: four across were too narrow for their names.)
        small.chunked(2).forEach { out += it }
        return out
    }
    private val SMALL = setOf("saver", "sleepnow", "restart", "reboot", "notes", "all")

    /** Previewarr closed and opened again: for when something's stuck. Whatever's playing is stopped first and given a
     *  moment, so its decoder is let go properly. */
    private fun restartApp(c: Context) {
        val app = c.applicationContext
        runCatching { stopPlayback() }
        toast(app, "Restarting Previewarr…")
        scope.launch {
            delay(900)
            val launch = runCatching { app.packageManager.getLeanbackLaunchIntentForPackage(app.packageName) ?: app.packageManager.getLaunchIntentForPackage(app.packageName) }.getOrNull()
            val component = launch?.component
            if (component == null) { toast(app, "Previewarr couldn't be restarted"); return@launch }
            runCatching { app.startActivity(Intent.makeRestartActivityTask(component)) }
            Runtime.getRuntime().exit(0)
        }
    }

    /** A TV's inputs, one to a row, in place of the tiles. */
    private fun sourceRows(c: Context, refresh: () -> Unit): List<List<Qs>> = sources(c).map { s ->
        val state = when (s.state) {
            android.media.tv.TvInputManager.INPUT_STATE_CONNECTED -> "Connected"
            android.media.tv.TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "Standby"
            else -> "Nothing connected"
        }
        // (Beside each: on the home screen as a tile, or off it again. InputTiles.)
        val pinned = InputTiles.isAdded(c, s.id)
        listOf(
            Qs("src:${s.id}", AppIcons.Input, state, s.label, "OK: switch to it") { switchTo(c, s) },
            Qs("pin:${s.id}", AppIcons.Home, if (pinned) "On the home screen" else "Pin to home screen", if (pinned) "✓" else "", if (pinned) "OK: take its tile off" else "OK: a tile for ${s.label}") {
                if (pinned) InputTiles.remove(c, s.id) else InputTiles.add(c, s.id, s.label); refresh()
            },
        )
    }

    /** The widget, under the sliders button at the top right of the home screen. */
    @Composable
    fun Widget(modifier: Modifier) {
        androidx.compose.animation.AnimatedVisibility(
            visible = open, modifier = modifier,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(160)) { -it / 6 },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110)),
        ) { Body() }
    }

    @Composable
    private fun Body() {
        val c = androidx.compose.ui.platform.LocalContext.current
        // (Looked at again every few seconds while it's open, and after a tile's own action.)
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(5_000); tick++ } }
        val picking = pickingSource
        val rows = remember(tick, picking, sleepMinutes) { if (picking) sourceRows(c) { tick++ } else rows(c) { tick++ } }
        val requesters = remember { HashMap<String, FocusRequester>() }
        // Where the highlight is (row, place in it): the arrows move it by these, so it can't slip off sideways onto the
        // home screen behind. Up from the top row goes on to the buttons by the clock.
        var at by remember { mutableStateOf(0 to 0) }
        fun moveTo(r: Int, col: Int) { rows.getOrNull(r)?.let { row -> row.getOrNull(col.coerceIn(0, row.lastIndex))?.let { t -> runCatching { requesters[t.key]?.requestFocus() } } } }
        // The highlight comes in on opening, and onto the inputs (or back onto the tiles) when those swap.
        LaunchedEffect(picking) { awaitFrame(); awaitFrame(); moveTo(0, 0) }
        // Closed once the highlight has left it (Up to the buttons); the wait is for the moment between the tiles and
        // the inputs, when nothing here has it.
        var inside by remember { mutableStateOf(false) }
        var entered by remember { mutableStateOf(false) }
        LaunchedEffect(inside) {
            if (inside) entered = true
            else if (entered) { delay(300); close(refocus = false) }
        }
        Column(Modifier.padding(top = 64.dp, end = 40.dp).width(372.dp)
            .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(22.dp)).padding(14.dp)
            .onFocusChanged { inside = it.hasFocus }
            .onPreviewKeyEvent { e ->
                val down = e.type == KeyEventType.KeyDown
                when (e.key) {
                    // (Back: from the inputs to the tiles, from the tiles to the sliders button.)
                    Key.Back -> { if (e.type == KeyEventType.KeyUp) { if (pickingSource) pickingSource = false else close(refocus = true) }; true }
                    Key.DirectionLeft -> { if (down) moveTo(at.first, at.second - 1); true }
                    Key.DirectionRight -> { if (down) moveTo(at.first, at.second + 1); true }
                    Key.DirectionDown -> { if (down) moveTo(at.first + 1, at.second); true }
                    Key.DirectionUp -> if (at.first == 0) false else { if (down) moveTo(at.first - 1, at.second); true }
                    else -> false
                }
            }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (picking) "Source" else "This box", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (row.first().key in SMALL) 8.dp else 10.dp)) {
                    row.forEachIndexed { col, t ->
                        val m = Modifier.weight(1f).focusRequester(requesters.getOrPut(t.key) { FocusRequester() }).onFocusChanged { if (it.isFocused) at = r to col }
                        androidx.compose.runtime.key(t.key) { if (t.key in SMALL) QsChip(t, m) else QsCard(t, m) }
                    }
                }
            }
        }
    }

    /** One tile: what it is, how it is now, and a line under that (or a bar: how full). White with dark words when highlighted. */
    @Composable
    private fun QsCard(t: Qs, modifier: Modifier) {
        var lit by remember { mutableStateOf(false) }
        val main = if (lit) Color.Black else AppColors.TextPrimary
        val soft = if (lit) Color.Black.copy(alpha = 0.7f) else AppColors.TextSecondary
        FocusCard(onClick = t.onClick, modifier = modifier.height(78.dp).onFocusChanged { lit = it.isFocused }, shape = RoundedCornerShape(14.dp),
            containerColor = AppColors.Panel, focusedContainerColor = Color.White, focusedScale = 1.04f, smoothScale = true) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.Icon(t.icon, null, tint = soft, modifier = Modifier.size(14.dp))
                    Text(t.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(t.value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = main, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    t.sub?.let { Text(it, fontSize = 11.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    t.bar?.let { full ->
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(if (lit) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.16f))) {
                            Box(Modifier.fillMaxWidth(full.coerceIn(0f, 1f)).fillMaxHeight().background(if (lit) Color.Black else AppColors.Accent))
                        }
                    }
                }
            }
        }
    }

    /** A small button along the widget's foot: its icon and name. */
    @Composable
    private fun QsChip(t: Qs, modifier: Modifier) {
        var lit by remember { mutableStateOf(false) }
        val ink = if (lit) Color.Black else AppColors.TextPrimary
        FocusCard(onClick = t.onClick, modifier = modifier.height(36.dp).onFocusChanged { lit = it.isFocused }, shape = RoundedCornerShape(50),
            containerColor = AppColors.Panel, focusedContainerColor = Color.White, focusedScale = 1.04f, smoothScale = true) {
            Row(Modifier.align(Alignment.Center).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                androidx.compose.material3.Icon(t.icon, null, tint = ink, modifier = Modifier.size(14.dp))
                Text(t.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
