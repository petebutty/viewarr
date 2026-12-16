package io.github.petebutty.viewarr.ui.arr

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.data.media.MediaItem
import io.github.petebutty.viewarr.data.media.MediaType
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.home.Page
import io.github.petebutty.viewarr.ui.launcher.Launcher
import io.github.petebutty.viewarr.ui.media.MediaViewModel

/**
 * What can be done to a film / show of the library (2026-12-16: it was one list of twelve, the everyday choices
 * among the ones that delete). The title's facts on top; then the everyday choices, Upgrade (or Search again when
 * there's nothing yet) first; then two doors: "Manage…" (profile, folder, refresh, rename) and "Remove…" (everything
 * that deletes or forgets, each asked about first). A search started here keeps the menu open and says under the
 * choices how it stands, then how it ended. [facts]: the line's own facts. [go]: closes the menu; with a word, for
 * what opens next ("show", "choose", "history", "profile", "move").
 */
@Composable
internal fun ArrTitleMenu(
    i: ArrService.Item, vm: ArrViewModel, movies: MediaViewModel, shows: MediaViewModel, profile: String?, canMove: Boolean, facts: String?, go: (String?) -> Unit,
) {
    val context = LocalContext.current
    val film = i.kind == Kind.Radarr
    val jobs by remember(i.kind) { vm.side(i.kind).jobs }.collectAsStateWithLifecycle()
    val job = jobs["t${i.id}"]
    // (A film's file: whether it's already as good as its profile asks, said before Upgrade is pressed.)
    val atTarget by produceState<Boolean?>(null, i.id) { if (film && i.hasFile) value = vm.filmAtTarget(i.id) }
    val steps by produceState(emptyList<ArrService.Step>(), i.id, profile) { if (i.hasFile) value = vm.stepsAbove(i.kind, profile) }
    var page by remember { mutableStateOf("main") }
    val about = listOfNotNull(if (i.monitored) "watched for" else "not watched for", facts, profile?.let { "profile $it" }, i.folder).joinToString("  ·  ")
    val reread: suspend () -> Unit = { vm.reread(i.kind, i.id) }
    when (page) {
        "manage" -> ArrTitleManage(i, vm, profile, canMove, about, reread, go) { page = "main" }
        "remove" -> ArrTitleRemove(i, vm, about, reread, go) { page = "main" }
        else -> OptionsPopup(
            title = i.title, subtitle = about, onClose = { go(null) },
            description = if (i.hasFile) ArrJobs.upgradeWords(i.kind, atTarget, many = !film) else null,
            message = job?.let { ArrJobs.words(it) },
            options = buildList {
                if (!film) add(PopupOption("Seasons and episodes") { go("show") })
                // (Kept open: how the search stands, then how it ended, shows under the choices.)
                add(PopupOption(if (i.hasFile) "Upgrade" else "Search again", keepOpen = true, destructive = !film, confirmTitle = if (i.hasFile) "Upgrade the whole show?" else "Search for every episode?",
                    confirm = "Sonarr searches your indexers for every watched-for season of it: missing episodes, and better copies of the ones here. A better copy replaces the file you have.") { ArrJobs.search(vm, context, i.kind, i.id, i.title, i.hasFile, reread) })
                // (The profiles that aim higher than its own: "Upgrade to 4K" and the like.)
                addAll(ArrJobs.stepOptions(steps, i.kind, film) { s -> ArrJobs.upgradeTo(vm, context, i.kind, i.id, i.title, s, reread) })
                add(PopupOption("Choose a release") { go("choose") })
                add(PopupOption(if (i.monitored) "Stop watching for it" else "Watch for it") {
                    val asTitle = ArrService.Title(i.kind, i.id, i.title, i.monitored, profile, "", i.hasFile, emptyList())
                    go(null)
                    vm.perform(ArrJobs.teller(context), reread) { movies.arrMonitor(asTitle, !i.monitored) }
                })
                add(PopupOption("History") { go("history") })
                i.tmdbId?.let { tmdb -> add(PopupOption("Open title page") { go(null); openTitlePage(i, tmdb, movies, shows) }) }
                add(PopupOption("Manage…", keepOpen = true) { page = "manage" })
                add(PopupOption("Remove…", keepOpen = true) { page = "remove" })
            },
        )
    }
}

/** The title's own page, over this one: Back from it comes back here. */
private fun openTitlePage(i: ArrService.Item, tmdb: Int, movies: MediaViewModel, shows: MediaViewModel) {
    val show = i.kind == Kind.Sonarr
    val type = if (show) MediaType.Show else MediaType.Movie
    (if (show) shows else movies).open(MediaItem(key = "tmdb:${type.name}:$tmdb", type = type, title = i.title, year = i.year, poster = i.poster, tmdbId = tmdb, origin = i.kind.label))
    Launcher.openTitle(if (show) Page.Shows else Page.Movies)
}

/** Manage: how it's kept. Its profile, its folder, its details and files read again, its files renamed. Back: the menu. */
@Composable
private fun ArrTitleManage(i: ArrService.Item, vm: ArrViewModel, profile: String?, canMove: Boolean, about: String, reread: suspend () -> Unit, go: (String?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val name = i.kind.label
    OptionsPopup(title = i.title, subtitle = about, onClose = onBack, options = buildList {
        add(PopupOption("Quality profile: ${profile ?: "?"}") { go("profile") })
        if (canMove) add(PopupOption("Move to another folder") { go("move") })
        // (Back to the menu, which says how it stands and how it ended.)
        add(PopupOption("Refresh and scan its files") { ArrJobs.refresh(vm, context, i.kind, i.id, i.title, reread) })
        if (i.hasFile) add(PopupOption("Rename its files", destructive = true, confirm = "$name renames its files to the naming rules set in $name.") {
            ArrJobs.rename(vm, context, i.kind, i.id, i.title, reread)
        })
    })
}

/** Remove: everything that deletes or forgets, apart from the everyday choices, each asked about first. Back: the menu. */
@Composable
private fun ArrTitleRemove(i: ArrService.Item, vm: ArrViewModel, about: String, reread: suspend () -> Unit, go: (String?) -> Unit, onBack: () -> Unit) {
    val tell = ArrJobs.teller(LocalContext.current)
    val name = i.kind.label
    OptionsPopup(title = i.title, subtitle = about, description = "None of these can be undone.", onClose = onBack, options = buildList {
        if (i.kind == Kind.Radarr && i.hasFile) add(PopupOption("Delete its file", destructive = true,
            confirm = "The file is deleted from the disk and can't be brought back. The film stays in Radarr, which may stop watching for it (that's a setting of Radarr's). Search again fetches another.") {
            go(null); vm.perform(tell, reread) { vm.deleteFilmFile(i) }
        })
        add(PopupOption("Remove from $name, keep the files", destructive = true, confirm = "$name forgets it and stops fetching it. Its files stay on the disk.") {
            go(null); vm.perform(tell) { vm.delete(i, files = false) }
        })
        add(PopupOption("Remove and delete the files", destructive = true, confirmTitle = "Delete ${i.title} and its files?",
            confirm = "$name forgets it and deletes everything it has of it from the disk" + (ArrPage.gb(i.bytes)?.let { " ($it)" } ?: "") + ". It can't be brought back.") {
            go(null); vm.perform(tell) { vm.delete(i, files = true) }
        })
    })
}
