package io.github.petebutty.viewarr.data.plugins

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.petebutty.viewarr.BuildConfig
import io.github.petebutty.viewarr.data.update.APP_NAME
import io.github.petebutty.viewarr.data.update.InstallReceiver
import io.github.petebutty.viewarr.data.update.compareVersions
import io.github.petebutty.viewarr.data.update.isNewer
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "Plugins"

/**
 * A plugin: an extra that isn't part of the app itself, for those who want it. It's a small package installed on the
 * TV (no icon of its own) that the app talks to; what it adds is drawn and played by the app like everything else.
 * Got, kept up to date and removed from Settings → Plugins.
 */
class BoxPlugin(
    /** Its package on the TV. */
    val id: String,
    val name: String,
    val about: String,
    /** Where its releases are, on GitHub ("owner/name"): each release carries the plugin's .apk. */
    val repo: String,
    /** After it was installed, updated or removed: the app looks again for what it adds. */
    val changed: (Context) -> Unit = {},
)

/** The plugins there are. (Each needs its own screens in the app, so the list is the app's, not fetched.) */
object BoxPlugins {
    val ViewarrTube = BoxPlugin(
        id = YouTubeEngine.PKG,
        name = "Viewarr Tube",
        about = "YouTube inside $APP_NAME: a YouTube tile on the home screen, your subscriptions, history and playlists once you sign in, " +
            "and YouTube results in search, all played in $APP_NAME's own player.",
        repo = "petebutty/viewarr-tube",
        changed = { YouTubeEngine.look(it) },
    )
    val Mpv = BoxPlugin(
        id = io.github.petebutty.viewarr.ui.media.MpvLibs.PKG,
        name = "Viewarr mpv",
        about = "A second player, for files and streams the built-in player can't manage (unusual picture or sound formats, " +
            "styled subtitles). With it, $APP_NAME hands those over by itself, and you can choose mpv in Settings → Playback.",
        repo = "petebutty/viewarr-mpv",
    )
    val Radio = BoxPlugin(
        id = SlotPlugins.Radio.pkg,
        name = "Viewarr Radio",
        about = "Internet radio: a Radio tile on the home screen with stations from around the world, by country and genre, a search, " +
            "and your favourites. Stations play like music, and carry on while you browse.",
        repo = "petebutty/viewarr-radio",
        changed = { SlotPlugins.forget(SlotPlugins.Radio); io.github.petebutty.viewarr.ui.plugins.PluginPage.look(it) },
    )
    val all = listOf(ViewarrTube, Mpv, Radio)
}

/** A plugin's release on GitHub. */
class PluginRelease(
    val version: String,
    val apkUrl: String,
    val apkSize: Long,
    /** The APK's SHA-256 (hex) when GitHub gives one. */
    val sha256: String?,
)

sealed interface PluginPhase {
    data object Idle : PluginPhase
    data object Checking : PluginPhase
    data class Downloading(val progress: Float) : PluginPhase
    /** Downloaded, but Android's "install unknown apps" switch is off for this app. */
    data object NeedsPermission : PluginPhase
    data object Installing : PluginPhase
    data object Removing : PluginPhase
    data class Failed(val message: String) : PluginPhase
}

data class PluginState(
    /** The version on this TV; null when it isn't installed. */
    val installed: String? = null,
    /** The newest release found; null before a check, or when there's none. */
    val newest: PluginRelease? = null,
    val phase: PluginPhase = PluginPhase.Idle,
    /** A check has answered (so "no release" is known, not just not looked for yet). */
    val looked: Boolean = false,
) {
    val hasUpdate: Boolean get() = installed != null && newest != null && isNewer(newest.version, installed)
    val busy: Boolean get() = phase is PluginPhase.Checking || phase is PluginPhase.Downloading || phase is PluginPhase.Installing || phase is PluginPhase.Removing
}

/**
 * Gets, updates and removes plugins. A plugin's download is checked before Android's installer sees it: it must be
 * that plugin's package, signed with the same certificate as this app (a plugin only answers an app signed like
 * itself), newer than the copy on the TV, and match the release's checksum when GitHub gives one.
 */
