package io.github.petebutty.viewarr.ui.common

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import io.github.petebutty.viewarr.WeakBox
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import io.github.petebutty.viewarr.ui.update.WhatsNewState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Once on a weak box ([WeakBox]: a Fire TV Stick, an entry TV): a word that Low-memory mode may run it more smoothly,
 * with the choice to switch it on. Nothing is changed unless you say so (2026-11-28: "don't limit it, just detect and
 * advise"). Not shown when Low-memory mode is already on, and only after What's new and the tour are out of the way.
 */
@Composable
fun WeakBoxAdviceHost(blocked: Boolean) {
    if (!WeakBox.weak) return
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (prefs.getBoolean(KEY, false) || AppColors.palette.lowMemory) return@LaunchedEffect
        // (A moment after start, with nothing else up.)
        delay(4_000)
        snapshotFlow { WhatsNewState.decided && !WhatsNewState.showing }.first { it }
        if (AppColors.palette.lowMemory) return@LaunchedEffect
        show = true
    }
    if (!show || blocked) return
    val vm: io.github.petebutty.viewarr.ui.settings.UiOptsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val done = { prefs.edit().putBoolean(KEY, true).apply(); show = false }
    OptionsPopup(
        title = "This box may struggle",
        subtitle = WeakBox.reason.replaceFirstChar { it.uppercase() },
        message = "Low-memory mode turns off the heavy extras (artwork, trailers, guide pictures, wallpaper) so the app " +
            "runs more smoothly on smaller boxes. You can change it any time in Settings → Troubleshooting.",
        options = listOf(
            PopupOption("Turn on Low-memory mode") { vm.set(UiOpts.LOW_MEMORY, 1); done() },
            PopupOption("Not now") { done() },
        ),
        onClose = { done() },
    )
}

private const val PREFS = "weak_box"
private const val KEY = "advised"
