package io.github.petebutty.viewarr.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType

/**
 * A film that can't be watched at home yet: "In cinemas", "Out 9 Jan" or "Coming 19 Mar" in its tile's top left corner,
 * on every tile and poster (2026-12-17). The badge itself is worked out in CatalogRepository.releaseBadge.
 */
internal object ReleaseBadge {
    /** Set by MediaViewModel: the badge for a film, null for none. */
    @Volatile var lookup: (suspend (MediaItem) -> String?)? = null

    @Composable
    fun BoxScope.Pill(item: MediaItem) {
        if (item.type != MediaType.Movie || item.owned || item.addedAt != null) return
        val badge by produceState<String?>(null, item.key) { value = runCatching { lookup?.invoke(item) }.getOrNull() }
        badge?.let {
            Text(it, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}
