package io.github.petebutty.viewarr.data.settings

import android.content.Context
import io.github.petebutty.viewarr.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Community looks (2026-12-10): the looks everyone can browse, kept on the app's own small service (a Cloudflare Worker).
 * Shared looks wait there until they're approved; share codes last 30 days. Nothing about the person is sent: a random
 * id for this box (so one box can't flood it, and counts once in Popular), the look, its name and its screenshots.
 */
object LooksCloud {
    const val BASE = "https://viewarr-looks.looks-worker.workers.dev/v1"

    /** A look in the gallery (or one of ours waiting). */
    data class Entry(
        val id: String, val name: String, val by: String, val about: String, val app: String, val version: String,
        val parts: List<String>, val pics: Int, val used: Int,
    ) {
        fun pic(n: Int) = "$BASE/pic/$id/$n"
        val hasHome get() = "home" in parts
    }

    /** This box's random id (never anything about the person or the box). */
    private fun box(context: Context): String {
        val p = context.getSharedPreferences("looks_local", Context.MODE_PRIVATE)
        return p.getString("box", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("box", it).apply() }
    }

    private fun parse(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun entry(o: JsonObject) = Entry(o.s("id"), o.s("name"), o.s("by"), o.s("about"), o.s("app"), o.s("version"),
        (o["parts"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOf("style"), o.i("pics"), o.i("used"))

    /** GET or POST; the body and HTTP status. */
    private fun call(path: String, context: Context? = null, post: ByteArray? = null, type: String? = null): Pair<Int, String> {
        val c = URL("$BASE/$path").openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Viewarr/${BuildConfig.VERSION_NAME}")
        if (context != null) c.setRequestProperty("x-box", box(context))
        if (post != null) {
            c.requestMethod = "POST"; c.doOutput = true
            if (type != null) c.setRequestProperty("Content-Type", type)
            c.outputStream.use { it.write(post) }
        }
        return try {
            val code = c.responseCode
            code to ((if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally { c.disconnect() }
    }

    private fun error(body: String, fallback: String) = parse(body)?.s("error")?.ifBlank { null } ?: fallback

    /** The approved looks: newest first, or most used ([popular]). */
    suspend fun gallery(popular: Boolean): Result<List<Entry>> = withContext(Dispatchers.IO) {
        runCatching {
            val (code, body) = call("gallery" + if (popular) "?sort=popular" else "")
            if (code != 200) error("Couldn't reach the community themes.")
            (parse(body)?.get("looks") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::entry) } ?: error("Couldn't read the community themes.")
        }
    }

    /** An approved look ([code] false) or a share code's look: its entry and its values. */
    suspend fun look(id: String, code: Boolean = false): Result<Pair<Entry, JsonObject>> = withContext(Dispatchers.IO) {
        runCatching {
            val (status, body) = call((if (code) "code/" else "look/") + id)
            val o = parse(body) ?: error("Couldn't load that theme.")
            if (status != 200) error(error(body, "Couldn't load that theme."))
            entry(o) to (o["look"] as? JsonObject ?: error("That theme is empty."))
        }
    }

    /** Counts this box once in the look's Popular number. */
    suspend fun used(context: Context, id: String) = withContext(Dispatchers.IO) { runCatching { call("used/$id", context, ByteArray(0)) } }

    /** A look waiting or decided: "pending", "approved", "rejected" (with the reason) or "removed". */
    suspend fun status(id: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching { val (c, b) = call("status/$id"); if (c == 200) parse(b)?.let { it.s("status") to it.s("reason") } else null }.getOrNull()
    }

    /**
     * Sends a look: [everyone] to wait for approval in the community looks, else for a share code (30 days). Its id,
     * or an error the person can read.
     */
    suspend fun send(context: Context, everyone: Boolean, name: String, by: String, about: String, parts: List<String>,
                     look: JsonObject, pictures: List<ByteArray>): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val meta = buildJsonObject {
                put("name", name); put("by", by); put("about", about)
                put("app", if (BuildConfig.LAUNCHER) "previewarr" else "viewarr"); put("version", BuildConfig.VERSION_NAME)
                put("parts", JsonArray(parts.map { JsonPrimitive(it) }))
            }
            val edge = "----viewarr" + System.nanoTime()
            val out = ByteArrayOutputStream()
            fun field(n: String, v: String) {
                out.write("--$edge\r\nContent-Disposition: form-data; name=\"$n\"\r\nContent-Type: application/json\r\n\r\n".toByteArray()); out.write(v.toByteArray()); out.write("\r\n".toByteArray())
            }
            field("meta", meta.toString()); field("look", look.toString())
            pictures.take(8).forEachIndexed { i, b ->
                out.write("--$edge\r\nContent-Disposition: form-data; name=\"pic$i\"; filename=\"$i.webp\"\r\nContent-Type: image/webp\r\n\r\n".toByteArray())
                out.write(b); out.write("\r\n".toByteArray())
            }
            out.write("--$edge--\r\n".toByteArray())
            val (code, body) = call(if (everyone) "submit" else "code", context, out.toByteArray(), "multipart/form-data; boundary=$edge")
            if (code != 200) error(error(body, "Couldn't send the theme (no internet?)."))
            parse(body)?.s("id")?.ifBlank { null } ?: error("Couldn't send the theme.")
        }
    }

    // ---- looks this box shared with everyone, to show how each is getting on ----

    data class Mine(val id: String, val name: String)

    fun mine(context: Context): List<Mine> = context.getSharedPreferences("looks_local", Context.MODE_PRIVATE).getString("shared", "").orEmpty()
        .split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { Mine(it[0], it[1]) } }

    fun remember(context: Context, id: String, name: String) {
        val now = (mine(context) + Mine(id, name)).takeLast(20)
        context.getSharedPreferences("looks_local", Context.MODE_PRIVATE).edit().putString("shared", now.joinToString("\n") { "${it.id}\t${it.name}" }).apply()
    }
}
