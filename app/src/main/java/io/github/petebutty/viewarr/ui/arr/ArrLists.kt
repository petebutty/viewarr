package io.github.petebutty.viewarr.ui.arr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.remote.services.ArrService
import io.github.petebutty.viewarr.data.remote.services.ArrService.Kind
import io.github.petebutty.viewarr.ui.arr.ArrViewModel.JobState
import io.github.petebutty.viewarr.ui.common.AppPill
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.ui.common.OptionsPopup
import io.github.petebutty.viewarr.ui.common.PopupOption
import io.github.petebutty.viewarr.ui.media.ArrChoose
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.launch

/**
 * What's coming down: a line a film / a show's downloads, the stuck ones first with why. OK on a line: its downloads
 * each on their own, and what can be done with one ([ArrDownloadsOf]).
 */
@Composable
internal fun RowScope.ArrDownloads(kind: Kind, vm: ArrViewModel, movies: MediaViewModel, downloads: List<ArrService.Download>?) {
    val jobs by remember(kind) { vm.side(kind).jobs }.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<ArrService.Download?>(null) }
    ArrList(kind, vm, empty = if (downloads == null) "Loading…" else if (downloads.isEmpty()) "Nothing is downloading." else null) {
        items(downloads.orEmpty(), key = { it.titleId }) { d ->
            val (own, ownColour) = ArrJobs.downloadWord(d.state)
            val job = jobs["t${d.titleId}"]
            val (word, colour, facts) = ArrJobs.line(job, own, ownColour, d.problem ?: listOfNotNull(d.percent?.let { "$it%" }, ArrJobs.left(d.minutes)).joinToString("  ·  ").ifBlank { null })
            ArrLine(d.poster, d.title, listOfNotNull(d.year?.toString(), "${d.count} downloads".takeIf { d.count > 1 }).joinToString("  ·  ").ifBlank { null }, word, colour, facts, null,
                percent = d.percent.takeIf { d.state == ArrService.State.Downloading && job == null }) { open = d }
        }
    }
    open?.let { d -> ArrDownloadsOf(d, vm, movies) { open = null } }
}

/**
 * The lines of a section, or its one line of words while there are none; above them what's running at Radarr /
 * Sonarr and what's just ended ([ArrJobStrip]), then the section's own row ([top]).
 */
@Composable
private fun RowScope.ArrList(kind: Kind, vm: ArrViewModel, empty: String?, top: (@Composable () -> Unit)? = null, lines: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.weight(1f).fillMaxHeight()) {
        ArrJobStrip(kind, vm, Modifier.padding(start = 24.dp, end = 48.dp, bottom = 8.dp))
        top?.invoke()
        if (empty != null) Text(empty, fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 28.dp, top = 12.dp, end = 48.dp))
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 4.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = lines)
    }
}

/** The key a wanted film's / episode's job is followed under (the same one its line in its show's sheet uses). */
private fun jobKey(w: ArrService.Wanted) = if (w.episodeId != null) "e${w.episodeId}" else "t${w.titleId}"

/** A wanted episode as "Show S03E10"; a film by its name. */
private fun wantedName(w: ArrService.Wanted) = w.title + (w.detail?.takeIf { w.episodeId != null }?.let { " " + it.substringBefore("  ·  ") } ?: "")

/**
 * What can be done for one wanted film / episode: have it looked for ([upgrade]: for a better copy of what's there),
 * choose its release by hand, or stop watching for it, which takes it off this list. [after]: reads the list again.
 */
