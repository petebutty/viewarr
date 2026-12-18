package io.github.petebutty.viewarr.ui.settings

import io.github.petebutty.viewarr.ui.common.GroupNames
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.settings.PlaybackSettings
import io.github.petebutty.viewarr.data.settings.PlaybackStore
import io.github.petebutty.viewarr.data.settings.RemoteChoice
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.abs
import io.github.petebutty.viewarr.data.settings.AudioDelay
import io.github.petebutty.viewarr.data.settings.AudioLanguage
import io.github.petebutty.viewarr.data.settings.AutoNext
import io.github.petebutty.viewarr.data.settings.BufferSize
import io.github.petebutty.viewarr.data.settings.CachedOnly
import io.github.petebutty.viewarr.data.settings.Deinterlace
import io.github.petebutty.viewarr.data.settings.Downmix
import io.github.petebutty.viewarr.data.settings.FrameRateMatch
import io.github.petebutty.viewarr.data.settings.MaxResolution
import io.github.petebutty.viewarr.data.settings.MpvDecoding
import io.github.petebutty.viewarr.data.settings.NightMode
import io.github.petebutty.viewarr.data.settings.Passthrough
import io.github.petebutty.viewarr.data.settings.PictureSize
import io.github.petebutty.viewarr.data.settings.PlayerEngine
import io.github.petebutty.viewarr.data.settings.PlexQuality
import io.github.petebutty.viewarr.data.settings.ResumeMode
import io.github.petebutty.viewarr.data.settings.SkipMode
import io.github.petebutty.viewarr.data.settings.StatsOverlay
import io.github.petebutty.viewarr.data.settings.StreamFallback
import io.github.petebutty.viewarr.data.settings.StreamPick
import io.github.petebutty.viewarr.data.settings.SubtitleBackground
import io.github.petebutty.viewarr.data.settings.SubtitleColour
import io.github.petebutty.viewarr.data.settings.SubtitleLanguage
import io.github.petebutty.viewarr.data.settings.SubtitleMode
import io.github.petebutty.viewarr.data.settings.SubtitleSize
import io.github.petebutty.viewarr.data.settings.TrailerDelay
import io.github.petebutty.viewarr.data.settings.TrailerPreview
import io.github.petebutty.viewarr.data.settings.TrailerSound
import io.github.petebutty.viewarr.data.settings.VideoView
import io.github.petebutty.viewarr.data.settings.VolumeBoost
import io.github.petebutty.viewarr.ui.guide.GuideViewModel
import io.github.petebutty.viewarr.ui.guide.ShiftChoice
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts

@HiltViewModel
class PlaybackSettingsViewModel @Inject constructor(
    private val store: PlaybackStore,
) : ViewModel() {
    val settings = store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackSettings())

    fun set(key: String, value: RemoteChoice) = viewModelScope.launch { store.set(key, value as Enum<*>) }
    /** Just these settings back to their defaults (a page's Reset; the rest stay as they are). */
    fun resetKeys(keys: List<String>) = viewModelScope.launch { keys.forEach { store.setText(it, "") } }
    fun setText(key: String, value: String) = viewModelScope.launch { store.setText(key, value) }
}

private inline fun <reified E> choices(): List<RemoteChoice> where E : Enum<E>, E : RemoteChoice = enumValues<E>().toList()

