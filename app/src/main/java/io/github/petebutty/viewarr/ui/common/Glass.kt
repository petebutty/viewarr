package io.github.petebutty.viewarr.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts

/**
 * The info bar's glass, for everything that pops up over the picture or a page (the info bar and controls, the next
 * episode, skip intro / credits, reminders, notes): see-through dark, rounded, with a thin light border.
 * Settings → Appearance → Info bar: how dark the glass is, and the border on or off. [edge]: a warning's own colour.
 */
fun Modifier.glass(radius: Dp = 18.dp, edge: Color? = null): Modifier {
    val p = AppColors.palette
    val shape = RoundedCornerShape(radius)
    // Settings → Appearance → Pop-up glass: 0–100% see-through.
    val alpha = p.popupAlpha
    val border = glassBorderWidth() != null
    return this
        .background(AppColors.tinted(AppColors.Background).copy(alpha = alpha), shape)
        .then(if (edge != null || border) Modifier.border(glassBorderWidth() ?: 1.dp, edge ?: glassBorderColour(Color.White.copy(alpha = 0.28f)), shape) else Modifier)
}

/** Settings → Glass border: the edge's width round the info bar and pop-ups, null when Off (Thin 1, Thick 2, Extra thick 3.5). */
fun glassBorderWidth(): Dp? = when (io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(UiOpts.BANNER_BORDER)) {
    1 -> null; 2 -> 2.dp; 3 -> 3.5.dp; else -> 1.dp
}

/** Settings → Border colour: [usual] (each panel's own edge) unless a colour is picked; a picked colour shows solid. */
fun glassBorderColour(usual: Color): Color {
    val i = io.github.petebutty.viewarr.ui.theme.AppColors.palette.opt(UiOpts.BORDER_COLOUR)
    return when (i) {
        0 -> usual
        1 -> io.github.petebutty.viewarr.ui.theme.AppColors.Accent
        else -> io.github.petebutty.viewarr.ui.theme.LiveColours.borderColours.getOrNull(i)?.second ?: usual
    }
}
