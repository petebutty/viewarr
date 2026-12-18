package io.github.petebutty.viewarr.ui.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.media.MediaViewModel
import io.github.petebutty.viewarr.ui.theme.AppColors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Folders in the home screen's top row (2026-12-11): tiles put together under one (e.g. "Streaming" for the services
 * used less), so the row stays short. Hold OK on a tile → Add to folder; the folder's tile shows its first four;
 * OK opens it, a row of its tiles over the home screen. Kept on the box with the rest of the home screen's layout.
 */
object TileFolders {
    class Folder(val id: String, val name: String, val members: List<String>) { val icon get() = "folder:$id" }

    private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    var version by mutableIntStateOf(0)
        private set

    fun all(c: Context): List<Folder> = runCatching {
        val a = JSONArray(prefs(c).getString("tile_folders", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
            val m = o.getJSONArray("members"); Folder(o.getString("id"), o.getString("name"), (0 until m.length()).map { m.getString(it) })
        } }
    }.getOrDefault(emptyList())

    private fun save(c: Context, list: List<Folder>) {
        val a = JSONArray()
        // (A folder left with nothing in it goes.)
        list.filter { it.members.isNotEmpty() }.forEach { f -> a.put(JSONObject().put("id", f.id).put("name", f.name).put("members", JSONArray(f.members))) }
        prefs(c).edit().putString("tile_folders", a.toString()).apply()
        version++
    }

    /** [icon] into folder [id] (out of any other first). */
    fun add(c: Context, id: String, icon: String) =
        save(c, all(c).map { f -> Folder(f.id, f.name, f.members.filter { it != icon } + listOfNotNull(icon.takeIf { f.id == id })) })

    /** A new folder called [name] holding [icon]; its id. */
    fun create(c: Context, name: String, icon: String): String {
        val id = java.util.UUID.randomUUID().toString().take(8)
        save(c, all(c).map { f -> Folder(f.id, f.name, f.members.filter { it != icon }) } + Folder(id, name.ifBlank { "Folder" }, listOf(icon)))
        return id
    }

    fun takeOut(c: Context, icon: String) = save(c, all(c).map { f -> Folder(f.id, f.name, f.members.filter { it != icon }) })
    fun rename(c: Context, id: String, name: String) = save(c, all(c).map { f -> if (f.id == id) Folder(f.id, name.ifBlank { f.name }, f.members) else f })
    /** The folder gone, its tiles back on the row. */
    fun remove(c: Context, id: String) = save(c, all(c).filter { it.id != id })
}

/** A folder's tile: its first four tiles in a 2 × 2, its name along the foot. */
@Composable
internal fun FolderFace(name: String, members: List<Tile>, vm: MediaViewModel) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
        Column(Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until 2) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (col in 0 until 2) Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(5.dp)).background(AppColors.Panel)) {
                    members.getOrNull(row * 2 + col)?.let { TileFace(it, vm, lit = false, small = true) }
                }
            }
        }
        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp, start = 6.dp, end = 6.dp))
    }
}

/**
 * An open folder: its tiles in a row over the home screen. OK opens one; hold OK: take it out of the folder (behind the
 * safety lock). Back closes.
 */
@Composable
internal fun FolderPopup(folder: TileFolders.Folder, members: List<Tile>, vm: MediaViewModel, onClose: () -> Unit, toFirstTile: () -> Unit = {}) {
    val c = androidx.compose.ui.platform.LocalContext.current
    var menuFor by remember { mutableStateOf<Tile?>(null) }
    io.github.petebutty.viewarr.ui.common.ViewarrPopup(onClose = onClose) {
        val first = remember { FocusRequester() }
        // (Again when one is taken out: the highlighted tile left the row with nothing highlighted.)
        LaunchedEffect(members.size) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().background(AppColors.Panel.copy(alpha = 0.95f)).padding(vertical = 22.dp)) {
                Text(folder.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, modifier = Modifier.padding(start = 48.dp, bottom = 4.dp))
                Text("OK: open  ·  Hold OK: take it out of the folder  ·  Back: close", fontSize = 12.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 48.dp, bottom = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    members.forEachIndexed { i, t ->
                        TileCard(t.withOpen { onClose(); t.open() }, vm, lifted = false, onLongClick = { menuFor = t },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
        }
    }
    menuFor?.let { t ->
        io.github.petebutty.viewarr.ui.common.OptionsPopup(title = t.label, options = listOf(
            io.github.petebutty.viewarr.ui.common.PopupOption("Take out of ${folder.name}") {
                SafetyLock.guard { TileFolders.takeOut(c, t.icon); if (members.size <= 1) { onClose(); toFirstTile() } }
            },
        ), onClose = { menuFor = null })
    }
}
