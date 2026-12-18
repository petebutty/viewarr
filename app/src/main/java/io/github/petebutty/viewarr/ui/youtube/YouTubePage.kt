package io.github.petebutty.viewarr.ui.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The YouTube page (2026-12-12), from the home screen's YouTube tile once Viewarr Tube is on the box: YouTube's home,
 * your subscriptions, history and playlists as rows of cards like every other page here, and videos in the app's own
 * player. OK on a channel or playlist goes into it; Back comes out again, then closes the page.
 */
object YouTubePage {
    var open by mutableStateOf(false)
        private set
    /** Words to show results for as the page opens (search's "More on YouTube"); taken once. */
    internal var startSearch: String? = null

    /** The tab it opens on (a card on the TV home screen can open another than Home). */
    internal var startTab = 0

    // (The tab comes from outside too (a home-channel card's intent): one that doesn't exist is the first.)
    fun show(search: String? = null, tab: Int = 0) { startSearch = search; startTab = tab.takeIf { it in TABS.indices } ?: 0; open = true }
    /** A channel to go into (id, name), from the info bar's Go to channel: over whatever the page shows, or as it opens. */
    internal var startChannel by mutableStateOf<Pair<String, String>?>(null)
    // (Over the home screen, the only place the page is drawn: from search, or with another page open, it only came up
    // the next time home was.)
    fun showChannel(id: String, name: String) {
        startChannel = id to name; open = true
        val l = io.github.petebutty.viewarr.ui.launcher.Launcher
        if (!l.enabled) return
        l.settingsOpen = false
        io.github.petebutty.viewarr.ui.launcher.LauncherLibrary.close()
        io.github.petebutty.viewarr.ui.launcher.RequestsPage.close()
        io.github.petebutty.viewarr.ui.arr.ArrPage.close()
        io.github.petebutty.viewarr.ui.homeassistant.HaHomeScreen.close()
        l.goHome()
    }
    fun close() { open = false; YouTubePlayer.cancel() }
}

/** One thing the page can be showing; they stack, and Back takes the top one off. */
private class Showing(val title: String, val needsSignIn: Boolean = false, val channelId: String? = null, val load: suspend (android.content.Context) -> List<YouTubeEngine.Row>)

/** A row on the page: the engine's row, growing as more of it is asked for. */
private class Shelf(row: YouTubeEngine.Row) {
    var id = row.id
    val title = row.title
    var more by mutableStateOf(row.more)
    // (One of each, as more are added: cards are keyed by video, and a video twice in a row closed the app.)
    val cards = mutableStateListOf<YouTubeEngine.Card>().apply { addAll(row.items.filter { !it.shorts }.distinctBy { it.key }) }
    var asking = false
}

private val TABS = listOf(
    Showing("Home") { YouTubeEngine.rows(it, "home") },
    Showing("Subscriptions", needsSignIn = true) { YouTubeEngine.rows(it, "subscriptions") },
    Showing("Channels", needsSignIn = true) { YouTubeEngine.rows(it, "channels") },
    Showing("History", needsSignIn = true) { YouTubeEngine.rows(it, "history") },
    Showing("Playlists", needsSignIn = true) { YouTubeEngine.rows(it, "playlists") },
    // No Trending: YouTube closed its Trending page in 2025 and now refuses the request (400), SmartTube's too.
)

private val CHANNEL_SORTS = listOf("YouTube's order", "A to Z", "Z to A")

