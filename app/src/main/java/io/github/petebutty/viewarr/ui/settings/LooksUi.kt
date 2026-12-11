package io.github.petebutty.viewarr.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.settings.Looks
import io.github.petebutty.viewarr.data.settings.RemoteChoice
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.report.TextEntryDialog
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.Tokens
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/** Looks' state and pop-ups (shown over everything by the app's root, like settings codes). */
object LooksUi {
    sealed interface Step {
        data object Naming : Step
        data object Entering : Step
        data class Busy(val text: String) : Step
        data class Shared(val name: String, val code: String) : Step
        data class Failed(val message: String) : Step
        /** A look someone else made, already on: Keep, Keep and save it, or Undo. */
        data class Trying(val look: Looks.Look) : Step
    }
    var step by mutableStateOf<Step?>(null)
    var saved by mutableStateOf<List<Looks.Look>?>(null)
    var community by mutableStateOf<List<Looks.Look>?>(null)
    var communityNote by mutableStateOf<String?>(null)
    var night by mutableStateOf<Looks.Night?>(null)
    var undo by mutableStateOf<Boolean?>(null)
    /** Your own setup is kept (a look was tried since): Back to my own setup shows. */
    var own by mutableStateOf<Boolean?>(null)
    /** The looks this box shared with everyone, each with how it's getting on. */
    var mine by mutableStateOf<List<String>?>(null)
    /** This TV's look now (which built-in or saved look is on). */
    var current by mutableStateOf<kotlinx.serialization.json.JsonObject?>(null)
    /** Work started from a pop-up: not tied to the pop-up, which closing would cancel (Save this look saved nothing, 2026-12-08). */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
}

private class LookChoice(override val label: String, val id: String) : RemoteChoice {
    override fun equals(other: Any?) = other is LookChoice && other.id == id
    override fun hashCode() = id.hashCode()
}

/**
 * Settings → Appearance → Looks: save this look, your looks (use, share, delete), the built-in ones, the community's,
 * a look from a code, Undo, and Night look with its times.
 */
