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
        if (LooksUi.community == null) Looks.community().fold({ LooksUi.community = it }, { LooksUi.communityNote = it.message })
    }
    // (Read again whenever the look changes: a look picked here, Night look switching, or a colour changed elsewhere.)
    val palette = io.github.petebutty.viewarr.ui.theme.AppColors.palette
    LaunchedEffect(palette) { LooksUi.current = Looks.current(context) }
    val now = LooksUi.current
    fun isOn(look: Looks.Look) = now != null && Looks.matches(now, look.values)
    val saved = LooksUi.saved.orEmpty()
    val builtIns = remember { Looks.builtIns() }
    fun refresh() = scope.launch { LooksUi.saved = Looks.saved(context); LooksUi.undo = Looks.hasUndo(context); LooksUi.night = Looks.night(context) }
    fun use(look: Looks.Look) = scope.launch {
        Looks.use(context, look.values); refresh()
        Toast.makeText(context, "${look.name} is on (Undo the last look puts yours back)", Toast.LENGTH_SHORT).show()
    }
    fun action(title: String, description: String, run: () -> Unit) =
        SettingItem(title, description, listOf(PlainChoice("")), PlainChoice(""), action = run, onSelect = {})
    return buildList {
        add(action("Save this look", "Saves how the app looks now (colours, glass, borders, corners, the info bar's style, the guide's colours, the font) under a name, to switch back to in one go or share.") {
            LooksUi.step = LooksUi.Step.Naming
        })
        // My looks: pick one to use it. (One row per look, each with Use / Share / Delete, wasn't seen as a way to choose one.)
        // (Each row shows the look that's on: a built-in or saved one, else "Your own".)
        val own = LookChoice("Your own", "")
        val mineOn = saved.firstOrNull(::isOn)
        val mine = saved.map { LookChoice(it.name, it.name) }.ifEmpty { listOf(LookChoice("None saved yet", "")) }
            .let { if (saved.isNotEmpty() && mineOn == null) listOf(own) + it else it }
        add(SettingItem("My looks", "The looks you've saved: pick one to put it on. (Save this look adds one.)", mine, mine.firstOrNull { it.id == mineOn?.name } ?: mine[0]) { c ->
            saved.firstOrNull { it.name == (c as LookChoice).id }?.let(::use)
        })
        if (saved.isNotEmpty()) {
            val manage = saved.flatMap { listOf(LookChoice("Share ${it.name}", "share:" + it.name), LookChoice("Delete ${it.name}", "delete:" + it.name)) }
            add(SettingItem("Share or delete a look", "Share gives a code for another TV or the community looks; Delete removes it from My looks.", manage, manage[0]) { c ->
                val id = (c as LookChoice).id
                val look = saved.firstOrNull { it.name == id.substringAfter(':') }
                if (look == null) Unit
                else if (id.startsWith("share:")) {
                    LooksUi.step = LooksUi.Step.Busy("Sharing ${look.name}…")
                    LooksUi.scope.launch { LooksUi.step = Looks.share(look).fold({ LooksUi.Step.Shared(look.name, it) }, { LooksUi.Step.Failed(it.message ?: "Couldn't share it.") }) }
                } else scope.launch { Looks.delete(context, look.name); refresh(); Toast.makeText(context, "${look.name} deleted", Toast.LENGTH_SHORT).show() }
            })
        }
        val builtOn = builtIns.firstOrNull(::isOn)
        val built = builtIns.map { LookChoice(if (it.about.isBlank()) it.name else "${it.name}  ·  ${it.about}", it.name) }
            .let { if (builtOn == null) listOf(LookChoice(if (mineOn != null) "${mineOn.name} (yours)" else "Your own", "")) + it else it }
        add(SettingItem("Built-in looks", "${builtIns.size} ready-made looks, from Viewarr (as a fresh install) to Night, High contrast, Cinema, Neon and more: pick one to put it on (Undo the last look puts yours back).", built, built.firstOrNull { it.id == builtOn?.name } ?: built[0]) { c ->
            builtIns.firstOrNull { it.name == (c as LookChoice).id }?.let(::use)
        })
        val community = LooksUi.community
        val comChoices = community?.takeIf { it.isNotEmpty() }?.map { LookChoice(it.name + (if (it.by.isNotBlank()) " · ${it.by}" else ""), it.name) }
            ?: listOf(LookChoice(if (community == null) (LooksUi.communityNote ?: "Loading…") else "None yet", ""))
        add(SettingItem("Community looks", "Looks other people made and shared, kept for good. Picking one puts it on so you can see it, then Keep, Save to my looks or Undo. " +
            "To add yours: Share it, then post the code at ${Looks.SUBMIT}.", comChoices, comChoices[0]) { c ->
            community?.firstOrNull { it.name == (c as LookChoice).id }?.let { look ->
                scope.launch { Looks.use(context, look.values); LooksUi.undo = true; LooksUi.step = LooksUi.Step.Trying(look) }
            }
        })
        add(action("Use a look code", "Type a look's code (it starts VL, like VLT-aB12c) to try it here.") { LooksUi.step = LooksUi.Step.Entering })
        if (LooksUi.undo == true) add(action("Undo the last look", "Puts back how the app looked before the last look was used.") {
            scope.launch { val ok = Looks.undo(context); refresh(); Toast.makeText(context, if (ok) "Your look is back" else "Nothing to undo", Toast.LENGTH_SHORT).show() }
        })
        val night = LooksUi.night ?: Looks.Night("", 22 * 60, 7 * 60)
        val nightChoices = listOf(LookChoice("Off", "")) + builtIns.map { LookChoice(it.name, Looks.BUILT_IN + it.name) } + saved.map { LookChoice(it.name, it.name) }
        add(SettingItem("Night look", "A look used at night, from Night starts to Night ends: your own look comes back after. Changes made at night last until the morning.",
            nightChoices, nightChoices.firstOrNull { it.id == night.look } ?: nightChoices[0]) { c ->
            scope.launch { Looks.setNight(context, look = (c as LookChoice).id); refresh() }
        }.also { it.changed = night.look.isNotBlank() })
        if (night.look.isNotBlank()) {
            val starts = (16 * 60..26 * 60 step 30).map { m -> LookChoice(Looks.clock(m), (m % (24 * 60)).toString()) }
            val ends = (4 * 60..11 * 60 step 30).map { m -> LookChoice(Looks.clock(m), m.toString()) }
            add(SettingItem("Night starts", "When the night look goes on.", starts, starts.firstOrNull { it.id == night.from.toString() } ?: starts[12], slider = true) { c ->
                scope.launch { Looks.setNight(context, from = (c as LookChoice).id.toInt()); refresh() }
            })
            add(SettingItem("Night ends", "When your own look comes back.", ends, ends.firstOrNull { it.id == night.to.toString() } ?: ends[6], slider = true) { c ->
                scope.launch { Looks.setNight(context, to = (c as LookChoice).id.toInt()); refresh() }
            })
        }
    }
}

