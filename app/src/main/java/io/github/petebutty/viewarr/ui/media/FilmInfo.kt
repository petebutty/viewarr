package io.github.petebutty.viewarr.ui.media

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.media.VodStream
import io.github.petebutty.viewarr.data.settings.PictureSize
import io.github.petebutty.viewarr.data.settings.PlaybackSettings
import io.github.petebutty.viewarr.data.settings.VideoView
import io.github.petebutty.viewarr.ui.common.glass
import io.github.petebutty.viewarr.ui.player.StreamQuality
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * Media info for films, episodes and recordings (the bar's Media info button, or Settings → Troubleshooting → Playback
 * statistics): the same lines from either player, so one photo of it says where the film comes from, its shape, HDR,
 * sound, subtitles and how it's being shown. The latest lines are also kept for Send a report (2026-12-08: a wide
 * film's bars showed the background, and the old four lines couldn't tell us the film's shape or the screen settings).
 */
object FilmInfo {
    /** Label → value, in the order shown. */
    data class Lines(val title: String, val at: Long, val lines: List<Pair<String, String>>)

    /** The film playing now (or last), for reports. */
    @Volatile var last: Lines? = null
        private set
    /** What the log was last told, so a line goes in only when something real changes. */
    @Volatile private var logged: String? = null

    /** Kept for reports, and one log line each time what's playing really changes (not the buffer or dropped frames). */
    fun keep(title: String, lines: List<Pair<String, String>>) {
        last = Lines(title, System.currentTimeMillis(), lines)
        val key = lines.filter { (k, _) -> k in LOGGED }.joinToString("  |  ") { (k, v) -> "$k: $v" }
        if (key.isNotEmpty() && key != logged) {
            logged = key
            android.util.Log.i("FilmInfo", "$title  |  $key")
        }
    }

    /** For Send a report: the latest Media info, or nothing if no film has played since the app started. */
    fun reportBlock(): String {
        val l = last ?: return ""
        val ago = (System.currentTimeMillis() - l.at) / 1000
        return buildString {
            appendLine("----- last film's media info (${if (ago < 90) "${ago} s" else "${ago / 60} min"} ago) -----")
            appendLine("Title: ${l.title}")
            l.lines.forEach { (k, v) -> appendLine("$k: $v") }
        }
    }

    private val LOGGED = setOf("Source", "Picture", "Video", "Audio", "Subtitles", "Screen", "Shown as")

    // ----- shared parts -----

    /** Where it's playing from: the server's conversion said plainly (it's often why a film looks or sounds different). */
    fun source(stream: VodStream, container: String?): String {
        val converting = stream.url.contains("/transcode/", ignoreCase = true)
        val from = stream.from ?: when {
            stream.url.contains("X-Plex", ignoreCase = true) || stream.url.contains("/library/parts/") -> "Plex"
            else -> null
        }
        return listOfNotNull(from, if (converting) "converted by the server" else "direct play", container).joinToString("  ·  ")
    }

    /** "1920×960 (2.00:1)", with the pixel shape when it isn't square. */
    fun shape(w: Int, h: Int, par: Float = 1f): String? {
        if (w <= 0 || h <= 0) return null
        val ratio = w * (if (par > 0f) par else 1f) / h
        val name = when {
            kotlin.math.abs(ratio - 16f / 9) < 0.02f -> "16:9"
            kotlin.math.abs(ratio - 4f / 3) < 0.02f -> "4:3"
            else -> "%.2f:1".format(ratio)
        }
        return "${w}×${h} ($name)" + (if (par > 0f && kotlin.math.abs(par - 1f) > 0.01f) ", pixels %.2f wide".format(par) else "")
    }

    fun channels(n: Int?): String? = when (n) {
        null, 0 -> null
        1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"
        else -> "$n ch"
    }

    fun fps(f: Float?): String? = f?.takeIf { it > 0 }?.let { "%.3f".format(it).trimEnd('0').trimEnd('.') + " fps" }

    fun language(code: String?): String? = code?.takeIf { it.isNotBlank() && it != "und" }?.let {
        runCatching { java.util.Locale.forLanguageTag(it).displayLanguage.takeIf { d -> d.isNotBlank() && d != it } }.getOrNull() ?: it
    }

