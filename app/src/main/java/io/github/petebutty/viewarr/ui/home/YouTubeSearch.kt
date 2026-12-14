package io.github.petebutty.viewarr.ui.home

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.data.youtube.YouTubeEngine
import io.github.petebutty.viewarr.ui.theme.UiOpts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * YouTube in search (2026-12-10: "drummer boy review" → a row of results): the videos YouTube itself gives for
 * what's typed, found with NewPipe Extractor (already in the app for trailers: no key, nothing to sign in to), played
 * in SmartTube (or the YouTube app). With Viewarr Tube on the box ([YouTubeEngine]) the results are its own (your
 * account's, signed in) and play here, in the app's own player. At the end, "More on YouTube" opens the YouTube page's
 * results (SmartTube's own without Viewarr Tube), and "Search in …"
 * any other app on the box that takes a search from another app. Settings → Playback → Trailers → YouTube in search.
 */
object YouTubeSearch {
    private const val TAG = "YouTubeSearch"

    class Video(val id: String, val title: String, val channel: String, val seconds: Long, val thumb: String?)

    /** The last few searches' results, so coming back to search (or Back from a video) doesn't ask YouTube again. */
    private val cache = object : LinkedHashMap<String, List<Video>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Video>>?) = size > 8
    }

    /** SmartTube's builds first (they play YouTube without ads), then the YouTube apps. */
    private val PLAYERS = listOf(
        "org.smarttube.stable", "org.smarttube.beta", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta",
        "com.liskovsoft.smarttubetv", "com.google.android.youtube.tv", "com.google.android.youtube",
    )
    private val SMARTTUBE = PLAYERS.take(5)

    fun on(): Boolean = AppColors.palette.opt(UiOpts.SEARCH_YOUTUBE) == 0

    /** Up to 20 videos for [query] (no Shorts, no live streams); empty when YouTube can't be reached. */
    suspend fun search(context: Context, query: String): List<Video> = withContext(Dispatchers.IO) {
        val q = query.trim()
        synchronized(cache) { cache[q] }?.let { return@withContext it }
        // Viewarr Tube's own results when it's on the box; the built-in finder below if it doesn't answer.
        if (YouTubeEngine.here) runCatching {
            YouTubeEngine.search(context, q).flatMap { it.items }
                .filter { it.kind == "video" && it.videoId != null && !it.live && !it.shorts && !it.upcoming }
                .distinctBy { it.videoId }.take(20)
                .map { Video(it.videoId.orEmpty(), it.title, it.subtitle.orEmpty(), it.durationMs / 1000, it.thumb) }
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { found -> synchronized(cache) { cache[q] = found }; return@withContext found }
        runCatching {
            if (NewPipe.getDownloader() == null) {
                synchronized(this@YouTubeSearch) { if (NewPipe.getDownloader() == null) NewPipe.init(io.github.petebutty.viewarr.data.trailers.OkHttpDownloader(okhttp3.OkHttpClient())) }
            }
            val ex = ServiceList.YouTube.getSearchExtractor(q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
            ex.fetchPage()
            ex.initialPage.items.filterIsInstance<StreamInfoItem>()
                .filter { it.streamType != StreamType.LIVE_STREAM && !it.isShortFormContent }
                .mapNotNull { v ->
                    val id = Uri.parse(v.url).getQueryParameter("v") ?: return@mapNotNull null
                    val thumb = v.thumbnails.filter { it.width in 1..800 }.maxByOrNull { it.width }?.url ?: v.thumbnails.firstOrNull()?.url
                    Video(id, v.name, v.uploaderName.orEmpty(), v.duration, thumb)
                }
                .take(20)
        }.onFailure { Log.w(TAG, "search failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(emptyList())
            .also { if (it.isNotEmpty()) synchronized(cache) { cache[q] = it } }
    }

    private fun start(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)

    /** Plays [v] here with Viewarr Tube on the box; else in SmartTube, the YouTube app, or whatever opens YouTube links. */
    fun play(context: Context, v: Video) {
        if (YouTubeEngine.here) { io.github.petebutty.viewarr.ui.youtube.YouTubePlayer.play(context, v.id, v.title, v.thumb, v.channel); return }
        val url = Uri.parse("https://www.youtube.com/watch?v=${v.id}")
        if (PLAYERS.none { start(context, Intent(Intent.ACTION_VIEW, url).setPackage(it)) }) start(context, Intent(Intent.ACTION_VIEW, url))
    }

    /** The YouTube page's results for [query] (Previewarr with Viewarr Tube); else SmartTube's own, or the YouTube app's. */
    fun more(context: Context, query: String) {
        if (YouTubeEngine.here && io.github.petebutty.viewarr.ui.launcher.Launcher.enabled) {
            io.github.petebutty.viewarr.ui.youtube.YouTubePage.show(search = query)
            io.github.petebutty.viewarr.ui.launcher.Launcher.goHome()
            return
        }
        if (SMARTTUBE.any { start(context, Intent(Intent.ACTION_SEARCH).setPackage(it).putExtra(SearchManager.QUERY, query)) }) return
        val url = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        if (PLAYERS.drop(5).none { start(context, Intent(Intent.ACTION_VIEW, url).setPackage(it)) }) start(context, Intent(Intent.ACTION_VIEW, url))
    }

    /** Whether something on this box can show YouTube (else the row isn't shown: nothing could play it). */
    fun canPlay(context: Context): Boolean = YouTubeEngine.installed(context) || PLAYERS.any { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    class App(val pkg: String, val name: String)

    /**
     * Apps on the box that take a search from another app (Android's search request), other than SmartTube (that's
     * "More on YouTube") and Android's own parts: only apps with a TV launcher icon.
     */
    fun searchApps(context: Context): List<App> = runCatching {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_SEARCH), 0)
            .map { it.activityInfo.packageName }.distinct()
            .filter { it != context.packageName && it != YouTubeEngine.PKG && it !in SMARTTUBE && pm.getLeanbackLaunchIntentForPackage(it) != null }
            .map { App(it, pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString()) }
            .sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun searchIn(context: Context, app: App, query: String) {
        start(context, Intent(Intent.ACTION_SEARCH).setPackage(app.pkg).putExtra(SearchManager.QUERY, query))
    }

    fun length(seconds: Long): String = when {
        seconds <= 0 -> ""
        seconds >= 3600 -> "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        else -> "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

/** The YouTube row in search, then More on YouTube and Search in … ([canFocus]: as the page's other results). */
@Composable
internal fun YouTubeSearchResults(query: String, canFocus: Boolean) {
    val context = LocalContext.current
    val q = query.trim()
    if (q.length < 2 || !YouTubeSearch.on()) return
    val playable = remember { YouTubeSearch.canPlay(context) }
    val apps = remember { YouTubeSearch.searchApps(context) }
    if (!playable && apps.isEmpty()) return
    // Asked once typing has paused, not for every letter.
    val videos by produceState<List<YouTubeSearch.Video>?>(null, q) {
        value = null
        if (!playable) { value = emptyList(); return@produceState }
        delay(700)
        value = YouTubeSearch.search(context, q)
    }
    val list = videos
    if (list != null && list.isEmpty() && apps.isEmpty() && !playable) return
    Spacer(Modifier.height(12.dp))
    Text("YouTube", fontSize = 16.sp, color = AppColors.TextPrimary, modifier = Modifier.padding(bottom = 6.dp), maxLines = 1)
    val cardMod = Modifier.width(240.dp).focusProperties { this.canFocus = canFocus }
    val colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
        containerColor = AppColors.Panel, contentColor = AppColors.TextPrimary,
        focusedContainerColor = AppColors.Accent, focusedContentColor = AppColors.OnAccent,
    )
    val shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.offset(x = (-10).dp)) {
        if (playable && list == null) item("loading") {
            Box(Modifier.width(240.dp).height(60.dp), contentAlignment = Alignment.CenterStart) {
                Text("Searching YouTube…", fontSize = 13.sp, color = AppColors.TextSecondary)
            }
        }
        items(list.orEmpty(), key = { "yt:" + it.id }) { v ->
            io.github.petebutty.viewarr.ui.common.Surface(onClick = { YouTubeSearch.play(context, v) }, modifier = cardMod, shape = shape, colors = colors) {
                Column {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                        coil.compose.AsyncImage(model = v.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        val len = YouTubeSearch.length(v.seconds)
                        if (len.isNotEmpty()) Text(len, fontSize = 11.sp, color = Color.White,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                    Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                        Text(v.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(v.channel, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // The whole search in SmartTube (or the YouTube app).
        if (playable) item("yt:more") {
            io.github.petebutty.viewarr.ui.common.Surface(onClick = { YouTubeSearch.more(context, q) }, modifier = cardMod, shape = shape, colors = colors) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                    Text("More on YouTube", fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text("“$q”", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        items(apps, key = { "app:" + it.pkg }) { app ->
            io.github.petebutty.viewarr.ui.common.Surface(onClick = { YouTubeSearch.searchIn(context, app, q) }, modifier = cardMod, shape = shape, colors = colors) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                    Text("Search in ${app.name}", fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("“$q”", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
