package io.github.petebutty.viewarr.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import io.github.petebutty.viewarr.data.media.CastMember
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors

/** The person whose page is open (a cast photo tapped on a title's page), or null. */
internal object MobilePerson {
    var open by mutableStateOf<CastMember?>(null)
}

/**
 * A person's page on a phone or tablet (2026-11-27): their photo, what they do, when and where they were born, their
 * story (tap for all of it), and the titles they're in as posters, best known first. A poster opens its page.
 */
@Composable
internal fun MobilePersonPage(c: CastMember) {
    val films: MediaViewModel = hiltViewModel(key = "media-Movie")
    val shows: MediaViewModel = hiltViewModel(key = "media-Show")
    BackHandler { MobilePerson.open = null }
    val d by produceState<io.github.petebutty.viewarr.data.media.PersonDetails?>(null, c.id) { value = films.personDetailsOf(c.id.toString(), c.name) }
    val details = d
    var fullBio by remember { mutableStateOf(false) }
    val credits = remember(details) {
        details?.credits.orEmpty().distinctBy { it.item.key }.sortedByDescending { it.votes + it.popularity * 10 }.map { it.item }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MobileColors.Background)) {
        val tile = posterWidth(maxWidth, maxHeight)
        LazyVerticalGrid(GridCells.Adaptive(tile), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    BrandBar(c.name, onBack = { MobilePerson.open = null })
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(110.dp).clip(CircleShape).background(MobileColors.Card), contentAlignment = Alignment.Center) {
                            (details?.photo ?: c.photo)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                ?: Text(c.name.take(1), color = Color.White, fontSize = 36.sp)
                        }
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(c.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            details?.roles?.let { Text(it, color = AppColors.Accent, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp)) }
                            val born = details?.born?.let { b ->
                                val age = java.time.Period.between(b, details.died ?: java.time.LocalDate.now()).years
                                "Born " + b.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) + if (details.died == null) " ($age)" else ""
                            }
                            val died = details?.died?.let { "Died " + it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) }
                            listOfNotNull(born, died, details?.place).forEach { Text(it, color = AppColors.TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    details?.bio?.takeIf { it.isNotBlank() }?.let { bio ->
                        Text(bio, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 21.sp, maxLines = if (fullBio) Int.MAX_VALUE else 6,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.dp).clickable { fullBio = !fullBio })
                        if (!fullBio) Text("More", color = AppColors.Accent, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp).clickable { fullBio = true })
                    }
                    if (details == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AppColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    }
                    else if (credits.isNotEmpty()) Text("Known for", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))
                    Spacer(Modifier.height(4.dp))
                }
            }
            items(credits, key = { it.key }) { item ->
                PosterTile(item, androidx.compose.ui.unit.Dp.Unspecified) {
                    MobilePerson.open = null
                    openTitle(if (item.type == MediaType.Show) shows else films, item, item.type)
                }
            }
        }
    }
}
