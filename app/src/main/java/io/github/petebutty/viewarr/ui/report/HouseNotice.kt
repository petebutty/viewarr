package io.github.petebutty.viewarr.ui.report

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.HeldOk
import io.github.petebutty.viewarr.ui.common.glass
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * A quiet card in the top corner from the Viewarr plugin's house data (data/report/HouseSync): a channel changed from
 * someone's report (admins: OK undoes it), or a wrong-guide report that needs someone to pick the right guide (OK
 * opens the picker). Takes no focus: the home screen's root key handler asks [onKey] first, as it does for a reminder.
 * Governed by Settings → Notifications → Reports from the house (off by default). (2026-11-19.)
 */
object HouseNotice {
    class Notice(val text: String, val hint: String, val action: (() -> Unit)?, val label: String = "⚑  From a report")

    var current by mutableStateOf<Notice?>(null)
        private set
    private var seq by mutableIntStateOf(0)

    fun show(n: Notice) { current = n; seq++ }
    fun dismiss() { current = null }

    /** OK runs the notice's action, Back dismisses it (on the release, so a held OK from before doesn't count). */
    fun onKey(e: KeyEvent): Boolean {
        val n = current ?: return false
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        if (!ok && e.key != Key.Back) return false
        if (e.type == KeyEventType.KeyUp && !HeldOk.isHeldRelease(e)) {
            current = null
            if (ok) n.action?.invoke()
        }
        return true
    }

    @Composable
    fun Host() {
        val n = current ?: return
        LaunchedEffect(seq) { kotlinx.coroutines.delay(20_000); if (current === n) current = null }
        // On a phone: at the phone's own size (the TV's canvas made it too small to read), the screen's width, and
        // touched rather than answered with a remote: tap it to act, Dismiss to close. (2026-12-15)
        if (io.github.petebutty.viewarr.BuildConfig.MOBILE) io.github.petebutty.viewarr.ui.mobile.Mobile.Phone {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth().glass(14.dp)
                        .clickable { current = null; n.action?.invoke() }.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(n.label, fontSize = 13.sp, color = AppColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(n.text, fontSize = 16.sp, color = AppColors.TextPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (n.action == null) "" else n.hint.substringBefore("  ·  Back").replace("OK: ", "Tap to "), fontSize = 13.sp, color = AppColors.TextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("Dismiss", fontSize = 14.sp, color = AppColors.Accent, modifier = Modifier.clickable { current = null }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp))
                    }
                }
            }
        } else Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.align(Alignment.TopEnd).padding(28.dp).width(400.dp).glass(12.dp).padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Text(n.label, fontSize = 13.sp, color = AppColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.text, fontSize = 16.sp, color = AppColors.TextPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(n.hint, fontSize = 12.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
