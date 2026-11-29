package io.github.petebutty.viewarr

import android.app.ActivityManager
import android.content.Context
import java.io.File

/**
 * Is this a weak box (2026-11-28)? Android's own "low-RAM device" flag was the only test, and most Fire TV Sticks and
 * cheap TVs don't set it (a 1 GB Stick Lite says it's a normal device), so they got the full app tuned on far stronger
 * boxes. Now a box counts as weak when:
 *  - Android says it's low-RAM, or
 *  - it has under about 1.75 GB of memory (1 GB and 1.5 GB Sticks, entry TVs), or
 *  - it has 2 GB or so with slow processors (top speed under 1.9 GHz: the 2 GB Sticks and TVs), where a 2 GB box
 *    with fast ones (2 GHz and over, like the Shield) isn't.
 * Worked out once at start. What it changes is up to each user of [weak]; playback keeps to Android's own flag
 * ([lowRamFlag]), as the box's player decides what it can play.
 */
object WeakBox {
    @Volatile var weak = false; private set
    @Volatile var lowRamFlag = false; private set
    /** Why, for reports: "" when it isn't weak. */
    @Volatile var reason = ""; private set

    fun init(context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        lowRamFlag = am.isLowRamDevice
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val totalMb = mem.totalMem / 1_048_576
        val fastestMhz = fastestCoreMhz()
        reason = when {
            lowRamFlag -> "Android says low-RAM"
            totalMb in 1 until 1_800 -> "$totalMb MB memory"
            totalMb in 1 until 2_300 && fastestMhz in 1 until 1_900 -> "$totalMb MB memory, $fastestMhz MHz top speed"
            else -> ""
        }
        weak = reason.isNotEmpty()
        android.util.Log.i("WeakBox", "memory $totalMb MB, top speed $fastestMhz MHz, low-RAM flag $lowRamFlag: ${if (weak) "weak ($reason)" else "not weak"}")
    }

    /** The fastest processor core's top speed in MHz (0: not known, so it doesn't count either way). */
    private fun fastestCoreMhz(): Int = runCatching {
        (File("/sys/devices/system/cpu").listFiles { f -> f.name.matches(Regex("cpu\\d+")) } ?: emptyArray())
            .mapNotNull { runCatching { File(it, "cpufreq/cpuinfo_max_freq").readText().trim().toLong() / 1000 }.getOrNull() }
            .maxOrNull()?.toInt() ?: 0
    }.getOrDefault(0)
}