@Composable
private fun ArrWantedMenu(w: ArrService.Wanted, vm: ArrViewModel, upgrade: Boolean, after: suspend () -> Unit, onChoose: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = wantedName(w)
    val what = if (w.kind == Kind.Radarr) "film" else "episode"
    val episodeId = w.episodeId
    OptionsPopup(
        title = w.title, subtitle = listOfNotNull(w.detail, w.year?.toString(), ArrPage.day(w.aired)).joinToString("  ·  "), onClose = onClose,
        description = if (upgrade) ArrJobs.upgradeWords(w.kind, atTarget = false) else null,
        options = listOf(
            PopupOption(if (upgrade) "Upgrade" else "Search for it") {
                if (episodeId != null) ArrJobs.searchEpisode(vm, context, episodeId, name, upgrade, after) else ArrJobs.search(vm, context, w.kind, w.titleId, name, upgrade, after)
            },
            PopupOption("Choose a release") { onChoose() },
            PopupOption("Stop watching for this $what", destructive = true, confirmTitle = "Stop watching for it?",
                confirm = "${w.kind.label} stops fetching this $what, and it leaves this list. " + (if (upgrade) "The copy you have stays." else "Nothing is deleted.")) {
                vm.perform(ArrJobs.teller(context), after) { if (episodeId != null) vm.monitorEpisode(name, episodeId, false) else vm.monitorTitle(w.kind, name, w.titleId, false) }
            },
        ),
    )
}

/** Missing (watched for, not there), or with [upgrades] what a better copy is still wanted of. */
@Composable
internal fun RowScope.ArrWanted(kind: Kind, vm: ArrViewModel, movies: MediaViewModel, wanted: Pair<Int, List<ArrService.Wanted>>?, upgrades: Boolean) {
    val context = LocalContext.current
    val jobs by remember(kind) { vm.side(kind).jobs }.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<ArrService.Wanted?>(null) }
    var choose by remember { mutableStateOf<ArrService.Wanted?>(null) }
    var all by remember { mutableStateOf(false) }
    val total = wanted?.first ?: 0
    val list = wanted?.second.orEmpty()
    val things = if (kind == Kind.Radarr) "films" else "episodes"
    val reread: suspend () -> Unit = { if (upgrades) vm.loadUpgrades(kind) else vm.loadMissing(kind) }
    ArrList(
        kind, vm,
        empty = if (wanted == null) "Loading…" else if (list.isEmpty()) (if (upgrades) "Nothing is waiting for a better copy." else "Nothing is missing.") else null,
        top = {
            if (list.isNotEmpty()) Row(Modifier.padding(start = 24.dp, end = 48.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppPill(if (upgrades) "Upgrade all $total" else "Search for all $total", selected = false, onClick = { all = true })
                if (total > list.size) Text("The first ${list.size} of $total are listed.", fontSize = 13.sp, color = AppColors.TextSecondary)
            }
        },
    ) {
        items(list, key = { "${it.titleId}:${it.episodeId}" }) { w ->
            val (word, colour, facts) = ArrJobs.line(jobs[jobKey(w)], if (upgrades) "Better copy wanted" else "Missing", if (upgrades) Color(0xFF818CF8) else ArrJobs.Warn,
                ArrPage.day(w.aired)?.let { "aired $it" })
            ArrLine(w.poster, w.title, w.detail ?: w.year?.toString(), word, colour, facts, null) { menuFor = w }
        }
    }
    menuFor?.let { w -> ArrWantedMenu(w, vm, upgrades, reread, onChoose = { menuFor = null; choose = w }) { menuFor = null } }
    choose?.let { w -> ArrChoose(movies, kind, w.titleId, wantedName(w), episodeId = w.episodeId) { choose = null } }
    if (all) OptionsPopup(title = if (upgrades) "Upgrade all $total?" else "Search for all $total?", onClose = { all = false },
        description = "${kind.label} asks your indexers for every one of these $total $things, one after another. That's a lot of searches: it takes a while, and an indexer with a daily limit may reach it." +
            (if (upgrades) " Each better copy it finds replaces the file you have." else ""),
        options = listOf(PopupOption(if (upgrades) "Upgrade all $total" else "Search for all $total", destructive = true,
            confirm = "$total $things: that many searches of your indexers, one after another.") {
            vm.follow(kind, "all$upgrades", if (upgrades) "Better copies" else "Missing $things", "searching for all $total. This takes a while…", ArrJobs.teller(context),
                { vm.rereadLists(kind) }, ArrJobs.searched(kind, upgrades)) { arr, a ->
                arr.job(a, if (kind == Kind.Radarr) (if (upgrades) "CutoffUnmetMoviesSearch" else "MissingMoviesSearch") else (if (upgrades) "CutoffUnmetEpisodeSearch" else "MissingEpisodeSearch"))
            }
        }))
}

