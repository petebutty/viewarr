package io.github.petebutty.viewarr.ui.plugins

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import io.github.petebutty.viewarr.ui.common.ButtonHint
import io.github.petebutty.viewarr.ui.common.CardAspect
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.launcher.PageHead
import io.github.petebutty.viewarr.ui.media.RowTitle
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.theme.appBackground
import kotlinx.coroutines.android.awaitFrame
import io.github.petebutty.viewarr.data.music.Art
import io.github.petebutty.viewarr.data.music.Song
import io.github.petebutty.viewarr.data.plugins.SlotPlugin
import io.github.petebutty.viewarr.data.plugins.SlotPlugins
import io.github.petebutty.viewarr.playback.MusicPlayer
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.SearchField
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A plugin's page (2026-12-14), from its tile on the home screen: its rows of cards, a search of it, and folders to
 * go into (Back comes out again, then closes the page). The same page for every plugin of this kind (SlotPlugins):
 * what's on it is the plugin's answer. OK plays a card (sound: in the music player, so it carries on while you
 * browse) or opens a folder; hold OK brings up its options (favourites), as on the Music pages.
 *
 * Made from the app's shared parts, so it looks and works like the other pages: the wallpaper behind it and room for
 * the corner picture (as the Library pages), square covers with the name under them and coloured tiles for folders
 * (as Music), the shared row titles, the hold-OK options pop-up, and the button hint pill.
 */
object PluginPage {
    var open by mutableStateOf<SlotPlugin?>(null)
        private set
    /** The card being fetched to play: its "Opening…" mark. */
    var loading by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun show(p: SlotPlugin) { open = p }
    fun close() { open = null }

    /** Which plugins are on the box, looked at again (the app came to the front; one was installed or removed). */
    fun look(c: android.content.Context) { scope.launch { SlotPlugins.look(c.applicationContext) } }

    /** What the music player knows a plugin's card as. */
    internal fun songId(p: SlotPlugin, ref: String) = "plugin:${p.pkg}:$ref"

    /** OK on something to play. */
    fun play(c: android.content.Context, p: SlotPlugin, card: SlotPlugins.Card) {
        if (loading != null) return
        loading = card.ref
        scope.launch {
            try {
                val got = SlotPlugins.play(c, p, card.ref)
                val art = (got.image ?: card.image)?.let { Art(it, it) }
                // (A station is one endless song to the music player: its name, and where it's from as the artist.)
                MusicPlayer.play(c, listOf(Song(
                    id = songId(p, card.ref), title = got.title.ifBlank { card.title }, artist = got.subtitle ?: card.subtitle.orEmpty(),
                    album = p.about?.name ?: p.name, albumId = null, track = null, disc = null, durationSec = 0, art = art, year = null, streamUrl = got.url,
                )))
            } catch (e: Exception) {
                Toast.makeText(c, e.message ?: "It couldn't be played", Toast.LENGTH_LONG).show()
            } finally {
                loading = null
            }
        }
    }
}

/** One thing the page can be showing; they stack, and Back takes the top one off. */
private class Showing(val title: String, val load: suspend (android.content.Context) -> List<SlotPlugins.Row>)

/** A cover in a row (the Music pages' album size), and a folder's tile (their genre tiles'). */
private val COVER = 140.dp
private val TILE_W = 200.dp
private val TILE_H = 76.dp

