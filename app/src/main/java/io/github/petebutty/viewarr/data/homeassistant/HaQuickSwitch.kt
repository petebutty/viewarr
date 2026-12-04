package io.github.petebutty.viewarr.data.homeassistant

import android.widget.Toast
import kotlinx.coroutines.launch

/**
 * The info bar's Home Assistant buttons (2026-12-03): up to four, each set up in Settings → Home Assistant → Info bar
 * buttons with anything from Home Assistant (a light, a switch or a helper such as Movie lighting toggles; a scene or a
 * script runs, so a script can do whatever you like) and a name. Each is added to the bars like the other extra buttons
 * (Appearance → Info bar buttons: ha1-ha4), and only there while it's set up and Home Assistant is.
 */
object HaQuickSwitch {
    const val SLOTS = 4
    /** The bar's id for button [n] (1-4). */
    fun barId(n: Int) = "ha$n"

    fun button(n: Int): HaButton? = HaStore.config.value.takeIf { it.ready }?.buttons?.getOrNull(n - 1)?.takeIf { it.set }
    fun ready(n: Int): Boolean = button(n) != null
    fun label(n: Int): String = button(n)?.name ?: "Home Assistant button $n"

    /** Button [n] pressed: switches its thing (a scene or script: runs it) and says so. */
    fun press(n: Int, context: android.content.Context? = HaStore.appContext) {
        val cfg = HaStore.config.value
        val b = button(n) ?: return
        // (A scene or script runs; an automation runs too ("trigger": toggle would switch it off); the rest switch.)
        val service = when (b.id.substringBefore('.')) { "scene", "script" -> "turn_on"; "automation" -> "trigger"; else -> "toggle" }
        HaStore.scope.launch {
            val ok = HaClient.act(cfg, b.id, service)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                context?.let { Toast.makeText(it, if (ok) b.name else "Home Assistant didn't answer", Toast.LENGTH_SHORT).show() }
            }
        }
    }
}
