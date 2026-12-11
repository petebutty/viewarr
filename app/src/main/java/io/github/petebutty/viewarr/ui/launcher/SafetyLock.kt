package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * The safety lock (2026-12-11): a 4-digit PIN that Settings, the Customise panels and changing the home screen (moving
 * or hiding tiles and rows, folders, adding apps) ask for, so children can't change things by accident. Watching
 * anything is never locked. Right once, it stays open for 10 minutes. Set in Settings → Home screen → Safety lock.
 * The PIN is kept as a hash on the box only.
 */
object SafetyLock {
    private const val OPEN_MS = 10 * 60_000L
    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private fun hash(pin: String) = java.security.MessageDigest.getInstance("SHA-256").digest(("viewarr-lock:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    private var stored by mutableStateOf<String?>(null)
    private var openUntil by mutableLongStateOf(0L)
    /** An action waiting for the PIN (guard), and what Cancel does. */
    private var pending by mutableStateOf<(() -> Unit)?>(null)

    fun read(c: Context) { stored = prefs(c).getString("lock_pin", null) }
    val isSet get() = stored != null
    /** The PIN is needed now (set, and not given in the last 10 minutes). */
    val needed get() = stored != null && System.currentTimeMillis() > openUntil

    fun set(c: Context, pin: String?) {
        prefs(c).edit().apply { if (pin == null) remove("lock_pin") else putString("lock_pin", hash(pin)) }.apply()
        read(c); openUntil = if (pin == null) 0 else System.currentTimeMillis() + OPEN_MS
    }

    fun check(pin: String): Boolean = (stored != null && hash(pin) == stored).also { if (it) openUntil = System.currentTimeMillis() + OPEN_MS }

    /** [action] now, or once the PIN's been given. */
    fun guard(action: () -> Unit) { if (needed) pending = action else action() }

    /** The PIN asked for an action waiting on it ([guard]). Drawn over the home screen. */
    @Composable
    fun Prompt() {
        val p = pending ?: return
        PinDialog("Safety lock", "Enter the PIN to change this.", onCancel = { pending = null }) { pin ->
            if (check(pin)) { pending = null; p(); true } else false
        }
    }

    /** [content] once the PIN's been given; [onCancel] if it isn't (e.g. Settings closes again). */
    @Composable
    fun Gated(onCancel: () -> Unit, content: @Composable () -> Unit) {
        if (!needed) { content(); return }
        PinDialog("Safety lock", "Enter the PIN to open this.", onCancel = onCancel) { pin -> check(pin) }
    }
}

/**
 * Four digits, set with the remote: Up / Down change the digit, Left / Right move between them, the number keys type
 * straight in; OK checks it ([onPin] true: right). Also used to set a new PIN.
 */
@Composable
fun PinDialog(title: String, about: String, onCancel: () -> Unit, onPin: (String) -> Boolean) {
    io.github.petebutty.viewarr.ui.common.ViewarrPopup(onClose = onCancel) {
        val digits = remember { IntArray(4) }
        var at by remember { mutableIntStateOf(0) }
        var tick by remember { mutableIntStateOf(0) }
        var wrong by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        fun submit() {
            val pin = digits.joinToString("")
            if (!onPin(pin)) { wrong = true; digits.fill(0); at = 0; tick++ }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(420.dp).background(AppColors.Panel, RoundedCornerShape(16.dp)).padding(28.dp)
                .focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key != Key.Back
                    val n = e.nativeKeyEvent.keyCode - android.view.KeyEvent.KEYCODE_0
                    when {
                        n in 0..9 -> { digits[at] = n; wrong = false; if (at < 3) at++ else submit(); tick++ }
                        e.key == Key.DirectionUp -> { digits[at] = (digits[at] + 1) % 10; wrong = false; tick++ }
                        e.key == Key.DirectionDown -> { digits[at] = (digits[at] + 9) % 10; wrong = false; tick++ }
                        e.key == Key.DirectionLeft -> { if (at > 0) at-- }
                        e.key == Key.DirectionRight -> { if (at < 3) at++ }
                        e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter -> if (e.nativeKeyEvent.repeatCount == 0) submit()
                        e.key == Key.Back -> { onCancel() }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(about, fontSize = 14.sp, color = AppColors.TextSecondary)
                @Suppress("UNUSED_VARIABLE") val t = tick
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (i in 0 until 4) Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .border(2.dp, if (i == at) AppColors.Accent else Color.White.copy(alpha = 0.15f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Text(if (i == at) digits[i].toString() else if (i < at) "•" else "–", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                    }
                }
                Text(if (wrong) "That's not the PIN." else "Up / Down: digit   ·   Left / Right: move   ·   OK: done   ·   Back: cancel",
                    fontSize = 12.sp, color = if (wrong) AppColors.Accent else AppColors.TextSecondary)
            }
        }
    }
}