@Composable
fun YouTubePageScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(YouTubePage.startTab) }
    // (Above the tab: the channels, playlists and search results gone into.)
    val trail = remember { mutableStateListOf<Showing>() }
    var status by remember { mutableStateOf<YouTubeEngine.Status?>(null) }
    var shelves by remember { mutableStateOf<List<Shelf>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    var signingIn by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }
    // The Channels tab's quick search: what's typed, and what it's searched for (after a short pause, so each letter doesn't ask).
    var channelText by remember { mutableStateOf("") }
    var channelFor by remember { mutableStateOf("") }
    LaunchedEffect(channelText) { kotlinx.coroutines.delay(600); channelFor = channelText.trim() }
    val channelSearch = remember(channelFor) { Showing("Channels: “$channelFor”") { YouTubeEngine.searchChannels(it, channelFor) } }
    // The Channels tab's order: YouTube's own, or by name (kept for next time).
    val pagePrefs = remember { context.getSharedPreferences("youtube_page", android.content.Context.MODE_PRIVATE) }
    var channelSort by remember { mutableIntStateOf(pagePrefs.getInt("channel_sort", 0).coerceIn(0, CHANNEL_SORTS.lastIndex)) }
    val firstTab = remember { FocusRequester() }
    val showing = trail.lastOrNull() ?: if (tab == 2 && channelFor.isNotBlank()) channelSearch else TABS[tab]

    LaunchedEffect(Unit) {
        YouTubePage.startSearch?.let { q -> YouTubePage.startSearch = null; trail.add(Showing("Results for “$q”") { YouTubeEngine.search(it, q) }) }
        awaitFrame(); runCatching { firstTab.requestFocus() }
    }
    // (Not twice over when it's the channel already showing.)
    val goTo = YouTubePage.startChannel
    LaunchedEffect(goTo) {
        val (id, name) = goTo ?: return@LaunchedEffect
        YouTubePage.startChannel = null
        if (trail.lastOrNull()?.channelId != id) trail.add(Showing(name, channelId = id) { YouTubeEngine.channel(it, id) })
    }
    // (A look that was overtaken by a newer one says nothing: its "cancelled" was being shown as YouTube's answer.)
    LaunchedEffect(round) {
        // (The engine can fail its first question after it's started, or say "not signed in" before it has read the
        // sign-in: so it's asked again, a few times, rather than trusted the first time. Signed in: it stops at once.)
        for (attempt in 0 until 4) {
            val got = try { YouTubeEngine.status(context) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (got != null) status = got
            if (got?.signedIn == true) break
            kotlinx.coroutines.delay(1_500)
        }
    }
    val signedIn = status?.signedIn == true
    LaunchedEffect(showing, round, signedIn) {
        shelves = null; problem = null
        if (showing.needsSignIn && !signedIn) return@LaunchedEffect
        try { shelves = showing.load(context).map { Shelf(it) }.filter { it.cards.isNotEmpty() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { problem = e.message ?: "YouTube couldn't be reached" }
    }
    // (Not while a video covers the page: Back is the player's then, e.g. to close its Resolution menu.)
    BackHandler(enabled = !io.github.petebutty.viewarr.ui.media.VodHost.covering) { if (trail.isNotEmpty()) trail.removeAt(trail.lastIndex) else YouTubePage.close() }

    fun askMore(s: Shelf) {
        if (!s.more || s.asking) return
        s.asking = true
        scope.launch {
            val next = runCatching { YouTubeEngine.more(context, s.id) }.getOrNull()
            if (next == null || next.items.isEmpty()) s.more = false
            else { s.id = next.id; s.more = next.more; s.cards.addAll(next.items.filter { c -> !c.shorts && s.cards.none { it.key == c.key } }) }
            s.asking = false
        }
    }
    fun pick(card: YouTubeEngine.Card) {
        val video = card.videoId
        val ref = card.ref
        when {
            card.kind == "video" && video != null -> YouTubePlayer.play(
                context, video, card.title, card.thumb, card.subtitle,
                resumeMs = if (card.watched in 1..94 && card.durationMs > 0) card.durationMs * card.watched / 100 else 0,
            )
            card.kind == "channel" && card.channelId != null -> card.channelId.let { id -> trail.add(Showing(card.title, channelId = id) { YouTubeEngine.channel(it, id) }) }
            ref != null -> trail.add(Showing(card.title) { YouTubeEngine.open(it, ref) })
            video != null -> YouTubePlayer.play(context, video, card.title, card.thumb, card.subtitle)
        }
    }

    // (Music or a radio station in the small bar: hold Back as on the home screen, MusicKeys.)
    Box(Modifier.fillMaxSize().background(AppColors.Background).then(io.github.petebutty.viewarr.ui.music.MusicKeys.onKeys)) {
        // A film playing small in the corner (top left, theme/CornerPicture.kt) would sit over the first cards: like the
        // library pages (LibraryPages.PageHead), the heading moves beside it, on two lines as it's too long for one there,
        // and the rows start under it.
        val cornerUp = io.github.petebutty.viewarr.ui.media.VodHost.active && io.github.petebutty.viewarr.ui.media.VodHost.mini
        val (cw, ch) = io.github.petebutty.viewarr.ui.theme.CornerPicture.size()
        val cornerInset = io.github.petebutty.viewarr.ui.theme.CornerPicture.inset
        Column(Modifier.fillMaxSize().padding(top = 26.dp)) {
            val title: @Composable () -> Unit = {
                // (The page's name as YouTube writes its own: the red play badge, then the name heavy and close-set.)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 14.dp)) {
                    androidx.compose.foundation.Canvas(Modifier.width(40.dp).height(28.dp)) {
                        drawRoundRect(Color(0xFFFF0000), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height * 0.28f))
                        val play = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width * 0.40f, size.height * 0.28f); lineTo(size.width * 0.40f, size.height * 0.72f)
                            lineTo(size.width * 0.68f, size.height * 0.50f); close()
                        }
                        drawPath(play, Color.White)
                    }
                    Text("YouTube", fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp, color = AppColors.TextPrimary, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                }
            }
            val tabs: @Composable () -> Unit = {
                TABS.forEachIndexed { i, t ->
                    Pill(t.title, lit = trail.isEmpty() && tab == i, modifier = if (i == 0) Modifier.focusRequester(firstTab) else Modifier) { trail.clear(); tab = i }
                }
            }
            val ends: @Composable () -> Unit = {
                UpdatePill()
                Pill("Search", lit = false) { io.github.petebutty.viewarr.ui.launcher.Launcher.openSearch() }
                val who = status?.accounts?.firstOrNull { it.selected } ?: status?.accounts?.firstOrNull()
                Pill(if (signedIn) who?.name?.takeIf { it.isNotBlank() } ?: "Signed in" else "Sign in", lit = false) { if (signedIn) accountMenu = true else signingIn = true }
            }
            if (cornerUp) {
                Column(Modifier.fillMaxWidth().padding(start = cornerInset.first + cw + 12.dp, end = Tokens.Gutter)
                    .heightIn(min = cornerInset.second + ch - 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        title(); Box(Modifier.weight(1f)); ends()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { tabs() }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = Tokens.Gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    title(); tabs(); Box(Modifier.weight(1f)); ends()
                }
            }
            // (A channel's page: Add to home screen puts it there as a row of its latest videos. YouTubeFavourites.)
            val favId = showing.channelId
            if (trail.isNotEmpty() && favId != null) Row(Modifier.padding(start = Tokens.Gutter, top = 10.dp, end = Tokens.Gutter),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(showing.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                var fav by remember(favId) { mutableStateOf(YouTubeFavourites.isOn(context, favId)) }
                Pill(if (fav) "★ On the home screen" else "☆ Add to home screen", lit = fav) { fav = YouTubeFavourites.toggle(context, favId, showing.title) }
            } else if (trail.isNotEmpty()) Text(showing.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = Tokens.Gutter, top = 14.dp, end = Tokens.Gutter))
            // (Channels tab: a quick search for channels, by name, instead of only the ones you subscribe to.)
            // (And their order: OK on Sort goes to the next one.)
            if (tab == 2 && trail.isEmpty()) Row(Modifier.padding(start = Tokens.Gutter, top = 12.dp, end = Tokens.Gutter), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                io.github.petebutty.viewarr.ui.common.OkToTypeField(
                    value = channelText, onValueChange = { channelText = it }, placeholder = "Search YouTube channels",
                    modifier = Modifier.width(460.dp).height(48.dp))
                Pill("Sort: " + CHANNEL_SORTS[channelSort], lit = channelSort != 0) {
                    channelSort = (channelSort + 1) % CHANNEL_SORTS.size
                    pagePrefs.edit().putInt("channel_sort", channelSort).apply()
                }
            }
            val list = shelves
            when {
                showing.needsSignIn && !signedIn -> Note("Sign in to see your ${showing.title.lowercase()}", "Sign in, at the top right, shows a code to type on your phone or computer.")
                problem != null -> Note("YouTube couldn't be shown", problem.orEmpty())
                list == null -> Note("Loading…", "")
                list.isEmpty() -> Note("Nothing here yet", "")
                // (One row only, e.g. Subscriptions or a playlist: a wall of cards, not a single line of them.)
                list.size == 1 -> {
                    val s = list[0]
                    // The Channels tab by name: every channel is needed to put them in order, so the rest are asked
                    // for now (a page at a time, at most 30 pages), not as the wall is scrolled.
                    val byName = tab == 2 && trail.isEmpty() && channelSort != 0
                    LaunchedEffect(byName, s) {
                        if (!byName) return@LaunchedEffect
                        var pages = 0
                        while (s.more && pages < 30) { if (!s.asking) { askMore(s); pages++ }; delay(250) }
                    }
                    val cards = if (!byName) s.cards else remember(channelSort, s.cards.size, s) {
                        val named = s.cards.sortedBy { it.title.trim().lowercase() }
                        if (channelSort == 2) named.reversed() else named
                    }
                    LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize().padding(top = 12.dp),
                        contentPadding = PaddingValues(horizontal = Tokens.Gutter, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        gridItemsIndexed(cards, key = { _, c -> c.key }) { i, c ->
                            if (!byName && i >= s.cards.size - 4) LaunchedEffect(s.id) { askMore(s) }
                            VideoCard(c, Modifier.fillMaxWidth()) { pick(c) }
                        }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp), contentPadding = PaddingValues(bottom = 30.dp)) {
                    items(list, key = { it.title + "#" + it.cards.firstOrNull()?.key }) { s ->
                        Column(Modifier.padding(top = 12.dp)) {
                            if (!s.title.isNullOrBlank()) Text(s.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = Tokens.Gutter, bottom = 4.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = Tokens.Gutter, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(s.cards, key = { _, c -> c.key }) { i, c ->
                                    if (i >= s.cards.size - 3) LaunchedEffect(s.id) { askMore(s) }
                                    VideoCard(c, Modifier.width(232.dp)) { pick(c) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (signingIn) SignInPanel(onClose = { signingIn = false; round++ })
    if (accountMenu) OptionsPopup(
        title = status?.accounts?.firstOrNull { it.selected }?.name ?: "YouTube account",
        options = listOf(PopupOption("Sign out", destructive = true, confirm = "Sign out of YouTube on this box?") {
            scope.launch { runCatching { YouTubeEngine.signOut(context) }; round++ }
        }),
        onClose = { accountMenu = false },
    )
}

@Composable
private fun Pill(label: String, lit: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // (Highlighted, it fills with the theme's accent: its words in the colour that reads on that. They were the page's
    // own text colour, which on a light accent couldn't be read.)
    var focused by remember { mutableStateOf(false) }
    FocusCard(onClick = onClick, modifier = modifier.height(34.dp).onFocusChanged { focused = it.isFocused }, shape = RoundedCornerShape(50),
        containerColor = if (lit) AppColors.Accent.copy(alpha = 0.35f) else AppColors.Panel, focusedContainerColor = AppColors.Accent) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (focused) AppColors.OnAccent else AppColors.TextPrimary, maxLines = 1,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp))
    }
}

/**
 * The plugin behind this page has a newer version out (usually a fix for something YouTube changed): shown only then,
 * OK gets it and installs it. Settings → Plugins has the same, with Remove.
 */
@Composable
private fun UpdatePill(vm: io.github.petebutty.viewarr.ui.settings.BoxPluginsViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    val states = vm.states.collectAsStateWithLifecycle().value
    LaunchedEffect(Unit) { vm.autoLook() }
    val plugin = io.github.petebutty.viewarr.data.plugins.BoxPlugins.ViewarrTube
    val s = states[plugin.id]
    if (s == null || !s.hasUpdate) return
    val label = when (val phase = s.phase) {
        is io.github.petebutty.viewarr.data.plugins.PluginPhase.Downloading -> "Updating… ${(phase.progress * 100).toInt()}%"
        io.github.petebutty.viewarr.data.plugins.PluginPhase.Installing -> "Updating…"
        io.github.petebutty.viewarr.data.plugins.PluginPhase.NeedsPermission -> "Allow the update"
        is io.github.petebutty.viewarr.data.plugins.PluginPhase.Failed -> "Update failed: try again"
        else -> "Update"
    }
    Pill(label, lit = true) { vm.act(plugin) }
}

@Composable
private fun Note(title: String, about: String) {
    Column(Modifier.padding(start = Tokens.Gutter, top = 40.dp, end = Tokens.Gutter)) {
        Text(title, fontSize = 18.sp, color = AppColors.TextPrimary)
        if (about.isNotBlank()) Text(about, fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A video, channel or playlist card: its picture, how long it is (or what it is), how far it's been watched, its name. */
@Composable
private fun VideoCard(c: YouTubeEngine.Card, modifier: Modifier, onClick: () -> Unit) {
    val getting = YouTubePlayer.loading != null && YouTubePlayer.loading == c.videoId
    FocusCard(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(10.dp), containerColor = AppColors.Panel) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                coil.compose.AsyncImage(model = c.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                val tag = when {
                    getting -> "Opening…"
                    c.live -> "LIVE"
                    c.upcoming -> "Upcoming"
                    c.kind == "channel" -> "Channel"
                    c.kind == "playlist" -> "Playlist"
                    else -> c.badge ?: io.github.petebutty.viewarr.ui.home.YouTubeSearch.length(c.durationMs / 1000)
                }
                if (tag.isNotEmpty()) Text(tag, fontSize = 11.sp, color = Color.White, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .background(if (c.live) Color(0xFFE11D48) else Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                if (c.watched in 1..100) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(c.watched / 100f).height(3.dp).background(AppColors.Accent))
            }
            Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                Text(c.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                Text(c.subtitle.orEmpty(), fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Signing in, YouTube's TV way: a code to type at the address shown, on a phone or computer already signed in to
 * Google. Viewarr Tube waits for it to be used; this looks every couple of seconds and closes once it has been.
 */
@Composable
private fun SignInPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<YouTubeEngine.SignIn?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            state = YouTubeEngine.signInStart(context)
            while (state?.state == "waiting" || state?.state == "starting") { delay(2_000); state = YouTubeEngine.signInState(context) }
            if (state?.state == "done") onClose() else problem = state?.error ?: "YouTube didn't give a code. Try again in a moment."
        } catch (e: YouTubeEngine.Failed) { problem = e.message }
    }
    PopupPanel(onClose = { scope.launch { YouTubeEngine.signInCancel(context) }; onClose() }, width = 520.dp) {
        PopupTitle("Sign in to YouTube", "On your phone or computer, go to the address below and type the code. This closes by itself once you have.")
        val s = state
        when {
            problem != null -> Text(problem.orEmpty(), fontSize = 14.sp, color = AppColors.TextSecondary)
            s?.code == null -> Text("Getting a code…", fontSize = 14.sp, color = AppColors.TextSecondary)
            else -> {
                Text(s.url.removePrefix("https://"), fontSize = 20.sp, color = AppColors.TextPrimary)
                Text(s.code, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = AppColors.Accent, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            }
        }
        FocusCard(onClick = { scope.launch { YouTubeEngine.signInCancel(context) }; onClose() }, modifier = Modifier.padding(top = 14.dp).height(38.dp), shape = RoundedCornerShape(50)) {
            Text("Cancel", fontSize = 14.sp, color = AppColors.TextPrimary, modifier = Modifier.align(Alignment.Center).padding(horizontal = 22.dp))
        }
    }
}
