package io.github.petebutty.viewarr.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.petebutty.viewarr.data.sports.SportFollow
import io.github.petebutty.viewarr.data.sports.SportGame
import io.github.petebutty.viewarr.data.sports.SportsRepository
import io.github.petebutty.viewarr.ui.theme.AppColors
import javax.inject.Inject

/** The phone's Sports page: open or not (the trophy button on Live TV). */
internal object MobileSportsNav {
    var open by mutableStateOf(false)
}

@HiltViewModel
class MobileSportsViewModel @Inject constructor(val repo: SportsRepository) : ViewModel()

/**
 * Your teams' fixtures (2026-11-27, "just followed teams' fixtures or next fixture"): a card per team you follow (Settings
 * → Sports), its next game big (who, when, the competition; the score when it's on), then the few after it. Leagues
 * you follow show their next games the same way. Nothing else: no scoreboards of every sport.
 */
@Composable
internal fun MobileSportsPage() {
    val vm: MobileSportsViewModel = hiltViewModel()
    BackHandler { MobileSportsNav.open = false }
    val follows by vm.repo.follows.collectAsState(initial = null)
    Box(Modifier.fillMaxSize().background(MobileColors.Background)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "top") { BrandBar("Sports", onBack = { MobileSportsNav.open = false }) }
            val list = follows
            when {
                list == null -> item(key = "wait") { PhoneNote("Loading…") }
                list.isEmpty() -> item(key = "none") {
                    PhoneNote("Follow your teams in Settings → Sports, and their fixtures show here.")
                    Box(Modifier.padding(horizontal = 16.dp)) { PhoneButton("Choose teams", Modifier.fillMaxWidth()) { MobileSportsNav.open = false; MobileSettingsNav.open = true; MobileSettingsNav.page = "m:sports" } }
                }
                else -> items(list.sortedWith(compareBy({ it.kind != SportFollow.Kind.Team }, { !it.pinned })), key = { it.shortcutId }) { f -> FollowCard(vm.repo, f) }
            }
        }
    }
}

@Composable
private fun FollowCard(repo: SportsRepository, f: SportFollow) {
    val games by produceState<List<SportGame>?>(null, f.shortcutId) { value = runCatching { repo.games(f) }.getOrDefault(emptyList()) }
    val now = System.currentTimeMillis()
    // On now first, then what's to come, soonest first; the last result if nothing's coming.
    val coming = games.orEmpty().filter { it.state == "in" || (it.state == "pre" && it.start > now - 3 * 3_600_000L) }.sortedWith(compareBy({ it.state != "in" }, { it.start }))
    val last = games.orEmpty().filter { it.state == "post" }.maxByOrNull { it.start }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MobileColors.Card).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                f.logo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    ?: Text(repo.league(f.league).emoji, fontSize = 20.sp)
            }
            Column(Modifier.padding(start = 10.dp)) {
                Text(f.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (f.kind == SportFollow.Kind.Team) Text(repo.league(f.league).name, color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            games == null -> Text("Loading fixtures…", color = AppColors.TextSecondary, fontSize = 14.sp)
            coming.isEmpty() -> {
                Text("No fixtures coming up.", color = AppColors.TextSecondary, fontSize = 14.sp)
                last?.let { Spacer(Modifier.height(8.dp)); Text("Last: " + it.title + (it.score?.let { s -> "  $s" } ?: ""), color = AppColors.TextSecondary, fontSize = 13.sp, maxLines = 2) }
            }
            else -> {
                NextGame(coming.first())
                // (The few after it, a line each.)
                coming.drop(1).take(if (f.kind == SportFollow.Kind.Team) 3 else 4).forEach { g ->
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(whenText(g.start, short = true), color = AppColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.width(96.dp), maxLines = 1)
                        Text(g.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** The next game, big: both sides with their badges, when (or the score and the minute, on now), the competition. */
@Composable
private fun NextGame(g: SportGame) {
    val live = g.state == "in"
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (live) "● On now" + (g.detail?.let { "  ·  $it" } ?: "") else whenText(g.start, short = false),
            color = if (live) AppColors.Accent else AppColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        if (g.isEvent) Text(g.home, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Side(g.home, g.homeLogo, Modifier.weight(1f))
            Text(if (live) g.score ?: "v" else "v", color = Color.White, fontSize = if (live) 22.sp else 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
            Side(g.away, g.awayLogo, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text(g.leagueName, color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun Side(name: String, logo: String?, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { logo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) } }
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

/** "Today 15:00", "Tomorrow 19:45", "Sat 29 Nov 12:30" (short: "Sat 29 Nov"). */
private fun whenText(at: Long, short: Boolean): String {
    val zone = java.time.ZoneId.systemDefault()
    val d = java.time.Instant.ofEpochMilli(at).atZone(zone)
    val today = java.time.LocalDate.now(zone)
    val time = d.format(io.github.petebutty.viewarr.ui.theme.Dates.time)
    val day = when (d.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM"))
    }
    return if (short && day.length > 8) day else "$day $time"
}

/** A team's next game in a small card (Home's My teams row): badges, who, when, the competition; on now: the score. */
@Composable
internal fun NextFixtureCard(repo: SportsRepository, f: SportFollow, onTap: () -> Unit) {
    val games by produceState<List<SportGame>?>(null, f.shortcutId) { value = runCatching { repo.games(f) }.getOrDefault(emptyList()) }
    val now = System.currentTimeMillis()
    val g = games.orEmpty().filter { it.state == "in" || (it.state == "pre" && it.start > now - 3 * 3_600_000L) }.minWithOrNull(compareBy({ it.state != "in" }, { it.start }))
    Column(Modifier.width(230.dp).clip(RoundedCornerShape(16.dp)).background(MobileColors.Card).clickable(onClick = onTap).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { f.logo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) } }
            Text(f.name, color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        }
        when {
            games == null -> Text("Loading…", color = AppColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            g == null -> Text("No fixtures coming up", color = AppColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            else -> {
                val live = g.state == "in"
                Text(if (live) "● On now" + (g.score?.let { "  $it" } ?: "") else whenText(g.start, short = false),
                    color = if (live) AppColors.Accent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                Text(g.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                Text(g.leagueName, color = AppColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