@Composable
fun lookItems(): List<SettingItem> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        LooksUi.saved = Looks.saved(context)
        LooksUi.night = Looks.night(context)
        LooksUi.undo = Looks.hasUndo(context)
        LooksUi.own = io.github.petebutty.viewarr.data.settings.LooksFull.hasOwn(context)
        LooksUi.mine = io.github.petebutty.viewarr.data.settings.LooksCloud.mine(context).reversed().map { m ->
            val st = io.github.petebutty.viewarr.data.settings.LooksCloud.status(m.id)
            m.name + "  ·  " + when (st?.first) {
                "pending" -> "waiting for approval"; "approved" -> "in Community themes"; "removed" -> "taken down"
                "rejected" -> "not approved" + (st.second.ifBlank { null }?.let { ": $it" } ?: ""); else -> "status unknown"
            }
        }
    }
    // (Read again whenever the look changes: a look picked here, Night look switching, or a colour changed elsewhere.)
    val palette = io.github.petebutty.viewarr.ui.theme.AppColors.palette
    LaunchedEffect(palette) { LooksUi.current = Looks.current(context) }
    val now = LooksUi.current
    fun isOn(look: Looks.Look) = now != null && Looks.matches(now, look.values)
    val saved = LooksUi.saved.orEmpty()
    val builtIns = remember { Looks.builtIns() }
    fun refresh() = scope.launch {
        LooksUi.saved = Looks.saved(context); LooksUi.undo = Looks.hasUndo(context); LooksUi.night = Looks.night(context)
        LooksUi.own = io.github.petebutty.viewarr.data.settings.LooksFull.hasOwn(context)
    }
    fun use(look: Looks.Look) = scope.launch {
        io.github.petebutty.viewarr.data.settings.LooksFull.keepOwn(context)
        Looks.use(context, look.values)
        io.github.petebutty.viewarr.data.settings.LooksFull.apply(context, look.values, withHome = false)
        refresh()
        Toast.makeText(context, "${look.name} is on (Undo the last theme puts yours back)", Toast.LENGTH_SHORT).show()
    }
    fun action(title: String, description: String, run: () -> Unit) =
        SettingItem(title, description, listOf(PlainChoice("")), PlainChoice(""), action = run, onSelect = {})
    return buildList {
        if (LooksUi.own == true) add(action("Back to my own setup", "Puts back your setup as it was before the first theme you tried: its style and home layout, however many themes you've tried since.") {
            scope.launch {
                val home = io.github.petebutty.viewarr.data.settings.LooksFull.backToOwn(context)
                refresh(); Toast.makeText(context, if (home) "Your own setup is back" else "Nothing to put back", Toast.LENGTH_SHORT).show()
                if (home) LooksCommunity.recreate(context)
            }
        })
        add(action("Community themes", "Themes other people made and shared, with screenshots: OK to browse them, see each one full screen, and try it (it goes back by itself unless you keep it).") {
            LooksCommunity.open = true
        })
        add(action("Share with everyone", "Shares how your app looks with everyone who uses it: you name it, the app takes screenshots of it (you check them first), and once approved it's in Community themes. You choose whether your home layout goes too.") {
            LooksCommunity.share = LooksCommunity.Share.Name
        })
        LooksUi.mine?.takeIf { it.isNotEmpty() }?.let { mine ->
            val ch = mine.map { LookChoice(it, it) }
            add(SettingItem("My shared themes", "The themes you've shared with everyone, and how each is getting on.", ch, ch[0]) { })
        }
        add(action("Save this theme", "Saves how the app looks now (colours, glass, borders, corners, the font, the layout of cards, rows, the guide and info bars, the tile style) under a name, to switch back to in one go or share.") {
            LooksUi.step = LooksUi.Step.Naming
        })
        // My looks: pick one to use it. (One row per look, each with Use / Share / Delete, wasn't seen as a way to choose one.)
        // (Each row shows the look that's on: a built-in or saved one, else "Current".)
        val own = LookChoice("Current", "")
        val mineOn = saved.firstOrNull(::isOn)
        val mine = saved.map { LookChoice(it.name, it.name) }.ifEmpty { listOf(LookChoice("None saved yet", "")) }
            .let { if (saved.isNotEmpty() && mineOn == null) listOf(own) + it else it }
        add(SettingItem("My themes", "The themes you've saved: pick one to put it on. (Save this theme adds one.)", mine, mine.firstOrNull { it.id == mineOn?.name } ?: mine[0]) { c ->
            saved.firstOrNull { it.name == (c as LookChoice).id }?.let(::use)
        })
        if (saved.isNotEmpty()) {
            val manage = saved.flatMap { listOf(LookChoice("Share ${it.name}", "share:" + it.name), LookChoice("Delete ${it.name}", "delete:" + it.name)) }
            add(SettingItem("Share or delete a theme", "Share gives a code (it lasts 30 days) for another TV or a friend; Delete removes it from My themes.", manage, manage[0]) { c ->
                val id = (c as LookChoice).id
                val look = saved.firstOrNull { it.name == id.substringAfter(':') }
                if (look == null) Unit
                else if (id.startsWith("share:")) {
                    LooksUi.step = LooksUi.Step.Busy("Sharing ${look.name}…")
                    LooksUi.scope.launch {
                        LooksUi.step = io.github.petebutty.viewarr.data.settings.LooksCloud.send(context, false, look.name, "", "", listOf("style"), look.values, emptyList())
                            .fold({ LooksUi.Step.Shared(look.name, "VLW-$it") }, { LooksUi.Step.Failed(it.message ?: "Couldn't share it.") })
                    }
                } else scope.launch { Looks.delete(context, look.name); refresh(); Toast.makeText(context, "${look.name} deleted", Toast.LENGTH_SHORT).show() }
            })
        }
        val builtOn = builtIns.firstOrNull(::isOn)
        val built = builtIns.map { LookChoice(if (it.about.isBlank()) it.name else "${it.name}  ·  ${it.about}", it.name) }
            .let { if (builtOn == null) listOf(LookChoice(if (mineOn != null) "${mineOn.name} (yours)" else "Current", "")) + it else it }
        add(SettingItem("Built-in themes", "${builtIns.size} ready-made themes, from Viewarr (as a fresh install) to Night, High contrast, Cinema, Neon and more: pick one to put it on (Undo the last theme puts yours back).", built, built.firstOrNull { it.id == builtOn?.name } ?: built[0]) { c ->
            builtIns.firstOrNull { it.name == (c as LookChoice).id }?.let(::use)
        })
        add(action("Use a theme code", "Type a theme's code (it starts VL, like VLW-aB12c3) to try it here.") { LooksUi.step = LooksUi.Step.Entering })
        if (LooksUi.undo == true) add(action("Undo the last theme", "Puts back how the app looked before the last theme was used.") {
            scope.launch { val ok = Looks.undo(context); refresh(); Toast.makeText(context, if (ok) "Your theme is back" else "Nothing to undo", Toast.LENGTH_SHORT).show() }
        })
        val night = LooksUi.night ?: Looks.Night("", 22 * 60, 7 * 60)
        val nightChoices = listOf(LookChoice("Off", "")) + builtIns.map { LookChoice(it.name, Looks.BUILT_IN + it.name) } + saved.map { LookChoice(it.name, it.name) }
        add(SettingItem("Night theme", "A theme used at night, from Night starts to Night ends: your own theme comes back after. Changes made at night last until the morning.",
            nightChoices, nightChoices.firstOrNull { it.id == night.look } ?: nightChoices[0]) { c ->
            scope.launch { Looks.setNight(context, look = (c as LookChoice).id); refresh() }
        }.also { it.changed = night.look.isNotBlank() })
        if (night.look.isNotBlank()) {
            val starts = (16 * 60..26 * 60 step 30).map { m -> LookChoice(Looks.clock(m), (m % (24 * 60)).toString()) }
            val ends = (4 * 60..11 * 60 step 30).map { m -> LookChoice(Looks.clock(m), m.toString()) }
            add(SettingItem("Night starts", "When the night theme goes on.", starts, starts.firstOrNull { it.id == night.from.toString() } ?: starts[12], slider = true) { c ->
                scope.launch { Looks.setNight(context, from = (c as LookChoice).id.toInt()); refresh() }
            })
            add(SettingItem("Night ends", "When your own theme comes back.", ends, ends.firstOrNull { it.id == night.to.toString() } ?: ends[6], slider = true) { c ->
                scope.launch { Looks.setNight(context, to = (c as LookChoice).id.toInt()); refresh() }
            })
        }
    }
}

