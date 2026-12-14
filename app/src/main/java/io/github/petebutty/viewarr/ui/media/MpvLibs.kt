package io.github.petebutty.viewarr.ui.media

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import io.github.petebutty.viewarr.BuildConfig
import java.io.File

/**
 * Where mpv comes from. Viewarr and Previewarr Mobile carry it themselves. Previewarr gets it from the mpv plugin
 * (a package of mpv's libraries, ~40 MB Previewarr no longer carries; Settings → System → Plugins): without it,
 * everything plays in the built-in player, and nothing offers mpv (the player setting, Switch to mpv, the hand-over
 * of files the built-in player can't manage, live TV's last try).
 */
object MpvLibs {
    /** The mpv plugin's package. */
    const val PKG = "io.github.petebutty.viewarr.mpv"

    /** mpv is part of this app (not Previewarr). */
    val builtIn: Boolean get() = !BuildConfig.LAUNCHER || BuildConfig.MOBILE

    // mpv's libraries, each after the ones it needs (libplayer = mpv's link to Java, last).
    private val ORDER = listOf(
        "libavutil.so", "libswresample.so", "libavcodec.so", "libswscale.so", "libavformat.so", "libavfilter.so",
        "libavdevice.so", "libpostproc.so", "libmpv.so", "libplayer.so",
    )

    @Volatile private var app: Context? = null
    @Volatile private var loaded = false

    /** Whether mpv can be used here: built in, or the plugin installed (signed with this app's key). */
    fun available(context: Context): Boolean {
        if (builtIn) return true
        app = context.applicationContext
        return pluginDir(context) != null
    }

    /** The plugin's library folder, if it's installed, signed like this app and holds mpv. */
    private fun pluginDir(context: Context): File? = runCatching {
        val pm = context.packageManager
        // (Only code signed with this app's own key gets loaded into it.)
        if (pm.checkSignatures(context.packageName, PKG) != PackageManager.SIGNATURE_MATCH) return null
        val dir = File(pm.getApplicationInfo(PKG, 0).nativeLibraryDir ?: return null)
        dir.takeIf { d -> ORDER.all { File(d, it).isFile } }
    }.getOrNull()

    /**
     * Previewarr's MPVLib (src/launcherMpv) calls this before its first use: loads mpv from the plugin. Throws if it
     * isn't there (callers check [available] first, so it's only a plugin removed while the app was open).
     */
    @Synchronized
    fun loadPlugin() {
        if (loaded) return
        val context = app ?: error("mpv: available() wasn't asked first")
        val dir = pluginDir(context) ?: throw UnsatisfiedLinkError("The mpv plugin isn't installed")
        // The C++ library mpv needs: this app's own copy if it has one (the FFmpeg sound decoder brings it), so the
        // process never holds two; else the plugin's.
        runCatching { System.loadLibrary("c++_shared") }.onFailure { System.load(File(dir, "libc++_shared.so").path) }
        for (name in ORDER) System.load(File(dir, name).path)
        loaded = true
        Log.i("MpvLibs", "mpv loaded from the plugin (${dir.path})")
    }
}
