package io.github.petebutty.viewarr.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.ui.guide.GuideViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame

/**
 * Multi-view's channel list (a window's Change channel / Add a channel). Left opens the channel groups beside it, as
 * on full-screen live TV (2026-12-04: Left closed the list, so only the group the guide was on could be picked from).
 * OK on a group shows its channels; Back or Right closes the groups.
 */
@Composable
internal fun MultiViewPicker(
    vm: GuideViewModel,
    serverUrl: String,
    current: ChannelListItem,
    now: Long,
    onPick: (ChannelListItem) -> Unit,
    onClose: () -> Unit,
) {
    var groupsOpen by remember { mutableStateOf(false) }
    // Counts each closing of the groups: the list is made afresh then (its highlight back, its own timer restarted).
    var opened by remember { mutableIntStateOf(0) }
    val groups by vm.groups.collectAsStateWithLifecycle()
    val groupId by vm.groupId.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    fun closeGroups() { groupsOpen = false; opened++ }
    Row(Modifier.fillMaxSize()) {
        if (groupsOpen) {
            BackHandler { closeGroups() }
            val first = remember { FocusRequester() }
            val showAll = !AppColors.palette.hideAllChannels
            // Where the highlight starts: the group on show, else the top of the list (Favourites or Live now aren't rows here).
            val startAll = showAll && (groupId == null || groups.none { it.id == groupId })
            val startId = if (startAll) null else groups.firstOrNull { it.id == groupId }?.id ?: groups.firstOrNull()?.id
            LazyColumn(
                Modifier.width(300.dp).fillMaxHeight().background(AppColors.Panel),
                contentPadding = PaddingValues(vertical = 24.dp, horizontal = 10.dp),
            ) {
                if (showAll) item {
                    GroupItem("All channels", if (groupId == null) channels.size else null, groupId == null,
                        if (startAll) Modifier.focusRequester(first) else Modifier) { vm.selectGroup(null); closeGroups() }
                }
                items(groups, key = { it.id }) { g ->
                    GroupItem(g.name, g.channelCount, g.id == groupId, if (!startAll && g.id == startId) Modifier.focusRequester(first) else Modifier) {
                        vm.selectGroup(g.id); closeGroups()
                    }
                }
            }
            // (The channel list traps the highlight, and that stops a move made in code too: let it out for this one.)
            LaunchedEffect(Unit) {
                repeat(3) {
                    awaitFrame()
                    if (runCatching { io.github.petebutty.viewarr.ui.common.EdgeBlocked.lettingOut { first.requestFocus() } }.isSuccess) return@LaunchedEffect
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            key(opened) {
                ChannelListOverlay(
                    vm = vm,
                    serverUrl = serverUrl,
                    current = current,
                    now = now,
                    onPick = onPick,
                    onClose = onClose,
                    onLeft = { groupsOpen = true },
                    // A programme from the list's programme panel: that channel, live.
                    onCatchup = { ch, _ -> onPick(ch) },
                    // (While the groups are open: no timer of its own, and it leaves the highlight with them.)
                    embedded = groupsOpen,
                )
            }
        }
    }
}