/** Settings → Playback, full screen. Defaults are the safe choice for most TVs; each setting explains itself. */
@Composable
fun playbackCategories(vm: PlaybackSettingsViewModel = hiltViewModel(), opts: UiOptsViewModel = hiltViewModel()): List<SettingCategory> {
    // Settings → Playback → Notifications → Followed shows: the tick list (a pop-up window, so it can open from here).
    var followedOpen by remember { mutableStateOf(false) }
    if (followedOpen) FollowedShowsPopup(onClose = { followedOpen = false })
    val s by vm.settings.collectAsStateWithLifecycle()
    // Guide time offset (this Live TV source's; channels' own are set by holding OK in the guide).
    val guideVm: GuideViewModel = hiltViewModel()
    guideVm.shiftVersion.collectAsStateWithLifecycle().value
    val shiftNow = guideVm.sourceShiftMin()
    // (The groups list redraws as the groups arrive, and the starting ticks once the plugin's groups are known.)
    guideVm.groups.collectAsStateWithLifecycle().value
    val liveDefaultsLoaded = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { guideVm.loadLiveGroupDefaults(); liveDefaultsLoaded.value = true }
    liveDefaultsLoaded.value
    // Tidy group names and its clean-up: kept with the appearance settings (palette title parts).
    val appearance: AppearanceViewModel = hiltViewModel()
    // Settings → Live TV → Live now's list (ui/settings/LiveNowSettings.kt).
    val liveNowList = liveNowPicksState()
    // (Its default: the first choice, but for the three that start elsewhere.)
    val startsAt = mapOf<String, Any>(PlaybackStore.CACHED_ONLY to io.github.petebutty.viewarr.data.settings.CachedOnly.Off,
        PlaybackStore.STREAM_FALLBACK to io.github.petebutty.viewarr.data.settings.StreamFallback.On,
        PlaybackStore.TRAILER_DELAY to io.github.petebutty.viewarr.data.settings.TrailerDelay.S3)
    fun item(title: String, description: String, key: String, all: List<RemoteChoice>, current: RemoteChoice) =
        SettingItem(title, description, all, current) { vm.set(key, it) }.also { it.changed = current != (startsAt[key] ?: all.firstOrNull()); it.default = (startsAt[key] ?: all.firstOrNull()) as? RemoteChoice }
    val k = PlaybackStore.Companion
    // (Previewarr gets mpv from a plugin: ui/media/MpvLibs.kt.)
    val mpvContext = androidx.compose.ui.platform.LocalContext.current
    val hasMpv = androidx.compose.runtime.remember { io.github.petebutty.viewarr.ui.media.MpvLibs.available(mpvContext) }
    // Low-memory mode: what it switches off stays listed, locked, with how to get it back.
    val lowLock = if (AppColors.palette.lowMemory) Locks.LOW_MEMORY else null
    val categories = listOfNotNull(
        SettingCategory(
            "Player", "Which player plays films, shows and recordings, and how it behaves.",
            listOf(
                item("Player", "The built-in player is lighter and handles surround sound best. Choose mpv to use it for everything." +
                    (if (hasMpv) "" else " mpv comes as a plugin: get it in Settings → System → Plugins. Until then everything plays in the built-in player."),
                    // (mpv is offered only with the mpv plugin installed: without it, the built-in player is the only choice.)
                    k.ENGINE, if (hasMpv) choices<PlayerEngine>() else listOf(PlayerEngine.Builtin), s.engine),
                item("Video output", "Standard: the box's own video hardware shows the film (lighter, HDR and Dolby Vision as the file has them, a smooth glide into the corner). Compatible: drawn by Viewarr, for a box where Standard leaves the picture black.", k.VIDEO_VIEW, choices<VideoView>(), s.videoView),
                optItem(opts, "Tunnelled playback", "Lets the box's own hardware keep picture and sound in step, for live TV, for films and shows, or both (the built-in player only; mpv doesn't use it). It can cure stutter or lip-sync drift on some boxes; on others it gives a black picture, harsh crackling sound, or a picture that keeps stopping, so switch it off if that happens. With it on for live TV, a change of source isn't gap-free, and multi-view's extra windows don't use it. Applies from the next film, and to live TV once the app has been closed and opened again.", UiOpts.TUNNEL),
                item("Resume", "Carry on where you stopped last time, or always start at the beginning.", k.RESUME, choices<ResumeMode>(), s.resume),
                optItem(opts, "Time left / end time", "Under the seek bar of films and episodes: how long is left (15:05 left), the time it ends (Ends at 21:43, in your time format), or both.", UiOpts.FILM_TIME_RIGHT),
                optItem(opts, "Controls stay up for", "How long the seek bar and buttons stay on screen after a button press.", UiOpts.CONTROLS_TIME),
                // (No "Player controls size" any more: the film bar is the info bar, sized by Appearance → Info bar size. 2026-12-01.)
                optItem(opts, "Badge style", "Picture badges for quality, HDR, sound and more (4K, Dolby Vision, Atmos, 5.1, REMUX…), in the style you pick: on a film's or show's page for the file in your library, and on each stream in the lists of streams your addons find. Off: the plain outlined badges. The badge packs are made by others and shared freely (Badge Kit by jyotiprakash101, FR Badges by farizmohd70, both MIT licence); they're fetched once and kept on the box.", UiOpts.STREAM_BADGES),
                optItem(opts, "Seek-bar previews", "Pictures above the seek bar while you skip through a film or episode, when your server has made them (Plex, Emby and Jellyfin can).", UiOpts.SEEK_PREVIEWS),
                item("Video decoding (mpv)", "Direct to screen is smoothest, and changes by itself when a film has picture subtitles (as Blu-rays do). Try software only if the picture glitches or shows colour blocks.", k.MPV_DECODING, choices<MpvDecoding>(), s.mpvDecoding),
            ),
        ),
        // Watch progress: which one place keeps track of what you've watched, and its options (WatchProgressItems.kt).
        watchProgressCategory(opts, appearance),
        SettingCategory(
            "Video", "Picture size and smoothness.",
            listOf(
                item("Auto frame rate", "Switches the TV to the video's own rate for smoother motion: a film's 24 Hz, or a live channel's 50 or 60 Hz (once its rate is certain, a few seconds in, and only full screen). Some TVs go black for a second when it switches; live TV only switches when a channel's rate differs from the TV's.", k.FRAME_RATE, choices<FrameRateMatch>(), s.frameRate),
                optItem(opts, "Sound after a frame-rate switch", "How long a film waits after the TV switches rate before its sound starts. Some TVs and sound systems (over HDMI ARC especially) need a few seconds to pick the sound back up; too short and a film can start silent. Only used when the TV actually switches.", io.github.petebutty.viewarr.ui.theme.UiOpts.AFR_SOUND_DELAY),
                item("Aspect ratio", "How the picture fills the screen when its shape doesn't match the TV.", k.PICTURE_SIZE, choices<PictureSize>(), s.pictureSize),
                item("Deinterlacing", "Smooths combing lines on older TV recordings and broadcasts (mpv).", k.DEINTERLACE, choices<Deinterlace>(), s.deinterlace),
            ),
        ),
        SettingCategory(
            "Audio", "Language, surround sound and volume.",
            listOf(
                item("Audio language", "The soundtrack picked when a film has several.", k.AUDIO_LANG, choices<AudioLanguage>(), s.audioLanguage),
                item("Audio passthrough", "Off: the box decodes Dolby / DTS itself (films and live TV). On: it's sent on undecoded, for an AV receiver or soundbar that decodes it; this can fix stuttering sound on weak boxes. In Multi-view, moving the sound back to the first window then takes a moment.", k.PASSTHROUGH, choices<Passthrough>(), s.passthrough),
                item("Downmix to stereo", "Stereo mixes surround down to two speakers, so speech isn't too quiet on TV speakers.", k.DOWNMIX, choices<Downmix>(), s.downmix),
                item("Night mode", "Evens out loud and quiet parts: quieter explosions, clearer speech (mpv).", k.NIGHT, choices<NightMode>(), s.nightMode),
                item("Volume boost", "Louder than normal, for quiet films (mpv).", k.VOLUME_BOOST, choices<VolumeBoost>(), s.volumeBoost),
                item("Audio sync", "If voices are out of step with lips, move the sound earlier or later (mpv).", k.AUDIO_DELAY, choices<AudioDelay>(), s.audioDelay),
            ),
        ),
        SettingCategory(
            "Subtitles", "When subtitles show, and how they look.",
            listOf(
                item("Show subtitles", "Forced only shows the bits in another language (signs, foreign dialogue).", k.SUBS, choices<SubtitleMode>(), s.subtitles),
                item("Subtitle language", "The subtitle language picked when there are several.", k.SUB_LANG, choices<SubtitleLanguage>(), s.subtitleLanguage),
                item("Subtitle size", "How big subtitles are.", k.SUB_SIZE, choices<SubtitleSize>(), s.subtitleSize),
                item("Subtitle colour", "The colour of the subtitle text.", k.SUB_COLOUR, choices<SubtitleColour>(), s.subtitleColour),
                item("Subtitle background", "A dark box behind subtitles, easier to read on bright scenes.", k.SUB_BACKGROUND, choices<SubtitleBackground>(), s.subtitleBackground),
            ),
        ),
        // Where Play looks, in turn: every place in your order, each on or off (2026-11-24: entirely the user's choice).
        // Hold OK → Move (or Right) picks one up, Up / Down move it; OK switches it on / off (one always stays on).
        SettingCategory(
            "Play order", "Where Play looks for a film or episode, in this order, playing the first that works. Within each, the copy that suits this TV best goes first. Switched off: Play skips it, but holding OK on Play (or on an episode) still lists it. One always stays on.",
            io.github.petebutty.viewarr.ui.media.PlayOrder.let { po ->
                val ordered = po.ordered()
                ordered.mapIndexed { i, src ->
                    onOffItem(src.label, "${i + 1} of ${ordered.size}  ·  ${src.about}  ·  Hold OK: move", po.on(src),
                        reorder = { delta -> po.moved(src, delta)?.let { appearance.setBarOrder(po.KEY, it) } },
                    ) { on -> if (on || po.current().any { it != src }) appearance.setTitlePart("play:${src.id}", on) }
                }
            },
        ),
        SettingCategory(
            "Streams", "Quality, Plex and addon streams.",
            listOf(
                item("Addon streams", "Choose from the list yourself, or let Viewarr start the best cached stream within your quality limit.", k.STREAM_PICK, choices<StreamPick>(), s.streamPick),
                item("Cached streams only", "Leave out Usenet and torrent streams that aren't instant (marked ⚡ by your addon), in the lists and when Viewarr picks. Plain web streams always stay.", k.CACHED_ONLY, choices<CachedOnly>(), s.cachedOnly),
                item("Try the next stream", "If the addon stream Viewarr picked fails, or hasn't started after 20 seconds, the next one plays instead (up to 3 more). The built-in player only.", k.STREAM_FALLBACK, choices<StreamFallback>(), s.streamFallback),
                optItem(opts, "Remote server quality limit", "The biggest film or episode file Viewarr picks from a server outside your house (a friend's Plex, Jellyfin over the internet). Automatic: what this box's own connection plays smoothly, learned from what you watch. A bigger copy is only picked when there's nothing smaller, and Play from marks it. A copy on a server in your house always comes first and is never limited. (Automatic: until a film from outside has been played, Viewarr times a short download from Cloudflare's speed test, at most once a day and only when it has an outside copy to choose.)", UiOpts.AWAY_MAX_MBPS),
                optItem(opts, "Remote playback signal", "While a film plays from outside your house (an addon or a server elsewhere), this box tells your Dispatcharr server once a minute, for a script there that slows downloads meanwhile. It says only that one is playing and this box's speed, never what. Off: nothing is sent. Only useful if you have such a script.", UiOpts.STREAM_SIGNAL),
                item("Addon quality limit", "Addon streams above this are listed last and never auto-picked. Match the TV works out 4K or 1080p for you.", k.MAX_RES, choices<MaxResolution>(), s.maxResolution),
                item("Plex conversion quality", "Original plays the file itself and converts only if the TV can't. Lower settings always convert, for slow Wi-Fi.", k.PLEX_QUALITY, choices<PlexQuality>(), s.plexQuality),
                item("Buffer size", "How much video is loaded ahead. Large helps on patchy internet; small helps boxes with little memory.", k.BUFFER, choices<BufferSize>(), s.buffer),
            ),
        ),
        SettingCategory(
            "Auto-play match", "Which addon stream Viewarr starts when it picks one itself: switch rules on and sort them, the most important first. Otherwise the usual order (instant first, then the highest resolution).",
            streamRuleItems(s.streamRules) { vm.setText(k.STREAM_RULES, it) },
        ),
        SettingCategory(
            "Episodes", "Watching shows: skipping intros and credits, and the next episode.",
            listOf(
                item("Skip intros", "A Skip intro button (OK skips it), skipped by itself (with a moment to go back), or off. Where the intro is comes from Plex, Jellyfin or Emby when they marked it, otherwise from online databases (addons, IPTV…; only the title's id and episode are sent).", k.SKIP_INTRO, choices<SkipMode>(), s.skipIntro),
                item("Skip credits", "When the credits start (where they're marked): a Next episode button (OK plays it straight away; a film just ends), moved on by itself, or off. From the same places as the intros. This is about the credits only: Play next episode automatically (below) is what carries on when an episode reaches its end.", k.SKIP_CREDITS, choices<SkipMode>(), s.skipCredits),
                item("Play next episode automatically", "When an episode reaches its end, the next one plays, whatever Skip credits is set to. Near the end (as the credits start, if they're marked) a countdown card shows it: OK plays it now, Back hides the card. With this off, a \"Play next episode?\" card shows when the episode ends: OK plays it, Back closes it.", k.AUTO_NEXT, choices<AutoNext>(), s.autoNext),
                optItem(opts, "After a film or episode", "When a film or episode ends with nothing playing next, or you stop it: stay where you were (its page, or wherever you started it), or back to live TV on the channel you were watching. An episode with another after it goes on to that instead when Play next episode automatically is on. (What Back does is set in Remote buttons → Back.)", UiOpts.AFTER_FILM),
                // (No "Keep playing after Home" any more: Android's small window couldn't be reached or closed from the Android home screen with a remote. 2026-12-01.)
                optItem(opts, "Hide spoilers", "Episodes you haven't watched (or started) don't show their picture or story: on a show's page, its episode list and the next episode card. The show's own picture stands in. Episode names still show.", UiOpts.HIDE_SPOILERS),
                optSlider(opts, "Next episode countdown", "How long the countdown runs before the next episode plays (Left / Right, 5 seconds at a time). It starts with the credits, or that long before the end, and always finishes before the episode does. No wait: straight on.", UiOpts.UP_NEXT_S, AppColors.palette.upNextSeconds / 5),
            ),
        ),
        SettingCategory(
            "Live TV", "Watching live channels.",
            listOfNotNull(
                optItem(opts, "Select the mini player", "At the edge of a page, pressing towards the picture in the corner (live TV or a film) highlights it: Full screen or Close. Holding Back gives the same choice anywhere. Off: only hold Back.", UiOpts.CORNER_FOCUS).locked(lowLock),
                optItem(opts, "Up / Down buttons", "What Up / Down do on full-screen live TV (Channel + / − always change channel). Change channel: straight to the next one (Channel change delay, below). Browse: the info bar shows the next channels and what's on while the picture stays put; OK changes to the one shown, or it changes by itself once you stop (Browse: change after, below). Back stays where you were.", UiOpts.LIVE_UPDOWN),
                optItem(opts, "Browse: change after", "Browsing in the info bar, with Up / Down set to \"changes when you stop\" (or a button set to \"Next channel in the info bar\" in Remote buttons): how long to rest on a channel before it changes. OK changes straight away; Back stays on the one you were watching.", UiOpts.BROWSE_DELAY),
                // (From Remote buttons → Other buttons: the two delays side by side, 2026-11-30.)
                optSlider(opts, "Channel change delay", "Changing channel straight away (Up / Down set to Change channel, or Channel + / −): how long one has to stay chosen before Viewarr asks for its stream (Left / Right, a tenth of a second at a time), so passing quickly over channels doesn't use up your provider's connections. No wait: every channel starts at once.", UiOpts.ZAP_DELAY, io.github.petebutty.viewarr.ui.theme.AppColors.palette.zapDelayMs.toInt() / 100),
                optItem(opts, "\"All channels\" group", "The first entry in the channel groups. Hidden: just your own groups, and the guide opens on the first of them.", UiOpts.GROUP_ALL),
                optItem(opts, "TV guide days ahead", "How far ahead the guide reaches. Most guides list 4 to 7 days; more days take a little longer to fetch and more room on the box. Changes at the next guide refresh (Refresh channels & guide does it now).", UiOpts.GUIDE_DAYS),
                optItem(opts, "TV guide refresh", "How often the TV guide is fetched again from your server while Viewarr is open (and when it starts). Only when I ask: just when you use Refresh channels & guide.", UiOpts.GUIDE_REFRESH),
                SettingItem(
                    "TV guide time offset",
                    "When this source's TV guide is hours out (another time zone, summer time got wrong): every programme moved earlier or later, in the guide, the info bar, reminders, recordings and catch-up. Only some channels out? Hold OK on one in the guide → EPG offset. The listings slide straight away (nothing is fetched again).",
                    ShiftChoice.all,
                    ShiftChoice.all.firstOrNull { it.min == shiftNow } ?: ShiftChoice.all.minBy { abs(it.min - shiftNow) },
                    // (Left / Right, half an hour at a time, −10 to +10 hours.)
                    slider = true,
                ) { c -> guideVm.setSourceShiftMin((c as ShiftChoice).min) },
                onOffItem(
                    "Tidy group names",
                    "Channel group names without the marks providers add: \"UK| SKY SPORTS FHD\" shows as \"SKY SPORTS\". Choose which marks go in Group name clean-up below. Only the names shown change.",
                    GroupNames.tidy,
                ) { on -> appearance.setTitlePart(GroupNames.TIDY_KEY, !on) },
                optItem(opts, "Inactivity timeout", "After this long without a button press, live TV asks whether you're still there and stops if nobody answers within a minute (frees a provider connection when the TV's left on).", UiOpts.STILL_WATCHING),
                *(if (io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) arrayOf(optItem(opts, "App opens on", "What Previewarr shows when it opens: its home screen; the TV guide; the channel you watched last, full screen; or the TV guide with the channel you watched last playing in its preview. Back from live TV still goes to the home screen, and so do the Home button and closing another app.", UiOpts.LAUNCHER_START),
                    optItem(opts, "Live TV opens", "What the home screen's Live TV tile opens: the TV guide; the channel you watched last, full screen; or the TV guide with the channel you watched last playing in its preview. (Just the TV guide until you've watched a channel.)", UiOpts.LIVE_TV_OPENS)) else emptyArray()),
                // Best stream first: the Viewarr plugin's alone (one place, for the house: 2026-12-08).
                *pluginBestStreamItems().toTypedArray(),
                optItem(opts, "Time shift", "Pause, rewind and fast-forward live TV from a buffer on your server (Viewarr plugin). Any channel can be paused, rewound and fast-forwarded, not only ones with catch-up. While you watch, the server keeps the last couple of hours of the channel (shared with other TVs on it, no extra provider connection); live TV plays as usual until you pause or rewind. Further back than the server's buffer, catch-up takes over where the channel has it. Off: catch-up only, as without the plugin. The server's own switch and how far back it keeps are in the Viewarr plugin's settings (Dispatcharr plugins, admins).", UiOpts.SERVER_TIMESHIFT).takeIf { io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_TIMESHIFT) },
                optItem(opts, "Event channels: only with a listing", "A channel in an event group (TNT events, live football slots, pay-per-view…) is listed only while the guide has something on it now or starting within 24 hours, and a group of nothing but empty event channels is left out altogether. The Viewarr plugin picks the event groups when it's running; without it, Viewarr spots them by their names. Reminders, recordings, links and the Sports page still reach them. Off: every event channel, all the time. Club TV channels always show.", UiOpts.EVENT_ONLY_LISTED).takeIf { io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_EVENTS) },
                // Reports (hold OK on a channel → Report a problem): the plugin's changes with Undo, guides to pick, this TV's own.
                SettingItem("Reports", "Problems reported from the TVs in the house (hold OK on a channel → Report a problem): what the Viewarr plugin on Dispatcharr changed from them (admins can undo each one), channels that still need the right guide picked, and this TV's own reports. Without the plugin, reports are kept on this TV.",
                    emptyList(), PlainChoice("OK: open"), action = { SettingsJump.reports = true }, onSelect = {}),
                // Dispatcharr's TV guide sources (admins only: ui/settings/GuideSourcesPanel.kt).
                guideSourcesItem(),
            ),
        ),
        // Tidy group names: which marks are left out.
        SettingCategory(
            "Group name clean-up", "With Tidy group names on (Live TV → Channel groups): the marks left out of channel group names. Switch one off to keep it.",
            GroupNames.words.map { w -> onOffItem(w, "On: \"$w\" is left out of group names", GroupNames.removes(w)) { on -> appearance.setTitlePart(GroupNames.wordKey(w), on) } },
        ),
        // Viewarr's rows on the TV's home screen (Projectivy, Google's launcher): each switched on becomes a row there
        // (HomeRows). Channel groups first, then the Movies and Shows pages' own rows by where they come from.
        SettingCategory(
            "Home screen rows", "Put Viewarr's rows on your TV's home screen: a channel group (each card opens that channel), or any row from Movies and Shows (each card opens that title). After switching one on, your launcher may ask to show the row, or list it in its own settings (in Projectivy: its Settings → Channels).",
            guideVm.realGroups.map { g ->
                onOffItem("Live TV · " + io.github.petebutty.viewarr.ui.common.GroupNames.display(g.name), "A row of this group's channels, with what's on now  ·  ${g.channelCount} channels (the first 15)",
                    io.github.petebutty.viewarr.data.media.HomeRows.isOn(g.name)) { on ->
                    // (Kept as a part that's present when on; the row itself is made or removed within a few seconds.)
                    appearance.setTitlePart(io.github.petebutty.viewarr.data.media.HomeRows.PART + g.name.trim().lowercase(), !on)
                    guideVm.refreshHomeRows()
                }
            } + listOfNotNull(androidHomeApprovalItem(), SettingItem("Add every Just added row", "Every streaming service's Just added rows (films and shows) onto the home screen at once, in order: Netflix, Prime Video, Disney+ and so on.",
                listOf(PlainChoice("OK: add")), PlainChoice("OK: add"), action = { guideVm.addJustAddedRows() }, onSelect = {}).takeIf { io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_JUST) }) +
                homeScreenMediaRows(appearance) { guideVm.refreshHomeRows() },
        ),
        // Live now: which channel groups it searches (2026-11-17: the user picks them). Starting ticks: the event
        // feeds' groups and sporty-named ones.
        SettingCategory(
            "Live now groups", "The channel groups Live now looks through for live sport. To start with: your event channels' groups and any group whose name sounds like sport. Switch on a group it missed, or off one you don't want.",
            guideVm.realGroups.map { g ->
                onOffItem(io.github.petebutty.viewarr.ui.common.GroupNames.display(g.name), "On: Live now looks through this group  ·  ${g.channelCount} channels", guideVm.liveGroupOn(g.name)) { on ->
                    val k = g.name.trim().lowercase()
                    appearance.setTitlePart("lngrp:" + (if (on) "-" else "+") + k, true)
                    appearance.setTitlePart("lngrp:" + (if (on) "+" else "-") + k, false)
                }
            },
        ).takeIf { io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_LIVE) },
        // Live now: the teams, leagues and sports it's limited to, searched for and added (the old per-sport and
        // per-league switches are gone; 2026-11-19).
        liveNowCategory(liveNowList).takeIf { io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_LIVE) },
        // Notifications: everything Viewarr pops up by itself, all off with one switch, or each kind.
        SettingCategory(
            "Notifications", "Everything Viewarr shows by itself. Off: nothing pops up at all. On: choose each kind below.",
            buildList {
                val n = io.github.petebutty.viewarr.ui.common.Notify
                // (A present title part = on here: everything starts off. See Notify.)
                add(onOffItem("Show notifications", "Off: nothing pops up at all. On: choose each kind below.", !AppColors.palette.shows(n.ON)) { on -> appearance.setTitlePart(n.ON, !on) })
                if (!AppColors.palette.shows(n.ON)) {
                    val sa = io.github.petebutty.viewarr.data.sports.ScoreAlerts
                    val modes = sa.modes.map { PlainChoice(it) }
                    // (Switched off in the Viewarr plugin: score alerts are off for the house.)
                    if (io.github.petebutty.viewarr.data.sync.ServerSports.available(io.github.petebutty.viewarr.data.sync.ServerSports.F_ALERTS)) add(SettingItem("Score alerts", "Goals, kick-offs and results for the teams and leagues you choose, and where they show. With the Viewarr plugin, the server checks for the whole house; without it, each TV checks for itself while it's on. Which kinds, and per team: Live TV → Sport.",
                        modes, modes.first { it.label == sa.mode }) { c -> sa.partsFor(c.label).forEach { (k, v) -> appearance.setTitlePart(k, v) } })
                    add(onOffItem("Reminders", "A card when something you set a reminder for (a programme or a game) is about to start.", !AppColors.palette.shows(n.REMINDERS)) { on -> appearance.setTitlePart(n.REMINDERS, !on) })
                    if (!AppColors.palette.shows(n.REMINDERS)) add(optItem(opts, "Remind me", "How early the reminder comes up: when it starts, or 2, 5, 10 or 15 minutes before.", io.github.petebutty.viewarr.ui.theme.UiOpts.REMIND_LEAD))
                    add(onOffItem("Update available", "Checks for a new version when the app opens or comes back on screen (at most every 30 minutes) and shows a card when one is out. Off: no checks by themselves; Check for updates in Updates still works.", !AppColors.palette.shows(n.UPDATES)) { on -> appearance.setTitlePart(n.UPDATES, !on) })
                    add(onOffItem("What's new", "A card once after an update with what changed. The changelog in About still has it.", !AppColors.palette.shows(n.WHATS_NEW)) { on -> appearance.setTitlePart(n.WHATS_NEW, !on) })
                    add(onOffItem("Reports from the house", "A quiet card when the Viewarr plugin changes a channel from someone's report (admins: OK undoes it), or a wrong-guide report needs someone to pick the right guide (the person who reported it, and admins).", !AppColors.palette.shows(n.REPORTS)) { on -> appearance.setTitlePart(n.REPORTS, !on) })
                    // Seerr's requests (data/media/SeerrWatch): a banner at the top for 7 seconds, over whatever's on.
                    add(onOffItem("Requests: ready to watch", "With Seerr set up: a banner when something that was requested has arrived on your server. Checked every 2 minutes while the app is running.", !AppColors.palette.shows(n.SEERR_READY)) { on -> appearance.setTitlePart(n.SEERR_READY, !on) })
                    add(onOffItem("Requests: started downloading", "A banner when something that was requested starts to download.", !AppColors.palette.shows(n.SEERR_DOWNLOADING)) { on -> appearance.setTitlePart(n.SEERR_DOWNLOADING, !on) })
                    add(onOffItem("Requests: waiting for approval", "A banner when someone else asks for something that needs approving (a Seerr sign-in that sees other people's requests: its API key or an admin).", !AppColors.palette.shows(n.SEERR_PENDING)) { on -> appearance.setTitlePart(n.SEERR_PENDING, !on) })
                    // Previewarr: the box's own notifications (ui/launcher/BoxNotifications). The bell and its list need no
                    // switch; this is the card when a new one arrives.
                    if (io.github.petebutty.viewarr.BuildConfig.LAUNCHER) add(onOffItem("This box's notifications", "A card when Android or another app on the box posts a notification (an update, storage running low, a finished download). The bell on the home screen lists them either way, once Previewarr is allowed to see them: Notifications in quick settings says how.", !AppColors.palette.shows(n.BOX)) { on -> appearance.setTitlePart(n.BOX, !on) })
                    // New episodes of the shows you follow (data/media/FollowedShows), and the shows followed.
                    val fs = io.github.petebutty.viewarr.data.media.FollowedShows
                    add(onOffItem("New episodes", "A card when a new episode of a show you follow is in your library (checked when Viewarr opens and every 3 hours), and the episode on the Android home screen's Play next row for a week. Follow a show with the bell on its page.", !AppColors.palette.shows(n.NEW_EPISODES)) { on -> appearance.setTitlePart(n.NEW_EPISODES, !on) })
                    if (!AppColors.palette.shows(n.NEW_EPISODES)) {
                        add(onOffItem("Follow shows you're watching", "Shows in your Continue watching in the last two months are followed without you asking. Off: only the shows you follow yourself.", fs.autoOn()) { on -> appearance.setTitlePart(fs.AUTO_OFF, on) })
                        // One row for them all (a switch per show made a long list): OK opens them ticked, untick to stop following.
                        val shows = fs.followed()
                        if (shows.isNotEmpty()) add(SettingItem("Followed shows",
                            "The shows you get new-episode cards for. OK: the list, untick any to stop following them (the bell on a show's page follows it again).",
                            emptyList(), PlainChoice(if (shows.size == 1) "1 show" else "${shows.size} shows"), action = { followedOpen = true }, onSelect = {}))
                    }
                }
            },
        ),
        // Low-memory mode: no trailer previews (a second player while you browse): locked.
        // YouTube videos played in the app (the Viewarr Tube plugin): only with it installed (an empty section isn't shown).
        SettingCategory(
            "YouTube", "YouTube videos played here (the Viewarr Tube plugin): their resolution, and skipping the parts the SponsorBlock community marked.",
            if (!io.github.petebutty.viewarr.data.youtube.YouTubeEngine.here) emptyList() else listOf(
                item("Resolution", "The highest resolution YouTube videos start in. Best for this TV picks it for you; a lower one saves data on a slow or capped connection. Change it for one video from Audio & subtitles → Resolution.",
                    k.YT_QUALITY, choices<io.github.petebutty.viewarr.data.settings.YouTubeQuality>(), s.youtubeQuality),
                item("Play the next video automatically", "When a video ends, the one YouTube lines up after it plays (its first recommendation if it names none). Off: the video closes at its end.",
                    k.YT_AUTOPLAY, choices<io.github.petebutty.viewarr.data.settings.AutoNext>(), s.youtubeAutoplay),
            ) + io.github.petebutty.viewarr.data.youtube.YouTubeSkips.kinds.map { kind ->
                val key = io.github.petebutty.viewarr.data.youtube.YouTubeSkips.key(kind.id)
                val now = s.youtubeSkips[kind.id] ?: kind.default
                SettingItem(kind.title, kind.about + " Skip it by itself, show a Skip button, or leave it.", choices<SkipMode>(), now) { vm.set(key, it) }
                    .also { it.changed = now != kind.default; it.default = kind.default }
            },
        ),
        SettingCategory(
            "Trailers", "YouTube trailers for films and shows, and YouTube in search.",
            listOf(
                // (In the order you'd set them: on, where, when, then the big panel. 2026-11-18: they were muddled.)
                item("Trailer previews", "When you rest on a poster in Movies or Shows, its trailer plays.", k.TRAILER_PREVIEW, choices<TrailerPreview>(), s.trailerPreview),
                item("Trailer delay", "How long to rest on a poster before its trailer starts.", k.TRAILER_DELAY, choices<TrailerDelay>(), s.trailerDelay),
                item("Trailer sound", "Off plays previews silently. The Trailer button on a title page always has sound.", k.TRAILER_SOUND, choices<TrailerSound>(), s.trailerSound),
            ).map { it.locked(lowLock) } + listOf(
                optItem(opts, "YouTube in search", "Search shows a row of YouTube videos for what you typed (no account needed), played in SmartTube or the YouTube app, then More on YouTube for the full results. Also Search in … for other apps on this box that take a search. Off: none of these.", UiOpts.SEARCH_YOUTUBE),
            ),
        ),
        SettingCategory(
            "Music", "Now Playing: the artwork, lyrics, the visualiser and the screensaver.",
            listOf(
                optItem(opts, "Lyrics", "The words on Now Playing, following the song when they're timed (from your Navidrome).", UiOpts.MUSIC_LYRICS),
                optItem(opts, "Lyrics from LRCLIB", "When your server has no lyrics for a song, look on LRCLIB, the free lyrics library. Only the song's artist, title, album and length are sent.", UiOpts.MUSIC_LRCLIB),
                optItem(opts, "Album artwork", "How Now Playing shows the album: its cover, a vinyl record with the cover as its label, a CD printed with it, a round cover, or a cover with a reflection. Records and CDs turn while the music plays.", UiOpts.MUSIC_ART),
                optItem(opts, "Visualiser", "How the music is drawn on Now Playing and the now-playing bar.", UiOpts.MUSIC_VIS),
                optItem(opts, "Screensaver", "With music playing and no button pressed for a while, Now Playing comes up big with the artwork and lyrics. Any button puts things back.", UiOpts.MUSIC_SAVER),
            ),
        ),
        SettingCategory(
            "Troubleshooting", "Tools for when something doesn't play right.",
            listOf(
                optItem(opts, "Touch controls", "On a tablet or phone: tap, long press and swipe work as well as a remote, the players' buttons are drawn finger-sized, and the app fills the screen. Automatic: on when the device has a touch screen and isn't a TV. On or Off: decide yourself, if a device is taken for the wrong kind. A TV box is left exactly as it was.", UiOpts.TOUCH),
                // Locked and uploaded only on Send; the code it gives is what to share in Discord.
                SettingItem("Send a report", "Something not working? This sends what Viewarr was doing to the developer, with passwords, keys, addresses and names taken out, and gives you a short code to share in Discord.",
                    listOf(PlainChoice("")), PlainChoice(""), action = { ReportUi.noteMode = false; ReportUi.open = true }, onSelect = {}),
                // Just a message (no log): a bug that doesn't need one, or an idea.
                SettingItem("Send a note", "Found a bug that doesn't need a log, or have an idea? Write a message to the developer and get a short code to share in Discord.",
                    listOf(PlainChoice("")), PlainChoice(""), action = { ReportUi.noteMode = true; ReportUi.open = true }, onSelect = {}),
                item("Playback statistics", "Shows the video and audio format, decoder and dropped frames while playing.", k.STATS, choices<StatsOverlay>(), s.stats),
                optItem(opts, "Low-memory mode", "For boxes with 1–2 GB. Turns off the heavy extras across the app (box-made seek previews, guide pictures, logos, artwork, trailers, multi-view, extra ratings); their settings show as locked until it's off. Try it if Viewarr is slow or closes." + (if (io.github.petebutty.viewarr.WeakBox.weak) " Suggested for this box (${io.github.petebutty.viewarr.WeakBox.reason})." else ""), UiOpts.LOW_MEMORY),
                // Settings codes: this TV's settings to another, or a tester's onto yours (SettingsCodeUi.kt).
            ) + settingsCodeItems(),
        ),
    )
    return categories
}

