package io.github.petebutty.viewarr.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.NoScale
import io.github.petebutty.viewarr.ui.theme.Tokens

/**
 * The one pill / tab (filters, seasons, quick picks, library Sort / Filter buttons, detail tabs…): fully round, never
 * grows (so it's the same with List scrolling on Instant or Smooth, and never cut off at a strip's edge).
 * Highlighted: accent fill, OnAccent text. [selected] (the chosen one, not highlighted): [Tokens.SelectedTint] and
 * semibold text. [carried]: being moved (Modifier.reorderable): a white ring. [outlined]: a thin accent edge (an
 * active filter chip). Put "✕", "⌕" etc. in [text].
 */
@Composable
fun AppPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    carried: Boolean = false,
    enabled: Boolean = true,
    outlined: Boolean = false,
    height: Dp = 34.dp,
) {
    // The highlight (where the remote is): the accent fill and the rotating glow ring every card has (GlowHighlight).
    // The selected one (the tab that's showing, a filter that's on) has no edge: its white ring read as the highlight
    // whether the remote was there or not (2026-12-02). It has bolder text and a short line under it instead.
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val ring = when {
        carried -> Border(BorderStroke(3.dp, Color.White), shape = Tokens.PillShape)
        outlined -> Border(BorderStroke(1.dp, AppColors.Accent.copy(alpha = 0.6f)), shape = Tokens.PillShape)
        else -> Border.None
    }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.height(height).onFocusChanged { focused = it.isFocused }.glowHighlight(focused && enabled && !carried, Tokens.PillShape),
        scale = NoScale,
        shape = ClickableSurfaceDefaults.shape(Tokens.PillShape),
        border = ClickableSurfaceDefaults.border(border = ring, focusedBorder = ring, pressedBorder = ring),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Tokens.PillIdle,
            contentColor = AppColors.TextPrimary,
            focusedContainerColor = AppColors.Accent,
            focusedContentColor = AppColors.OnAccent,
            pressedContainerColor = AppColors.Accent,
            pressedContentColor = AppColors.OnAccent,
        ),
    ) {
        Box(Modifier.fillMaxHeight().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
            // (The selected one's mark: a short line under the words, not shown while highlighted, where the fill says it.)
            if (selected && !focused) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).width(18.dp).height(2.dp)
                .background(Color.White.copy(alpha = 0.9f), Tokens.PillShape))
        }
    }
}
