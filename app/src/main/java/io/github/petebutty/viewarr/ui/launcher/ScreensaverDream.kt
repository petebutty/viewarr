package io.github.petebutty.viewarr.ui.launcher

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.imageLoader
import coil.request.ImageRequest

/**
 * Previewarr as the box's own screensaver (Android's Screensaver setting; Screensaver.kt): the pictures the home
 * screen's wallpaper last had, one every 20 seconds, with the clock and the last weather. Plain views (a screensaver
 * runs without Previewarr's screens).
 */
class ScreensaverDream : DreamService() {
    private val handler = Handler(Looper.getMainLooper())
    private var pictures: List<String> = emptyList()
    private var at = 0
    private lateinit var image: ImageView
    private lateinit var clock: TextView

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        pictures = Screensaver.saved(this).shuffled()
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(image, FrameLayout.LayoutParams(-1, -1))
        root.addView(android.view.View(this).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(180, 0, 0, 0)))
        }, FrameLayout.LayoutParams(-1, -1))
        val corner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        clock = TextView(this).apply { textSize = 54f; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL) }
        corner.addView(clock)
        Screensaver.savedWeather(this)?.let { w -> corner.addView(TextView(this).apply { text = w; textSize = 18f; setTextColor(Color.argb(220, 255, 255, 255)) }) }
        val d = resources.displayMetrics.density
        root.addView(corner, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, (48 * d).toInt(), (36 * d).toInt()) })
        setContentView(root)
    }

    private val next = object : Runnable {
        override fun run() {
            clock.text = io.github.petebutty.viewarr.ui.theme.Dates.time(System.currentTimeMillis())
            if (pictures.isNotEmpty()) {
                val url = pictures[at % pictures.size]; at++
                imageLoader.enqueue(ImageRequest.Builder(this@ScreensaverDream).data(url).crossfade(1_500).target(image).build())
            }
            handler.postDelayed(this, 20_000)
        }
    }
    private val tick = object : Runnable {
        override fun run() { clock.text = io.github.petebutty.viewarr.ui.theme.Dates.time(System.currentTimeMillis()); handler.postDelayed(this, 10_000) }
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); handler.post(next); handler.postDelayed(tick, 10_000) }
    override fun onDreamingStopped() { handler.removeCallbacksAndMessages(null); super.onDreamingStopped() }
}
