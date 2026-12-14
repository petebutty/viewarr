package io.github.petebutty.viewarr.ui.settings

import androidx.compose.foundation.layout.offset
import io.github.petebutty.viewarr.ui.common.touchFocusable
import io.github.petebutty.viewarr.ui.theme.appBackground

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import io.github.petebutty.viewarr.ui.common.Surface
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.dvr.InstalledPlugin
import io.github.petebutty.viewarr.data.dvr.PluginField
import io.github.petebutty.viewarr.data.dvr.PluginAction
import io.github.petebutty.viewarr.data.dvr.PluginsRepository
import io.github.petebutty.viewarr.data.dvr.StorePlugin
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.trapFocus
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import javax.inject.Inject
import io.github.petebutty.viewarr.data.dvr.PluginResult

@HiltViewModel
class PluginsViewModel @Inject constructor(
    private val repo: PluginsRepository,
    private val activity: io.github.petebutty.viewarr.data.sync.PluginActivity,
) : ViewModel() {
    data class Ui(
        val loading: Boolean = true,
        val installed: List<InstalledPlugin> = emptyList(),
        val store: List<StorePlugin> = emptyList(),
        val problem: String? = null,
        val message: String? = null,
        val busy: Boolean = false,
        /** Counts reloads, so the screen can put focus back after one. */
        val reloads: Int = 0,
        /** What the Viewarr plugin did last (admins only; empty without it). */
        val activity: List<io.github.petebutty.viewarr.data.sync.ActivityItem> = emptyList(),
        /** Dispatcharr's permissions question, waiting for an answer (see [Ask]). */
        val ask: Ask? = null,
    )
    /** [what] ("Update Clapparr") needs these permissions allowed first; [go] sends it again with them allowed. */
    class Ask(val what: String, val needs: List<Pair<String, String>>, val go: suspend (List<String>) -> PluginResult)
    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    fun load(message: String? = null) {
        val n = _ui.value.reloads + 1
        viewModelScope.launch {
            val r = runCatching { repo.installed() to repo.store() }
            _ui.value = r.fold(
                { (inst, store) ->
                    if (inst == null) Ui(loading = false, problem = "Plugins live on a Dispatcharr server; sign in to one first.")
                    else Ui(loading = false, installed = inst, store = store, message = message, reloads = n,
                        activity = if (inst.any { it.key == "viewarr" }) activity.load() else emptyList())
                },
                { e ->
                    Ui(loading = false, problem = if (e is SecurityException) "Dispatcharr only lets admin users manage plugins." else "Couldn't reach Dispatcharr.")
                },
            )
        }
    }

    private fun act(work: suspend () -> PluginResult, reload: Boolean = true) {
        // One thing at a time: a second OK while the server is still answering would act on stale values.
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, message = "Working…")
        viewModelScope.launch {
            val r = work()
            if (reload) load(r.message) else _ui.value = _ui.value.copy(busy = false, message = r.message)
        }
    }

    /** As [act], for the two calls Dispatcharr may answer with its permissions question: that's then asked ([Ui.ask]). */
    private fun actAsking(what: String, call: suspend (List<String>) -> PluginResult, allow: List<String> = emptyList()) {
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, message = "Working…", ask = null)
        viewModelScope.launch {
            val r = call(allow)
            if (r.needs.isNotEmpty()) _ui.value = _ui.value.copy(busy = false, message = null, ask = Ask(what, r.needs, call))
            else load(r.message)
        }
    }
    /** The permissions question answered: allowed (sent again with them), or not (nothing changes). */
    fun answer(allow: Boolean) {
        val a = _ui.value.ask ?: return
        if (allow) actAsking(a.what, a.go, a.needs.map { it.first }) else _ui.value = _ui.value.copy(ask = null, message = "Nothing changed.")
    }

    fun setEnabled(p: InstalledPlugin, on: Boolean) = actAsking("Switch on ${p.name}", { allow -> repo.setEnabled(p.key, on, allow) })
    fun run(p: InstalledPlugin, actionId: String) = act({ repo.run(p.key, actionId) }, reload = false)
    /** Saves one setting and changes just that value on the page (no reload: the whole page and the store were
     *  fetched again on every change, and focus jumped). */
    fun setting(p: InstalledPlugin, f: PluginField, value: kotlinx.serialization.json.JsonElement) {
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, message = "Working…")
        viewModelScope.launch {
            val r = repo.saveSetting(p, f.id, value)
            _ui.value = _ui.value.copy(
                busy = false, message = r.message,
                installed = if (!r.ok) _ui.value.installed else _ui.value.installed.map {
                    if (it.key == p.key) it.copy(settings = kotlinx.serialization.json.JsonObject(it.settings + (f.id to value))) else it
                },
            )
        }
    }
    fun install(p: StorePlugin) = actAsking((if (p.status == "not_installed") "Install " else "Update ") + p.name, { allow -> repo.install(p, allow) })
    /** Reads the Viewarr plugin's "What it did last" again. */
    fun refreshActivity() {
        viewModelScope.launch { _ui.value = _ui.value.copy(activity = activity.load()) }
    }
    /** A short word on the panel (a value refused before it's sent). */
    fun say(message: String) { _ui.value = _ui.value.copy(message = message) }

    /** The server's providers and channel groups, for the settings' pickers (asked once). */
    var providers by androidx.compose.runtime.mutableStateOf<List<String>>(emptyList())
    var groups by androidx.compose.runtime.mutableStateOf<List<String>>(emptyList())
    private var named = false
    fun loadNames() {
        if (named) return
        named = true
        viewModelScope.launch { providers = repo.providerNames(); groups = repo.groupNames() }
    }
}