@Composable
fun PluginPageScreen(p: SlotPlugin) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val about = p.about
    val name = about?.name ?: p.name
    val trail = remember(p) { mutableStateListOf<Showing>() }
    var rows by remember(p) { mutableStateOf<List<SlotPlugins.Row>?>(null) }
    var problem by remember(p) { mutableStateOf<String?>(null) }
    var round by remember(p) { mutableIntStateOf(0) }
    // Hold OK on a card: its options.
    var optionsFor by remember(p) { mutableStateOf<SlotPlugins.Card?>(null) }
    // What's typed, and what's searched for (after a short pause, so each letter doesn't ask).
    var text by remember(p) { mutableStateOf("") }
    var words by remember(p) { mutableStateOf("") }
    LaunchedEffect(text) { delay(600); words = text.trim() }
    val home = remember(p) { Showing(name) { SlotPlugins.home(it, p) } }
    val found = remember(p, words) { Showing("Results for “$words”") { SlotPlugins.search(it, p, words) } }
    val showing = trail.lastOrNull() ?: if (words.isNotBlank()) found else home
    // The first card, highlighted when a list comes up (the page opening, a folder gone into).
    val first = remember { FocusRequester() }

    var shownFor by remember(p) { mutableStateOf<Showing?>(null) }
    LaunchedEffect(showing, round) {
        // (The same list again, after a favourite changed: it stays up while the new one is fetched.)
        val fresh = shownFor !== showing
        if (fresh) { rows = null; shownFor = showing }
        problem = null
        try { rows = showing.load(context).filter { it.items.isNotEmpty() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { problem = e.message ?: "$name couldn't be reached" }
        // (Not while typing a search: the highlight stays in the search box.)
        if (fresh && showing !== found && !rows.isNullOrEmpty()) { awaitFrame(); awaitFrame(); runCatching { first.requestFocus() } }
    }
    BackHandler(enabled = !MusicPlayer.nowPlayingOpen) {
        when {
            trail.isNotEmpty() -> trail.removeAt(trail.lastIndex)
            text.isNotEmpty() -> { text = ""; words = "" }
            else -> PluginPage.close()
        }
    }

    fun pick(card: SlotPlugins.Card) {
        if (card.kind == "folder") trail.add(Showing(card.title) { SlotPlugins.open(it, p, card.ref) })
        // (The one that's playing: OK goes to the player, where Stop is.)
        else if (MusicPlayer.current?.id == PluginPage.songId(p, card.ref)) MusicPlayer.nowPlayingOpen = true
        else PluginPage.play(context, p, card)
    }
    fun keep(card: SlotPlugins.Card) {
        scope.launch {
            runCatching { SlotPlugins.fav(context, p, card.ref) }
                // (The Music pages' words.)
                .onSuccess { now -> Toast.makeText(context, if (now) "★ Added to your favourites" else "Removed from your favourites", Toast.LENGTH_SHORT).show(); round++ }
                .onFailure { Toast.makeText(context, it.message ?: "That didn't work", Toast.LENGTH_SHORT).show() }
        }
    }

    // A film or live TV playing small in the corner (top left): the heading moves beside it, the rows start under it.
    val cornerUp = VodHost.active && VodHost.mini
    Box(Modifier.fillMaxSize().appBackground(titleArt = false).onPreviewKeyEvent { io.github.petebutty.viewarr.ui.music.MusicKeys.handle(it) }) {
        Column(Modifier.fillMaxSize()) {
            PageHead(cornerUp) {
                Column(Modifier.padding(horizontal = Tokens.Gutter)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary, maxLines = 1)
                        if (about?.search == true && trail.isEmpty()) io.github.petebutty.viewarr.ui.common.OkToTypeField(value = text, onValueChange = { text = it }, placeholder = "Search ${name.lowercase()}",
                            modifier = Modifier.width(420.dp).height(48.dp))
                    }
                    if (trail.isNotEmpty()) Text(showing.title, fontSize = 13.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
            val list = rows
            when {
                problem != null && list == null -> Note("$name couldn't be shown", problem.orEmpty())
                list == null -> Note("Loading…", "")
                list.isEmpty() -> Note(if (showing === found) "Nothing found for “$words”" else "Nothing here yet", "")
                // (One row only, a genre or a country: a wall of cards, not a single line of them.)
                list.size == 1 -> LazyVerticalGrid(GridCells.Fixed(6), Modifier.fillMaxSize().padding(top = 12.dp),
                    contentPadding = PaddingValues(start = Tokens.Gutter, end = Tokens.Gutter, top = 10.dp, bottom = 110.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    gridItemsIndexed(list[0].items, key = { _, c -> c.ref }) { i, c ->
                        PluginCard(p, c, null, if (i == 0) Modifier.focusRequester(first) else Modifier, { pick(c) }, { optionsFor = c })
                    }
                }
                // (Room at the bottom for the small now-playing bar, as on the Music pages.)
                else -> LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
                    itemsIndexed(list, key = { ri, r -> "$ri:" + r.title.orEmpty() }) { ri, r -> // (two untitled rows had the same key)
                        Column(Modifier.padding(top = 14.dp)) {
                            if (!r.title.isNullOrBlank()) RowTitle(r.title, Modifier.padding(horizontal = Tokens.Gutter))
                            LazyRow(contentPadding = PaddingValues(horizontal = Tokens.Gutter, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(r.items, key = { _, c -> c.ref }) { i, c ->
                                    PluginCard(p, c, COVER, if (ri == 0 && i == 0) Modifier.focusRequester(first) else Modifier, { pick(c) }, { optionsFor = c })
                                }
                            }
                        }
                    }
                }
            }
        }
        ButtonHint("plugin-page", if (MusicPlayer.active) "OK: play · hold OK: options · hold Back: stop" else "OK: play · hold OK: options")
    }
    optionsFor?.let { c ->
        OptionsPopup(
            title = c.title,
            subtitle = c.subtitle,
            options = buildList {
                add(PopupOption(if (c.kind == "folder") "Open" else "Play") { pick(c) })
                if (c.fav != null) add(PopupOption(if (c.fav) "★ Remove from favourites" else "☆ Add to favourites") { keep(c) })
            },
            onClose = { optionsFor = null },
        )
    }
}

@Composable
private fun Note(title: String, about: String) {
    Column(Modifier.padding(start = Tokens.Gutter, top = 40.dp, end = Tokens.Gutter)) {
        Text(title, fontSize = 18.sp, color = AppColors.TextPrimary)
        if (about.isNotBlank()) Text(about, fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * A card, as the Music pages draw theirs. Something to play: a square cover (a station's logo, whole, on a dark
 * square; its first letter under it for when there's none or it won't load) with its name under it, and a mark for
 * a favourite or the one playing. A folder: a coloured tile with its name in it (a colour per name, always the same).
 * [size] null: as wide as its grid cell.
 */
@Composable
private fun PluginCard(p: SlotPlugin, c: SlotPlugins.Card, size: androidx.compose.ui.unit.Dp?, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    if (c.kind == "folder") {
        val tint = Color.hsv((c.title.lowercase().hashCode().toUInt() % 360u).toFloat(), 0.55f, 0.55f)
        FocusCard(onClick = onClick, modifier = modifier.then(if (size != null) Modifier.width(TILE_W) else Modifier.fillMaxWidth()).height(TILE_H), containerColor = tint) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
                Text(c.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!c.subtitle.isNullOrBlank()) Text(c.subtitle, fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    val playing = MusicPlayer.current?.id == PluginPage.songId(p, c.ref)
    Column(if (size != null) Modifier.width(size) else Modifier.fillMaxWidth()) {
        FocusCard(onClick = onClick, onLongClick = onHold, modifier = modifier.then(if (size != null) Modifier.size(size) else Modifier.fillMaxWidth()),
            shape = Tokens.CardShape, aspect = CardAspect.Square) {
            Box(Modifier.fillMaxSize().background(Color(0xFF14161C))) {
                Text(c.title.trim().take(1).uppercase(), fontSize = 48.sp, color = AppColors.TextSecondary, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.Center))
                if (!c.image.isNullOrBlank()) coil.compose.AsyncImage(model = c.image, contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().background(Color(0xFF14161C)).padding(14.dp))
                val tag = when {
                    PluginPage.loading == c.ref -> "Opening…"
                    playing -> "Playing"
                    c.fav == true -> "★"
                    else -> ""
                }
                if (tag.isNotEmpty()) Text(tag, fontSize = 11.sp, color = if (playing) AppColors.OnAccent else Color.White, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .background(if (playing) AppColors.Accent else Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
        Text(c.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (!c.subtitle.isNullOrBlank()) Text(c.subtitle, fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