    /** The TV's current mode: size and refresh rate (shows whether Match frame rate switched). */
    fun screen(context: Context): String? = runCatching {
        @Suppress("DEPRECATION")
        val d = (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        val m = d.mode
        "${m.physicalWidth}×${m.physicalHeight} at ${"%.3f".format(m.refreshRate).trimEnd('0').trimEnd('.')} Hz"
    }.getOrNull()

    /** How the app is showing it: Picture size, Video output, and Overscan correction when it's on. */
    fun shownAs(pb: PlaybackSettings): String {
        val size = when (pb.pictureSize) { PictureSize.Fit -> "Fit"; PictureSize.Zoom -> "Zoom"; PictureSize.Stretch -> "Stretch" }
        val view = if (pb.videoView == VideoView.Standard) "Standard output" else "Compatible output"
        val overscan = AppColors.palette.opt(UiOpts.PICTURE_SIZE).takeIf { it > 0 }
            ?.let { UiOpts.choices[UiOpts.PICTURE_SIZE]?.getOrNull(it) }?.let { "Overscan correction $it" }
        return listOfNotNull(size, view, overscan).joinToString("  ·  ")
    }

    private fun mb(bitsPerSecond: Long?): String? = bitsPerSecond?.takeIf { it > 0 }?.let { "%.1f Mbps".format(it / 1_000_000f) }

    // ----- the built-in player -----

    /** What the built-in player knows, as lines (decoders from [decoders]: VodPlayer's analytics listener). */
    fun exo(
        context: Context, player: ExoPlayer, stream: VodStream, pb: PlaybackSettings, decoders: Decoders,
        countedFps: Float?, speedBps: Long?,
    ): List<Pair<String, String>> {
        val v = player.videoFormat
        val a = player.audioFormat
        fun codec(f: Format?) = (f?.codecs?.takeIf { it.isNotBlank() } ?: f?.sampleMimeType?.substringAfter('/'))
        val container = (v ?: a)?.containerMimeType?.substringAfter('/')?.removePrefix("x-")
        val text = selected(player, C.TRACK_TYPE_TEXT)
        val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)
        val counters = player.videoDecoderCounters
        val passthrough = decoders.audioEncoded
        return listOfNotNull(
            "Source" to source(stream, container),
            listOfNotNull(v?.let { shape(it.width, it.height, it.pixelWidthHeightRatio) }, fps(v?.frameRate?.takeIf { it > 0 } ?: countedFps))
                .joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Picture" to it },
            listOfNotNull(codec(v), StreamQuality.hdrOf(v) ?: v?.let { "SDR" }, v?.colorInfo?.lumaBitdepth?.takeIf { it > 0 }?.let { "$it-bit" }, mb(v?.bitrate?.toLong()))
                .joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Video" to it },
            listOfNotNull(StreamQuality.audioOf(a) ?: codec(a), channels(a?.channelCount), language(a?.language),
                when (passthrough) { true -> "sent on undecoded"; false -> "decoded in the box"; null -> null })
                .joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Audio" to it },
            "Subtitles" to (text?.let { t ->
                listOfNotNull(language(t.language) ?: t.label, if (pictureSubs(t.sampleMimeType)) "picture subtitles" else "text").joinToString("  ·  ")
            } ?: "Off"),
            screen(context)?.let { "Screen" to it },
            "Shown as" to shownAs(pb),
            listOfNotNull(decoders.video, decoders.audio?.let { "sound: $it" }).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Decoder" to it },
            "Health" to listOfNotNull("${counters?.droppedBufferCount ?: 0} dropped", "%.0f s buffered".format(ahead / 1000f),
                speedBps?.let { s -> mb(s)?.let { "network $it" } }).joinToString("  ·  "),
        )
    }

