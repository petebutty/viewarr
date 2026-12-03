package io.github.petebutty.viewarr.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.settings.RemoteChoice
import io.github.petebutty.viewarr.data.settings.ThemeStore
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Saves the small display / behaviour settings (UiOpts). */
@HiltViewModel
class UiOptsViewModel @Inject constructor(private val store: ThemeStore) : ViewModel() {
    fun set(name: String, value: Int) { viewModelScope.launch { store.saveOpt(name, value) } }
    fun reset(names: Collection<String>) { viewModelScope.launch { store.resetOpts(names) } }
    /** A setting as saved (not the look on screen, which may not have loaded yet at start). */
    suspend fun saved(name: String): Int = store.palette.first().opt(name)
}

private class OptChoice(override val label: String, val index: Int) : RemoteChoice {
    override fun equals(other: Any?) = other is OptChoice && other.index == index
    override fun hashCode() = index
}

/**
 * What [name] is on a fresh install: the look every install is given (ThemeStore.VIEWARR_LOOK), else its own default.
 * (A panel's Reset to defaults went by the second only: it switched the channel number on and changed the catch-up
 * icons on a box nobody had touched, and those rows showed as "changed" from the first day.)
 */
internal fun startsAt(name: String): Int = io.github.petebutty.viewarr.data.settings.ViewarrLook[name] ?: UiOpts.defaults[name] ?: 0

/** A settings row for one UiOpts setting. */
fun optItem(vm: UiOptsViewModel, title: String, description: String, name: String): SettingItem {
    val all = UiOpts.choices.getValue(name).mapIndexed { i, l -> OptChoice(l, i) }
    val now = AppColors.palette.opt(name).coerceIn(0, all.lastIndex)
    return SettingItem(title, description, all, all[now]) { c -> vm.set(name, (c as OptChoice).index) }
        .also { it.changed = now != startsAt(name); it.default = all.getOrNull(startsAt(name)) }
}

/** A UiOpts setting as a slider (Left / Right step through its values), e.g. the next episode countdown. */
fun optSlider(vm: UiOptsViewModel, title: String, description: String, name: String, now: Int): SettingItem {
    val all = UiOpts.choices.getValue(name).mapIndexed { i, l -> OptChoice(l, i) }
    return SettingItem(title, description, all, all[now.coerceIn(0, all.lastIndex)], slider = true) { c -> vm.set(name, (c as OptChoice).index) }
        .also { it.changed = now != startsAt(name); it.default = all.getOrNull(startsAt(name)) }
}
