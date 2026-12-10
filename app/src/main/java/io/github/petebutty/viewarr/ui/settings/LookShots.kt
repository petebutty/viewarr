package io.github.petebutty.viewarr.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.launcher.Launcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * A shared look's screenshots (2026-12-10): the home screen, Films and Shows taken as the app is used (when nothing
 * personal shows), and at share time the TV guide (Previewarr) with privacy mode on. Only the app's own window is
 * copied: video never shows in a copy.
 */
object LookShots {
    /** Taking them: Settings, the menu and the looks pop-ups are out of the way. */
    var capturing by mutableStateOf(false)
        private set

    private fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

    /** The window as it is now, 960 wide, as a WebP. */
    private suspend fun shot(activity: Activity): ByteArray? {
        val view = activity.window.decorView
        if (view.width <= 0 || view.height <= 0) return null
        val full = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val ok = suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(activity.window, full, { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            }.onFailure { if (cont.isActive) cont.resume(false) }
        }
        if (!ok) { full.recycle(); return null }
        // Shrunk and packed off the main thread: done on it, the picture jittered while it happened.
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val small = Bitmap.createScaledBitmap(full, 960, (960f * view.height / view.width).toInt(), true)
            full.recycle()
            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            small.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, 72, out)
            small.recycle()
            out.toByteArray()
        }
    }

    // ---- taken only when a look is shared (2026-12-10, Peter: "better being done at the time we need them only";
    // replaced pictures kept in the background as the app was used) ----
    // Previewarr: the home screen, Films, Shows and the TV guide, each shown for a few seconds with privacy mode on
    // (made-up channel names, no Continue watching, Upcoming or personal rows, libraries as "Library"). Home between
    // pages: opening a page from another page didn't move. Settings comes back after.

    suspend fun take(context: Context): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        val activity = context.activity() ?: return out
        if (!Launcher.enabled) return out
        capturing = true
        try {
            Launcher.settingsOpen = false
            Launcher.goHome(); delay(2_500)
            shot(activity)?.let(out::add)
            for (page in listOf(Page.Movies, Page.Shows, Page.Tv)) {
                Launcher.open(page)
                delay(3_500); shot(activity)?.let(out::add)
                Launcher.goHome(); delay(600)
            }
            Launcher.settingsOpen = true
        } finally {
            capturing = false
        }
        return out
    }
}
