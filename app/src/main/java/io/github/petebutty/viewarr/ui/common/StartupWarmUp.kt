package io.github.petebutty.viewarr.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.hilt.navigation.compose.hiltViewModel
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.media.MediaViewModel

/**
 * Under the splash, before the home screen is drawn (2026-12-03: drawing it waits until the logo's animation is done,
 * SplashTiming.END_MS, so the animation has the main thread to itself): its loading gets going straight away, so it's
 * no later for the wait. The same models the home screen then uses (same keys, same owner), so nothing loads twice.
 */
@Composable
fun StartupWarmUp() {
    if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) {
        // Previewarr: its rows (the guide's model is made in AppRoot already).
        val movies: MediaViewModel = hiltViewModel(key = "media-Movie")
        val shows: MediaViewModel = hiltViewModel(key = "media-Show")
        LaunchedEffect(Unit) { movies.load(MediaType.Movie); shows.load(MediaType.Show) }
    } else {
        // Viewarr: the guide (its channels are what the splash waits for) and what's playing.
        hiltViewModel<io.github.petebutty.viewarr.ui.guide.GuideViewModel>()
        hiltViewModel<io.github.petebutty.viewarr.playback.PlaybackViewModel>()
    }
}

/**
 * Previewarr's home screen is on screen: what waits for the start page can go ahead. (Only Viewarr's home said so, once
 * the guide's channels were in; Previewarr's splash always waited out its 7 s limit, about 10 s in all. 2026-12-03.)
 */
@Composable
fun ReadyOnceDrawn() {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        StartupGate.ready = true
    }
}

