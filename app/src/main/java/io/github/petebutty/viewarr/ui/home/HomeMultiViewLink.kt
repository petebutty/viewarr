package io.github.petebutty.viewarr.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.data.media.DeepLink
import io.github.petebutty.viewarr.data.profiles.Access
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.player.MULTI_VIEW_MAX
import io.github.petebutty.viewarr.ui.player.MultiViewLink
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * viewarr://multiview?uuid=…,… (or number=…): multi-view with those channels, the first full screen with the sound;
 * viewarr://multiview?add=…: one more window on the multi-view showing (opened with the channel playing if it isn't).
 * As a channel link: waits for the guide's channels on a cold start, and fetches the channel list again once for a
 * channel it doesn't know yet.
 */
@Composable
internal fun HomeMultiViewLink(hs: HomeState) {
    val request by DeepLink.pendingMultiView.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val req = request ?: return@LaunchedEffect
        DeepLink.pendingMultiView.value = null
        // (Run apart from this effect: clearing the request above restarts it.)
        hs.fromStartScope.launch { open(hs, req) }
    }
}

private suspend fun open(hs: HomeState, req: DeepLink.MultiViewRequest) {
    if (!Access.liveTv) return
    // (The multi-view button's own limit: not on boxes kept light.)
    if (!AppColors.palette.heavyExtras) { hs.toast("Multi-view isn't available on this box"); return }
    val vm = hs.vm; val dvr = hs.dvr; val playback = hs.playback
    var all = withTimeoutOrNull(60_000) { dvr.channels.first { it.isNotEmpty() } }?.values.orEmpty()
    val asked = req.uuids.size + req.numbers.size
    fun find(): List<ChannelListItem> = (req.uuids.mapNotNull { u -> all.firstOrNull { it.uuid.equals(u, ignoreCase = true) } } +
        req.numbers.mapNotNull { n -> all.firstOrNull { it.number == n } }).distinctBy { it.id }
    var found = find()
    // Some not known yet (added on Dispatcharr since the last fetch): the channel list again, then look once more.
    if (found.size < asked) {
        vm.refreshChannels()
        delay(300)
        all = withTimeoutOrNull(5_000) { dvr.channels.first { m -> m.values.size != all.size } }?.values ?: dvr.channels.first().values
        found = find()
    }
    // (The user's Dispatcharr stream limit: windows above it would end another's stream on the server.)
    // (On a cold start the sign-in reaches the home screen a moment after the guide's channels: waited for.)
    val session = withTimeoutOrNull(30_000) { while (hs.session == null) delay(100); hs.session }
    val cap = io.github.petebutty.viewarr.ui.player.streamCap(playback.streamLimit(session))
    val capText = if (cap < MULTI_VIEW_MAX) "Stream limit reached ($cap)" else "Multi-view shows up to $MULTI_VIEW_MAX channels"
    if (cap < 2) { hs.toast(capText); return }
    android.util.Log.i("MultiView", "link: asked $asked, found ${found.size}, cap $cap, add ${req.add}")
    if (found.isEmpty()) { hs.toast(if (asked == 1) "That channel isn't in Viewarr's guide" else "Those channels aren't in Viewarr's guide"); return }

    val showing = hs.multiView && hs.fullscreen && playback.channel.value != null
    // Adding to the multi-view showing: as many as fit, the rest said.
    if (req.add && showing) {
        val room = cap - MultiViewLink.windows
        if (room <= 0) { hs.toast(capText); return }
        MultiViewLink.pending.value = found.take(room)
        if (found.size > room) hs.toast(capText)
        return
    }
    // A fresh multi-view (one showing is closed first, so its windows go): the main channel is the one playing for
    // add=, else the first asked for.
    val main = if (req.add) playback.channel.value ?: found.first() else found.first()
    val rest = (found.filter { it.id != main.id }).take(cap - 1)
    if (found.size < asked) hs.toast(if (asked - found.size == 1) "One channel isn't in Viewarr's guide" else "${asked - found.size} channels aren't in Viewarr's guide")
    else if (found.filter { it.id != main.id }.size > cap - 1) hs.toast(capText)
    if (hs.multiView) { hs.multiView = false; delay(300) }
    hs.quickSearch = false; hs.menuOpen = false; hs.sportsOpen = false; hs.channelListOpen = false; hs.osdVisible = false
    VodHost.close()
    if (playback.catchup.value != null && playback.channel.value?.id == main.id) playback.goLive()
    hs.watchChannel(main, keepIfPlaying = true)
    // (watchChannel finishes once the guide has moved to the channel: multi-view opens after that.)
    // (And for the main player itself: on a cold start it, and the sign-in the windows' players need, come a moment
    // after the channel; opened before, no window could start.)
    withTimeoutOrNull(15_000) { while (!(hs.fullscreen && playback.channel.value?.id == main.id && playback.player != null)) delay(50) }
        ?: run { android.util.Log.w("MultiView", "link: channel ${main.id} didn't come up full screen"); return }
    MultiViewLink.pending.value = rest
    hs.multiView = true
    android.util.Log.i("MultiView", "link: opening with ${rest.size} more")
}
