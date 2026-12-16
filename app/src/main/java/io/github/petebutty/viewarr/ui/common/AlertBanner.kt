package io.github.petebutty.viewarr.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * A live score alert from the server (the Viewarr plugin: kick-off, goal, half-time, full time for what you follow),
 * shown for a few seconds at the top of the screen over whatever's on, without taking the remote. (Stage 6, 2026-11-17.)
 */
object AlertBanner {
    /** What's showing (null: nothing). A newer alert replaces it. */
    var text by mutableStateOf<String?>(null)
        private set
    private var seq by mutableStateOf(0)
    /** A picture in place of the bell (a drawable: the service the alert is from, e.g. Seerr's icon); null: the bell. */
    private var icon by mutableStateOf<Int?>(null)
    /** The mark before the words when there's no picture: the bell, or the alert's own (a ball for a score alert). */
    private var mark by mutableStateOf(BELL)
    const val BELL = "🔔"
    const val BALL = "⚽"
    fun show(t: String, icon: Int? = null, mark: String = BELL) { text = t; this.icon = icon; this.mark = mark; seq++ }

    @Composable
    fun Host() {
        val current = text
        LaunchedEffect(seq) {
            if (text != null) { kotlinx.coroutines.delay(7_000); text = null }
        }
        // (On a phone: at the phone's own size, not the TV canvas's, and two lines if it needs them. 2026-12-15)
        val phone = io.github.petebutty.viewarr.BuildConfig.MOBILE
        io.github.petebutty.viewarr.ui.mobile.Mobile.Phone { Box(Modifier.fillMaxSize().padding(horizontal = if (phone) 12.dp else 0.dp), contentAlignment = Alignment.TopCenter) {
            AnimatedVisibility(
                visible = current != null,
                enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
            ) {
                val pic = icon
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(top = 18.dp).widthIn(max = 720.dp)
                        .background(AppColors.Accent.copy(alpha = 0.92f), RoundedCornerShape(22.dp))
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                ) {
                    if (pic != null) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(pic), null, Modifier.size(22.dp))
                    Text(
                        (if (pic == null) "$mark  " else "") + (current ?: ""), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                        maxLines = if (phone) 2 else 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } }
    }
}