/**
 * Settings → Dispatcharr plugins. Plugins run on the server; here you switch them on and off, press their action
 * buttons, change simple settings, and install or update them from the server's plugin store.
 */
@Composable
fun PluginsSettingsScreen(onBack: () -> Unit, vm: PluginsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.load() }
    // Selected: an installed plugin's key, or STORE.
    var selected by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    val memory = remember { FocusMemory() }
    BackHandler(onBack = onBack)
    LaunchedEffect(ui.reloads) {
        if (ui.reloads <= 1) return@LaunchedEffect
        awaitFrame(); awaitFrame()
        val fallback = selected?.let { if (it == STORE) "side:store" else "enabled:$it" }
        val ok = listOfNotNull(memory.last, fallback).any { k -> memory.rows[k]?.let { runCatching { it.requestFocus() }.isSuccess } == true }
        if (!ok) runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(ui.loading) { if (!ui.loading) { awaitFrame(); runCatching { firstFocus.requestFocus() } } }
    androidx.compose.runtime.CompositionLocalProvider(LocalFocusMemory provides memory) {
    Box(Modifier.fillMaxSize().appBackground(readable = true).trapFocus()) {
        Row(Modifier.fillMaxSize().padding(horizontal = io.github.petebutty.viewarr.ui.theme.Tokens.Gutter, vertical = 40.dp)) {
            // (Below the live TV window when one is up, as SettingsPage.)
            Column(Modifier.width(300.dp).fillMaxHeight().padding(top = if (SettingsLayout.belowPreview) 170.dp else 0.dp)) {
                Text("Settings", fontSize = 14.sp, color = AppColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Dispatcharr plugins", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, modifier = Modifier.padding(bottom = 20.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (ui.loading) Text("Loading…", fontSize = 14.sp, color = AppColors.TextSecondary)
                ui.problem?.let { Text(it, fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.focusRequester(firstFocus).touchFocusable()) }
                if (!ui.loading && ui.problem == null) {
                    Text("Installed", fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LazyColumn(Modifier.offset(x = (-10).dp, y = (-10).dp).weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp)) { // (glow room)
                        items(ui.installed, key = { it.key }) { p ->
                            MenuItem(
                                text = p.name,
                                selected = selected == p.key,
                                trailing = when { p.updateAvailable -> "Update"; p.enabled -> "On"; else -> "Off" },
                                onClick = { selected = p.key },
                                modifier = (if (p == ui.installed.first()) Modifier.focusRequester(firstFocus) else Modifier)
                                    .focusRequester(memory.of("side:" + p.key))
                                    .onFocusChanged { if (it.isFocused) { selected = p.key; memory.last = "side:" + p.key } }
                                    .leftGoesBack(onBack),
                            )
                        }
                        item(key = "store") {
                            Text("More", fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MenuItem(
                                text = "Get plugins",
                                selected = selected == STORE,
                                trailing = ui.store.count { it.status == "not_installed" }.toString(),
                                onClick = { selected = STORE },
                                modifier = (if (ui.installed.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier)
                                    .focusRequester(memory.of("side:store"))
                                    .onFocusChanged { if (it.isFocused) { selected = STORE; memory.last = "side:store" } }
                                    .leftGoesBack(onBack),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(40.dp))
            // Left from the details: back to the plugin selected on the left (not the nearest entry).
            Column(Modifier.weight(1f).fillMaxHeight().leftReturnsTo { selected?.let { memory.of(if (it == STORE) "side:store" else "side:$it") } }) {
                ui.message?.let { Text(it, fontSize = 14.sp, color = AppColors.Accent, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 26.dp, bottom = 6.dp, start = 4.dp)) }
                    ?: Spacer(Modifier.padding(top = 26.dp))
                // Dispatcharr's permissions question (switching a plugin on, or an update that asks for more).
                ui.ask?.let { a ->
                    io.github.petebutty.viewarr.ui.common.OptionsPopup(
                        title = a.what,
                        subtitle = "It asks to be allowed to:",
                        description = a.needs.joinToString("\n") { "• " + it.second },
                        options = listOf(io.github.petebutty.viewarr.ui.common.PopupOption("Allow") { vm.answer(true) }),
                        onClose = { vm.answer(false) },
                    )
                }
                val plugin = ui.installed.firstOrNull { it.key == selected }
                when {
                    plugin != null -> PluginDetail(plugin, ui.store.firstOrNull { it.slug == plugin.key || it.slug.replace('-', '_') == plugin.key }, vm,
                        if (plugin.key == "viewarr") ui.activity else emptyList())
                    selected == STORE -> StoreList(ui.store, vm)
                }
            }
        }
    }
    }
}

private const val STORE = "\u0000store"

/** Which row had focus, so it gets it back after the list reloads (rows are rebuilt, or vanish, e.g. Update). */
private class FocusMemory {
    val rows = HashMap<String, FocusRequester>()
    var last: String? = null
    fun of(key: String) = rows.getOrPut(key) { FocusRequester() }
}

private val LocalFocusMemory = androidx.compose.runtime.staticCompositionLocalOf { FocusMemory() }

@Composable
private fun PluginDetail(p: InstalledPlugin, storeEntry: StorePlugin?, vm: PluginsViewModel, activity: List<io.github.petebutty.viewarr.data.sync.ActivityItem> = emptyList()) {
    // Long runs of sub-settings (Best stream first's points) sit behind one row, opened on OK.
    var openRuns by remember(p.key) { mutableStateOf(setOf<String>()) }
    LazyColumn(Modifier.offset(x = (-10).dp, y = (-10).dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 40.dp)) { // (glow room)
        item(key = "head") {
            Column(Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                Text(p.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf("v${p.version}", p.author.takeIf { it.isNotEmpty() }?.let { "by $it" }).filterNotNull().joinToString("  ·  "), fontSize = 13.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.description.isNotEmpty()) Text(p.description, fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
        item(key = "enabled") { Row2("enabled:${p.key}", "Enabled", "Runs on your Dispatcharr server while on.", toggle = p.enabled) { vm.setEnabled(p, !p.enabled) } }
        if (p.updateAvailable && storeEntry != null) item(key = "update") {
            ConfirmRow("update:${p.key}", "Update to v${storeEntry.version}", "From ${storeEntry.repoName}.", "Update", "Press OK again to update") { vm.install(storeEntry) }
        }
        pluginActivity(activity) { vm.refreshActivity() }
        // An action that belongs to a setting (its id starts with the setting's: "stream_order_reset" goes with
        // "stream_order") is shown right under that setting, not in the list at the top: "Put stream order back" sits
        // under Best stream first (2026-11-25).
        val fields = p.fields
        // (Each such action under one setting only, the longest match: under two it was listed twice and the page crashed.)
        val ownerOf: Map<String, String> = p.actions.mapNotNull { a ->
            fields.filter { f -> f.type != "info" && a.id.startsWith(f.id + "_") }.maxByOrNull { it.id.length }?.let { a.id to it.id }
        }.toMap()
        val owned = ownerOf.keys
        val loose = p.actions.filter { it.id !in owned }
        @Composable fun ActionRow(a: PluginAction) {
            if (a.confirm != null) ConfirmRow("a:${p.key}:${a.id}", a.label, a.description, a.button, "OK again: ${a.confirm}") { vm.run(p, a.id) }
            else Row2("a:${p.key}:${a.id}", a.label, a.description, trailing = a.button) { vm.run(p, a.id) }
        }
        if (loose.isNotEmpty()) item(key = "ah") { Header("Actions" + if (!p.enabled) " (turn the plugin on first)" else "") }
        items(loose, key = { "a:" + it.id }) { a -> ActionRow(a) }
        // Shown: not the plugin's internal boxes (e.g. the id Dispatcharr's own Undo button uses; 2026-12-11).
        val shown = fields.filterNot { it.type != "info" && (it.internal || it.id.contains("undo", ignoreCase = true)) }
        val groups = PluginGroups.of(shown)
        if (shown.isNotEmpty()) item(key = "sh") { Header("Settings") }
        shown.forEach { f ->
            val parent = groups.parentOf[f.id]
            // A feature's own settings only while it's on (2026-12-11: timeshift's five showed with timeshift off).
            if (parent != null && !groups.isOn(p, parent)) return@forEach
            val run = groups.runOf[f.id]
            if (run != null && run.first == f.id) item(key = "run:" + f.id) {
                Box(Modifier.padding(start = 24.dp)) {
                    val open = run.id in openRuns
                    Row2("run:${p.key}:${run.id}", run.title, run.description, trailing = if (open) "Hide  ▴" else "${run.count} settings  ▾") {
                        openRuns = if (open) openRuns - run.id else openRuns + run.id
                    }
                }
            }
            if (run != null && run.id !in openRuns) return@forEach
            if (run != null && f.type == "info") return@forEach // (its words are on the run's row)
            val label = parent?.let { PluginGroups.shortLabel(f.label, groups.baseLabel(it)) } ?: f.label
            item(key = "f:" + f.id) {
                Box(Modifier.padding(start = if (run != null) 48.dp else if (parent != null) 24.dp else 0.dp)) { FieldRow(p, f.copy(label = label), vm) }
            }
            p.actions.filter { ownerOf[it.id] == f.id }.forEach { a ->
                item(key = "a:" + a.id) { Box(Modifier.padding(start = if (parent != null) 48.dp else 24.dp)) { ActionRow(a) } }
            }
        }
    }
}

/**
 * How a plugin's settings hang together, worked out from their ids and names (2026-12-11, "better settings setup"):
 * a switch owns the settings after it whose id starts with its own ("timeshift" → "timeshift_window"; "measure_on" →
 * "measure_window") or whose name starts with its name and a colon ("Best stream first" → "Best stream first: HD").
 * Owned settings show under their switch, without the repeated name, and only while it's on. Five or more owned
 * settings with one more word in common ("points_…") are a run, behind one row.
 */
internal class PluginGroups private constructor(
    val parentOf: Map<String, PluginField>,
    val runOf: Map<String, Run>,
) {
    data class Run(val id: String, val first: String, val title: String, val description: String, val count: Int)

    fun baseLabel(parent: PluginField) = parent.label.substringBefore(" (").trim()

    fun isOn(p: InstalledPlugin, parent: PluginField): Boolean =
        ((p.settings[parent.id] ?: parent.default) as? JsonPrimitive)?.booleanOrNull == true

    companion object {
        fun shortLabel(label: String, base: String): String {
            if (!label.startsWith("$base:", ignoreCase = true)) return label
            val rest = label.substring(base.length + 1).trim()
            return if (rest.isEmpty()) label else rest.replaceFirstChar { it.uppercase() }
        }

        fun of(fields: List<PluginField>): PluginGroups {
            val parent = HashMap<String, PluginField>()
            var current: PluginField? = null
            for (f in fields) {
                val c = current
                val owned = c != null && f.id != c.id && run {
                    val ids = listOf(c.id, c.id.removeSuffix("_on")).distinct()
                    val base = c.label.substringBefore(" (").trim()
                    ids.any { f.id.startsWith(it + "_") } || (base.isNotEmpty() && f.label.startsWith("$base:", ignoreCase = true))
                }
                if (owned) parent[f.id] = c!!
                else current = f.takeIf { it.type == "boolean" }
            }
            // Runs: under one switch, five or more settings whose ids share a first word other than the switch's own.
            val runs = HashMap<String, Run>()
            parent.values.distinct().forEach { sw ->
                val kids = fields.filter { parent[it.id] == sw }
                kids.groupBy { it.id.substringBefore('_') }.forEach { (word, list) ->
                    if (list.size >= 5 && !sw.id.startsWith(word)) {
                        val info = list.firstOrNull { it.type == "info" }
                        val title = info?.let { shortLabel(it.label, sw.label.substringBefore(" (").trim()) } ?: word.replaceFirstChar { it.uppercase() }
                        val run = Run(word, list.first().id, title, info?.description.orEmpty(), list.count { it.type != "info" })
                        list.forEach { runs[it.id] = run }
                    }
                }
            }
            return PluginGroups(parent, runs)
        }
    }
}

@Composable
private fun FieldRow(p: InstalledPlugin, f: PluginField, vm: PluginsViewModel) {
    val current = p.settings[f.id] ?: f.default
    when (f.type) {
        "info" -> Column(Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp)) {
            Text(f.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (f.description.isNotEmpty()) Text(f.description, fontSize = 12.sp, color = AppColors.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        "boolean" -> {
            val on = (current as? JsonPrimitive)?.booleanOrNull == true
            Row2("f:${p.key}:${f.id}", f.label, f.description, toggle = on) { vm.setting(p, f, JsonPrimitive(!on)) }
        }
        "select" -> {
            val value = (current as? JsonPrimitive)?.content
            val i = f.options.indexOfFirst { it.first == value }
            var open by remember { mutableStateOf(false) }
            // (OK opens the choices as a drop-down: it stepped through them one at a time.)
            Row2("f:${p.key}:${f.id}", f.label, f.description, trailing = (f.options.getOrNull(i)?.second ?: value ?: "—") + "  ▾") { open = true }
            if (open) ChoicePopup(f.label, f.description.takeIf { it.isNotEmpty() }, f.options, value,
                onPick = { v -> open = false; vm.setting(p, f, JsonPrimitive(v)) }, onClose = { open = false })
        }
        else -> TextFieldRow(p, f, (current as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content.orEmpty(), vm)
    }
}

/**
 * A text, string or number setting: admins change it with the text entry dialog (typed, or by voice), saved through
 * the same settings call as the switches. Left read-only: anything the plugin marks internal, an "undo" box (only for
 * Dispatcharr's own Undo button), and text this dialog can't hold whole (several lines, other than this app's own
 * plugin, whose lists take commas too; or longer than the dialog takes).
 */
@Composable
private fun TextFieldRow(p: InstalledPlugin, f: PluginField, value: String, vm: PluginsViewModel) {
    val ownPlugin = p.key == "viewarr"
    val multiLine = '\n' in value.trim()
    val editable = !f.internal && !f.id.contains("undo", ignoreCase = true) && value.length <= MAX_TEXT && (!multiLine || ownPlugin)
    val shown = value.takeIf { it.isNotBlank() }?.lines()?.filter { it.isNotBlank() }?.joinToString(", ") ?: "—"
    var editing by remember { mutableStateOf(false) }
    // (Why the last try wasn't saved: shown in the dialog itself, as the panel's message is behind it.)
    var refused by remember { mutableStateOf<String?>(null) }
    // A drop-down first where there's something to pick from (PluginPickers); typing stays one row away.
    var picking by remember { mutableStateOf(false) }
    // (A channel group list opens its ticks however long it is: typing is what can't hold more than MAX_TEXT, and a
    // 343-character group list was locked to Dispatcharr's page, 2026-12-11.)
    val groupTicks = !f.internal && PluginPickers.isGroupList(f)
    val picker = (editable || groupTicks) && (f.type == "number" || isTimeWindow(f) || PluginPickers.isGroupList(f) || PluginPickers.isProvider(f) || PluginPickers.isProviderPoints(f))
    if (picker) LaunchedEffect(Unit) { vm.loadNames() }
    val label = when {
        f.type == "number" && f.id.startsWith("points_") -> value.toDoubleOrNull()?.toInt()?.let(PluginPickers::pointsLabel) ?: shown
        isTimeWindow(f) -> PluginPickers.windowLabel(value.trim())
        PluginPickers.isProviderPoints(f) -> PluginPickers.names(value).joinToString(", ") { it.replace("=", " ") }.ifBlank { "None" }
        PluginPickers.isProvider(f) && value.isBlank() -> "None"
        else -> shown
    }
    Row2("f:${p.key}:${f.id}", f.label, f.description.ifEmpty { if (editable || picker) "" else "Change this on Dispatcharr's web page." },
        trailing = if (picker) "$label  ▾" else if (editable) "$shown  ✎" else shown, enabled = editable || picker) { refused = null; if (picker) picking = true else editing = true }
    if (picking) {
        val close = { picking = false }
        val type = listOf<Pair<String, () -> Unit>>("Type it…" to { picking = false; editing = true })
        fun save(v: kotlinx.serialization.json.JsonElement) { picking = false; vm.setting(p, f, v) }
        when {
            f.type == "number" -> {
                val now = value.toDoubleOrNull()?.toInt()
                val pts = f.id.startsWith("points_")
                ChoicePopup(f.label, f.description.takeIf { it.isNotEmpty() }, PluginPickers.numbers(f, now).map { it.toString() to (if (pts) PluginPickers.pointsLabel(it) else it.toString()) },
                    now?.toString(), onPick = { save(JsonPrimitive(it.toLong())) }, onClose = close, extra = type)
            }
            isTimeWindow(f) -> ChoicePopup(f.label, "In the server's local time.", (PluginPickers.WINDOWS + listOf(value.trim()).filter { it.isNotEmpty() }).distinct().map { it to PluginPickers.windowLabel(it) },
                value.trim(), onPick = { save(JsonPrimitive(it)) }, onClose = close, extra = type)
            PluginPickers.isGroupList(f) -> TickPopup(f.label, f.description.takeIf { it.isNotEmpty() },
                vm.groups.ifEmpty { PluginPickers.names(value) }, PluginPickers.names(value), onDone = { save(JsonPrimitive(it.joinToString(", "))) }, onClose = close)
            PluginPickers.isProvider(f) -> ChoicePopup(f.label, f.description.takeIf { it.isNotEmpty() }, listOf("" to "None") + (vm.providers + listOf(value.trim()).filter { it.isNotEmpty() }).distinct().map { it to it },
                value.trim(), onPick = { save(JsonPrimitive(it)) }, onClose = close)
            else -> ProviderPointsPopup(vm.providers, parseProviderPoints(value), onDone = { list -> save(JsonPrimitive(list.joinToString(", ") { "${it.first}=${it.second}" })) }, onClose = close)
        }
    }
    if (editing) io.github.petebutty.viewarr.ui.report.TextEntryDialog(
        title = f.label,
        subtitle = refused ?: timeWindowHint(f) ?: "Empty is allowed. Saved on your Dispatcharr server for everyone.",
        placeholder = (f.default as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: f.label,
        initial = if (multiLine) value.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") else value,
        optional = true,
        onDone = { typed ->
            val problem = textProblem(f, typed)
            refused = problem
            if (problem != null) vm.say(problem)
            else {
                editing = false
                val v = if (f.type == "number") typed.toDoubleOrNull()?.let { d -> if (d % 1.0 == 0.0) JsonPrimitive(d.toLong()) else JsonPrimitive(d) } ?: JsonPrimitive(typed) else JsonPrimitive(typed)
                vm.setting(p, f, v)
            }
        },
        onClose = { editing = false },
    )
}

internal const val MAX_TEXT = 200
private val TIME_WINDOW = Regex("""^([01]?\d|2[0-3]):[0-5]\d\s*-\s*([01]?\d|2[0-3]):[0-5]\d$""")

/** A setting that takes a time window ("HH:MM-HH:MM"): the Viewarr plugin's measuring window, or any with such a default. */
private fun isTimeWindow(f: PluginField) =
    f.id == "measure_window" || (f.default as? JsonPrimitive)?.content?.let { TIME_WINDOW.matches(it.trim()) } == true

internal fun timeWindowHint(f: PluginField) = if (isTimeWindow(f)) "As HH:MM-HH:MM in the server's local time, e.g. 01:00-07:00. Empty: never." else null

/** Why [typed] can't be saved for [f] (null: fine). Checked here, as Dispatcharr saves plugin settings unchecked. */
internal fun textProblem(f: PluginField, typed: String): String? = when {
    typed.isEmpty() -> null
    isTimeWindow(f) && !TIME_WINDOW.matches(typed.trim()) -> "Not saved: use HH:MM-HH:MM, e.g. 01:00-07:00."
    f.type == "number" && typed.toDoubleOrNull() == null -> "Not saved: that needs a number."
    else -> null
}

@Composable
private fun StoreList(store: List<StorePlugin>, vm: PluginsViewModel) {
    val sorted = store.sortedWith(compareBy({ it.status == "installed" }, { -(it.downloads ?: 0) }))
    LazyColumn(Modifier.offset(x = (-10).dp, y = (-10).dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 40.dp)) { // (glow room)
        item(key = "note") {
            Text("Plugins run code on your Dispatcharr server: install ones you trust. ✓ marks a signed, official repository.",
                fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        }
        items(sorted, key = { it.repoId.toString() + it.slug }) { s ->
            val meta = listOfNotNull(
                "v${s.version}",
                s.author.takeIf { it.isNotEmpty() },
                s.downloads?.let { "$it downloads" },
                s.repoName + if (s.official && s.verified) " ✓" else "",
            ).joinToString("  ·  ")
            when (s.status) {
                "installed" -> Row2("s:" + s.slug, s.name, meta + "\n" + s.description, trailing = "Installed", enabled = false) {}
                "update_available" -> ConfirmRow("s:" + s.slug, s.name, meta + "\n" + s.description, "Update", "Press OK again to update") { vm.install(s) }
                else -> ConfirmRow("s:" + s.slug, s.name, meta + "\n" + s.description, "Install", "Press OK again to install") { vm.install(s) }
            }
        }
    }
}

/** The section heading of the plugins page (also used by PluginActivitySection.kt). */
@Composable
internal fun PluginsHeader(text: String) = Header(text)

@Composable
private fun Header(text: String) =
    Text(text, fontSize = 13.sp, color = AppColors.Accent, modifier = Modifier.padding(start = 4.dp, top = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)

/** OK once arms it (the label asks again), OK again does it. */
@Composable
private fun ConfirmRow(key: String, title: String, description: String, button: String, armed: String, onConfirm: () -> Unit) {
    var arm by remember { mutableStateOf(false) }
    Row2(key, title, description, trailing = if (arm) armed else button, onFocusLost = { arm = false }) {
        if (arm) { arm = false; onConfirm() } else arm = true
    }
}

@Composable
internal fun Row2(
    key: String,
    title: String,
    description: String,
    trailing: String? = null,
    toggle: Boolean? = null,
    enabled: Boolean = true,
    onFocusLost: () -> Unit = {},
    onClick: () -> Unit,
) {
    Surface(
        onClick = { if (enabled) onClick() },
        modifier = Modifier.fillMaxWidth().focusRequester(LocalFocusMemory.current.of(key)).let { m ->
            val mem = LocalFocusMemory.current
            m.onFocusChanged { if (it.isFocused) mem.last = key else onFocusLost() }
        },
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Panel,
            contentColor = if (enabled) AppColors.TextPrimary else AppColors.TextSecondary,
            focusedContainerColor = AppColors.Accent,
            focusedContentColor = AppColors.OnAccent,
        ),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (description.isNotEmpty()) Text(description, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(20.dp))
            if (toggle != null) Box(
                Modifier.size(width = 48.dp, height = 26.dp)
                    .background(if (toggle) Color(0xFF2EBD5A) else Color(0xFF6B6F7A), RoundedCornerShape(13.dp))
                    .padding(3.dp),
                contentAlignment = if (toggle) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(20.dp).background(Color.White, CircleShape)) }
            else trailing?.let { Text(it, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(240.dp)) }
        }
    }
}
