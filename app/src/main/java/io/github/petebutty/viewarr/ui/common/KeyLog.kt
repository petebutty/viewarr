package io.github.petebutty.viewarr.ui.common

import android.os.SystemClock
import android.view.KeyEvent

/**
 * The remote's presses, written to the log as they reach the app, so a report shows what the remote really sent
 * (2026-12-03: a guide that "keeps scrolling" after the button is let go, on one box and not on another the same, and
 * nothing in the report to tell a remote that never sent its release from an app that was behind).
 *
 * One line for each press, written when the button is let go: how long it was down, how many repeats the box sent, and
 * how late the press and its repeats reached the app. A press that comes late says so at once. A held button says it's
 * still held every [STILL_EVERY] repeats, and a button pressed with the last one never let go says that too.
 *
 * Only the remote's own buttons (arrows, OK, Back, Menu, the channel, page and media buttons) in full; any other
 * button, one line a press ([other]). Never letters or numbers, so nothing typed on a keyboard is written down.
 */
object KeyLog {
    private const val TAG = "Keys"
    private const val STILL_EVERY = 20
    /** A press that took longer than this to reach the app is worth a line of its own. */
    private const val LATE_MS = 150L

    private var open = false
    private var code = 0
    private var downAt = 0L
    private var repeats = 0
    private var worstLate = 0L

    fun note(e: KeyEvent) {
        if (!watched(e.keyCode)) { other(e); return }
        val late = (SystemClock.uptimeMillis() - e.eventTime).coerceAtLeast(0L)
        val name = name(e.keyCode)
        when (e.action) {
            KeyEvent.ACTION_DOWN -> if (e.repeatCount == 0) {
                if (open) log("${name(code)}: no release came (${repeats} repeats over ${e.eventTime - downAt} ms) before $name was pressed")
                open = true; code = e.keyCode; downAt = e.eventTime; repeats = 0; worstLate = late
                if (late > LATE_MS) log("$name pressed, reached the app $late ms late${from(e)}")
            } else {
                if (!open || code != e.keyCode) {
                    log("$name: a repeat with no press before it${from(e)}")
                    open = true; code = e.keyCode; downAt = e.downTime; repeats = 0; worstLate = 0L
                }
                repeats++
                if (late > worstLate) worstLate = late
                if (repeats % STILL_EVERY == 0) log("$name still held: $repeats repeats in ${e.eventTime - downAt} ms, up to $worstLate ms late")
            }
            KeyEvent.ACTION_UP -> {
                if (open && code == e.keyCode) {
                    log("$name: down ${e.eventTime - downAt} ms, $repeats repeats, up to ${maxOf(worstLate, late)} ms late${from(e)}")
                    open = false
                } else log("$name released with no press before it${from(e)}")
            }
        }
    }

    private fun log(line: String) { android.util.Log.i(TAG, line) }

    /**
     * Any other button that reaches the app (a remote's star, colour, app or "free" buttons): its name and number, once a
     * press, so a report shows what a button the app doesn't know sends, or that it never arrives at all (the box keeps
     * it). Still never letters, numbers or anything else that types. (2026-12-18: an Onn remote's star button.)
     */
    private fun other(e: KeyEvent) {
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount != 0) return
        if (e.isPrintingKey || e.unicodeChar != 0 || KeyEvent.isModifierKey(e.keyCode)) return
        if (e.keyCode in TYPING) return
        log("other button: ${name(e.keyCode)} (key ${e.keyCode}, scan ${e.scanCode})${from(e)}")
    }
    private val TYPING = setOf(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_INSERT, KeyEvent.KEYCODE_CAPS_LOCK)

    /** Which remote (its name as the box knows it), and whether the press was put in by a program rather than a remote. */
    private fun from(e: KeyEvent): String {
        val device = runCatching { e.device?.name }.getOrNull()?.takeIf { it.isNotBlank() }
        val sent = if (e.flags and KeyEvent.FLAG_FROM_SYSTEM == 0) ", sent by a program" else ""
        return (if (device != null) " ($device)" else "") + sent
    }

    private fun name(code: Int) = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").removePrefix("DPAD_")

    private fun watched(code: Int) = when (code) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_UP,
        KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_VOICE_ASSIST -> true
        else -> false
    }
}
