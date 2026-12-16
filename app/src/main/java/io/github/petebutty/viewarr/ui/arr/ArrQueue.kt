package io.github.petebutty.viewarr.ui.arr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.media.ArrChoose
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.delay

/**
 * One title's downloads, each on its own (2026-12-16): the Downloads section has a line a title, which hid what each
 * download was and what was wrong with it. A title with one download: straight to that download's menu. With more: a
 * sheet with a line each (release, quality, size, how far, how long, which client, what's wrong), OK on one for its
 * menu. Read again every 20 seconds while it's open (30 times at most, and not again after an unanswered ask).
 */
@Composable
internal fun ArrDownloadsOf(d: ArrService.Download, vm: ArrViewModel, movies: MediaViewModel, onClose: () -> Unit) {
    var items by remember { mutableStateOf<List<ArrService.QueueItem>?>(null) }
    var failed by remember { mutableStateOf(false) }
    // (Counted up to read them again after one was acted on.)
    var turn by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<ArrService.QueueItem?>(null) }
    var choose by remember { mutableStateOf(false) }
    var removeAll by remember { mutableStateOf(false) }
    // (Where the highlight was, by the download's id: kept there when the lines are read again.)
    var spot by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn) {
        var asks = 0
        while (asks++ < 30) {
            val got = vm.queueItems(d.kind, d.queueIds.toSet(), d.titleId.takeIf { it > 0 })
            failed = got == null
            if (got == null) break
            items = got
            // (Acted on, and none left: there's nothing more to see here.)
            if (got.isEmpty() && turn > 0 && !choose) { onClose(); break }
            delay(20_000)
        }
    }
    val list = items
    val single = d.count == 1 && (list == null || list.size <= 1)
    val after: suspend () -> Unit = { vm.loadDownloads(d.kind); turn++ }
    if (choose) { ArrChoose(movies, d.kind, d.titleId, d.title) { choose = false; turn++ }; return }
    if (single) {
        val q = list?.firstOrNull()
        if (q == null) OptionsPopup(title = d.title, options = emptyList(), onClose = onClose, description = d.problem,
            message = if (failed) "${d.kind.label} didn't answer." else if (list == null) "Asking ${d.kind.label}…" else "That download has gone from the queue.")
        else ArrQueueMenu(d, q, vm, after, onChoose = { choose = true }, onClose = onClose)
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(list != null) { if (!list.isNullOrEmpty()) { delay(80); runCatching { first.requestFocus() } } }
    val target = list.orEmpty().firstOrNull { it.id == spot }?.id ?: list?.firstOrNull()?.id
    ArrSheet(
        title = "${d.title}  ·  Downloads", onClose = onClose,
        words = when {
            failed -> "${d.kind.label} didn't answer just now" + if (list != null) ": showing the last it gave." else "."
            list == null -> "Asking ${d.kind.label}…"
            else -> "${list.size} downloads, the ones that need a look first. OK on one for what can be done with it."
        },
        top = { if (d.titleId > 0 && !list.isNullOrEmpty()) ArrQueuePills(list.size, onChoose = { choose = true }, onRemoveAll = { removeAll = true }) },
    ) {
        itemsIndexed(list.orEmpty(), key = { _, q -> q.id }) { _, q ->
            ArrQueueLine(q, Modifier.then(if (q.id == target) Modifier.focusRequester(first) else Modifier).onFocusChanged { if (it.isFocused) spot = q.id }) { menuFor = q }
        }
    }
    menuFor?.let { q -> ArrQueueMenu(d, q, vm, after, onChoose = { menuFor = null; choose = true }) { menuFor = null } }
    if (removeAll) ArrRemoveAll(d, vm, movies, after) { removeAll = false }
}

