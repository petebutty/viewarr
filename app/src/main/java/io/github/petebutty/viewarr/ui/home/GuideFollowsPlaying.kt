package io.github.petebutty.viewarr.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The guide opens on the channel being watched: back from full screen, or in from the home screen while a channel
 * plays. (It kept the highlight wherever you'd last browsed: browse the guide, go home, back to full screen from Now
 * playing, Back to the guide, and it showed the channel browsed to, not the one on. 2026-11-28.) Moving about inside
 * the guide isn't touched.
 */
@Composable
internal fun GuideFollowsPlaying(hs: HomeState) {
    LaunchedEffect(hs) {
        snapshotFlow { hs.page == Page.Tv && !hs.fullscreen }
            .distinctUntilChanged()
            // (Not dropping the first: Previewarr builds this screen only as the guide opens, so the first answer is
            // already "guide up", and dropping it left the highlight where you'd browsed. Code review, 2026-11-29.)
            .collect { guideUp ->
                if (!guideUp) return@collect
                hs.playback.channel.value?.let { hs.vm.selectChannel(it.id) }
            }
    }
}
