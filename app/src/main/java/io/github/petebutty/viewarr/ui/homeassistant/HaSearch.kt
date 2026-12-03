package io.github.petebutty.viewarr.ui.homeassistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.homeassistant.HaClient
import io.github.petebutty.viewarr.data.homeassistant.HaStore
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.launch

/**
 * Search finds things in the house (2026-12-03): with Home Assistant linked on this box, a search ("christmas",
 * "kitchen lights") lists the lights, switches, scenes, scripts, fans and covers whose names match, in a Home row, each
 * with what it's doing now. OK switches it on or off (a scene or script: runs it). "On", "off" and "turn" in the search
 * are left out of the match, so "christmas lights on" finds the Christmas lights.
 */
@Composable
fun HaSearchResults(query: String, canFocus: Boolean) {
    val cfg by HaStore.config.collectAsState()
    if (!cfg.ready) return
    val words = remember(query) {
        query.lowercase().split(Regex("\\s+")).filter { it.length >= 2 && it !in IGNORED }
    }
    var all by remember { mutableStateOf<List<HaClient.Thing>?>(null) }
    var stamp by remember { mutableStateOf(0) }
    // (The list of things fetched once a search opens, and again after each switch, not per letter typed.)
    LaunchedEffect(cfg, stamp) { HaClient.things(cfg, DOMAINS)?.let { all = it } }
    val hits = remember(all, words) {
        if (words.isEmpty()) emptyList() else all.orEmpty().filter { t -> val n = t.name.lowercase(); words.all { n.contains(it) } }.take(12)
    }
    if (hits.isEmpty()) return
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    Column {
        Spacer(Modifier.height(12.dp))
        Text("Home", fontSize = 16.sp, color = AppColors.TextPrimary, modifier = Modifier.padding(bottom = 6.dp), maxLines = 1)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.offset(x = (-10).dp)) {
            items(hits, key = { it.id }) { t ->
                io.github.petebutty.viewarr.ui.common.Surface(
                    onClick = {
                        scope.launch {
                            val service = if (t.domain == "scene" || t.domain == "script") "turn_on" else "toggle"
                            val ok = HaClient.act(cfg, t.id, service)
                            if (!ok) android.widget.Toast.makeText(context, "Home Assistant didn't answer", android.widget.Toast.LENGTH_SHORT).show()
                            kotlinx.coroutines.delay(600); stamp++
                        }
                    },
                    modifier = Modifier.width(240.dp).focusProperties { this.canFocus = canFocus },
                    shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                        containerColor = AppColors.Panel, contentColor = AppColors.TextPrimary,
                        focusedContainerColor = AppColors.Accent, focusedContentColor = AppColors.OnAccent,
                    ),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(t.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stateWords(t), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

private val DOMAINS = setOf("light", "switch", "scene", "script", "fan", "cover", "input_boolean")
private val IGNORED = setOf("on", "off", "turn", "switch", "the", "please")

/** "On · OK to switch off", "Scene · OK to run"… */
private fun stateWords(t: HaClient.Thing): String = when (t.domain) {
    "scene" -> "Scene · OK to set"
    "script" -> "Script · OK to run"
    "cover" -> t.state.replaceFirstChar { it.uppercase() } + " · OK to open or close"
    else -> when (t.state) {
        "on" -> "On · OK to switch off"
        "off" -> "Off · OK to switch on"
        "unavailable" -> "Not reachable"
        else -> t.state.replaceFirstChar { it.uppercase() }
    }
}