/**
 * What the Playback page lists, as SettingsMap lays it out (keep the two in step). Subtitles' look, the player
 * controls' size and Now Playing's look are on Appearance, Live TV has its own page, and Show playback info and
 * Low-memory mode are under Troubleshooting, so this Reset leaves them alone.
 */
private val PlaybackKeys = PlaybackStore.run {
    listOf(
        ENGINE, VIDEO_VIEW, RESUME, MPV_DECODING, FRAME_RATE, PICTURE_SIZE, DEINTERLACE,
        AUDIO_LANG, PASSTHROUGH, DOWNMIX, NIGHT, VOLUME_BOOST, AUDIO_DELAY, SUBS, SUB_LANG,
        STREAM_PICK, CACHED_ONLY, STREAM_FALLBACK, MAX_RES, PLEX_QUALITY, BUFFER, STREAM_RULES,
        SKIP_INTRO, SKIP_CREDITS, AUTO_NEXT, TRAILER_PREVIEW, TRAILER_DELAY, TRAILER_SOUND,
    )
    // (Not the YouTube resolution or its skips: they're under System → Plugins → Viewarr Tube now, not this page.)
}
private val PlaybackOpts = UiOpts.run {
    // (The next episode countdown's older form, UP_NEXT, too: it's read when the newer one isn't set.)
    listOf(FILM_TIME_RIGHT, CONTROLS_TIME, SEEK_PREVIEWS, PLAY_ORDER, STREAM_BADGES, AFTER_FILM, UP_NEXT_S, UP_NEXT, HIDE_SPOILERS, MUSIC_LRCLIB, SEND_TO_TRAKT,
        // (Its Advanced and Streams rows too: Reset left Tunnelled playback on, the one most likely to need undoing.)
        TUNNEL, AFR_SOUND_DELAY, AWAY_MAX_MBPS, STREAM_SIGNAL)
}