/** Coming up: what airs or comes out in the next thirty days. */
@Composable
internal fun RowScope.ArrCalendar(kind: Kind, vm: ArrViewModel, movies: MediaViewModel, calendar: List<ArrService.Wanted>?) {
    val jobs by remember(kind) { vm.side(kind).jobs }.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<ArrService.Wanted?>(null) }
    var choose by remember { mutableStateOf<ArrService.Wanted?>(null) }
    val now = System.currentTimeMillis()
    ArrList(kind, vm, empty = if (calendar == null) "Loading…" else if (calendar.isEmpty()) "Nothing is due in the next thirty days." else null) {
        items(calendar.orEmpty(), key = { "${it.titleId}:${it.episodeId}:${it.aired}" }) { w ->
            val past = (w.aired ?: Long.MAX_VALUE) <= now
            val (word, colour, facts) = ArrJobs.line(jobs[jobKey(w)], (ArrPage.day(w.aired) ?: "soon").replaceFirstChar { it.uppercase() }, if (past) ArrJobs.Warn else Color(0xFF818CF8),
                if (kind == Kind.Radarr) w.detail else null)
            ArrLine(w.poster, w.title, if (kind == Kind.Radarr) w.year?.toString() else w.detail, word, colour, facts, null) { menuFor = w }
        }
    }
    menuFor?.let { w -> ArrWantedMenu(w, vm, upgrade = false, after = { vm.loadCalendar(kind) }, onChoose = { menuFor = null; choose = w }) { menuFor = null } }
    choose?.let { w -> ArrChoose(movies, kind, w.titleId, wantedName(w), episodeId = w.episodeId) { choose = null } }
}

/** History: the last hundred things done, newest first. OK on a download: mark it as failed, so another is found. */
@Composable
internal fun RowScope.ArrHistory(kind: Kind, vm: ArrViewModel, history: List<ArrService.Event>?) {
    val context = LocalContext.current
    var menuFor by remember { mutableStateOf<ArrService.Event?>(null) }
    ArrList(kind, vm, empty = if (history == null) "Loading…" else if (history.isEmpty()) "${kind.label} has done nothing yet." else null) {
        items(history.orEmpty(), key = { it.id }) { e ->
            ArrLine(e.poster, e.title, e.detail, e.what, when (e.bad) { true -> ArrJobs.Bad; false -> ArrJobs.Good; null -> ArrJobs.Quiet },
                listOfNotNull(e.quality, e.release).joinToString("  ·  ").ifBlank { null }, ArrPage.day(e.at)) { menuFor = e }
        }
    }
    menuFor?.let { e ->
        OptionsPopup(title = e.title, subtitle = listOfNotNull(e.detail, e.what, ArrPage.day(e.at), e.quality).joinToString("  ·  "), description = e.release, onClose = { menuFor = null },
            width = Tokens.PopupWide,
            options = if (e.what != "Sent to download") emptyList() else listOf(PopupOption("Mark as failed and find another", destructive = true,
                confirm = "This release is never used again, and ${kind.label} looks for another.") {
                vm.perform(ArrJobs.teller(context), { vm.rereadLists(kind) }) { vm.markFailed(kind, e) }
            }))
    }
}

