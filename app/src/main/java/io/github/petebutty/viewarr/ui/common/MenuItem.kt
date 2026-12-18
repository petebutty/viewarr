package io.github.petebutty.viewarr.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.theme.AppColors

/**
 * Flat menu row (the side menu, settings lists, pop-up menus): no growing when highlighted. Highlighted: the accent
 * fill and the rotating glow ring every highlighted thing outside the TV guide has (2026-12-02: one highlight, not two).
 */
@Composable
fun MenuItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    dim: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /** Shorter rows, smaller text (pop-up menus such as the guide's record menu). */
    compact: Boolean = false,
    /** A second, smaller line under [text] (Play from: the release's file name). */
    detail: String? = null,
    /** Pictures before [trailing] (a stream's badges, StreamBadges). */
    badges: (@Composable () -> Unit)? = null,
) {
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(if (detail != null) 48.dp else if (compact) 28.dp else 34.dp)
            .onFocusChanged { focused = it.isFocused }.glowHighlight(focused, RoundedCornerShape(6.dp)),
        scale = ClickableSurfaceDefaults.scale(scale = 1f, focusedScale = 1f, pressedScale = 1f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AppColors.CellCurrent else Color.Transparent,
            contentColor = if (dim) AppColors.TextSecondary else AppColors.TextPrimary,
            focusedContainerColor = AppColors.Accent,
            focusedContentColor = AppColors.OnAccent,
            pressedContainerColor = AppColors.Accent,
            pressedContentColor = AppColors.OnAccent,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(10.dp))
            }
            if (detail != null) androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f))
            } else
            Text(text, fontSize = if (compact) 13.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            badges?.let { Spacer(Modifier.width(8.dp)); it(); Spacer(Modifier.width(8.dp)) }
            trailing?.let { Text(it, fontSize = 12.sp, maxLines = 1, softWrap = false) }
        }
    }
}
