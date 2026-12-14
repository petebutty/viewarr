package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame

/**
 * The weather forecast (2026-12-10): OK on the temperature by the home screen's clock. Now (feels like, wind), the next
 * 24 hours (Left / Right along them) and the next 7 days. From Open-Meteo with the weather itself (HomeLook): free, no
 * key, only the town's position is sent.
 */
@Composable
internal fun WeatherForecast() {
    if (!HomeLook.forecastOpen) return
    val f = HomeLook.forecast
    val now = HomeLook.now
    val close = { HomeLook.forecastOpen = false }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    PopupPanel(onClose = close, width = 720.dp) {
        val town = HomeLook.place?.first?.substringBefore(',') ?: "Weather"
        PopupTitle(town, if (now != null && f != null) "${now.temp}°  ${HomeLook.word(now.code)}  ·  feels like ${f.feels}°  ·  wind ${f.windMph} mph" else null)
        if (f == null) {
            Text("The forecast hasn't arrived yet: try again in a moment.", fontSize = 14.sp, color = AppColors.TextSecondary,
                modifier = Modifier.padding(bottom = 8.dp))
            FocusCard(onClick = close, modifier = Modifier.focusRequester(first).height(36.dp).width(120.dp), shape = RoundedCornerShape(50)) {
                Text("Close", fontSize = 14.sp, color = AppColors.TextPrimary, modifier = Modifier.align(Alignment.Center))
            }
            return@PopupPanel
        }
        // The next 24 hours.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(f.hours) { i, h ->
                FocusCard(onClick = {}, modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).size(64.dp, 96.dp),
                    shape = RoundedCornerShape(10.dp), containerColor = Color.White.copy(alpha = 0.06f)) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (i == 0) "Now" else hourText(h.time), fontSize = 12.sp, color = AppColors.TextSecondary)
                        Text(HomeLook.glyph(h.code, h.day), fontSize = 20.sp)
                        Text("${h.temp}°", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                        Text(if (h.rain >= 10) "${h.rain}%" else " ", fontSize = 11.sp, color = Color(0xFF8EC5FF))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        // The next 7 days.
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            f.days.forEachIndexed { i, d ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (i) { 0 -> "Today"; 1 -> "Tomorrow"; else -> d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) },
                        fontSize = 15.sp, color = AppColors.TextPrimary, modifier = Modifier.width(130.dp))
                    Text(HomeLook.glyph(d.code), fontSize = 18.sp, modifier = Modifier.width(40.dp))
                    Text(HomeLook.word(d.code), fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.width(150.dp))
                    Text(if (d.rain >= 10) "💧 ${d.rain}%" else "", fontSize = 13.sp, color = Color(0xFF8EC5FF), modifier = Modifier.width(80.dp))
                    Text("${d.high}°", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, modifier = Modifier.width(48.dp))
                    Text("${d.low}°", fontSize = 15.sp, color = AppColors.TextSecondary, modifier = Modifier.width(48.dp))
                    if (i == 0) Text("☀ ${hourText(d.sunrise)}  ☾ ${hourText(d.sunset)}", fontSize = 12.sp, color = AppColors.TextSecondary)
                }
            }
        }
    }
}

/** An hour of the forecast ("19:00" from Open-Meteo) in the viewer's time format: 19:00 or 7:00 pm (Dates). */
// (2026-12-13, reported on Discord: the forecast always showed 24-hour times.)
private fun hourText(raw: String): String =
    runCatching { io.github.petebutty.viewarr.ui.theme.Dates.time(java.time.LocalTime.parse(raw.take(5))) }.getOrDefault(raw.take(5))
