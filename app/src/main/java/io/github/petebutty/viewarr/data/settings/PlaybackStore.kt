package io.github.petebutty.viewarr.data.settings

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

// Settings → Playback. The first entry of each enum is the default.

/** The first entry is the default (anyone who never chose). Built-in since 0.23: mpv is the backup for unusual files. */
enum class PlayerEngine(override val label: String) : RemoteChoice {
    Builtin("Built-in (recommended)"),
    Mpv("mpv (for unusual files)"),
}

/**
 * How films are drawn. Standard: a SurfaceView, shown by the box's display hardware (lighter, HDR / Dolby Vision as
 * the file has it, a smooth glide into the corner). Compatible: a TextureView drawn by the app, for a box where the
 * Standard picture stays black.
 */
enum class VideoView(override val label: String) : RemoteChoice {
    Standard("Standard (smoothest, HDR)"),
    Compatible("Compatible (if the picture is missing)"),
}

enum class AudioLanguage(override val label: String, val code: String?) : RemoteChoice {
    English("English", "en"),
    Original("Original language", null),
    Device("Same as the TV's language", "device"),
}

enum class Passthrough(override val label: String) : RemoteChoice {
    Off("Off: the box decodes the sound"),
    On("On: send Dolby / DTS to my receiver or soundbar"),
}

enum class Downmix(override val label: String) : RemoteChoice {
    Off("Off: keep surround sound"),
    Stereo("Stereo (best for TV speakers)"),
}

enum class NightMode(override val label: String) : RemoteChoice {
    Off("Off"),
    On("On"),
}

enum class SubtitleMode(override val label: String) : RemoteChoice {
    Forced("Only forced (foreign-language bits)"),
    On("On when available"),
    Off("Off"),
}

enum class SubtitleLanguage(override val label: String, val code: String?) : RemoteChoice {
    English("English", "en"),
    Device("Same as the TV's language", "device"),
}

enum class SubtitleSize(override val label: String, val scale: Float) : RemoteChoice {
    Normal("Normal", 1f),
    Large("Large", 1.3f),
    Small("Small", 0.8f),
}

enum class ResumeMode(override val label: String) : RemoteChoice {
    Resume("Carry on where I left off"),
    Start("Always start from the beginning"),
}

enum class PlexQuality(override val label: String, val maxKbps: Int?) : RemoteChoice {
    Original("Original quality (convert only if needed)", null),
    Max20("Always convert: up to 20 Mbps", 20_000),
    Max8("Always convert: up to 8 Mbps", 8_000),
    Max4("Always convert: up to 4 Mbps (slow Wi-Fi)", 4_000),
}

enum class MpvDecoding(override val label: String) : RemoteChoice {
    /** The decoder draws straight onto the screen: smoothest, especially on weak boxes. */
    Hardware("Hardware, direct to screen (smoothest)"),
    /** Decoded frames go through the GPU, so mpv can draw picture subtitles (PGS) on them. */
    Gpu("Hardware through the GPU (heavier)"),
    Software("Software (if the picture glitches)"),
}

enum class FrameRateMatch(override val label: String) : RemoteChoice {
    Off("Off"),
    /** (Saved as "On" from before live TV could match too.) */
    On("Films and episodes"),
    LiveOnly("Live TV"),
    Live("Both"),
    ;
    /** Films and episodes switch the TV's rate. */
    val films get() = this == On || this == Live
    /** Live channels switch the TV's rate. */
    val live get() = this == LiveOnly || this == Live
}

enum class PictureSize(override val label: String) : RemoteChoice {
    Fit("Fit (black bars, nothing cut off)"),
    Zoom("Zoom to fill the screen"),
    Stretch("Stretch to fill the screen"),
}

enum class Deinterlace(override val label: String) : RemoteChoice {
    Auto("Automatic"),
    Off("Off"),
}

enum class AudioDelay(override val label: String, val ms: Int) : RemoteChoice {
    D0("No delay", 0),
    P100("Sound 100 ms later", 100), P200("Sound 200 ms later", 200), P300("Sound 300 ms later", 300),
    M100("Sound 100 ms earlier", -100), M200("Sound 200 ms earlier", -200), M300("Sound 300 ms earlier", -300),
}

enum class VolumeBoost(override val label: String, val percent: Int) : RemoteChoice {
    Off("Off", 100),
    B130("+30%", 130),
    B160("+60%", 160),
}

