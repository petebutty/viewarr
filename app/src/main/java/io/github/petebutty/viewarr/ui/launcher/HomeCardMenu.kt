package io.github.petebutty.viewarr.ui.launcher

import androidx.compose.runtime.Composable
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.media.MediaViewModel

/**
 * Hold OK on a title on Previewarr's home: what Viewarr's pages offer on a hold (QuickOptions), for the home's rows.
 * A show you've stopped wanting (half an episode in, and no more) is dropped from here: out of the list for good, and
 * dropped on Trakt, until you watch it again (2026-12-02).
 */
@Composable
internal fun HomeCardMenu(item: MediaItem, movies: MediaViewModel, shows: MediaViewModel, inList: Boolean, onClose: () -> Unit) {
    val show = item.type == MediaType.Show
    val vm = if (show) shows else movies
    // (Its page opened on the view model Viewarr's screens use, as a press does; Back from it comes home.)
    fun page(then: (() -> Unit)? = null) {
        movies.closeTitlePages(); shows.closeTitlePages()
        if (then != null) then() else vm.open(item)
        Launcher.openTitle(if (show) Page.Shows else Page.Movies)
    }
    val options = buildList {
        add(PopupOption(if (show) "Episodes" else if (item.progress != null) "Resume" else "Play") {
            page { if (show) vm.quickEpisodes(item) else vm.quickPlay(item) }
        })
        add(PopupOption("Details") { page() })
        if (inList) add(PopupOption("Remove from Continue watching") { vm.removeFromContinue(item) })
        if (show && inList) add(PopupOption("Drop show", confirm = "Drop ${item.title}? It leaves this list and Upcoming episodes, and is dropped on Trakt, until you watch it again.") { vm.dropShow(item) })
    }
    OptionsPopup(title = item.title, subtitle = listOfNotNull(item.subtitle, item.origin).joinToString("  ·  "), options = options, onClose = onClose)
}