/** Blocked releases: the ones never to be used again, with why. OK on one allows it again. */
@Composable
internal fun RowScope.ArrBlocked(kind: Kind, vm: ArrViewModel, blocked: Pair<Int, List<ArrService.Blocked>>?) {
    val context = LocalContext.current
    var menuFor by remember { mutableStateOf<ArrService.Blocked?>(null) }
    val list = blocked?.second.orEmpty()
    ArrList(
        kind, vm,
        empty = if (blocked == null) "Loading…" else if (list.isEmpty()) "No release is blocked." else null,
        top = { if ((blocked?.first ?: 0) > list.size) Text("The newest ${list.size} of ${blocked?.first} are listed.", fontSize = 13.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 28.dp, bottom = 8.dp)) },
    ) {
        items(list, key = { it.id }) { b ->
            ArrLine(null, b.title, ArrPage.day(b.at), "Blocked", ArrJobs.Bad, b.release, null, plain = true) { menuFor = b }
        }
    }
    menuFor?.let { b ->
        OptionsPopup(title = b.title, subtitle = ArrPage.day(b.at)?.let { "Blocked $it" }, description = listOfNotNull(b.release, b.why).joinToString("\n"), onClose = { menuFor = null },
            width = Tokens.PopupWide,
            options = listOf(PopupOption("Allow this release again") { vm.perform(ArrJobs.teller(context)) { vm.unblock(kind, b) } }))
    }
}

/**
 * What it says of itself: its warnings in its own words, its disks, its version; then its scheduled jobs, OK to run
 * one now. A job that's been started says on its line that it's running, then how it ended.
 */
@Composable
internal fun RowScope.ArrSystem(kind: Kind, vm: ArrViewModel, system: ArrService.Sys?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by remember(kind) { vm.side(kind).tasks }.collectAsStateWithLifecycle()
    val jobs by remember(kind) { vm.side(kind).jobs }.collectAsStateWithLifecycle()
    var run by remember { mutableStateOf<ArrService.Task?>(null) }
    ArrList(kind, vm, empty = if (system == null) "Loading…" else null) {
        item { ArrSystemFacts(kind, system) }
        item { ArrLine(null, "Check again", null, "Health and disks", ArrJobs.Quiet, null, null, plain = true) { scope.launch { vm.loadSystem(kind) } } }
        items(tasks, key = { it.command }) { t ->
            val (word, colour, facts) = ArrJobs.line(jobs["k${t.command}"], "Scheduled job", ArrJobs.Quiet,
                listOfNotNull(ArrPage.day(t.last)?.let { "last ran $it" }, ArrPage.day(t.next)?.let { "next $it" }).joinToString("  ·  ").ifBlank { null })
            ArrLine(null, t.name, null, word, colour, facts, null, plain = true) { run = t }
        }
    }
    run?.let { t ->
        OptionsPopup(title = t.name, subtitle = "One of ${kind.label}'s own scheduled jobs.", onClose = { run = null },
            options = listOf(PopupOption("Run it now", destructive = true, confirmTitle = "Run ${t.name} now?",
                confirm = "${kind.label} does this by itself on its own timetable. Running it now does what it always does, which for some jobs means deleting or fetching things.") {
                vm.follow(kind, "k${t.command}", t.name, "running…", ArrJobs.teller(context), { vm.loadSystem(kind); vm.rereadLists(kind) }, { JobState.Done to "finished." }) { arr, a -> arr.job(a, t.command) }
            }))
    }
}

/** Its warnings in its own words, its disks, its version. */
@Composable
private fun ArrSystemFacts(kind: Kind, system: ArrService.Sys?) {
    system ?: return
    Column(Modifier.padding(start = 4.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (system.health.isEmpty()) Text("No warnings: ${kind.label} says all is well.", fontSize = 14.sp, color = ArrJobs.Good)
        system.health.forEach { (error, text) -> Text((if (error) "Error:  " else "Warning:  ") + text, fontSize = 14.sp, color = if (error) ArrJobs.Bad else ArrJobs.Warn) }
        system.disks.forEach { (path, free, total) -> Text("$path  ·  ${ArrPage.gb(free) ?: "0 GB"} free of ${ArrPage.gb(total)}", fontSize = 13.sp, color = AppColors.TextSecondary) }
        system.version?.let { Text("${kind.label} $it", fontSize = 13.sp, color = AppColors.TextSecondary) }
    }
}
