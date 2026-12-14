package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.plugins.BoxPlugin
import io.github.petebutty.viewarr.data.plugins.PluginManager
import io.github.petebutty.viewarr.data.plugins.PluginPhase
import io.github.petebutty.viewarr.data.plugins.PluginState
import io.github.petebutty.viewarr.data.update.APP_NAME
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class BoxPluginsViewModel @Inject constructor(private val plugins: PluginManager) : ViewModel() {
    val all = plugins.all
    val states = plugins.states

    /** The page is on screen (opened, or back from one of Android's screens): what's installed, and what's newest. */
    fun look() {
        plugins.refresh()
        // Back from Android's "install unknown apps" switch with it on: the waiting download goes in.
        all.forEach { p -> if (states.value[p.id]?.phase is PluginPhase.NeedsPermission && plugins.canInstall()) plugins.install(p) }
        viewModelScope.launch { plugins.checkAll() }
        viewModelScope.launch { plugins.unstick() }
    }

    /** OK on a plugin's row: whatever comes next for it. */
    fun act(p: BoxPlugin) {
        val s = states.value[p.id] ?: PluginState()
        when {
            s.busy -> Unit
            s.phase is PluginPhase.NeedsPermission -> if (plugins.canInstall()) plugins.install(p) else plugins.openInstallPermission()
            s.newest != null && (s.installed == null || s.hasUpdate) -> viewModelScope.launch { plugins.get(p) }
            else -> viewModelScope.launch { plugins.check(p) }
        }
    }

    fun remove(p: BoxPlugin) = plugins.remove(p)

    /** What a plugin adds came on screen: a look for its update, now and then. */
    fun autoLook() = viewModelScope.launch { plugins.autoCheck() }
}

/** What a plugin's row says on its right: where it stands, and what OK does. */
private fun statusOf(s: PluginState): String = when (val ph = s.phase) {
    PluginPhase.Checking -> "Checking…"
    is PluginPhase.Downloading -> "Downloading… ${(ph.progress * 100).toInt()}%"
    PluginPhase.NeedsPermission -> "OK: allow $APP_NAME to install it"
    PluginPhase.Installing -> "Installing…"
    PluginPhase.Removing -> "Removing…"
    is PluginPhase.Failed -> ph.message
    PluginPhase.Idle -> when {
        s.installed == null && s.newest != null -> "OK: install ${s.newest.version}"
        s.installed == null && s.looked -> "Not out yet"
        s.installed == null -> "OK: look for it"
        s.hasUpdate -> "OK: update to ${s.newest?.version} (you have ${s.installed})"
        else -> "Installed (${s.installed})"
    }
}

/**
 * Settings → System → Plugins → Install plugins: the extras that install on this TV beside the app. One row each:
 * OK installs it, updates it, or looks for a newer one; hold OK on one that's installed brings up its options
 * (look for an update, remove it).
 */
@Composable
fun BoxPluginsScreen(onBack: () -> Unit, vm: BoxPluginsViewModel = hiltViewModel()) {
    val states by vm.states.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) vm.look() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    var asking by remember { mutableStateOf<BoxPlugin?>(null) }
    val items = vm.all.map { p ->
        val s = states[p.id] ?: PluginState()
        SettingItem(
            title = p.name,
            description = p.about,
            choices = emptyList(),
            current = PlainChoice(statusOf(s)),
            onSelect = {},
            action = { vm.act(p) },
        ).also { if (s.installed != null && !s.busy) it.hold = { asking = p } }
    }
    SettingsPage(
        title = "Install plugins",
        allCategories = listOf(SettingCategory("Plugins", "Extras that aren't part of $APP_NAME itself, for those who want them. Each installs on this TV like an app, " +
            "without an icon of its own; Android asks you to confirm. Hold OK on one that's installed for its options: look for an update, or remove it.", items)),
        onBack = onBack,
    )
    asking?.let { p ->
        val s = states[p.id] ?: PluginState()
        io.github.petebutty.viewarr.ui.common.OptionsPopup(
            title = p.name,
            subtitle = s.installed?.let { "Installed ($it)" },
            options = listOf(
                io.github.petebutty.viewarr.ui.common.PopupOption(if (s.hasUpdate) "Update to ${s.newest?.version}" else "Look for an update") { vm.act(p) },
                io.github.petebutty.viewarr.ui.common.PopupOption("Remove", destructive = true) { vm.remove(p) },
            ),
            onClose = { asking = null },
        )
    }
}

/** The plugin versions already announced with a banner (once each, while the app runs). */
private val announced = HashSet<String>()

/**
 * The home screen's notice that a plugin on this TV has an update (2026-12-14): looked for when the home screen
 * shows (at most every six hours), said once in a banner, and then a button ([button] draws it, in the accent colour)
 * that opens Settings → System → Plugins → Install plugins, where OK on the plugin updates it. Nothing is drawn
 * while every plugin is up to date.
 */
@Composable
fun PluginUpdateButton(vm: BoxPluginsViewModel = hiltViewModel(), button: @Composable (tint: androidx.compose.ui.graphics.Color, open: () -> Unit) -> Unit) {
    val states by vm.states.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.autoLook() }
    val waiting = vm.all.filter { p -> states[p.id]?.let { it.installed != null && it.hasUpdate } == true }
    androidx.compose.runtime.LaunchedEffect(waiting.map { it.id + states[it.id]?.newest?.version }) {
        val fresh = waiting.filter { announced.add(it.id + states[it.id]?.newest?.version) }
        if (fresh.isNotEmpty()) io.github.petebutty.viewarr.ui.common.AlertBanner.show(
            (if (fresh.size == 1) "${fresh[0].name} has an update" else "${fresh.size} plugins have updates") + ". Press the download button by the clock")
    }
    if (waiting.isEmpty()) return
    button(io.github.petebutty.viewarr.ui.theme.AppColors.Accent) {
        io.github.petebutty.viewarr.ui.launcher.Launcher.settingsOpen = true
        SettingsJump.from = "Plugins" to "Install plugins"
        SettingsJump.open = "boxplugins"
    }
}
