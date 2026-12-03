package io.github.petebutty.viewarr.ui.guide

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.repository.SyncState
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * What the guide is still waiting for, in words, with a light sweeping along a bar so it's plainly working (2026-12-03:
 * the splash no longer waits for the guide; the guide says what it's loading). [what]: "Loading channels…",
 * "Loading TV guide… 1,234 programmes", and so on.
 */
@Composable
fun GuideLoadingNote(what: String, modifier: Modifier = Modifier) {
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { val start = withFrameMillis { it }; while (true) withFrameMillis { ms = it - start } }
    Column(
        modifier.background(AppColors.Scrim, RoundedCornerShape(12.dp)).padding(horizontal = 28.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(what, color = AppColors.TextPrimary, fontSize = 16.sp)
        Canvas(Modifier.size(200.dp, 4.dp)) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.15f), cornerRadius = r)
            val ph = (ms % 1200L) / 1200f
            val seg = size.width / 3f
            val x0 = (-seg + (size.width + seg) * ph).coerceAtLeast(0f)
            val x1 = (-seg + (size.width + seg) * ph + seg).coerceAtMost(size.width)
            if (x1 > x0) drawRoundRect(AppColors.Accent, topLeft = Offset(x0, 0f), size = Size(x1 - x0, size.height), cornerRadius = r)
        }
    }
}

/**
 * The guide has no channels to show: still loading them (the first moments after opening, or an update running), or
 * there really are none. "No channels yet" only once it has had a fair chance (it showed while they were still loading).
 */
@Composable
fun noChannelsText(sync: SyncState): String? {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(10_000); waited = true }
    return when (sync) {
        is SyncState.Running -> null
        is SyncState.Failed -> sync.message
        SyncState.Idle -> if (waited) "No channels yet. Add a live TV source in Settings → Accounts & sources." else null
    }
}

/** True for the first [ms] after the guide appears: a moment for what's saved on the box to come in. */
@Composable
fun stillStarting(ms: Long = 15_000): Boolean {
    var starting by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(ms); starting = false }
    return starting
}