/** The Playback page's Reset: what it lists back to how a fresh install has it. */
fun playbackReset(vm: PlaybackSettingsViewModel, opts: UiOptsViewModel, appearance: AppearanceViewModel) {
    vm.resetKeys(PlaybackKeys)
    opts.reset(PlaybackOpts)
    // Play order: the standard order, every place on.
    val po = io.github.petebutty.viewarr.ui.media.PlayOrder
    appearance.setBarOrder(po.KEY, io.github.petebutty.viewarr.ui.media.PlayOrder.Source.entries.map { it.id })
    io.github.petebutty.viewarr.ui.media.PlayOrder.Source.entries.forEach { appearance.setTitlePart("play:${it.id}", true) }
}

/**
 * Settings → Live TV → Home screen rows: the Movies and Shows pages' rows (as those pages have them loaded), each a
 * switch, sorted IPTV, Library, Catalogue. A name used twice gets the page's name of its source, then a number.
 */
@Composable
private fun homeScreenMediaRows(appearance: AppearanceViewModel, changed: () -> Unit): List<SettingItem> {
    val out = ArrayList<Triple<String, String, SettingItem>>()
    val order = listOf("IPTV", "Library", "Catalogue")
    for (type in io.github.petebutty.viewarr.data.media.MediaType.entries) {
        val vm: io.github.petebutty.viewarr.ui.media.MediaViewModel = hiltViewModel(key = "media-${type.name}")
        // (Loaded here too: the Shows page's rows were only listed once that page had been opened, so its "Just added"
        // and other rows were missing. 2026-11-20.)
        androidx.compose.runtime.LaunchedEffect(type) { vm.load(type) }
        val rows = vm.editableRows.collectAsStateWithLifecycle().value.first.map { it.first }
        val page = if (type == io.github.petebutty.viewarr.data.media.MediaType.Movie) "Movies" else "Shows"
        for (row in rows) {
            val kind = io.github.petebutty.viewarr.data.media.HomeRows.kindOf(row.id)
            val name = "$kind · $page · " + listOfNotNull(row.groupName?.takeIf { it.isNotBlank() && !row.title.contains(it, ignoreCase = true) }, row.title).joinToString(" · ")
            val part = io.github.petebutty.viewarr.data.media.HomeRows.mediaPart(type, row.id)
            out += Triple(kind, name, onOffItem(name, "A row of these titles on the home screen (the first 15), refreshed once a day.",
                io.github.petebutty.viewarr.data.media.HomeRows.isOn(type, row.id)) { on -> appearance.setTitlePart(part, !on); changed() })
        }
    }
    // (Same name twice: numbered, so each stays its own row in the list.)
    val seen = HashMap<String, Int>()
    return out.sortedBy { order.indexOf(it.first) }.map { (_, name, item) ->
        val n = (seen[name] ?: 0) + 1; seen[name] = n
        if (n == 1) item else SettingItem("$name ($n)", item.description, item.choices, item.current, onSelect = item.onSelect)
    }
}

/** The shows followed for new-episode cards, all ticked: untick any and Done stops following them. */
@Composable
private fun FollowedShowsPopup(onClose: () -> Unit, appearance: AppearanceViewModel = hiltViewModel()) {
    val fs = io.github.petebutty.viewarr.data.media.FollowedShows
    val shows = remember { fs.followed() }
    // (Two shows with the same name get a number, so each line is one show.)
    val labels = remember(shows) {
        val seen = mutableMapOf<String, Int>()
        shows.map { sh -> val n = (seen[sh.title] ?: 0) + 1; seen[sh.title] = n; if (n == 1) sh.title else "${sh.title} ($n)" }
    }
    TickPopup("Followed shows", "Untick a show to stop following it.", labels, labels, onDone = { kept ->
        shows.forEachIndexed { i, sh -> if (labels[i] !in kept) fs.unfollowParts(sh.key).forEach { (part, v) -> appearance.setTitlePart(part, v) } }
        onClose()
    }, onClose = onClose)
}
