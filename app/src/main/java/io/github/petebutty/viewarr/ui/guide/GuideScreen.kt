package io.github.petebutty.viewarr.ui.guide

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import io.github.petebutty.viewarr.ui.common.remoteGestures
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.lazy.LazyListState
import io.github.petebutty.viewarr.ui.common.marqueeSteps
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import io.github.petebutty.viewarr.data.settings.ChannelKeys
import io.github.petebutty.viewarr.data.settings.GuideLeft
import io.github.petebutty.viewarr.data.settings.LocalRemote
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.dvr.DvrRecording
import io.github.petebutty.viewarr.data.dvr.DvrState
import io.github.petebutty.viewarr.data.local.ChannelListItem
import io.github.petebutty.viewarr.data.local.GuideProgram
import io.github.petebutty.viewarr.data.repository.SyncState
import io.github.petebutty.viewarr.ui.common.Badge
import io.github.petebutty.viewarr.ui.common.GroupNames
import io.github.petebutty.viewarr.ui.common.NewsTicker
import io.github.petebutty.viewarr.ui.common.RemoteAction
import io.github.petebutty.viewarr.ui.common.RemoteKeys
import io.github.petebutty.viewarr.ui.common.Ticker
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Dates
import io.github.petebutty.viewarr.ui.theme.Tokens
import io.github.petebutty.viewarr.ui.theme.UiOpts
import io.github.petebutty.viewarr.ui.theme.Wallpaper
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import coil.compose.AsyncImage
import java.time.Instant
import java.time.ZoneId

// (200, was 230: 2026-11-20, "narrow the channel row a little"; the space goes to the programmes.)
// (Wider with both the number and the logo shown: names were cut short, "BBC One Scotl…". Without one of them the
// name has the room that part left.)
private val ChannelColumn get() = if (AppColors.palette.showNumbers && AppColors.palette.channelLogos) 228.dp else 200.dp
// (36: ten whole rows on a 1080p-shaped screen at the usual text size; at 38 the tenth was cut in half. 2026-11-19.)
// Settings → Appearance → TV guide → Channel rows: how many fit under the top panel (2026-11-20). 10 is 36 high.
private val RowHeight get() = when (AppColors.palette.opt(UiOpts.GUIDE_ROWS)) { 1 -> 30.dp; 2 -> 40.dp; 3 -> 45.dp; else -> 36.dp }
/** The least room the guide panel's middle (title, times, synopsis) is given before the side column gives way. */
private val MIDDLE_MIN = 340.dp
private const val PAGE = 7

/**
 * The programme names drawn on the grid, in the app's font (Settings → Appearance → Font; read from the text style
 * AppRoot provides: a fixed style here ignored it and the guide alone stayed in the standard font).
 */
@Composable
private fun rememberCellText(): TextStyle {
    val font = LocalTextStyle.current.fontFamily
    // (Customise guide → Guide text colour.)
    val colour = io.github.petebutty.viewarr.ui.theme.GuideColours.text
    return remember(font, colour) { TextStyle(color = colour, fontSize = 13.sp, fontFamily = font) }
}

/** The guide's styles (GuideStyles) and its cache of laid-out names, made again only when a style changes. */
@Composable
private fun rememberGuideTexts(textMeasurer: TextMeasurer): GuideTexts {
    val cell = rememberCellText()
    val onAccent = AppColors.OnSelection
    // The channel tiles' names and numbers: the app's own text style, as the text components there had.
    val base = LocalTextStyle.current
    val primary = AppColors.TextPrimary
    val secondary = AppColors.TextSecondary
    return remember(textMeasurer, cell, onAccent, base, primary, secondary) {
        val focused = cell.copy(fontWeight = FontWeight.SemiBold)
        val name = base.merge(TextStyle(color = cell.color, fontSize = 13.sp, fontWeight = FontWeight.Normal))
        val number = base.merge(TextStyle(color = secondary, fontSize = 13.sp))
        GuideTexts(textMeasurer, GuideStyles(
            cell = cell,
            cellOnAccent = focused.copy(color = onAccent),
            cellGone = cell.copy(color = cell.color.copy(alpha = 0.5f)),
            name = name,
            nameSelected = name.copy(fontWeight = FontWeight.SemiBold),
            number = number,
            numberSelected = number.copy(color = primary),
        ))
    }
}

private val timeFormat get() = Dates.time
private val dateFormat get() = Dates.dayTime
private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())

