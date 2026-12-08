package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.dvr.InstalledPlugin
import io.github.petebutty.viewarr.data.dvr.PluginsRepository
import io.github.petebutty.viewarr.data.settings.RemoteChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject

/**
 * Settings → Live TV with the Viewarr plugin's Best stream first running (2026-12-08, one place for it: the plugin).
 * The server orders every channel's streams for the house; admins set what comes first here (the plugin's
 * stream_order_by / stream_order_providers settings, saved on Dispatcharr), everyone else sees
 * that the server looks after it. This TV then plays channels as normal and picks no stream itself.
 */
@HiltViewModel
class StreamOrderViewModel @Inject constructor(private val repo: PluginsRepository) : ViewModel() {
    data class Ui(val plugin: InstalledPlugin? = null, val providers: List<String> = emptyList(), val note: String? = null)
    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()
    private var named = false
    /** One save at a time: each reads the plugin's settings fresh, then saves them with its one change. */
    private val saving = kotlinx.coroutines.sync.Mutex()

    /** Each time the page opens: the plugin's settings as they are now (changed on Dispatcharr's page or Settings →
     *  Dispatcharr plugins meanwhile). 2026-12-08: read once per app run, a points change saved the old copy of
     *  every other setting over the newer one. */
    fun load() {
        viewModelScope.launch {
            val p = runCatching { repo.installed() }.getOrNull()?.firstOrNull { it.key == "viewarr" }
            val names = if (p != null && (!named || _ui.value.providers.isEmpty())) runCatching { repo.providerNames() }.getOrDefault(emptyList()).also { named = true } else _ui.value.providers
            _ui.value = Ui(p, names)
        }
    }

    fun set(id: String, value: kotlinx.serialization.json.JsonElement) {
        val p = _ui.value.plugin ?: return
        // (Shown at once; saved with the plugin's other settings as they are on the server just now.)
        _ui.value = _ui.value.copy(plugin = p.copy(settings = kotlinx.serialization.json.JsonObject(p.settings + (id to value))))
        viewModelScope.launch {
            saving.withLock {
                val fresh = runCatching { repo.installed() }.getOrNull()?.firstOrNull { it.key == "viewarr" } ?: p
                val r = runCatching { repo.saveSetting(fresh, id, value) }.getOrNull()
                if (r?.ok != true) _ui.value = _ui.value.copy(plugin = fresh, note = r?.message ?: "Couldn't save it on Dispatcharr.")
                else _ui.value = _ui.value.copy(plugin = fresh.copy(settings = kotlinx.serialization.json.JsonObject(fresh.settings + (id to value))))
            }
        }
    }
}

private data class PointChoice(override val label: String, val value: Int) : RemoteChoice

/** PluginPickers.POINTS, shown "+30" / "0" / "−100". */
private val pointChoices = PluginPickers.POINTS.map { v -> PointChoice(PluginPickers.pointsLabel(v), v) }

/** "Main=15, Backup=5" → [Main to 15, Backup to 5] (the plugin's points_providers setting). */
internal fun parseProviderPoints(text: String): List<Pair<String, Int>> = text.split(',', '\n').mapNotNull { part ->
    val name = part.substringBeforeLast('=', "").trim()
    if (name.isEmpty()) null else name to (part.substringAfterLast('=').trim().toDoubleOrNull()?.toInt() ?: 0)
}

/**
 * Settings → Live TV → Best stream first: only ever the plugin's (2026-12-08: one place, no competing settings),
 * scored with points like Sonarr's and Radarr's custom formats: each stream's points for what it has, the highest
 * total first. Admins set the points here (the plugin's points_* settings); everyone else sees the server looks after
 * it. Without the plugin's Best stream first running, one row saying so.
 */
