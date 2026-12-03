package io.github.petebutty.viewarr.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.update.UpdateState
import io.github.petebutty.viewarr.ui.update.UpdateViewModel


/** Settings → Updates: the version you have, a "Check now" button and how automatic checks behave. */
@Composable
fun UpdatesSettingsScreen(onBack: () -> Unit, vm: UpdateViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val status = when (val s = state) {
        UpdateState.Idle -> "OK: check"
        UpdateState.Checking -> "Checking…"
        UpdateState.UpToDate -> "You're up to date"
        is UpdateState.Available -> "${io.github.petebutty.viewarr.data.update.APP_NAME} ${s.release.version} is available"
        is UpdateState.Downloading -> "Downloading ${s.release.version}… ${(s.progress * 100).toInt()}%"
        is UpdateState.NeedsPermission -> "${s.release.version} is ready to install"
        is UpdateState.Installing -> "Installing ${s.release.version}…"
        is UpdateState.Failed -> s.message
    }
    val items = listOf(
        SettingItem(
            title = "Check for updates",
            description = "Looks for a newer ${io.github.petebutty.viewarr.data.update.APP_NAME} on GitHub. If there is one, you can install it straight away. To be told by itself when one is out: Notifications → Update available.",
            choices = emptyList(),
            current = PlainChoice(status),
            onSelect = {},
            action = { vm.check() },
        ),
        // (No "Check automatically" here any more: Notifications → Update available is the one switch for the check
        // that runs by itself. Both had to be on for it to do anything. 2026-11-30.)
        onOffItem(
            "Include test versions",
            "Test versions (pre-releases) get new features first. ${io.github.petebutty.viewarr.data.update.APP_NAME}'s releases are all test versions for now, so turning this off means no updates yet.",
            prefs.beta,
        ) { vm.setBeta(it) },
    )
    SettingsPage(
        title = "Updates",
        allCategories = listOf(SettingCategory("Updates", "You have ${io.github.petebutty.viewarr.data.update.APP_NAME} ${vm.currentVersion}.", items)),
        onBack = onBack,
    )
}
