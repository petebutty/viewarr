package io.github.petebutty.viewarr.data

import android.content.Context
import android.os.StatFs
import java.io.File

/**
 * How much the app keeps on the box, from the box's own storage (2026-12-03: "cache data should respect Android
 * stick/box limitations"). A Shield has 5 GB for apps and a cheap stick less, often mostly full; the picture cache,
 * the home-screen row pictures and old downloads were sized as if every box had room to spare (on the AM9: 294 MB of
 * pictures, 114 MB of row pictures, a week-old update download).
 *
 * Plenty of room: pictures 200 MB, row pictures 60 MB. Small (under 16 GB in all, or under 2 GB free): 60 / 25 MB.
 * Nearly full (under 700 MB free): 20 / 10 MB. Pictures never more than 2% of what's free.
 */
object StorageBudget {
    private const val MB = 1024L * 1024L
    private const val GB = 1024L * MB

    private fun stat(context: Context) = runCatching { StatFs(context.filesDir.path) }.getOrNull()
    fun freeBytes(context: Context) = stat(context)?.availableBytes ?: Long.MAX_VALUE
    private fun totalBytes(context: Context) = stat(context)?.totalBytes ?: Long.MAX_VALUE

    private fun tight(context: Context) = freeBytes(context) < 700 * MB
    private fun small(context: Context) = totalBytes(context) < 16 * GB || freeBytes(context) < 2 * GB

    /** The picture cache's most (posters, backdrops, logos). */
    fun picturesMax(context: Context): Long {
        val tier = when { tight(context) -> 20 * MB; small(context) -> 60 * MB; else -> 200 * MB }
        return minOf(tier, (freeBytes(context) * 0.02).toLong()).coerceAtLeast(10 * MB)
    }

    /** The Android TV home-screen rows' card pictures' most (HomeRowArt). */
    fun rowPicturesMax(context: Context): Long = when { tight(context) -> 10 * MB; small(context) -> 25 * MB; else -> 60 * MB }

    /**
     * A rolling store: once the files in [dir] (those [which] picks) pass [max] bytes, the oldest go, a batch at a time
     * (down to [batch] under the limit, 5 MB), so it isn't trimming a file or two on every run. A file that's used
     * again is made the newest by whoever uses it; one that went and is wanted again is simply made again.
     */
    fun trimOldest(dir: File, max: Long, batch: Long = 5 * MB, which: (File) -> Boolean = { true }) {
        val files = dir.listFiles()?.filter { it.isFile && which(it) } ?: return
        var total = files.sumOf { it.length() }
        if (total <= max) return
        val target = (max - batch).coerceAtLeast(max / 2)
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= target) break
            val n = f.length()
            if (f.delete()) total -= n
        }
    }

    /** At start, off the main thread: update downloads more than a day old (installed or abandoned) are deleted. */
    fun tidy(context: Context) {
        runCatching {
            val cut = System.currentTimeMillis() - 86_400_000L
            File(context.cacheDir, "updates").listFiles()?.filter { it.lastModified() < cut }?.forEach { it.delete() }
        }
    }
}