    /** The decoders the built-in player opened, and whether the sound goes out undecoded (passthrough). */
    class Decoders : androidx.media3.exoplayer.analytics.AnalyticsListener {
        @Volatile var video: String? = null
        @Volatile var audio: String? = null
        /** True: the sound is sent on as it is (Dolby / DTS to the TV or amp); false: decoded to PCM; null: not known yet. */
        @Volatile var audioEncoded: Boolean? = null
        override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) { video = name }
        override fun onAudioDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) { audio = name }
        override fun onAudioTrackInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
            audioEncoded = config.encoding !in PCM
            if (audioEncoded == true) audio = null
        }
        private val PCM = setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_8BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT)
    }

    private fun selected(player: ExoPlayer, type: Int): Format? =
        player.currentTracks.groups.firstOrNull { it.type == type && it.isSelected }?.let { g ->
            (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) }
        }

    private fun pictureSubs(mime: String?) = mime != null && listOf("pgs", "vobsub", "dvbsubs", "dvb_subs").any { mime.contains(it, ignoreCase = true) }

    // ----- mpv -----

    /** What mpv knows, as lines ([p] reads one of its properties). */
    fun mpv(context: Context, p: (String) -> String?, stream: VodStream, pb: PlaybackSettings): List<Pair<String, String>> {
        fun s(k: String) = p(k)?.takeIf { it.isNotBlank() }
        val w = s("video-params/w")?.toIntOrNull() ?: 0
        val h = s("video-params/h")?.toIntOrNull() ?: 0
        val par = s("video-params/par")?.toFloatOrNull() ?: 1f
        val gamma = s("video-params/gamma")
        val hdr = when {
            s("video-params/colormatrix")?.contains("dolbyvision", true) == true -> "Dolby Vision"
            gamma == "pq" -> "HDR10"
            gamma == "hlg" -> "HLG"
            w > 0 -> "SDR"
            else -> null
        }
        val outFormat = s("audio-out-params/format").orEmpty()
        val subCodec = s("current-tracks/sub/codec")
        return listOfNotNull(
            "Source" to source(stream, s("file-format")),
            listOfNotNull(shape(w, h, par), fps(s("container-fps")?.toFloatOrNull())).joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Picture" to it },
            listOfNotNull(s("video-format") ?: s("video-codec"), hdr, s("video-params/pixelformat"), mb(s("video-bitrate")?.toLongOrNull()))
                .joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Video" to it },
            listOfNotNull(StreamQuality.audioName(s("audio-codec-name"), s("current-tracks/audio/codec-profile")) ?: s("audio-codec-name"),
                channels(s("audio-params/channel-count")?.toIntOrNull()), language(s("current-tracks/audio/lang")),
                if (outFormat.isEmpty()) null else if (outFormat.startsWith("spdif")) "sent on undecoded" else "decoded in the box")
                .joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { "Audio" to it },
            "Subtitles" to (subCodec?.let { c ->
                listOfNotNull(language(s("current-tracks/sub/lang")) ?: s("current-tracks/sub/title"), if (pictureSubs(c) || c.contains("pgs", true)) "picture subtitles" else "text").joinToString("  ·  ")
            } ?: "Off"),
            screen(context)?.let { "Screen" to it },
            "Shown as" to shownAs(pb),
            "Decoder" to "mpv  ·  " + (s("hwdec-current")?.takeIf { it != "no" } ?: "software"),
            "Health" to listOfNotNull("${s("frame-drop-count") ?: "0"} dropped (output), ${s("decoder-frame-drop-count") ?: "0"} (decoder)",
                s("demuxer-cache-duration")?.toDoubleOrNull()?.let { "%.0f s buffered".format(it) },
                s("cache-speed")?.toLongOrNull()?.let { mb(it * 8)?.let { m -> "network $m" } }).joinToString("  ·  "),
        )
    }
}

/** The Media info box, top left over the film (styled like live TV's Stream info). */
@Composable
fun FilmInfoPanel(lines: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    Column(
        modifier.padding(24.dp).width(560.dp).glass(10.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("Media info", fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
        lines.forEach { (k, v) ->
            Row {
                Text(k, fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.width(90.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v, fontSize = 13.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The built-in player's Media info: worked out every 5 s while a film plays (kept for reports), every second while the
 * box is showing ([show]), and drawn top left when it is.
 */
@Composable
fun ExoFilmInfo(
    player: ExoPlayer, stream: VodStream, decoders: FilmInfo.Decoders, countedFps: () -> Float?,
    speed: androidx.media3.exoplayer.upstream.DefaultBandwidthMeter, show: Boolean, modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val pb = io.github.petebutty.viewarr.data.settings.LocalPlayback.current
    var lines by androidx.compose.runtime.remember(stream) { androidx.compose.runtime.mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(player, stream, show) {
        while (true) {
            val l = runCatching { FilmInfo.exo(context, player, stream, pb, decoders, countedFps(), speed.bitrateEstimate) }.getOrDefault(emptyList())
            if (player.videoFormat != null || player.audioFormat != null) FilmInfo.keep(stream.title, l)
            if (show) lines = l
            kotlinx.coroutines.delay(if (show) 1_000 else 5_000)
        }
    }
    if (show) FilmInfoPanel(lines, modifier)
}

/** mpv's Media info: as [ExoFilmInfo] ([read] gets one of mpv's properties). */
@Composable
fun MpvFilmInfo(key: Any, read: (String) -> String?, stream: VodStream, show: Boolean, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val pb = io.github.petebutty.viewarr.data.settings.LocalPlayback.current
    var lines by androidx.compose.runtime.remember(stream) { androidx.compose.runtime.mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(key, stream, show) {
        while (true) {
            val l = runCatching { FilmInfo.mpv(context, read, stream, pb) }.getOrDefault(emptyList())
            if (runCatching { read("video-params/w") }.getOrNull() != null) FilmInfo.keep(stream.title, l)
            if (show) lines = l
            kotlinx.coroutines.delay(if (show) 1_000 else 5_000)
        }
    }
    if (show) FilmInfoPanel(lines, modifier)
}