@Composable
fun pluginBestStreamItems(vm: StreamOrderViewModel = hiltViewModel()): List<SettingItem> {
    if (!io.github.petebutty.viewarr.data.sync.ServerSports.pluginOrders()) return listOf(SettingItem("Best stream first",
        "Comes with the Viewarr plugin on your Dispatcharr server: it puts each channel's best stream first, for every TV. " +
            "Without it (or with it switched off there), Dispatcharr plays each channel's streams in the order they're listed and switches when one fails.",
        listOf(PlainChoice("Needs the plugin")), PlainChoice("Needs the plugin"), action = {}, onSelect = {}))
    LaunchedEffect(Unit) { vm.load() }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val server = SettingItem("Best stream first",
        "Looked after by your Dispatcharr server (the Viewarr plugin), for everyone. Each stream gets points for what it has, as with custom formats " +
            "in Sonarr and Radarr, and the highest total goes first on its channel; every TV plays the channel as normal, so Dispatcharr switches stream " +
            "itself when one fails. The Source list on the info bar shows each stream's points. " +
            (if (SettingsJump.admin) "Set the points below; a change reorders every channel within five minutes." else "An admin sets the points.") +
            (ui.note?.let { "  ·  $it" } ?: ""),
        listOf(PlainChoice("By the server")), PlainChoice("By the server"), action = {}, onSelect = {})
    val p = ui.plugin
    if (!SettingsJump.admin || p == null) return listOf(server)
    val fields = p.fields.associateBy { it.id }
    if ("points_fhd" !in fields) return listOf(server, SettingItem("Points",
        "Update the Viewarr plugin (Settings → Dispatcharr plugins) to set the points.",
        listOf(PlainChoice("Update needed")), PlainChoice("Update needed"), action = {}, onSelect = {}))
    fun current(id: String): Int = ((p.settings[id] ?: fields[id]?.default) as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0
    fun points(title: String, description: String, now: Int, onPick: (Int) -> Unit): SettingItem {
        // (A drop-down, 2026-12-08: Left / Right through −200…+100 took long. A value typed on Dispatcharr is listed too.)
        val list = if (pointChoices.any { it.value == now }) pointChoices else (pointChoices + PointChoice(PluginPickers.pointsLabel(now), now)).sortedBy { it.value }
        return SettingItem(title, description, list, list.first { it.value == now }) { c -> onPick((c as PointChoice).value) }
    }
    fun field(id: String, title: String, description: String) =
        points(title, description, current(id)) { v -> vm.set(id, JsonPrimitive(v)) }
    val items = mutableListOf(server,
        field("points_fhd", "FHD (1080)", "Points for a full HD stream: measured by Dispatcharr, else FHD / 1080 in its name, or no tag at all."),
        field("points_hd", "HD (720)", "Points for an HD stream."),
        field("points_sd", "SD", "Points for an SD stream (576 / 480)."),
        field("points_uhd", "4K", "Points for a 4K stream. Few channels have one and few lines carry it."),
    )
    // One row per provider: its points (saved as "Name=points, …" in the plugin's points_providers).
    val saved = parseProviderPoints((p.settings["points_providers"] as? JsonPrimitive)?.content.orEmpty())
    val names = ui.providers + saved.map { it.first }.filter { n -> ui.providers.none { it.equals(n, ignoreCase = true) } }
    names.forEach { name ->
        val now = saved.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second ?: 0
        items += points(name, "Points for this provider's streams.", now) { v ->
            val others = saved.filterNot { it.first.equals(name, ignoreCase = true) }
            vm.set("points_providers", JsonPrimitive((others + (name to v)).filter { it.second != 0 }.joinToString(", ") { "${it.first}=${it.second}" }))
        }
    }
    items += field("points_fps50", "50 / 60 fps", "Points for a stream measured at 50 or 60 frames a second (smoother sport).")
    items += field("points_ok", "Played well this week", "Points for a stream that played for a minute without a break on a TV this week.")
    items += field("points_failed", "Failed lately", "Points for a stream that failed on a TV in the last day or three times this week, was reported dead, or Dispatcharr marks stale.")
    items += field("points_unmeasured", "Not measured yet", "Points for a stream nobody has measured yet, when another of the channel's streams has been: measured beats assumed.")
    return items
}

