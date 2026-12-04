package io.github.petebutty.viewarr.ui.common

import android.view.KeyEvent

/**
 * Drops a press of a button that comes again within [GAP_MS] of that button being let go: a Bluetooth remote that
 * stutters sends one press as two or three (a Ugoos UR02, 2026-11-18: Right, released, then Right again 56 and 67 ms
 * later). A real double tap is slower than that. Its release is dropped with it.
 *
 * Only with Settings → Remote buttons → Other buttons → Ignore doubled presses on (off to start with). It was on for
 * everyone until 0.29.9.1 and dropped real quick presses on other remotes; back 2026-12-02 as a choice, for remotes
 * that jump two or keep scrolling.
 */
object KeyBounce {
    /** The setting: on (1) or off (0, to start with). */
    val on get() = io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.KEY_BOUNCE) == 1

    private const val GAP_MS = 90L
    /**
     * A press this soon after the same button was let go can't turn into a held press (2026-12-03: a tester's guide
     * still "did the infinite scrolling" with this on). Such a remote's stray second press can come later than
     * [GAP_MS], and it never sends that press's release, so the box takes the button as held and repeats it for ever.
     * The press itself counts, once (a real quick double press still works); its repeats are ignored until the button's
     * next release. Holding a button straight after tapping it is the only thing lost.
     */
    private const val NO_HOLD_MS = 500L
    private val lastUp = HashMap<Int, Long>()
    private val swallowing = HashSet<Int>()
    private val noRepeat = HashSet<Int>()

    /** True: ignore [e]. */
    @Synchronized fun drop(e: KeyEvent): Boolean {
        if (!on) return false
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_UNKNOWN) return false
        return when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount > 0) {
                    if (code in noRepeat && e.repeatCount == 1) android.util.Log.i("KeyBounce", "ignoring the repeats of ${KeyEvent.keyCodeToString(code)}: pressed straight after its release, and not let go")
                    code in swallowing || code in noRepeat
                } else {
                    val up = lastUp[code]
                    val gap = if (up != null) e.eventTime - up else Long.MAX_VALUE
                    val bounce = gap in 0 until GAP_MS
                    if (bounce) swallowing += code else swallowing -= code
                    if (!bounce && gap in GAP_MS until NO_HOLD_MS) noRepeat += code else noRepeat -= code
                    // (In a report's log: what the remote really sent, to set these by.)
                    if (bounce) android.util.Log.i("KeyBounce", "dropped a repeat of ${KeyEvent.keyCodeToString(code)} $gap ms after release")
                    else if (gap < NO_HOLD_MS) android.util.Log.i("KeyBounce", "${KeyEvent.keyCodeToString(code)} pressed again $gap ms after release: counted once, can't repeat")
                    bounce
                }
            }
            KeyEvent.ACTION_UP -> {
                // (A dropped press's release counts too: a stutter of three, each 60 ms after the last, is caught whole.)
                lastUp[code] = e.eventTime
                noRepeat.remove(code)
                swallowing.remove(code)
            }
            else -> false
        }
    }
}