enum class SubtitleColour(override val label: String, val argb: Long) : RemoteChoice {
    White("White", 0xFFFFFFFF),
    Yellow("Yellow", 0xFFFFE14D),
    // Every other colour (2026-12-08: all colours wherever a colour can be chosen), the app's highlight then background colours.
    Orange("Orange", 0xFFF97316),
    SoftOrange("Soft orange", 0xFFF59E5B),
    Coral("Coral", 0xFFF2675A),
    DustyRose("Dusty rose", 0xFFE8739A),
    Lavender("Lavender", 0xFFB394F0),
    Periwinkle("Periwinkle", 0xFF7F9CF5),
    SkyBlue("Sky blue", 0xFF4FB3F0),
    Aqua("Aqua", 0xFF3CCBC8),
    Sage("Sage", 0xFF6CCB82),
    OliveGold("Olive gold", 0xFFD4C04A),
    Sand("Sand", 0xFFE8C57A),
    Peach("Peach", 0xFFFBAE8C),
    WarmGrey("Warm grey", 0xFFC9C1B6),
    Silver("Silver", 0xFFDCE1E8),
    Cyan("Cyan", 0xFF2AAFC4),
    Pink("Pink", 0xFFE0577A),
    DeepSkyBlue("Deep sky blue", 0xFF4A9FD4),
    Blue("Blue", 0xFF5B82D6),
    Teal("Teal", 0xFF2E9E91),
    Lilac("Lilac", 0xFFA47ED8),
    Green("Green", 0xFF3E9E66),
    Amber("Amber", 0xFFD9A93A),
    Rose("Rose", 0xFFD9566C),
    BrightCyan("Bright cyan", 0xFF20C6E8),
    Dark("Dark", 0xFF0B0E14),
    Black("Black", 0xFF050506),
    Charcoal("Charcoal", 0xFF17181C),
    Slate("Slate", 0xFF141B26),
    Navy("Navy", 0xFF0F1A2E),
    Ocean("Ocean", 0xFF0E2233),
    TealDark("Teal (dark)", 0xFF0E2526),
    Forest("Forest", 0xFF12221A),
    Olive("Olive", 0xFF1E2014),
    Bronze("Bronze", 0xFF241C12),
    Wine("Wine", 0xFF261216),
    Plum("Plum", 0xFF22142A),
    Indigo("Indigo", 0xFF181634),
    RoseDark("Rose (dark)", 0xFF2A1720),
    ViewarrCharcoal("Viewarr charcoal", 0xFF0E1016),
    ClassicBlue("Classic blue", 0xFF1B2766),
    Graphite("Graphite", 0xFF121418),
    DeepTeal("Deep teal", 0xFF0D3640),
    DeepPlum("Deep plum", 0xFF2A1B4D),
    Oxblood("Oxblood", 0xFF2B1515),
    DeepForest("Deep forest", 0xFF10301F),
    GreySlate("Grey slate", 0xFF2E2E36),
    Aubergine("Aubergine", 0xFF3A1D33),
    OledBlack("OLED black", 0xFF000000),
    OceanBlue("Ocean blue", 0xFF173F80),
    SkyBlueDark("Sky blue (dark)", 0xFF2357B0),
}

enum class SubtitleBackground(override val label: String) : RemoteChoice {
    Outline("Outline only"),
    Box("Dark box behind the text"),
}

/** Settings → Playback → Streams → Cached only: Usenet / torrent streams not marked instant are left out. */
enum class CachedOnly(override val label: String) : RemoteChoice {
    Off("Off"),
    On("On"),
}

/** Settings → Playback → Streams → Try the next stream: when the one Play picked fails or doesn't start. */
enum class StreamFallback(override val label: String) : RemoteChoice {
    On("On"),
    Off("Off"),
}

enum class StreamPick(override val label: String) : RemoteChoice {
    Choose("Let me choose from the list"),
    Auto("Play the best one automatically"),
}

enum class MaxResolution(override val label: String, val height: Int?) : RemoteChoice {
    Auto("Match the TV", null),
    R2160("4K", 2160),
    R1080("1080p", 1080),
    R720("720p (slow internet)", 720),
}

/**
 * YouTube videos (the Viewarr Tube plugin): the highest picture they start in. Auto = the best this TV shows; lower
 * saves data on a slow or capped connection. Changed for one video from Audio & subtitles → Resolution.
 */
enum class YouTubeQuality(override val label: String, val height: Int?) : RemoteChoice {
    Auto("Best for this TV", null),
    R2160("4K (2160p)", 2160),
    R1440("1440p", 1440),
    R1080("1080p", 1080),
    R720("720p", 720),
    R480("480p (saves data)", 480),
}

enum class BufferSize(override val label: String, val mpvBytes: String, val exoMs: Int) : RemoteChoice {
    Normal("Normal", "64MiB", 50_000),
    Large("Large (slow or patchy internet)", "150MiB", 120_000),
    Small("Small (box with little memory)", "32MiB", 25_000),
}

enum class AutoNext(override val label: String) : RemoteChoice {
    On("On"),
    Off("Off"),
}