@Composable
fun GuideScreen(
    vm: GuideViewModel,
    recordings: List<DvrRecording> = emptyList(),
    /** What's playing: live on this channel, or this catch-up programme. Drawn with an accent outline. */
    playingChannelId: Int? = null,
    playingCatchupRowId: Long? = null,
    serverUrl: String,
    focusRequester: FocusRequester,
    focusEnabled: Boolean,
    onOpenMenu: () -> Unit,
    onSelect: (ChannelListItem, GuideProgram?) -> Unit,
    onLongSelect: (ChannelListItem, GuideProgram?) -> Unit = { _, _ -> },
    /**
     * Up / Down with nowhere further to go (End of a list → Stop, or a held button at the end): a film's picture in the
     * corner takes the highlight (true: it did).
     */
    onPastEnd: (up: Boolean) -> Boolean = { false },
) {
    // (Redrawn when a guide offset changes: the marks in the channel column.)
    vm.shiftVersion.collectAsStateWithLifecycle().value
    val okPending = remember { mutableStateOf(false) }
    val remote = LocalRemote.current
    val realChannels by vm.channels.collectAsStateWithLifecycle()
    // (Stand-ins while a shared look's screenshots are taken: no channel names, numbers, logos or groups. Privacy.)
    val channels = if (io.github.petebutty.viewarr.ui.settings.Privacy.on) io.github.petebutty.viewarr.ui.settings.Privacy.channels(realChannels) else realChannels
    val programs by vm.programs.collectAsStateWithLifecycle()
    // The highlight. Held as a state and read only where it's needed (the info panel, the rows' own "highlighted?",
    // the times along the top), not here: read here, every move of the highlight rebuilt the whole guide, the list
    // and every row in it, too slow for a frame on a Shield while scrolling (2026-11-22).
    val cursorState = vm.cursor.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    // Opens already at the highlighted channel, roughly in the middle (it used to start at the top and then move down
    // to it in front of you); the effect below centres it exactly.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (vm.cursor.value.row - 5).coerceAtLeast(0))
    val textMeasurer = rememberTextMeasurer(cacheSize = 256)
    val leftPending = remember { mutableStateOf(false) }
    // A hold of Left that began on what's on now (going into catch-up): it steps back one programme only.
    val leftIntoCatchup = remember { mutableStateOf(false) }

    // OK / hold OK hand on the programme with its synopsis and picture (read first: the grid's copy has neither).
    val okScope = androidx.compose.runtime.rememberCoroutineScope()
    fun withDetails(picked: Pair<ChannelListItem, GuideProgram?>, then: (ChannelListItem, GuideProgram?) -> Unit) {
        okScope.launch { then(picked.first, vm.withDetails(picked.second)) }
    }
    // The highlighted channel and programme as they are at the moment of a key press (OK: play / options).
    fun picked(): Pair<ChannelListItem, GuideProgram?>? {
        val c = vm.cursor.value
        val ch = vm.channels.value.getOrNull(c.row) ?: return null
        return ch to GuideViewModel.programAt(vm.programs.value[ch.id].orEmpty(), c.focusTime)
    }

    KeepRowCentred(listState, cursorState, channels)

    // Left in the guide: the Viewarr preset carries on back through the programmes into catch-up (tap or hold; it stops
    // at the start); classic IPTV apps' goes back a programme, or on what's on now opens the channel groups, and holding Left
    // goes into catch-up. (Older choices are kept as the Viewarr way.)
    val nowMenu = remote.guideLeft == GuideLeft.NowMenu
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 12.dp, end = 12.dp, top = 20.dp)
            .focusRequester(focusRequester)
            .focusable(enabled = focusEnabled)
            // By finger: a swipe moves through the guide (the arrows), a tap is OK, a long press is hold OK.
            .remoteGestures(tap = true)
            .onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionLeft && nowMenu) {
                    // Tap: back one programme, or the menu when already on what's on now. Hold: back through the guide;
                    // but a hold on what's on now (going into catch-up) steps back just one programme (it raced past
                    // several, stepping on every repeat; 2026-11-15). Already in the past, a hold scrolls on.
                    when {
                        e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { leftPending.value = true; leftIntoCatchup.value = vm.isAtNow() }
                        e.type == KeyEventType.KeyDown -> {
                            if (!leftIntoCatchup.value || leftPending.value) vm.moveLeft()
                            leftPending.value = false
                        }
                        e.type == KeyEventType.KeyUp && leftPending.value -> {
                            leftPending.value = false
                            // Only on what's on now. Back in catch-up, a Left that can't go further (the start of catch-up,
                            // or a channel without catch-up that far back) does nothing: it used to open the channel
                            // groups mid-browse, as soon as the earlier programmes had finished loading.
                            if (vm.isAtNow()) onOpenMenu() else vm.moveLeft()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.key == Key.DirectionLeft) {
                    // (The Viewarr way: back through the programmes, tap or hold. Already at "now" and nowhere further
                    // back: the menu, as Left at the edge of any page. UI review, 2026-11-18.)
                    if (e.type == KeyEventType.KeyDown) {
                        val atNow = vm.isAtNow()
                        if (!vm.moveLeft() && atNow && e.nativeKeyEvent.repeatCount == 0) onOpenMenu()
                    }
                    return@onPreviewKeyEvent true
                }
                // OK: a tap selects (play / info); holding it opens the record options.
                if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                    when {
                        e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> okPending.value = true
                        e.type == KeyEventType.KeyDown && okPending.value -> {
                            okPending.value = false
                            picked()?.let { withDetails(it, onLongSelect) }
                        }
                        e.type == KeyEventType.KeyUp && okPending.value -> {
                            okPending.value = false
                            picked()?.let { withDetails(it, onSelect) }
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // Buttons through RemoteKeys, so ones taught in Settings → Remote work here too.
                val action = RemoteKeys.action(e)
                // Past the last channel / above the first: Settings → Live TV → TV guide → End of a list (Jump: 1, Stop: 2).
                val ends = if (AppColors.palette.opt(UiOpts.LIST_ENDS) == 0) 1 else 2
                val fresh = e.nativeKeyEvent.repeatCount == 0
                when {
                    e.key == Key.DirectionUp -> { if (!vm.moveVertical(-1, ends, fresh) && fresh) onPastEnd(true) }
                    e.key == Key.DirectionDown -> { if (!vm.moveVertical(1, ends, fresh) && fresh) onPastEnd(false) }
                    action == RemoteAction.ChannelUp || e.key == Key.PageUp ->
                        vm.moveVertical(if (remote.channelKeys == ChannelKeys.Reversed) PAGE else -PAGE, ends, fresh)
                    action == RemoteAction.ChannelDown || e.key == Key.PageDown ->
                        vm.moveVertical(if (remote.channelKeys == ChannelKeys.Reversed) -PAGE else PAGE, ends, fresh)
                    e.key == Key.DirectionRight || action == RemoteAction.FastForward -> vm.moveRight()
                    action == RemoteAction.Rewind -> vm.moveLeft()
                    // (Record: Settings → Remote buttons, handled above the guide.)
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
    ) {
        // Scheduled / in-progress Dispatcharr recordings, per channel: a red dot on the programme, a badge in the panel.
        val recordedByChannel = remember(recordings) {
            recordings.filter { it.state == DvrState.Scheduled || it.state == DvrState.Recording }
                .groupBy({ it.channelId }, { it.start..it.end })
        }
        // (A channel playing, or a film in the mini player: its picture covers the top panel's box, so programme
        // pictures aren't looked up then.)
        val cornerPlaying = playingChannelId != null || (io.github.petebutty.viewarr.ui.media.VodHost.active && io.github.petebutty.viewarr.ui.media.VodHost.mini)
        androidx.compose.runtime.SideEffect { vm.cornerPlaying = cornerPlaying }
        GuideTop(vm, cursorState, channels, programs, now, serverUrl, recordedByChannel, cornerPlaying)
        Spacer(Modifier.height(10.dp))

        if (channels.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // (Where to fix it, not just that it's empty. UI review, Tier 2. Loading: says so, with a moving bar.)
                val none = noChannelsText(sync)
                if (none != null) Text(none, color = AppColors.TextSecondary, fontSize = 14.sp)
                else GuideLoadingNote((sync as? SyncState.Running)?.message ?: "Loading channels…")
            }
            return@Column
        }

        // (Channels in, programmes not yet: a note over the empty grid saying so, with the count as they come.)
        Box(Modifier.fillMaxWidth().weight(1f)) {
        GuideGrid(
            listState = listState, cursorState = cursorState, channels = channels, programs = programs,
            recordedByChannel = recordedByChannel, playingChannelId = playingChannelId, playingCatchupRowId = playingCatchupRowId,
            now = now, sync = sync, serverUrl = serverUrl, textMeasurer = textMeasurer,
            modifier = Modifier.fillMaxSize(),
            // By finger (tablets, phones). A tap puts the highlight on that channel and programme; a tap on the one
            // already highlighted is OK (play it, or its options), as a second press would be. A long press is hold
            // OK on it. Dragging moves the guide itself: the channels up and down, the timeline left and right, half
            // an hour at a time, following the finger (the highlight isn't walked across the screen). (Read from the view model at the time of the touch, not from this drawing.)
            onTouch = { row, time, long ->
                val before = picked()
                val was = vm.cursor.value
                vm.touchTo(row, time ?: was.focusTime)
                val after = picked()
                val same = before != null && after != null && was.row == vm.cursor.value.row &&
                    before.second?.rowId == after.second?.rowId
                if (after != null) {
                    if (long) withDetails(after, onLongSelect) else if (same) withDetails(after, onSelect)
                }
            },
            onDragRows = { vm.moveVertical(it) },
            onDragTime = { vm.touchShift(it) },
        )
        // (Only while loading: an update running, or the first moments. Channels with no listings at all don't keep it up.)
        val starting = stillStarting()
        if (programs.isEmpty() && (sync is SyncState.Running || starting)) GuideLoadingNote((sync as? SyncState.Running)?.message ?: "Loading TV guide…", Modifier.align(Alignment.Center))
        }
        // Settings → Appearance → News ticker → In the TV guide.
        if (Ticker.inGuide) NewsTicker(Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

/** Keeps the highlighted channel in the middle of the list as the highlight moves (its own small part: see GuideScreen). */
@Composable
private fun KeepRowCentred(listState: LazyListState, cursorState: State<GuideCursor>, channels: List<ChannelListItem>) {
    val row = cursorState.value.row
    val channelCount = channels.size
    // Scrolled in the same frame as the highlight moves: the effect below runs a frame later, which showed the
    // highlight a row out first, so holding Down flickered between two rows ("ghosting" through the guide fast).
    // The effect stays for the first open (nothing laid out yet) and is a no-op otherwise.
    SideEffect {
        val visible = listState.layoutInfo.visibleItemsInfo
        if (visible.isNotEmpty()) {
            val top = maxOf(0, row - maxOf(visible.size - 1, 1) / 2)
            // (And whole rows: a part-scroll, the top row half under the times, was never put right as only the
            // row was compared. 2026-11-17.)
            if (top != listState.firstVisibleItemIndex || listState.firstVisibleItemScrollOffset != 0) listState.requestScrollToItem(top)
        }
    }
    LaunchedEffect(row, channelCount) {
        val target = row
        val visible = listState.layoutInfo.visibleItemsInfo
        val first = visible.firstOrNull()?.index ?: 0
        val shown = maxOf(visible.size, 1)
        // The highlighted channel kept in the middle of the list (as classic IPTV apps), the list moving under it, rather than
        // only once it reaches the bottom; near the top and the end the list stops and the highlight moves instead.
        // (The last row is usually only partly on screen, so it isn't counted.)
        val whole = maxOf(shown - 1, 1)
        val top = maxOf(0, target - whole / 2)
        if (visible.isEmpty() || top != first || listState.firstVisibleItemScrollOffset != 0) listState.scrollToItem(top)
        // First time (nothing laid out yet, so the middle wasn't known): once it is, centre it exactly, still a jump.
        if (visible.isEmpty()) {
            awaitFrame()
            val v = listState.layoutInfo.visibleItemsInfo
            val t = maxOf(0, target - (maxOf(v.size, 1) - 1).coerceAtLeast(1) / 2)
            if (v.isNotEmpty() && t != (v.firstOrNull()?.index ?: 0)) listState.scrollToItem(t)
        }
    }
}

/** The info panel over the grid (the highlighted programme), with its picture and the "What's selected" wallpaper. */
@Composable
private fun GuideTop(
    vm: GuideViewModel,
    cursorState: State<GuideCursor>,
    channels: List<ChannelListItem>,
    programs: Map<Int, List<GuideProgram>>,
    now: Long,
    serverUrl: String,
    recordedByChannel: Map<Int, List<LongRange>>,
    cornerPlaying: Boolean = false,
) {
    // The top follows the highlight at once for a single press; while presses come quickly (held, or tapped fast) it
    // catches up a moment after they stop, rather than laying out its title, times and three lines of text again for
    // every programme passed. (Measured 2026-11-29: a quarter of the guide's moves were late, up to ~110 ms, nearly
    // all of it this panel and its picture; the grid itself redraws only the two rows concerned.)
    val cursor = rememberSettledCursor(cursorState)
    val selectedChannel = channels.getOrNull(cursor.row)
    val landed = selectedChannel?.let { GuideViewModel.programAt(programs[it.id].orEmpty(), cursor.focusTime) }
    // With its synopsis and picture address, read once the highlight lands on it (the grid's copy has neither: 2026-12-08).
    val focused by produceState(landed, landed) { value = landed; value = vm.withDetails(landed) }
    // The highlighted programme's picture (looked up once you rest on it a moment), else the channel logo.
    // (Looked up for the "What's selected" wallpaper too, even with Programme pictures off: that wallpaper is
    // nothing but this picture. 2026-11-19: it showed nothing with Programme pictures switched off.)
    val wallSelected = AppColors.palette.wallpaperMode == 3
    // A film's score beside its times (looked up once you rest on it, as the picture is; kept on the box after).
    val filmRatingOn = AppColors.palette.opt(UiOpts.GUIDE_FILM_RATING) == 0
    val filmRating by produceState<Pair<Double, String?>?>(null, focused?.rowId, focused?.packedDescription, filmRatingOn) {
        value = null
        val p = focused?.takeIf { filmRatingOn } ?: return@produceState
        delay(350)
        value = runCatching { vm.filmRatingFor(p) }.getOrNull()
    }
    val art by produceState<String?>(null, focused?.rowId, focused?.image, AppColors.palette.guideArt, wallSelected, cornerPlaying) {
        // The guide's own picture first (from Dispatcharr / the guide source), else a lookup by title.
        // Settings → Appearance → Programme pictures off (or low-memory mode) and no picture wallpaper: none.
        if (!AppColors.palette.guideArt && !wallSelected) { value = null; return@produceState }
        // A channel playing covers the box the picture goes in: none looked up, unless the wallpaper shows it (2026-12-04).
        if (cornerPlaying && !wallSelected) { value = null; return@produceState }
        // (A moment's rest first even when the picture is known: since the plugin's guide pictures most are, and the
        // full-screen picture was swapped and faded on every press. 2026-11-29.)
        val known = focused?.image
        val t = focused?.title ?: run { value = null; return@produceState }
        delay(if (known != null) 300 else 350)
        if (known != null) { value = known; return@produceState }
        // Dispatcharr's own picture for it (the grid the guide syncs from leaves pictures out), else TMDB by title.
        value = focused?.let { vm.pictureFor(it) } ?: vm.artFor(t)
    }
    // "What's selected" wallpaper: the highlighted programme's picture.
    // Banner (Settings → Appearance → Programme picture shows as): a card in the info area, not the background.
    // (Previewarr: never the card, and no wallpaper to put it in either: the picture shows in the box at the top left
    // when nothing is playing, which is enough. The choice isn't listed there. 2026-11-30.)
    // (The banner card is gone, 2026-12-01: untidy. The code that draws it is left unused until the merge clean-up.)
    val banner = false
    LaunchedEffect(art, banner) { if (banner && AppColors.palette.guideArt) Wallpaper.selected = null else art?.let { Wallpaper.selected = it } }
    // (Programme pictures off: the top panel shows the channel logo as before; the picture only feeds the wallpaper.)
    val panelArt = art.takeIf { AppColors.palette.guideArt }
    InfoPanel(
        channel = selectedChannel, program = focused, now = now, serverUrl = serverUrl,
        channelPrograms = selectedChannel?.let { programs[it.id] }.orEmpty(),
        recorded = selectedChannel?.let { recordedByChannel[it.id] }.orEmpty(),
        art = panelArt, banner = banner, filmRating = filmRating,
    )
}

/**
 * The times along the top, the channel rows and the "now" line. Moving the highlight up and down recomposes only the
 * two rows it leaves and lands on (each row works out "am I highlighted?" for itself); moving along the timeline
 * recomposes the rows and the times.
 */
@Composable
private fun GuideGrid(
    listState: LazyListState,
    cursorState: State<GuideCursor>,
    channels: List<ChannelListItem>,
    programs: Map<Int, List<GuideProgram>>,
    recordedByChannel: Map<Int, List<LongRange>>,
    playingChannelId: Int?,
    playingCatchupRowId: Long?,
    now: Long,
    sync: SyncState,
    serverUrl: String,
    textMeasurer: TextMeasurer,
    modifier: Modifier,
    /** A finger on a row: its place in the list, the time under the finger (null: on the channel's name), long press. */
    onTouch: (row: Int, time: Long?, long: Boolean) -> Unit = { _, _, _ -> },
    /** Dragged a row's height up (1) or down (-1). */
    onDragRows: (Int) -> Unit = {},
    /** Dragged left (1: later) or right (-1: earlier), half an hour of the timeline at a time. */
    onDragTime: (Int) -> Unit = {},
) {
    val touched by androidx.compose.runtime.rememberUpdatedState(onTouch)
    val draggedRows by androidx.compose.runtime.rememberUpdatedState(onDragRows)
    val draggedTime by androidx.compose.runtime.rememberUpdatedState(onDragTime)
    // The timeline's start, as its own state: changes only when the guide pages along, not with every Up / Down.
    val windowStartState = remember(cursorState) { derivedStateOf { cursorState.value.windowStart } }
    val texts = rememberGuideTexts(textMeasurer)
    BoxWithConstraints(modifier) {
        val gridWidth = maxWidth - ChannelColumn
        val windowStart = windowStartState.value

        Column(Modifier.fillMaxSize()) {
            TimeHeader(now, windowStart, sync, gridWidth)
            // The last row is usually only part on screen. It's faded out over its bottom 24 units rather than the
            // list being cut to whole rows: the centring above counts the visible rows (and leaves the part one out),
            // so a list of whole rows would have put the highlight a row off centre and needed that code reworked.
            // A fade touches no layout or scrolling. (Drawn off screen first so the fade is a true alpha, whatever
            // is behind the guide: a flat colour, a wallpaper or the picture.)
            LazyColumn(
                state = listState, userScrollEnabled = false,
                modifier = Modifier.fillMaxSize()
                    .then(if (!io.github.petebutty.viewarr.ui.common.TouchScreen.on) Modifier else Modifier
                        .pointerInput(Unit) {
                            fun at(o: Offset): Pair<Int, Long?>? {
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { o.y >= it.offset && o.y < it.offset + it.size } ?: return null
                                val col = ChannelColumn.toPx()
                                val wide = (size.width - col).coerceAtLeast(1f)
                                val time = if (o.x < col) null else windowStartState.value + ((o.x - col) / wide * GuideViewModel.VISIBLE_MS).toLong()
                                return item.index to time
                            }
                            detectTapGestures(
                                onTap = { o -> at(o)?.let { (row, time) -> touched(row, time, false) } },
                                onLongPress = { o -> at(o)?.let { (row, time) -> touched(row, time, true) } },
                            )
                        }
                        .pointerInput(Unit) {
                            var x = 0f
                            var y = 0f
                            var across: Boolean? = null
                            detectDragGestures(
                                onDragStart = { x = 0f; y = 0f; across = null },
                                onDrag = { change, by ->
                                    change.consume()
                                    x += by.x; y += by.y
                                    val rowPx = RowHeight.toPx()
                                    // Half an hour of the timeline, as wide as it's drawn: the guide moves with the finger.
                                    val stepPx = ((size.width - ChannelColumn.toPx()) * GuideViewModel.STEP_MS / GuideViewModel.VISIBLE_MS).coerceAtLeast(24.dp.toPx())
                                    val slop = 12.dp.toPx()
                                    if (across == null && (kotlin.math.abs(x) >= slop || kotlin.math.abs(y) >= slop)) across = kotlin.math.abs(x) > kotlin.math.abs(y)
                                    // (The list follows the finger: up brings later channels, left brings later programmes.)
                                    if (across == false) while (kotlin.math.abs(y) >= rowPx) {
                                        draggedRows(if (y < 0) 1 else -1)
                                        y -= if (y > 0) rowPx else -rowPx
                                    }
                                    if (across == true) while (kotlin.math.abs(x) >= stepPx) {
                                        draggedTime(if (x < 0) 1 else -1)
                                        x -= if (x > 0) stepPx else -stepPx
                                    }
                                },
                            )
                        })
                    // (No off-screen buffer: inside one, every cell got a buffer of its own from the renderer,
                    // ~150 MB at 4K once the guide had been open. The soft bottom edge is the cut-off last row
                    // drawn fainter instead: see the row's wrapper below. 2026-11-19.)
                    .clipToBounds(),
            ) {
                // One copy of the channels for the count, the keys and the rows (the list changing size between
                // them, e.g. another group, asked for a channel past its end and crashed).
                val list = channels
                // The number's room is what this list's longest number needs (it was a fixed width: a wide gap after
                // three figures), the same on every row so the logos and names stay in line.
                val numberWidth = (12 + 8 * (list.maxOfOrNull { it.number?.let(::formatNumber)?.length ?: 0 } ?: 0).coerceIn(1, 6)).dp
                items(list.size, key = { v -> list.getOrNull(v)?.id ?: "x$v" }, contentType = { 0 }) { v ->
                    val channel = list.getOrNull(v) ?: return@items
                    GuideListRow(
                        v = v, channel = channel, listState = listState, cursorState = cursorState,
                        windowStartState = windowStartState,
                        programs = programs[channel.id].orEmpty(),
                        recorded = recordedByChannel[channel.id].orEmpty(),
                        playingChannelId = playingChannelId, playingCatchupRowId = playingCatchupRowId,
                        now = now, serverUrl = serverUrl, texts = texts, gridWidth = gridWidth,
                        numberWidth = numberWidth,
                    )
                }
            }
        }
        // (The "now" line is drawn by each row, under its programme names: GuideRow.)
    }
}

/** One channel's row in the list: works out from the highlight whether it's the highlighted row (and which programme). */
@Composable
private fun GuideListRow(
    v: Int,
    channel: ChannelListItem,
    listState: LazyListState,
    cursorState: State<GuideCursor>,
    windowStartState: State<Long>,
    programs: List<GuideProgram>,
    recorded: List<LongRange>,
    playingChannelId: Int?,
    playingCatchupRowId: Long?,
    now: Long,
    serverUrl: String,
    texts: GuideTexts,
    gridWidth: Dp,
    numberWidth: Dp = 44.dp,
) {
    // Derived: this row is redrawn only when its own answer changes (the highlight arriving or leaving, or moving
    // along it), not on every move anywhere in the guide.
    val selected by remember(v, cursorState) { derivedStateOf { cursorState.value.row == v } }
    val focusedRowId by remember(v, cursorState, programs) {
        derivedStateOf { cursorState.value.let { c -> if (c.row == v) GuideViewModel.programAt(programs, c.focusTime)?.rowId else null } }
    }
    // The row running off the bottom of the guide: fainter, the more of it is cut off.
    Box(Modifier.graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        val info = listState.layoutInfo
        val me = info.visibleItemsInfo.firstOrNull { it.index == v }
        alpha = if (me == null) 1f else {
            val over = (me.offset + me.size - info.viewportEndOffset).toFloat()
            if (over <= 0f) 1f else (1f - over / me.size * 1.1f).coerceIn(0.15f, 1f)
        }
    }) {
        GuideRow(
            channel = channel,
            recorded = recorded,
            playingLive = channel.id == playingChannelId && playingCatchupRowId == null,
            playingRowId = if (channel.id == playingChannelId) playingCatchupRowId else null,
            programs = programs,
            selected = selected,
            focusedRowId = focusedRowId,
            windowStart = windowStartState.value,
            now = now,
            serverUrl = serverUrl,
            texts = texts,
            gridWidth = gridWidth,
            numberWidth = numberWidth,
        )
    }
}

@Composable
private fun InfoPanel(
    channel: ChannelListItem?,
    program: GuideProgram?,
    now: Long,
    serverUrl: String,
    /** This channel's programmes (for Next / Then) and the recordings covering it (for the Recording badge). */
    channelPrograms: List<GuideProgram> = emptyList(),
    recorded: List<LongRange> = emptyList(),
    art: String? = null,
    banner: Boolean = false,
    /** A film's TMDB score and year (null: not a film, or none found). */
    filmRating: Pair<Double, String?>? = null,
) {
    val boxArt = art.takeUnless { banner }
    // The panel fits itself to the width it gets (2026-11-19: on a narrower screen, with a big picture and a
    // 12-hour clock, the details ran out of room and the synopsis vanished). The middle (title, times, synopsis)
    // keeps at least MIDDLE_MIN: first the Next / Then column narrows, then it goes; the banner likewise.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    // With the menu open the guide slides right by its width, partly off the screen: the panel keeps that much clear at
    // its end so its text wraps inside what's still visible (the description ran off the edge: 2026-11-29), and fits
    // its columns to that visible part (the Next / Then column kept its full width and squeezed the description out).
    val pushDp = with(androidx.compose.ui.platform.LocalDensity.current) { io.github.petebutty.viewarr.ui.theme.CornerPicture.pushPx().toDp() }
    val spare = maxWidth - pushDp - 320.dp - 24.dp - MIDDLE_MIN
    val sideWidth = when {
        spare >= 260.dp -> 260.dp
        spare >= 190.dp -> spare
        else -> 0.dp
    }
    val bannerFits = spare >= 180.dp * 16 / 9 + 16.dp
    Row(Modifier.fillMaxWidth().padding(end = pushDp).height(180.dp)) {
        Box(
            Modifier
                .width(320.dp)
                .fillMaxHeight()
                .background(AppColors.PreviewBox, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (boxArt != null) {
                // The show's own picture, with the channel's logo small in the corner.
                AsyncImage(
                    model = boxArt,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                )
                if (channel != null && (channel.logoId != null || channel.logoUrl != null)) Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    AsyncImage(model = channelLogo(serverUrl, channel), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(width = 64.dp, height = 32.dp))
                }
            } else if (channel != null && (channel.logoId != null || channel.logoUrl != null)) {
                AsyncImage(
                    model = channelLogo(serverUrl, channel),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(width = 180.dp, height = 100.dp),
                )
            }
        }
        // The panel is a fixed 180 units tall: the column is clipped so a long synopsis can't run under the grid.
        // The banner (the picture as a card on the right) takes the room the Next / Then column would have; its badges
        // then sit in the time row instead.
        // (Next and Then switched off, Settings → Appearance → TV guide: no column at all, the details the full width
        // and the badges in the time row; the empty column kept its room. 2026-11-26.)
        val sideColumn = !banner && sideWidth > 0.dp && AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_NEXT) == 0
        // Details box (Customise guide → Details box): the details, and Next / Then beside them, on a panel of their own,
        // in the shade of the grid's programme blocks (the picture box's near-black read as a slab). Off: straight on the guide's background, as before.
        // (Details box: Off, On, With a border, Border only. Details box colour: the grid's shade, or any of the app's
        // background and highlight colours, LiveColours.boxes.)
        val boxKind = AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_DETAILS_BOX)
        val boxed = boxKind != 0
        val boxShape = RoundedCornerShape(8.dp)
        val (boxFill, boxEdge) = io.github.petebutty.viewarr.ui.theme.LiveColours.boxLook(AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_DETAILS_COLOUR))
            ?: (io.github.petebutty.viewarr.ui.theme.GuideColours.cellFuture.copy(alpha = AppColors.palette.guideAlpha) to Color.White.copy(alpha = 0.22f))
        val boxLook = when (boxKind) {
            1 -> Modifier.background(boxFill, boxShape)
            2 -> Modifier.background(boxFill, boxShape).border(io.github.petebutty.viewarr.ui.common.glassBorderWidth() ?: 1.dp, boxEdge, boxShape)
            3 -> Modifier.border(io.github.petebutty.viewarr.ui.common.glassBorderWidth() ?: 1.dp, boxEdge, boxShape)
            else -> Modifier
        }
        Row(Modifier.weight(1f).fillMaxHeight().then(if (boxed) Modifier.padding(start = 10.dp).then(boxLook).padding(vertical = 8.dp).padding(end = 12.dp) else Modifier)) {
        Column(Modifier.weight(1f).padding(start = if (boxed) 16.dp else 24.dp, top = 4.dp).fillMaxHeight().clipToBounds()) {
            // Channel number · name · group, small, above the programme (the group used to sit alone at the row's end).
            if (channel != null) Text(
                listOfNotNull(channel.number?.let(::formatNumber), channel.name, channel.groupName?.let(GroupNames::display)).joinToString("  ·  "),
                fontSize = 13.sp,
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InfoTitle(channel, program)
            if (program != null) {
                Spacer(Modifier.height(6.dp))
                // (One line whatever the width: on a narrow screen with a 12-hour clock, "min left" was squeezed to
                // nothing and wrapped a letter to a line, a column so tall it pushed the synopsis out of the panel.
                // A tester's TCL TV, 2026-11-19: the synopsis showed only with the banner.)
                Row(Modifier.clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
                    InfoTimes(program, channel, now)
                    Badges(program)
                    if (!sideColumn) InfoBadges(channel, program, now, recorded)
                }
                // A film's score and year from TMDB (Settings → Appearance → TV guide → Film ratings): on a line of its own,
                // so the year isn't cut off when the times and "min left" fill the row (beside Next and Then).
                if (filmRating != null) Text(
                    "★ " + String.format(java.util.Locale.UK, "%.1f", filmRating.first) + (filmRating.second?.let { "  ·  $it" } ?: ""),
                    // (The usual text colour, not the highlight: on a dark highlight the score couldn't be read.)
                    fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(8.dp))
                val description = listOfNotNull(program.subTitle, program.description).joinToString(" — ")
                Text(
                    description,
                    fontSize = 14.sp,
                    color = AppColors.TextSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (channel != null) {
                Spacer(Modifier.height(6.dp))
                Text("No guide information", fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (sideColumn && channel != null) NextUpColumn(channel, program, now, channelPrograms, recorded, sideWidth)
        }
        // Banner: the programme's picture as a card on the right (16:9, the panel's height), when there's room for it.
        if (banner && bannerFits && art != null) AsyncImage(
            model = art,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.padding(start = 16.dp).fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
        )
    }
    }
}

/** The programme's name (or the channel's, with no guide). (Programme title logos were removed: 2026-11-20.) */
@Composable
private fun InfoTitle(channel: ChannelListItem?, program: GuideProgram?) {
    Text(
        program?.let(::guideTitle) ?: channel?.name.orEmpty(),
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The time row: "19:00 – 20:00", then how far through it is (on now: a bar and the minutes left; later: when it
 * starts and how long it is; over: when it ended, and that it can be replayed).
 */
@Composable
private fun InfoTimes(program: GuideProgram, channel: ChannelListItem?, now: Long) {
    Text(
        "${program.startTime.local().format(timeFormat)} – ${program.endTime.local().format(timeFormat)}",
        fontSize = 14.sp,
        color = AppColors.TextPrimary,
        maxLines = 1, softWrap = false,
    )
    val length = (program.endTime - program.startTime) / 60_000
    when {
        program.startTime <= now && program.endTime > now -> {
            val fraction = (now - program.startTime).toFloat() / (program.endTime - program.startTime)
            Spacer(Modifier.width(14.dp))
            // (Narrower with a 12-hour clock: "9:00 pm – 10:00 pm" left no room for "min left" beside it. A tester, 2026-11-19.)
            Box(Modifier.width(if (io.github.petebutty.viewarr.ui.theme.Dates.twelve) 120.dp else 180.dp).height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(io.github.petebutty.viewarr.ui.theme.GuideColours.progress, RoundedCornerShape(2.dp)))
            }
            Spacer(Modifier.width(10.dp))
            Text("${(program.endTime - now) / 60_000} min left", fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 1, softWrap = false)
        }
        program.startTime > now -> {
            Spacer(Modifier.width(14.dp))
            Text("Starts in ${(program.startTime - now) / 60_000} min  ·  $length min", fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 1, softWrap = false)
        }
        else -> {
            Spacer(Modifier.width(14.dp))
            val catchup = if ((channel?.catchupDays ?: 0) > 0) "  ·  Catch-up" else ""
            Text("Ended ${program.endTime.local().format(timeFormat)}$catchup", fontSize = 14.sp, color = AppColors.TextSecondary, maxLines = 1, softWrap = false)
        }
    }
}

/** On the right of the panel: what's on this channel next and after that, and the programme's badges under them. */
@Composable
private fun NextUpColumn(channel: ChannelListItem, program: GuideProgram?, now: Long, channelPrograms: List<GuideProgram>, recorded: List<LongRange>, width: Dp = 260.dp) {
    // After the highlighted programme (or after now, with nothing highlighted).
    val from = program?.endTime ?: now
    val coming = remember(channelPrograms, from) { channelPrograms.filter { it.startTime >= from }.sortedBy { it.startTime }.take(2) }
    // (260 wide: the screen is laid out at 960 units, and the title column needs its share.)
    Column(Modifier.width(width).padding(start = 24.dp, top = 4.dp).fillMaxHeight().clipToBounds()) {
        // Settings → Appearance → TV guide → Next and Then: off hides the two lines (the badges stay).
        if (AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_NEXT) == 0) listOf("Next", "Then").forEachIndexed { i, label ->
            val p = coming.getOrNull(i) ?: return@forEachIndexed
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.width(40.dp), maxLines = 1, softWrap = false)
                Text(p.startTime.local().format(timeFormat), fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(end = 8.dp), maxLines = 1, softWrap = false)
                Text(guideTitle(p), fontSize = 13.sp, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
        }
        if (program != null) {
            Spacer(Modifier.height(6.dp))
            // (At the column's right edge, under the programme times: 2026-11-19.)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { InfoBadges(channel, program, now, recorded) }
        }
    }
}

/** The highlighted programme's own badges: it can be replayed, its series / episode, it's being (or will be) recorded. */
@Composable
private fun InfoBadges(channel: ChannelListItem?, program: GuideProgram, now: Long, recorded: List<LongRange>) {
    val replayable = (channel?.catchupDays ?: 0) > 0 && program.startTime < now
    val episode = when {
        program.season != null && program.episode != null -> "S${program.season} E${program.episode}"
        program.episode != null -> "E${program.episode}"
        else -> null
    }
    val isRecorded = recorded.any { r -> minOf(r.last, program.endTime) - maxOf(r.first, program.startTime) > (program.endTime - program.startTime) / 2 }
    // Settings → Appearance → TV guide → Badges at the top (catch-up).
    if (replayable && AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_CATCHUP_BADGE) == 0) Badge("↺ Catch-up", filled = false, modifier = Modifier.padding(end = 8.dp))
    // Settings → Appearance → TV guide → Badges at the top (episode).
    if (episode != null && AppColors.palette.opt(io.github.petebutty.viewarr.ui.theme.UiOpts.GUIDE_EPISODE_BADGE) == 0) Badge(episode, filled = false, modifier = Modifier.padding(end = 8.dp))
    if (isRecorded) Badge("● Recording", modifier = Modifier.padding(end = 8.dp))
}

@Composable
private fun Badges(program: GuideProgram) {
    val labels = listOfNotNull(
        "LIVE".takeIf { program.isLive },
        "NEW".takeIf { program.isNew },
        "PREMIERE".takeIf { program.isPremiere },
    )
    labels.forEach { Badge(it, modifier = Modifier.padding(start = 10.dp)) }
}

@Composable
private fun TimeHeader(now: Long, windowStart: Long, sync: SyncState, gridWidth: Dp) {
    Box(Modifier.fillMaxWidth().height(28.dp)) {
        // Today: the date and time now. Scrolled to another day: that day, in the highlight colour, so it's clear
        // the times along the top are tomorrow's (or yesterday's), not today's.
        val shownDay = windowStart.local().toLocalDate()
        val otherDay = shownDay != now.local().toLocalDate()
        Text(
            if (otherDay) windowStart.local().format(Dates.day) else now.local().format(dateFormat),
            fontSize = 13.sp,
            color = if (otherDay) AppColors.Accent else AppColors.TextPrimary,
            modifier = Modifier.align(Alignment.CenterStart),
            maxLines = 1, softWrap = false,
        )
        Box(Modifier.padding(start = ChannelColumn).fillMaxSize().clipToBounds()) {
            // (Hourly marks on a long timeline start on the hour.)
            val hourly = GuideViewModel.VISIBLE_MS > 180 * 60_000L
            var t = if (hourly && windowStart % 3_600_000L != 0L) windowStart + GuideViewModel.STEP_MS else windowStart
            while (t < windowStart + GuideViewModel.VISIBLE_MS) {
                // Midnight along the top: the new day's name with it ("Sat 00:00").
                Text(
                    (if (t.local().hour == 0 && t.local().minute == 0) t.local().format(Dates.shortDay) + "  " else "") + t.local().format(timeFormat),
                    fontSize = 13.sp,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.align(Alignment.CenterStart).offset(x = xOf(t, windowStart, gridWidth) + 4.dp),
                    maxLines = 1, softWrap = false,
                )
                // (Hourly marks on a long timeline, so the times don't crowd.)
                t += if (hourly) 2 * GuideViewModel.STEP_MS else GuideViewModel.STEP_MS
            }
            HeaderTicks(now, windowStart)
        }
        if (sync is SyncState.Running) {
            Text(
                sync.message,
                fontSize = 12.sp,
                color = AppColors.Accent,
                // (Over the times on a scrim, not a solid block of the background colour: that showed as a dark patch
                // on wallpapers and glass themes.)
                modifier = Modifier.align(Alignment.CenterEnd).background(AppColors.Scrim).padding(start = 8.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Along the bottom of the time header: a faint tick every half hour (so the blocks below can be read against the
 * times), and a small accent arrow over the top of the "now" line. (Drawn over the header's grid part, so x is the
 * same as the line's: the grid's width times the share of the window.)
 */
@Composable
private fun HeaderTicks(now: Long, windowStart: Long) {
    val tick = AppColors.TextSecondary.copy(alpha = 0.25f)
    val accent = io.github.petebutty.viewarr.ui.theme.GuideColours.line
    val windowEnd = windowStart + GuideViewModel.VISIBLE_MS
    Canvas(Modifier.fillMaxSize()) {
        val pxPerMs = size.width / GuideViewModel.VISIBLE_MS
        val tickH = 8.dp.toPx()
        var t = windowStart
        while (t < windowEnd) {
            val x = (t - windowStart) * pxPerMs
            drawLine(tick, Offset(x, size.height - tickH), Offset(x, size.height), 1.dp.toPx())
            t += GuideViewModel.STEP_MS
        }
        if (now >= windowStart && now < windowEnd) {
            val x = (now - windowStart) * pxPerMs
            val half = 3.dp.toPx()
            drawPath(
                Path().apply {
                    moveTo(x - half, size.height - 2 * half)
                    lineTo(x + half, size.height - 2 * half)
                    lineTo(x, size.height)
                    close()
                },
                accent,
            )
        }
    }
}

@Composable
private fun GuideRow(
    channel: ChannelListItem,
    recorded: List<LongRange>,
    playingLive: Boolean = false,
    playingRowId: Long? = null,
    programs: List<GuideProgram>,
    selected: Boolean,
    focusedRowId: Long?,
    windowStart: Long,
    now: Long,
    serverUrl: String,
    texts: GuideTexts,
    gridWidth: Dp = 0.dp,
    numberWidth: Dp = 44.dp,
) {
    val guideAlpha = AppColors.palette.guideAlpha
    val windowEnd = windowStart + GuideViewModel.VISIBLE_MS
    val channelId = channel.id.toLong()
    Row(Modifier.fillMaxWidth().height(RowHeight).padding(vertical = 1.5.dp)) {
        // The channel's tile, drawn in one go: number, logo, name and catch-up mark (2026-12-08: as separate text and
        // picture components, every row coming into view cost several times this to build and lay out).
        val showNumbers = AppColors.palette.showNumbers
        val showLogos = AppColors.palette.channelLogos
        val logo = if (showLogos) channelLogo(serverUrl, channel) else null
        val number = if (showNumbers) channel.number?.let(::formatNumber).orEmpty() else ""
        // Its guide moved (Guide time offset / Guide times): shown so it's never forgotten.
        // (No "+2h" by the name, 2026-11-17. The offset is in the channel's hold-OK menu.)
        // ("Highlighted channel only": the icon on every channel said nothing. UI review, 2026-11-18.)
        val tileIcon = channel.catchupDays > 0 && AppColors.palette.opt(UiOpts.CATCHUP_ICONS).let { it != 2 && (it != 3 || selected) }
        // The highlighted channel's tile: a wash of the accent (the same radius as every list row).
        val tileColour = if (selected) AppColors.Accent.copy(alpha = 0.22f) else io.github.petebutty.viewarr.ui.theme.GuideColours.channel.copy(alpha = guideAlpha)
        val tileRadius = if (AppColors.palette.squareCorners) 0.dp else Tokens.RowRadius
        val tileIconColour = AppColors.TextSecondary
        val context = androidx.compose.ui.platform.LocalContext.current
        Canvas(Modifier.width(ChannelColumn).fillMaxHeight().padding(end = 4.dp).graphicsLayer()) {
            val h = size.height
            drawRoundRect(tileColour, cornerRadius = CornerRadius(tileRadius.toPx()))
            var x = 0f
            if (showNumbers) {
                val inset = 6.dp.toPx()
                val room = numberWidth.toPx()
                if (number.isNotEmpty() && room - inset >= 1f) {
                    val l = texts.get(channelId, number, (room - inset).toInt(), if (selected) GuideStyles.NUMBER_SELECTED else GuideStyles.NUMBER, clip = true)
                    drawText(l, topLeft = Offset(inset, (h - l.size.height) / 2f))
                }
                x = room
            }
            // (In from the tile's rounded edge, numbers or not: flush against it, wide logos looked cut off on the left.)
            // (Logos switched off: no empty space left where they were, the name moves up.)
            if (showLogos) {
                if (!showNumbers) x += 8.dp.toPx()
                val boxW = 56.dp.toPx()
                val pad = 5.dp.toPx()
                val boxH = h - 2 * pad
                val image = if (logo != null && boxH > 1f) GuideLogos.get(context, logo, boxW.toInt(), boxH.toInt()) else null
                if (image != null && image.width > 0 && image.height > 0) {
                    // Fitted into its box, centred (as the picture component did).
                    val scale = minOf(boxW / image.width, boxH / image.height)
                    val w = image.width * scale
                    val ih = image.height * scale
                    drawImage(
                        image,
                        dstOffset = androidx.compose.ui.unit.IntOffset((x + (boxW - w) / 2f).toInt(), (pad + (boxH - ih) / 2f).toInt()),
                        dstSize = androidx.compose.ui.unit.IntSize(w.toInt().coerceAtLeast(1), ih.toInt().coerceAtLeast(1)),
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                    )
                }
                x += boxW
            }
            x += (if (showLogos || showNumbers) 6.dp else 10.dp).toPx()
            var nameEnd = size.width - 6.dp.toPx()
            if (tileIcon) {
                val side = 14.dp.toPx()
                drawCatchupIcon(Offset(nameEnd - side, (h - side) / 2f), side, tileIconColour)
                nameEnd -= side + 4.dp.toPx()
            }
            val room = (nameEnd - x).toInt()
            if (room > 0) {
                val l = texts.get(channelId, channel.name, room, if (selected) GuideStyles.NAME_SELECTED else GuideStyles.NAME)
                drawText(l, topLeft = Offset(x, (h - l.size.height) / 2f))
            }
        }
        val catchupFrom = if (channel.catchupDays > 0) now - channel.catchupDays * 86_400_000L else null
        val onAccent = AppColors.OnSelection
        val programmeIcons = AppColors.palette.opt(UiOpts.CATCHUP_ICONS) == 0
        val accent = AppColors.Accent
        val lineColour = io.github.petebutty.viewarr.ui.theme.GuideColours.line; val progressColour = io.github.petebutty.viewarr.ui.theme.GuideColours.progress
        val cellPast = io.github.petebutty.viewarr.ui.theme.GuideColours.cellPast; val cellNow = io.github.petebutty.viewarr.ui.theme.GuideColours.cellCurrent; val cellNext = io.github.petebutty.viewarr.ui.theme.GuideColours.cellFuture
        val iconColor = AppColors.TextSecondary
        val square = AppColors.palette.squareCorners
        val progressBars = AppColors.palette.progressBars
        val shadeElapsed = AppColors.palette.opt(UiOpts.GUIDE_SHADE) == 0
        // The highlighted programme's name, when it doesn't fit its block, scrolls along (pause, scroll, pause), as
        // the channel list's does. Only the row with the highlight animates (read in drawing, so only it redraws).
        // (Only when its name doesn't fit its block: a name that fits leaves the row still, with nothing redrawn.)
        val focusedP = focusedRowId?.let { id -> programs.firstOrNull { it.rowId == id } }
        val density = LocalDensity.current
        val gridPx = with(density) { gridWidth.toPx() }
        val overflows = focusedP != null && gridPx > 0f && run {
            val visibleMs = minOf(focusedP.endTime, windowEnd) - maxOf(focusedP.startTime, windowStart)
            val cellPx = visibleMs * gridPx / GuideViewModel.VISIBLE_MS - with(density) { 22.dp.toPx() }
            texts.get(focusedP.rowId, guideTitle(focusedP), -1, GuideStyles.CELL_ON_ACCENT).size.width > cellPx
        }
        // The scrolling name, measured once (not every frame), at a steady speed: a short pause, along, a pause, back.
        // It's drawn on its own layer over the row, so only it redraws as it moves (the whole row's text was measured
        // and drawn again every frame, too much for a frame on some boxes: it juddered).
        val marqueeText = if (overflows && focusedP != null) texts.get(focusedP.rowId, guideTitle(focusedP), -1, GuideStyles.CELL_ON_ACCENT) else null
        // Where it goes (set while the row draws): its left edge, the room it has, the row's height.
        val marqueeAt = remember { FloatArray(3) }
        // Goes up when the row's drawing moves the name's room (the timeline paging along with the same programme
        // highlighted): the scrolling name is drawn again then even while it's paused, not only as it moves.
        val marqueeRoom = remember { mutableIntStateOf(0) }
        // How far along the name is, worked out from its real room (set as the row draws), so every name moves at the
        // same speed. Moved on about 20 times a second (ui/common/SlowMarquee), and only while it's actually moving:
        // the pauses at either end draw nothing new. (Every frame, it kept the screen redrawing 60 times a second.)
        val marquee = if (marqueeText != null) {
            val shift = remember(focusedP?.rowId) { mutableFloatStateOf(0f) }
            val text = rememberUpdatedState(marqueeText)
            val speed = with(density) { 60.dp.toPx() } / 1000f
            LaunchedEffect(focusedP?.rowId) {
                marqueeSteps { t -> shift.floatValue = marqueeShift(t, text.value.size.width - marqueeAt[1], speed); true }
            }
            shift
        } else null
        Box(Modifier.weight(1f).fillMaxHeight()) {
        // (On a layer of its own: the list scrolling moves the row's finished drawing rather than drawing every
        // programme and name again on each frame of the scroll. 2026-11-28.)
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            val pxPerMs = size.width / GuideViewModel.VISIBLE_MS
            val gap = 3.dp.toPx()
            val pad = 8.dp.toPx()
            val radius = if (square) CornerRadius.Zero else CornerRadius(Tokens.RowRadius.toPx())
            val outline = Stroke(1.dp.toPx())
            // Blocks narrower than this (five-minute fillers, news bulletins) get no name, no gap and no corners, so a
            // run of them reads as one quiet strip rather than a row of stubs with cut-off letters.
            val minText = 34.dp.toPx()
            val ordered = if (focusedRowId == null) programs else programs.sortedBy { it.rowId == focusedRowId }
            // The "now" line, a piece per row (reaching over the gaps between rows so it reads as one line): drawn on
            // the programme's block but under its name, so it no longer cuts through the words.
            val lineX = (now - windowStart) * pxPerMs
            var lineOwed = now >= windowStart && now < windowEnd
            val lineOver = 1.5.dp.toPx()
            val nowLine = { drawLine(lineColour.copy(alpha = 0.8f), Offset(lineX, -lineOver), Offset(lineX, size.height + lineOver), 1.dp.toPx()) }
            for (p in ordered) {
                if (p.endTime <= windowStart || p.startTime >= windowEnd) continue
                val x0 = (maxOf(p.startTime, windowStart) - windowStart) * pxPerMs
                val xEnd = (minOf(p.endTime, windowEnd) - windowStart) * pxPerMs
                val tiny = xEnd - x0 < minText
                val x1 = if (tiny) xEnd else xEnd - gap
                if (x1 - x0 < 1f) continue
                val isFocused = p.rowId == focusedRowId
                val color = when {
                    isFocused -> AppColors.Selection
                    p.endTime <= now -> cellPast
                    p.startTime <= now && p.endTime > now -> cellNow
                    else -> cellNext
                }
                val corners = if (tiny) CornerRadius.Zero else radius
                // Settings → Appearance → Transparency → Guide (the highlighted programme stays solid).
                drawRoundRect(if (isFocused) color else color.copy(alpha = color.alpha * guideAlpha), topLeft = Offset(x0, 0f), size = Size(x1 - x0, size.height), cornerRadius = corners)
                // On now: the part already gone lightly shaded up to the time line (Settings → Appearance → Elapsed shading).
                if (shadeElapsed && p.startTime <= now && p.endTime > now) {
                    val nowX = ((now - windowStart) * pxPerMs).coerceIn(x0, x1)
                    if (nowX > x0) clipRect(x0, 0f, nowX, size.height) {
                        drawRoundRect((if (isFocused) onAccent else Color.White).copy(alpha = 0.10f), topLeft = Offset(x0, 0f), size = Size(x1 - x0, size.height), cornerRadius = corners)
                    }
                }
                // No outline on solid blocks (the gap between them is the edge); a faint one only when the guide is
                // see-through, so blocks still read as blocks over a picture.
                if (!isFocused && !tiny && guideAlpha < 1f) drawRoundRect(Color.White.copy(alpha = 0.03f), topLeft = Offset(x0, 0f), size = Size(x1 - x0, size.height), cornerRadius = corners, style = outline)
                // On now: a bar along the bottom showing how far through it is (Settings → Appearance → Progress bars:
                // every channel, only the one you're watching, or none).
                val barsHere = when (progressBars) { 0 -> true; 1 -> playingLive; else -> false }
                if (barsHere && p.startTime <= now && p.endTime > now && x1 - x0 > 16.dp.toPx()) {
                    val inset = 6.dp.toPx()
                    val h = 3.dp.toPx()
                    val y = size.height - h - 4.dp.toPx()
                    val full = p.endTime - p.startTime
                    val done = (now - p.startTime).toFloat() / full
                    // The bar spans the whole programme, even where the cell runs off the left edge.
                    val px0 = (p.startTime - windowStart) * pxPerMs + inset
                    val px1 = (p.endTime - windowStart) * pxPerMs - gap - inset
                    val l = maxOf(px0, x0 + inset)
                    val r = minOf(px1, x1 - inset)
                    val fillEnd = (px0 + (px1 - px0) * done).coerceIn(l, r)
                    val bar = CornerRadius(h / 2)
                    if (r > l) {
                        drawRoundRect((if (isFocused) onAccent else Color.White).copy(alpha = 0.18f), topLeft = Offset(l, y), size = Size(r - l, h), cornerRadius = bar)
                        if (fillEnd > l) drawRoundRect(if (isFocused) onAccent else progressColour, topLeft = Offset(l, y), size = Size(fillEnd - l, h), cornerRadius = bar)
                    }
                }
                // The programme on screen right now keeps an accent outline, so you always know what's playing.
                val isPlaying = p.rowId == playingRowId || (playingLive && p.startTime <= now && p.endTime > now)
                if (isPlaying && !isFocused) {
                    val w = 2.5.dp.toPx()
                    drawRoundRect(accent, topLeft = Offset(x0 + w / 2, w / 2), size = Size(x1 - x0 - w, size.height - w), cornerRadius = corners,
                        style = Stroke(w))
                }
                if (lineOwed && p.startTime <= now && p.endTime > now) { nowLine(); lineOwed = false }
                val replayable = catchupFrom != null && p.startTime < now && p.startTime >= catchupFrom
                val iconSide = 12.dp.toPx()
                var textX = x0 + pad
                if (!tiny && replayable && programmeIcons && x1 - x0 > iconSide + 2 * pad) {
                    drawCatchupIcon(Offset(textX, (size.height - iconSide) / 2f), iconSide, if (isFocused) onAccent else iconColor)
                    textX += iconSide + 5.dp.toPx()
                }
                val textWidth = (x1 - textX - pad).toInt()
                val hasText = !tiny && textWidth > 0
                val scrolls = isFocused && marqueeText != null && hasText && marqueeText.size.width > textWidth
                if (scrolls) {
                    // Too long for its block: drawn by the layer above (only it redraws as it moves).
                    if (marqueeAt[0] != textX || marqueeAt[1] != textWidth.toFloat() || marqueeAt[2] != size.height) {
                        marqueeAt[0] = textX; marqueeAt[1] = textWidth.toFloat(); marqueeAt[2] = size.height
                        marqueeRoom.intValue++
                    }
                } else if (hasText) {
                    // Over and gone (no catch-up to replay it): its name steps back, so what you can still watch stands out.
                    val kind = when {
                        isFocused -> GuideStyles.CELL_ON_ACCENT
                        p.endTime <= now && !replayable -> GuideStyles.CELL_GONE
                        else -> GuideStyles.CELL
                    }
                    val layout = texts.get(p.rowId, guideTitle(p), textWidth, kind)
                    drawText(layout, topLeft = Offset(textX, (size.height - layout.size.height) / 2f))
                }
                val isRecorded = recorded.any { r -> minOf(r.last, p.endTime) - maxOf(r.first, p.startTime) > (p.endTime - p.startTime) / 2 }
                if (isRecorded && x1 - x0 > 20.dp.toPx()) {
                    val dot = 4.dp.toPx()
                    drawCircle(RecordRed, dot, Offset(x1 - pad - dot, size.height / 2f))
                }
            }
            // (No programme on now in this row: the line still passes through.)
            if (lineOwed) nowLine()
        }
        // The scrolling name, on its own layer (so each step redraws only it, not the whole row's programmes).
        if (marqueeText != null && marquee != null) Canvas(Modifier.matchParentSize().graphicsLayer()) {
            marqueeRoom.intValue
            val textX = marqueeAt[0]; val textWidth = marqueeAt[1]
            if (textWidth <= 0f) return@Canvas
            val shift = marquee.floatValue
            clipRect(left = textX, top = 0f, right = textX + textWidth, bottom = size.height) {
                drawText(marqueeText, topLeft = Offset(textX - shift, (size.height - marqueeText.size.height) / 2f))
            }
        }
        }
    }
}

private val RecordRed = Color(0xFFE53935)

/**
 * Where a scrolling guide name is [t] ms after it started, with [overflow] pixels more than its room: 60 units a
 * second for every name, a 1.2 s pause, along, 1.2 s at the end, back to the start.
 */
private fun marqueeShift(t: Long, overflow: Float, speed: Float): Float {
    val travel = overflow.coerceAtLeast(0f)
    val pause = 1_200L
    val scrollMs = (travel / speed).toLong().coerceAtLeast(1L)
    val at = t % (pause + scrollMs + pause)
    return when { at < pause -> 0f; at < pause + scrollMs -> (at - pause) * speed; else -> travel }
}

/** Rewind-style arrow marking channels and programmes with catch-up. */
private fun DrawScope.drawCatchupIcon(topLeft: Offset, side: Float, color: Color) {
    val stroke = side * 0.12f
    val x = topLeft.x
    val y = topLeft.y
    drawArc(
        color = color,
        startAngle = -60f,
        sweepAngle = 300f,
        useCenter = false,
        topLeft = Offset(x + stroke, y + stroke),
        size = Size(side - 2 * stroke, side - 2 * stroke),
        style = Stroke(width = stroke),
    )
    drawPath(
        Path().apply {
            moveTo(x + side * 0.46f, y + side * 0.1f)
            lineTo(x + side * 0.83f, y + side * 0.02f)
            lineTo(x + side * 0.73f, y + side * 0.4f)
            close()
        },
        color,
    )
    drawLine(color, Offset(x + side / 2, y + side * 0.3f), Offset(x + side / 2, y + side / 2), stroke)
    drawLine(color, Offset(x + side / 2, y + side / 2), Offset(x + side * 0.66f, y + side * 0.62f), stroke)
}

private fun xOf(t: Long, windowStart: Long, gridWidth: Dp): Dp =
    gridWidth * ((t - windowStart).toFloat() / GuideViewModel.VISIBLE_MS)

/** A programme's name in the guide and the channel list: with its series / episode or not (Appearance → Live TV). */
fun guideTitle(p: GuideProgram): String =
    if (AppColors.palette.opt(UiOpts.GUIDE_EPISODE) == 0) displayTitle(p) else p.title

fun displayTitle(p: GuideProgram): String {
    val se = when {
        p.season != null && p.episode != null -> ". S${p.season}E${p.episode}"
        p.episode != null -> ". E${p.episode}"
        else -> ""
    }
    val sep = if (se.isNotEmpty() && p.title.lastOrNull()?.let { it in "?!." } == true) " " else ""
    return p.title + if (sep.isEmpty()) se else sep + se.removePrefix(". ")
}

private fun logoUrl(serverUrl: String, logoId: Int) = "${serverUrl.trimEnd('/')}/api/channels/logos/$logoId/cache/"

/** A channel's logo: the provider's own address (IPTV provider) or Dispatcharr's cached logo. */
fun channelLogo(serverUrl: String, channel: ChannelListItem): String? =
    channel.logoUrl ?: channel.logoId?.let { logoUrl(serverUrl, it) }

fun formatNumber(n: Double): String = if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()

/**
 * [cursorState] as the guide's top shows it: a single press at once; presses coming quickly (within [QUICK_MS] of the
 * last) shown [SETTLE_MS] after they stop.
 */
@Composable
private fun rememberSettledCursor(cursorState: State<GuideCursor>): GuideCursor {
    val shown = remember { mutableStateOf(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { cursorState.value }) }
    LaunchedEffect(cursorState) {
        var lastAt = 0L
        snapshotFlow { cursorState.value }.collectLatest { c ->
            val t = android.os.SystemClock.uptimeMillis()
            val quick = t - lastAt < QUICK_MS
            lastAt = t
            if (quick) delay(SETTLE_MS)
            shown.value = c
        }
    }
    return shown.value
}
private const val QUICK_MS = 300L
private const val SETTLE_MS = 150L
