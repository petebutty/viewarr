package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.media.CastMember
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.media.oneEach
import io.github.petebutty.viewarr.ui.common.InfoRows
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.media.VodHost
import io.github.petebutty.viewarr.ui.player.CardOption
import io.github.petebutty.viewarr.ui.player.OsdPoster
import io.github.petebutty.viewarr.ui.player.OsdRow
import io.github.petebutty.viewarr.ui.player.PlayerBridge

/**
 * The rows under a film's info bar (Down from its buttons) for a film started from Previewarr's home screen
 * (2026-12-10). Viewarr's screens build them (HomeScreen's rememberInfoBarRows), but those aren't up while the home
 * screen is, so a film played from home had none but Episodes. Built here from the same lists: Continue watching,
 * Recently added, your watchlist, More like this, and the cast with the picked actor's films. (The channel rows and
 * Recordings come with Viewarr's screens.)
 */
@Composable
internal fun FilmRowsHome(movies: MediaViewModel, shows: MediaViewModel, openTitle: (MediaItem) -> Unit) {
    val guide = androidx.hilt.navigation.compose.hiltViewModel<io.github.petebutty.viewarr.ui.guide.GuideViewModel>()
    val active = VodHost.active
    val kinds = InfoRows.active(InfoRows.FILM)
    val playingMovie by movies.playing.collectAsStateWithLifecycle()
    val playingShow by shows.playing.collectAsStateWithLifecycle()
    val watch = (playingShow ?: playingMovie)?.watch?.takeIf { active }
    val contShows by shows.continueList.collectAsStateWithLifecycle()
    val contFilms by movies.continueList.collectAsStateWithLifecycle()
    val recentMovies by movies.recent.collectAsStateWithLifecycle()
    val recentShows by shows.recent.collectAsStateWithLifecycle()
    val movieRows by movies.menuRows.collectAsStateWithLifecycle()
    val showRows by shows.menuRows.collectAsStateWithLifecycle()
    var cast by remember { mutableStateOf<List<CastMember>>(emptyList()) }
    var pick by remember { mutableStateOf<CastMember?>(null) }
    var pickFilms by remember { mutableStateOf<Map<Int, List<MediaItem>>>(emptyMap()) }

    // What the chosen rows need, once a film is playing.
    LaunchedEffect(active, kinds) {
        if (!active) { pick = null; return@LaunchedEffect }
        if (InfoRows.Kind.CONTINUE in kinds) { shows.loadContinueList(MediaType.Show); if (io.github.petebutty.viewarr.ui.media.ContinueList.filmsOn) movies.loadContinueList(MediaType.Movie) }
        if (InfoRows.Kind.RECENTLY_ADDED in kinds) { movies.loadRecent(MediaType.Movie); shows.loadRecent(MediaType.Show) }
        if (InfoRows.Kind.WATCHLIST in kinds) { movies.load(MediaType.Movie); shows.load(MediaType.Show) }
    }
    LaunchedEffect(watch?.tmdbId, watch?.type, InfoRows.Kind.CAST in kinds) {
        cast = emptyList()
        val w = watch ?: return@LaunchedEffect
        val id = w.tmdbId ?: return@LaunchedEffect
        if (InfoRows.Kind.CAST !in kinds) return@LaunchedEffect
        cast = runCatching { guide.titleCastFor(w.type == MediaType.Show, id) }.getOrDefault(emptyList())
    }
    LaunchedEffect(pick?.id) {
        val c = pick ?: return@LaunchedEffect
        val id = c.id ?: return@LaunchedEffect
        if (id in pickFilms) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        val d = movies.personDetailsOf(id.toString(), c.name)
        pickFilms = pickFilms + (id to d?.credits.orEmpty().sortedByDescending { it.votes }.map { it.item }.distinctBy { it.key }.take(30))
    }

    fun notPlaying(l: List<MediaItem>) = watch?.let { w ->
        l.filterNot { it.type == w.type && ((w.tmdbId != null && it.tmdbId == w.tmdbId) || (w.imdbId != null && it.imdbId == w.imdbId)) }
    } ?: l
    fun mix(a: List<MediaItem>, b: List<MediaItem>) =
        (0 until maxOf(a.size, b.size)).flatMap { i -> listOfNotNull(a.getOrNull(i), b.getOrNull(i)) }.distinctBy { it.tmdbId?.let { id -> "${it.type}:$id" } ?: it.key }.take(20)
    // A title as a card: OK opens its page (the film stops); Continue watching's carry on instead (it plays next).
    fun card(item: MediaItem, resume: Boolean = false, poster: Boolean = false): OsdPoster {
        val show = item.type == MediaType.Show
        val carryOn = resume && (item.progress != null || item.nextSeason != null)
        return OsdPoster(key = item.key, title = item.title, subtitle = item.subtitle,
            image = if (poster) item.poster ?: item.backdrop else item.backdrop ?: item.poster, portrait = poster && item.poster != null,
            progress = item.progress, plays = carryOn,
            options = if (!carryOn) emptyList() else listOf(CardOption(if (show) "Go to show" else "Go to film") { VodHost.close(); openTitle(item) }),
        ) { if (carryOn) (if (show) shows.quickNextUp(item) else movies.quickPlay(item)) else openTitle(item) }
    }

    val rows: List<Pair<String, OsdRow>> = if (!active) emptyList() else kinds.flatMap { k ->
        val row = when (k) {
            InfoRows.Kind.CONTINUE -> OsdRow("Continue watching", notPlaying(io.github.petebutty.viewarr.ui.media.ContinueList.together(contShows, contFilms)).take(25).map { card(it, resume = true) })
            InfoRows.Kind.RECENTLY_ADDED -> OsdRow("Recently added", mix(recentMovies.orEmpty(), recentShows.orEmpty()).map { card(it) })
            InfoRows.Kind.WATCHLIST -> OsdRow("Your watchlist", mix(movieRows.rows.firstOrNull { it.id.startsWith("trakt-watchlist") }?.items.orEmpty(),
                showRows.rows.firstOrNull { it.id.startsWith("trakt-watchlist") }?.items.orEmpty()).map { card(it) })
            InfoRows.Kind.SIMILAR -> OsdRow("More like this", (if (playingShow != null) shows else movies).similarToPlaying().take(20).map { card(it) })
            InfoRows.Kind.CAST -> OsdRow("Cast", cast.oneEach().map { c ->
                OsdPoster(key = "cast-${c.id ?: c.name}", title = c.name, subtitle = c.character, image = c.photo, portrait = true, stays = true,
                    onFocus = { if (c.id != null && pick?.id != c.id) pick = c }) {}
            })
            else -> null
        }?.takeIf { it.items.isNotEmpty() }
        val with = if (row == null || k != InfoRows.Kind.CAST) null else pick?.let { c ->
            c.id?.let { pickFilms[it] }?.takeIf { it.isNotEmpty() }?.let { "cast_films" to OsdRow("Films and shows with ${c.name}", it.map { item -> card(item, poster = true) }) }
        }
        listOfNotNull(row?.let { k.id to it }, with)
    }
    SideEffect { PlayerBridge.filmRows = rows }
}