/** Intros and credits the server marked (Plex, Jellyfin, Emby): a Skip button, skipped by themselves, or nothing. */
enum class SkipMode(override val label: String) : RemoteChoice {
    Button("Show a Skip button"),
    Auto("Skip automatically"),
    Off("Off"),
}

enum class StatsOverlay(override val label: String) : RemoteChoice {
    Off("Off"),
    On("On"),
}

enum class TrailerPreview(override val label: String) : RemoteChoice {
    On("On"),
    Off("Off"),
}

enum class TrailerDelay(override val label: String, val ms: Long) : RemoteChoice {
    // (1 to 5 seconds, in order; 3 to start. The old 8 and 12 read as 5. 2026-11-18.)
    S1("1 second", 1_000),
    S2("2 seconds", 2_000),
    S3("3 seconds", 3_000),
    S4("4 seconds", 4_000),
    S5("5 seconds", 5_000),
}

enum class TrailerSound(override val label: String) : RemoteChoice {
    On("On"),
    Off("Off"),
}

data class PlaybackSettings(
    val engine: PlayerEngine = PlayerEngine.entries.first(),
    val videoView: VideoView = VideoView.entries.first(),
    val audioLanguage: AudioLanguage = AudioLanguage.entries.first(),
    val passthrough: Passthrough = Passthrough.entries.first(),
    val downmix: Downmix = Downmix.entries.first(),
    val nightMode: NightMode = NightMode.entries.first(),
    val subtitles: SubtitleMode = SubtitleMode.entries.first(),
    val subtitleLanguage: SubtitleLanguage = SubtitleLanguage.entries.first(),
    val subtitleSize: SubtitleSize = SubtitleSize.entries.first(),
    val resume: ResumeMode = ResumeMode.entries.first(),
    val plexQuality: PlexQuality = PlexQuality.entries.first(),
    val mpvDecoding: MpvDecoding = MpvDecoding.entries.first(),
    val frameRate: FrameRateMatch = FrameRateMatch.entries.first(),
    val pictureSize: PictureSize = PictureSize.entries.first(),
    val deinterlace: Deinterlace = Deinterlace.entries.first(),
    val audioDelay: AudioDelay = AudioDelay.entries.first(),
    val volumeBoost: VolumeBoost = VolumeBoost.entries.first(),
    val subtitleColour: SubtitleColour = SubtitleColour.entries.first(),
    val subtitleBackground: SubtitleBackground = SubtitleBackground.entries.first(),
    val streamPick: StreamPick = StreamPick.entries.first(),
    val cachedOnly: CachedOnly = CachedOnly.Off,
    val streamFallback: StreamFallback = StreamFallback.On,
    /** Auto-play match: the rules, in order, as saved (ui/media/StreamMatch.kt parse / save). */
    val streamRules: String = "",
    val maxResolution: MaxResolution = MaxResolution.entries.first(),
    val youtubeQuality: YouTubeQuality = YouTubeQuality.entries.first(),
    /** A YouTube video that ends goes on to the one YouTube lines up next. */
    val youtubeAutoplay: AutoNext = AutoNext.entries.first(),
    /** YouTube's marked parts (SponsorBlock): each kind's Skip setting, by its id (data/youtube/YouTubeSkips.kt). */
    val youtubeSkips: Map<String, SkipMode> = io.github.petebutty.viewarr.data.youtube.YouTubeSkips.kinds.associate { it.id to it.default },
    val buffer: BufferSize = BufferSize.entries.first(),
    val autoNext: AutoNext = AutoNext.entries.first(),
    val skipIntro: SkipMode = SkipMode.entries.first(),
    val skipCredits: SkipMode = SkipMode.entries.first(),
    val stats: StatsOverlay = StatsOverlay.entries.first(),
    val trailerPreview: TrailerPreview = TrailerPreview.entries.first(),
    val trailerDelay: TrailerDelay = TrailerDelay.S3,
    val trailerSound: TrailerSound = TrailerSound.entries.first(),
) {
    /** ISO 639-1 code for the chosen audio language, or null for the original track. */
    fun audioCode(): String? = audioLanguage.code?.let { if (it == "device") Locale.getDefault().language else it }
    fun subtitleCode(): String = subtitleLanguage.code.let { if (it == "device" || it == null) Locale.getDefault().language else it }
}

val LocalPlayback = staticCompositionLocalOf { PlaybackSettings() }

internal val Context.playbackStore by preferencesDataStore(name = "playback")
/** The Playback settings store (for a report's settings section). */
internal fun playbackStoreOf(context: Context) = context.playbackStore

@Singleton
class PlaybackStore @Inject constructor(@ApplicationContext private val context: Context) {

