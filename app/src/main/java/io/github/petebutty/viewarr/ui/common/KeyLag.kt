package io.github.petebutty.viewarr.ui.common

import android.os.SystemClock
import android.view.KeyEvent

/**
 * A held arrow that kept going after it was let go (2026-12-04, a tester's Shield, both apps): while the app is busy
 * (each step of a big TV guide), Android holds the button's repeats back ("Waiting to send key … because there are
 * unprocessed events") and hands them over one by one after the release, so the list carries on for seconds.
 *
 * A repeat that has waited longer than [STALE_MS] is dropped, so the backlog clears in a moment and the list stops where
 * the finger stopped. Holding still moves on a slow box: one repeat in every [KEEP_MOVING_MS] gets through however late
 * it is. A fresh press and a release are never dropped, and only the moving buttons (arrows, page, channel) are
 * touched: holds of OK, Back and Menu are timed by their repeats.
 */
object KeyLag {
    private const val STALE_MS = 120L
    private const val KEEP_MOVING_MS = 250L

    private var code = 0
    private var letThroughAt = 0L
    private var dropped = 0

    /** True: ignore [e] (a repeat that waited too long). */
    fun stale(e: KeyEvent): Boolean {
        if (!moves(e.keyCode)) return false
        val now = SystemClock.uptimeMillis()
        when {
            e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 -> { code = e.keyCode; letThroughAt = now; dropped = 0 }
            e.action == KeyEvent.ACTION_DOWN -> {
                if (e.keyCode != code) { code = e.keyCode; letThroughAt = now; dropped = 0; return false }
                if (now - e.eventTime > STALE_MS && now - letThroughAt < KEEP_MOVING_MS) { dropped++; return true }
                letThroughAt = now
            }
            e.action == KeyEvent.ACTION_UP && e.keyCode == code && dropped > 0 -> {
                // (In a report's log: the app was behind, and by how much.)
                android.util.Log.i("Keys", "${KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")}: $dropped late repeats dropped (the app was busy)")
                dropped = 0
            }
        }
        return false
    }

    private fun moves(code: Int) = when (code) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> true
        else -> false
    }
}