@Composable
fun LooksHost() {
    val step = LooksUi.step ?: return
    val context = LocalContext.current
    val scope = LooksUi.scope
    val close = { LooksUi.step = null }
    when (step) {
        is LooksUi.Step.Busy -> Busy(step.text, close)
        is LooksUi.Step.Failed -> Message("Couldn't do that", null, step.message, close)
        is LooksUi.Step.Shared -> Message("${step.name}: its code", step.code,
            "Valid for at least 3 days: on another TV, Settings → Appearance → Looks → Use a look code. To put it in the community looks for good, post the code at ${Looks.SUBMIT}.", close)
        LooksUi.Step.Naming -> TextEntryDialog(
            title = "Save this look", subtitle = "A name for it, like Night or Sport.", placeholder = "Name", initial = "", optional = false,
            onDone = { name ->
                close()
                if (name.isNotBlank()) scope.launch {
                    Looks.saveCurrent(context, name); LooksUi.saved = Looks.saved(context)
                    Toast.makeText(context, "Saved as ${name.trim()}: it's in My looks", Toast.LENGTH_SHORT).show()
                }
            }, onClose = close)
        LooksUi.Step.Entering -> TextEntryDialog(
            title = "Use a look code", subtitle = "Type it as shown, capitals too, like VLT-aB12c.", placeholder = "VL", initial = "", optional = false,
            onDone = { code ->
                LooksUi.step = LooksUi.Step.Busy("Loading the look…")
                scope.launch {
                    LooksUi.step = Looks.fetch(code).fold({ look -> Looks.use(context, look.values); LooksUi.undo = true; LooksUi.Step.Trying(look) },
                        { LooksUi.Step.Failed(it.message ?: "Couldn't load that look.") })
                }
            }, onClose = close)
        is LooksUi.Step.Trying -> Trying(step.look,
            onKeep = close,
            onSave = { scope.launch { Looks.save(context, step.look); LooksUi.saved = Looks.saved(context); close(); Toast.makeText(context, "Saved to your looks", Toast.LENGTH_SHORT).show() } },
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
        MenuItem(text = "Keep it and save to my looks", selected = false, compact = true, onClick = onSave)
        MenuItem(text = "Undo", selected = false, compact = true, onClick = onUndo)
    }
}