@Singleton
class PluginManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    val all: List<BoxPlugin> = BoxPlugins.all

    private val _states = MutableStateFlow(all.associate { it.id to PluginState(installed = installedVersion(it)) })
    val states = _states.asStateFlow()

    private fun state(p: BoxPlugin) = _states.value[p.id] ?: PluginState()
    private fun set(p: BoxPlugin, change: (PluginState) -> PluginState) = _states.update { m -> m + (p.id to change(m[p.id] ?: PluginState())) }

    private fun installedVersion(p: BoxPlugin): String? =
        runCatching { context.packageManager.getPackageInfo(p.id, 0).versionName }.getOrNull()

    /** What's on the TV now (the page opening, or coming back from one of Android's screens). */
    fun refresh() {
        all.forEach { p ->
            // (A removal that was left unanswered, Home pressed on Android's question, would stay "Removing…" for good.)
            set(p) { it.copy(installed = installedVersion(p), phase = if (it.phase is PluginPhase.Removing) PluginPhase.Idle else it.phase) }
        }
    }

    /**
     * Back on the page with an install still "Installing…": an install left unanswered (Home pressed on Android's
     * question) sends nothing back and would stay so for good. Given a while to finish first, since one that was
     * answered carries on after Android's screen has gone (then onResult says how it went).
     */
    suspend fun unstick() {
        val waiting = all.filter { state(it).phase is PluginPhase.Installing }
        if (waiting.isEmpty()) return
        kotlinx.coroutines.delay(15_000)
        waiting.forEach { p -> set(p) { if (it.phase is PluginPhase.Installing) it.copy(installed = installedVersion(p), phase = PluginPhase.Idle) else it } }
    }

    /** Looks for the plugin's newest release. */
    suspend fun check(p: BoxPlugin) {
        if (state(p).busy) return
        set(p) { it.copy(phase = PluginPhase.Checking) }
        val found = runCatching { newest(p) }.onFailure { Log.w(TAG, "${p.name}: check failed: ${it.message}") }
        set(p) { it.copy(installed = installedVersion(p), newest = found.getOrNull(), looked = found.isSuccess, phase = PluginPhase.Idle) }
    }

    /** The page coming on screen: a look for each plugin that isn't in the middle of something (or showing what went wrong). */
    suspend fun checkAll() = all.forEach { if (state(it).phase is PluginPhase.Idle) check(it) }

    private var lastAuto = 0L

    /**
     * A look that runs by itself, for the plugins on this TV: when what one adds comes on screen (the YouTube page), at
     * most every six hours. A plugin's update is usually a fix for something its service changed, so it's offered there.
     */
    suspend fun autoCheck() {
        val now = System.currentTimeMillis()
        if (now - lastAuto < 6 * 3_600_000L) return
        lastAuto = now
        all.forEach { p -> if (installedVersion(p) != null && state(p).phase is PluginPhase.Idle) check(p) }
    }

    private suspend fun newest(p: BoxPlugin): PluginRelease? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://api.github.com/repos/${p.repo}/releases?per_page=10")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Viewarr/${BuildConfig.VERSION_NAME}")
            .build()
        val body = client.newCall(req).execute().use { r ->
            // Nothing published yet.
            if (r.code == 404) return@withContext null
            if (!r.isSuccessful) error("GitHub ${r.code}")
            r.body!!.string()
        }
        val arr = JSONArray(body)
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { !it.optBoolean("draft") }
            .mapNotNull { j ->
                val version = j.optString("tag_name").removePrefix("v").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val assets = j.optJSONArray("assets") ?: return@mapNotNull null
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return@mapNotNull null
                val sha = apk.optString("digest").takeIf { it.startsWith("sha256:", ignoreCase = true) }?.substringAfter(':')?.lowercase()
                PluginRelease(version, apk.optString("browser_download_url"), apk.optLong("size"), sha)
            }
            .maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
    }

    /** Downloads the plugin's newest release, checks it and hands it to Android: the first install, or an update. */
    suspend fun get(p: BoxPlugin) {
        if (state(p).busy) return
        if (state(p).newest == null) check(p)
        val release = state(p).newest ?: return
        set(p) { it.copy(phase = PluginPhase.Downloading(0f)) }
        val file = apkFile(p, release)
        val ok = runCatching {
            withContext(Dispatchers.IO) {
                file.parentFile?.listFiles()?.forEach { if (it != file) it.delete() }
                // Only from GitHub (the release's link and the places it hands the file out from), redirects included.
                if (!trustedHost(release.apkUrl.toHttpUrlOrNull())) error("not a GitHub download")
                val req = Request.Builder().url(release.apkUrl).header("User-Agent", "Viewarr/${BuildConfig.VERSION_NAME}").build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) error("download ${r.code}")
                    if (!trustedHost(r.request.url)) error("download redirected to ${r.request.url.host}")
                    val total = r.body!!.contentLength().takeIf { it > 0 } ?: release.apkSize
                    val tmp = File(file.path + ".part")
                    r.body!!.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastShown = 0f
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                ensureActive()
                                out.write(buf, 0, n)
                                done += n
                                val at = if (total > 0) done.toFloat() / total else 0f
                                if (at - lastShown >= 0.01f) { lastShown = at; set(p) { it.copy(phase = PluginPhase.Downloading(at)) } }
                            }
                        }
                    }
                    if (total > 0 && tmp.length() != total) error("incomplete download")
                    file.delete()
                    if (!tmp.renameTo(file)) error("couldn't keep the download")
                }
            }
        }
        if (ok.isFailure) {
            val e = ok.exceptionOrNull()
            file.delete(); File(file.path + ".part").delete()
            if (e is kotlinx.coroutines.CancellationException) { set(p) { it.copy(phase = PluginPhase.Idle) }; throw e }
            Log.w(TAG, "${p.name}: download failed: ${e?.message}")
            set(p) { it.copy(phase = PluginPhase.Failed("The download didn't finish. OK: try again")) }
            return
        }
        val problem = withContext(Dispatchers.IO) { runCatching { verify(p, file, release) }.getOrElse { "it couldn't be checked (${it.message})" } }
        if (problem != null) {
            Log.w(TAG, "${p.name}: downloaded APK rejected: $problem")
            file.delete()
            set(p) { it.copy(phase = PluginPhase.Failed("The download wasn't a genuine ${p.name}: $problem.")) }
            return
        }
        install(p)
    }

    /** Null when the download is fine, else what's wrong with it. */
    private fun verify(p: BoxPlugin, file: File, release: PluginRelease): String? {
        release.sha256?.let { want ->
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            if (!md.digest().hex().equals(want, ignoreCase = true)) return "its checksum doesn't match the release"
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.path, flags) ?: return "it isn't a readable app"
        if (archive.packageName != p.id) return "it's a different app (${archive.packageName})"
        val onTv = runCatching { pm.getPackageInfo(p.id, 0) }.getOrNull()
        if (onTv != null && archive.versionCodeCompat() <= onTv.versionCodeCompat()) return "it isn't newer than the one on this TV"
        val theirs = signersOf(archive)
        val mine = signersOf(pm.getPackageInfo(context.packageName, flags))
        // Only refused when both can be read and differ (some Android 9–12 boxes can't read a downloaded file's signature).
        if (theirs.isNotEmpty() && mine.isNotEmpty() && theirs != mine) return "it isn't signed like $APP_NAME"
        return null
    }

    private fun signersOf(info: PackageInfo): Set<String> {
        val sigs: Array<Signature>? =
            if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") info.signatures
        return sigs.orEmpty().map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).hex() }.toSet()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun PackageInfo.versionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= 28) longVersionCode else @Suppress("DEPRECATION") versionCode.toLong()

    private fun trustedHost(url: HttpUrl?): Boolean =
        url != null && url.scheme == "https" && url.host.lowercase() in TRUSTED_HOSTS

    /** Hands the downloaded plugin to Android's installer, or says the "install unknown apps" switch is needed first. */
    fun install(p: BoxPlugin) {
        val release = state(p).newest ?: return
        val file = apkFile(p, release)
        if (!file.exists()) { set(p) { it.copy(phase = PluginPhase.Idle) }; return }
        if (!canInstall()) { set(p) { it.copy(phase = PluginPhase.NeedsPermission) }; return }
        set(p) { it.copy(phase = PluginPhase.Installing) }
        thread(name = "viewarr-plugin-install") {
            var sessionId = -1
            runCatching {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(p.id)
                    setSize(file.length())
                    // Android asks the first time; where it allows (12+, for a package this app installed), an update goes through without asking.
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                sessionId = id
                installer.openSession(id).use { session ->
                    session.openWrite("plugin.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    session.commit(answerTo(p, id))
                }
            }.onFailure { e ->
                if (sessionId >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
                Log.w(TAG, "${p.name}: install failed: ${e.message}")
                set(p) { it.copy(phase = PluginPhase.Failed("Android couldn't start the install (${e.message}).")) }
            }
        }
    }

    /** Takes the plugin off the TV (Android asks first). */
    fun remove(p: BoxPlugin) {
        if (state(p).busy) return
        set(p) { it.copy(phase = PluginPhase.Removing) }
        runCatching { context.packageManager.packageInstaller.uninstall(p.id, answerTo(p, p.id.hashCode())) }
            .onFailure { e -> set(p) { it.copy(phase = PluginPhase.Failed("Android couldn't remove it (${e.message}).")) } }
    }

    /** Where Android sends its answer about an install or a removal: [InstallReceiver], marked as this plugin's. */
    private fun answerTo(p: BoxPlugin, code: Int) = PendingIntent.getBroadcast(
        context, code, Intent(context, InstallReceiver::class.java).putExtra(EXTRA_PLUGIN, p.id),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
    ).intentSender

    /** Called by [InstallReceiver] with Android's answer. */
    internal fun onResult(id: String, status: Int, message: String?) {
        val p = all.firstOrNull { it.id == id } ?: return
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit
            PackageInstaller.STATUS_SUCCESS -> {
                set(p) { it.copy(installed = installedVersion(p), phase = PluginPhase.Idle) }
                File(context.cacheDir, "plugins").deleteRecursively()
                p.changed(context)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> set(p) { it.copy(installed = installedVersion(p), phase = PluginPhase.Idle) }
            else -> set(p) { it.copy(installed = installedVersion(p), phase = PluginPhase.Failed("Android didn't finish it" + (message?.let { m -> ": $m" } ?: "."))) }
        }
    }

    /** Opens Android's "Install unknown apps" switch for this app. False if this box hides that screen. */
    fun openInstallPermission(): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        )
        for (i in intents) {
            if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
        }
        return false
    }

    fun canInstall() = context.packageManager.canRequestPackageInstalls()

    private fun apkFile(p: BoxPlugin, r: PluginRelease) =
        File(File(context.cacheDir, "plugins").apply { mkdirs() }, "${p.id}-${r.version}.apk")

    companion object {
        /** On Android's answer about an install or removal: the plugin it's about. */
        const val EXTRA_PLUGIN = "viewarr_plugin"
        private val TRUSTED_HOSTS = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")
    }
}
