package io.github.petebutty.viewarr.data.plugins

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plugins that fill the app's standard places (2026-12-14): a tile on the home screen that opens a page of rows of
 * cards, drawn and played here like everything else. Each is an add-on app with no screens of its own, asked by name
 * over Android's content provider calls and answering in JSON; it only answers apps signed with its own key.
 *
 * What every such plugin answers (contract 1): about, home, open <ref>, search <words>, play <ref>, fav <ref>.
 * A new one needs only a line in [all] (and its package in the manifest's queries): its page, tile and playing are
 * the same code for all of them (ui/plugins/PluginPage.kt).
 */
class SlotPlugin(
    /** Its package on the TV, which is also where it's asked. */
    val pkg: String,
    /** What it's called before it has said so itself (a failed answer, the first moment). */
    val name: String,
) {
    internal val door: Uri = Uri.parse("content://$pkg")
    /** What it said about itself; null while it isn't on the box, or hasn't answered. */
    var about by mutableStateOf<SlotPlugins.About?>(null)
        internal set
}

object SlotPlugins {
    const val CONTRACT = 1

    val Radio = SlotPlugin("io.github.petebutty.viewarr.radio", "Radio")
    val all = listOf(Radio)

    class Failed(message: String) : Exception(message)

    /** [tile]: the label, what it's about and the icon's name for its home screen tile; [search]: it can be searched. */
    class About(val id: String, val name: String, val version: String, val tileLabel: String, val tileAbout: String, val icon: String, val search: Boolean)

    /** A card: something to play ([kind] "audio"), or a folder of more cards. [fav]: null when it can't be kept. */
    class Card(val ref: String, val title: String, val subtitle: String?, val image: String?, val kind: String, val fav: Boolean?)
    class Row(val title: String?, val items: List<Card>)
    class Play(val url: String, val title: String, val subtitle: String?, val image: String?, val kind: String, val live: Boolean)

    /** The plugins on the box that have answered: what the home screen makes tiles from. */
    val here: List<SlotPlugin> get() = all.filter { it.about != null }

    private fun installed(c: Context, p: SlotPlugin) = runCatching { c.packageManager.getPackageInfo(p.pkg, 0) }.isSuccess

    /** Looks at which are on the box (each time the app comes to the front, and after an install or removal). */
    suspend fun look(c: Context) {
        all.forEach { p ->
            if (!installed(c, p)) { p.about = null; return@forEach }
            if (p.about != null) return@forEach
            p.about = runCatching { about(c, p) }.onFailure { android.util.Log.w("SlotPlugins", "${p.name}: ${it.message}") }.getOrNull()
        }
    }

    /** After an install, update or removal: asked afresh (a new version may add things). */
    fun forget(p: SlotPlugin) { p.about = null }

    private suspend fun call(c: Context, p: SlotPlugin, method: String, arg: String? = null): String = withContext(Dispatchers.IO) {
        val answer = try {
            c.applicationContext.contentResolver.call(p.door, method, arg, null)
        } catch (e: SecurityException) {
            throw Failed("${p.name} doesn't recognise this app. Install the one made for it.")
        } catch (e: Exception) {
            throw Failed("${p.name} isn't answering (${e.javaClass.simpleName})")
        }
        val out = answer ?: throw Failed("${p.name} isn't on this box")
        out.getString("error")?.let { throw Failed(it) }
        out.getString("json") ?: throw Failed("${p.name} gave no answer")
    }

    private fun JSONObject.text(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }

    private fun rows(json: String): List<Row> = JSONArray(json).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { g ->
            val items = g.optJSONArray("items") ?: JSONArray()
            Row(g.text("title"), (0 until items.length()).map { items.getJSONObject(it) }.mapNotNull { o ->
                val ref = o.text("ref") ?: return@mapNotNull null
                Card(ref, o.text("title").orEmpty(), o.text("subtitle"), o.text("image"), o.optString("kind", "audio"), if (o.has("fav")) o.optBoolean("fav") else null)
            }.distinctBy { it.ref }) // (One of each: the page keys cards by ref, and a station listed twice closed the app.)
        }
    }

    private suspend fun about(c: Context, p: SlotPlugin): About = JSONObject(call(c, p, "about")).let { o ->
        // (A plugin made for a later app than this one: not shown, rather than half working.)
        if (o.optInt("contract", 1) > CONTRACT) throw Failed("${p.name} needs a newer version of this app")
        val tile = o.optJSONObject("tile") ?: JSONObject()
        val name = o.text("name") ?: p.name
        About(o.text("id") ?: p.pkg.substringAfterLast('.'), name, o.optString("version"), tile.text("label") ?: name, tile.text("about").orEmpty(), tile.text("icon").orEmpty(), o.optBoolean("search"))
    }

    suspend fun home(c: Context, p: SlotPlugin): List<Row> = rows(call(c, p, "home"))
    suspend fun open(c: Context, p: SlotPlugin, ref: String): List<Row> = rows(call(c, p, "open", ref))
    suspend fun search(c: Context, p: SlotPlugin, words: String): List<Row> = rows(call(c, p, "search", words))
    suspend fun play(c: Context, p: SlotPlugin, ref: String): Play = JSONObject(call(c, p, "play", ref)).let { o ->
        Play(o.text("url") ?: throw Failed("Nothing to play came back"), o.text("title").orEmpty(), o.text("subtitle"), o.text("image"), o.optString("kind", "audio"), o.optBoolean("live"))
    }
    /** Keeps [ref] as a favourite, or lets it go: what it is now. */
    suspend fun fav(c: Context, p: SlotPlugin, ref: String): Boolean = JSONObject(call(c, p, "fav", ref)).optBoolean("fav")
}