    val settings: Flow<PlaybackSettings> = context.playbackStore.data.map { p ->
        PlaybackSettings(
            engine = p.read(ENGINE),
            videoView = p.read(VIDEO_VIEW),
            audioLanguage = p.read(AUDIO_LANG),
            passthrough = p.read(PASSTHROUGH),
            downmix = p.read(DOWNMIX),
            nightMode = p.read(NIGHT),
            subtitles = p.read(SUBS),
            subtitleLanguage = p.read(SUB_LANG),
            subtitleSize = p.read(SUB_SIZE),
            resume = p.read(RESUME),
            plexQuality = p.read(PLEX_QUALITY),
            mpvDecoding = p.read(MPV_DECODING),
            frameRate = p.read(FRAME_RATE),
            pictureSize = p.read(PICTURE_SIZE),
            deinterlace = p.read(DEINTERLACE),
            audioDelay = p.read(AUDIO_DELAY),
            volumeBoost = p.read(VOLUME_BOOST),
            subtitleColour = p.read(SUB_COLOUR),
            subtitleBackground = p.read(SUB_BACKGROUND),
            streamPick = p.read(STREAM_PICK),
            cachedOnly = p.read(CACHED_ONLY),
            streamFallback = p.read(STREAM_FALLBACK),
            streamRules = p[stringPreferencesKey(STREAM_RULES)].orEmpty(),
            maxResolution = p.read(MAX_RES),
            youtubeQuality = p.read(YT_QUALITY),
            youtubeAutoplay = p.read(YT_AUTOPLAY),
            youtubeSkips = io.github.petebutty.viewarr.data.youtube.YouTubeSkips.kinds.associate { k ->
                k.id to (p[stringPreferencesKey(io.github.petebutty.viewarr.data.youtube.YouTubeSkips.key(k.id))]
                    ?.let { name -> SkipMode.entries.firstOrNull { it.name == name } } ?: k.default)
            },
            buffer = p.read(BUFFER),
            autoNext = p.read(AUTO_NEXT),
            skipIntro = p.read(SKIP_INTRO),
            skipCredits = p.read(SKIP_CREDITS),
            stats = p.read(STATS),
            trailerPreview = p.read(TRAILER_PREVIEW),
            trailerDelay = when (val n = p[stringPreferencesKey(TRAILER_DELAY)]) {
                null -> TrailerDelay.S3
                "S8", "S12" -> TrailerDelay.S5
                else -> TrailerDelay.entries.firstOrNull { it.name == n } ?: TrailerDelay.S3
            },
            trailerSound = p.read(TRAILER_SOUND),
        )
    }

    suspend fun current(): PlaybackSettings = settings.first()

    suspend fun set(key: String, value: Enum<*>) {
        context.playbackStore.edit { it[stringPreferencesKey(key)] = value.name }
    }

    suspend fun setText(key: String, value: String) {
        context.playbackStore.edit { if (value.isBlank()) it.remove(stringPreferencesKey(key)) else it[stringPreferencesKey(key)] = value }
    }

    private inline fun <reified E : Enum<E>> Preferences.read(key: String): E =
        this[stringPreferencesKey(key)]?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: enumValues<E>().first()

    companion object {
        const val ENGINE = "engine"
        const val VIDEO_VIEW = "video_view"
        const val AUDIO_LANG = "audio_lang"
        const val PASSTHROUGH = "passthrough"
        const val DOWNMIX = "downmix"
        const val NIGHT = "night"
        const val SUBS = "subs"
        const val SUB_LANG = "sub_lang"
        const val SUB_SIZE = "sub_size"
        const val RESUME = "resume"
        const val PLEX_QUALITY = "plex_quality"
        const val MPV_DECODING = "mpv_decoding"
        const val FRAME_RATE = "frame_rate"
        const val PICTURE_SIZE = "picture_size"
        const val DEINTERLACE = "deinterlace"
        const val AUDIO_DELAY = "audio_delay"
        const val VOLUME_BOOST = "volume_boost"
        const val SUB_COLOUR = "sub_colour"
        const val SUB_BACKGROUND = "sub_background"
        const val STREAM_PICK = "stream_pick"
        const val CACHED_ONLY = "cached_only"
        const val STREAM_FALLBACK = "stream_fallback"
        const val STREAM_RULES = "stream_rules"
        const val MAX_RES = "max_res"
        const val YT_QUALITY = "yt_quality"
        const val YT_AUTOPLAY = "yt_autoplay"
        const val BUFFER = "buffer"
        const val AUTO_NEXT = "auto_next"
        const val SKIP_INTRO = "skip_intro"
        const val SKIP_CREDITS = "skip_credits"
        const val STATS = "stats"
        const val TRAILER_PREVIEW = "trailer_preview"
        const val TRAILER_DELAY = "trailer_delay"
        const val TRAILER_SOUND = "trailer_sound"
    }
}