/** Above a title's downloads: what's done for the title as a whole. */
@Composable
private fun ArrQueuePills(count: Int, onChoose: () -> Unit, onRemoveAll: () -> Unit) {
    Row(Modifier.padding(start = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppPill("Choose a release", selected = false, onClick = onChoose)
        AppPill("Remove all $count…", selected = false, onClick = onRemoveAll)
    }
}

/** One download's line: its release, a show's episode after it, where it stands with a bar while it comes down, its quality on the right. */
@Composable
private fun ArrQueueLine(q: ArrService.QueueItem, modifier: Modifier, onClick: () -> Unit) {
    val (word, colour) = ArrJobs.downloadWord(q.state, q.waiting)
    val coming = q.state == ArrService.State.Downloading
    ArrLine(null, q.release, q.detail, word, colour,
        (if (q.state == ArrService.State.Problem) q.messages.firstOrNull() else null)
            ?: listOfNotNull(q.percent?.takeIf { coming }?.let { "$it%" }, ArrJobs.size(q.bytes), ArrJobs.left(q.minutes).takeIf { coming }, q.client).joinToString("  ·  ").ifBlank { null },
        q.quality, modifier, percent = q.percent.takeIf { coming }, plain = true, onClick = onClick)
}

/**
 * What can be done with one download: everything known of it on top (and everything said to be wrong with it, in
 * full), then send it now when it's being held back, choose another release, or take it off in one of three ways.
 * Every way of taking it off deletes what has come down so far, and asks first.
 */
@Composable
private fun ArrQueueMenu(d: ArrService.Download, q: ArrService.QueueItem, vm: ArrViewModel, after: suspend () -> Unit, onChoose: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = d.kind.label
    fun run(what: suspend () -> String) = vm.perform(ArrJobs.teller(context), after, what)
    val (word, _) = ArrJobs.downloadWord(q.state, q.waiting)
    val options = buildList {
        if (q.waiting) add(PopupOption("Send it to download now") { run { vm.grabNow(d.kind, q) } })
        // (One not matched to a title has no other release to find: it can only be taken off.)
        if (d.titleId > 0) {
            add(PopupOption("Remove and find another release", destructive = true,
                confirm = "This download is taken off and its files deleted, that release is never used again, and $name looks for another.") { run { vm.removeOne(d.kind, q, blocklist = true, searchAgain = true) } })
            // (Kept open: the release list takes its place, and Back from that comes back here.)
            add(PopupOption("Choose a release", keepOpen = true) { onChoose() })
            add(PopupOption("Remove and block, fetch nothing else", destructive = true, confirmTitle = "Remove and block this release?",
                confirm = "This download is taken off and its files deleted, and that release is never used again. $name doesn't look for another now.") {
                run { vm.removeOne(d.kind, q, blocklist = true, searchAgain = false) }
            })
        }
        add(PopupOption("Remove download", destructive = true, confirm = "This download is taken off and its files deleted. The release can be used again later. What's already in your library stays.") {
            run { vm.removeOne(d.kind, q, blocklist = false, searchAgain = false) }
        })
    }
    OptionsPopup(
        title = d.title + (q.detail?.let { "  ·  " + it.substringBefore("  ·  ") } ?: ""), options = options, onClose = onClose, width = Tokens.PopupWide,
        subtitle = listOfNotNull(word, q.quality, ArrJobs.size(q.bytes), q.percent?.let { "$it% down" }, ArrJobs.left(q.minutes), q.client, q.indexer?.let { "from $it" },
            if (q.torrent) "torrent" else "usenet", q.score?.takeIf { it != 0 }?.let { "score $it" }).joinToString("  ·  "),
        description = (listOf(q.release) + q.messages).joinToString("\n"),
    )
}

/** All of a title's downloads taken off at once. */
@Composable
private fun ArrRemoveAll(d: ArrService.Download, vm: ArrViewModel, movies: MediaViewModel, after: suspend () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    fun run(what: suspend () -> String) = vm.perform(ArrJobs.teller(context), after, what)
    OptionsPopup(title = d.title, subtitle = "All ${d.count} of its downloads.", onClose = onClose, options = listOf(
        PopupOption("Remove all and find other releases", destructive = true,
            confirm = "All ${d.count} downloads are taken off and their files deleted, those releases are never used again, and ${d.kind.label} looks for others.") { run { movies.arrRemove(d, blocklist = true) } },
        PopupOption("Remove all", destructive = true, confirm = "All ${d.count} downloads are taken off and their files deleted. What's already in your library stays.") { run { movies.arrRemove(d, blocklist = false) } },
    ))
}