@Composable
fun LooksHost() {
    CommunityHost()
    if (LookShots.capturing) return
    val step = LooksUi.step ?: return
    val context = LocalContext.current
    val scope = LooksUi.scope
    val close = { LooksUi.step = null }
    when (step) {
        is LooksUi.Step.Busy -> Busy(step.text, close)
        is LooksUi.Step.Failed -> Message("Couldn't do that", null, step.message, close)
        is LooksUi.Step.Shared -> Message("${step.name}: its code", step.code,
            "Valid for 30 days: on another TV, Settings → Appearance → Themes → Use a theme code. To put it in Community themes for everyone, use Share with everyone instead.", close)
        LooksUi.Step.Naming -> TextEntryDialog(
            title = "Save this theme", subtitle = "A name for it, like Night or Sport.", placeholder = "Name", initial = "", optional = false,
            onDone = { name ->
                close()
                if (name.isNotBlank()) scope.launch {
                    Looks.save(context, Looks.Look(name.trim().take(40), io.github.petebutty.viewarr.data.settings.LooksFull.style(context))); LooksUi.saved = Looks.saved(context)
                    Toast.makeText(context, "Saved as ${name.trim()}: it's in My themes", Toast.LENGTH_SHORT).show()
                }
            }, onClose = close)
        LooksUi.Step.Entering -> TextEntryDialog(
            title = "Use a theme code", subtitle = "Type it as shown, capitals too, like VLT-aB12c.", placeholder = "VL", initial = "", optional = false,
            onDone = { code ->
                LooksUi.step = LooksUi.Step.Busy("Loading the theme…")
                val w = Regex("(?i)^vlw-?([A-Za-z0-9]{4,12})$").find(code.filterNot { it.isWhitespace() })
                if (w != null) scope.launch {
                    io.github.petebutty.viewarr.data.settings.LooksCloud.look(w.groupValues[1], code = true).fold({ (e, v) ->
                        LooksUi.step = null
                        LooksCommunity.tryLook(context, e.name, e.by, v, io.github.petebutty.viewarr.data.settings.LooksFull.homeOf(v) != null, null)
                    }, { LooksUi.step = LooksUi.Step.Failed(it.message ?: "Couldn't load that theme.") })
                } else scope.launch {
                    LooksUi.step = Looks.fetch(code).fold({ look -> Looks.use(context, look.values); LooksUi.undo = true; LooksUi.Step.Trying(look) },
                        { LooksUi.Step.Failed(it.message ?: "Couldn't load that theme.") })
                }
            }, onClose = close)
        is LooksUi.Step.Trying -> Trying(step.look,
            onKeep = close,
            onSave = { scope.launch { Looks.save(context, step.look); LooksUi.saved = Looks.saved(context); close(); Toast.makeText(context, "Saved to your themes", Toast.LENGTH_SHORT).show() } },
            onUndo = { scope.launch { Looks.undo(context); LooksUi.undo = false; close() } })
    }
}

/** A look on to try: what it is, then Keep / Save to my looks / Undo (Back undoes it too). */
@Composable
private fun Trying(look: Looks.Look, onKeep: () -> Unit, onSave: () -> Unit, onUndo: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
    PopupPanel(onClose = onUndo, width = Tokens.PopupStandard) {
        PopupTitle("Trying ${look.name}", listOfNotNull(look.by.takeIf { it.isNotBlank() }?.let { "By $it" }, look.about.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null })
        Text("It's on now, behind this box. Undo (or Back) puts yours back.", fontSize = 14.sp, color = AppColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        MenuItem(text = "Keep it", selected = false, compact = true, modifier = Modifier.focusRequester(first), onClick = onKeep)
        MenuItem(text = "Keep it and save to my themes", selected = false, compact = true, onClick = onSave)
        MenuItem(text = "Undo", selected = false, compact = true, onClick = onUndo)
    }
}
