package io.github.petebutty.viewarr.data.dvr

import io.github.petebutty.viewarr.data.remote.services.HttpJson
import io.github.petebutty.viewarr.data.remote.services.array
import io.github.petebutty.viewarr.data.remote.services.child
import io.github.petebutty.viewarr.data.remote.services.int
import io.github.petebutty.viewarr.data.remote.services.obj
import io.github.petebutty.viewarr.data.remote.services.str
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.data.session.SessionStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** A plugin installed on the Dispatcharr server. Plugins run there; the app lists, switches and drives them. */
data class InstalledPlugin(
    val key: String,
    val name: String,
    val description: String,
    val author: String,
    val version: String,
    val latestVersion: String?,
    val updateAvailable: Boolean,
    val enabled: Boolean,
    val actions: List<PluginAction>,
    val fields: List<PluginField>,
    val settings: JsonObject,
)

data class PluginAction(val id: String, val label: String, val description: String, val button: String, val confirm: String?)

data class PluginField(
    val id: String,
    val label: String,
    val type: String,
    val description: String,
    val default: JsonElement?,
    val options: List<Pair<String, String>>,
    /** Marked "internal" by the plugin: shown, never edited here. */
    val internal: Boolean = false,
)

/** A plugin offered by one of the server's plugin repositories (the store). */
data class StorePlugin(
    val slug: String,
    val name: String,
    val description: String,
    val author: String,
    val repoId: Int,
    val repoName: String,
    val official: Boolean,
    val verified: Boolean,
    val version: String,
    val downloadUrl: String,
    val sha256: String?,
    val minVersion: String?,
    val maxVersion: String?,
    val downloads: Int?,
    val status: String,
    val installedVersion: String?,
)

/**
 * [needs]: Dispatcharr wants its permissions question answered first (switching a plugin on, or an update that asks for
 * more): each permission's id and what it says about it. The same call sent again with those ids allowed goes through.
 */
class PluginResult(val ok: Boolean, val message: String, val needs: List<Pair<String, String>> = emptyList())

@Singleton
class PluginsRepository @Inject constructor(private val http: HttpJson, private val sessions: SessionStore) {

    private suspend fun session(): Session? = sessions.session.first()?.takeIf { !it.isDirect }
    private fun url(s: Session, path: String) = "${s.serverUrl.trimEnd('/')}/api/plugins/$path"
    private fun h(s: Session) = mapOf("X-API-Key" to s.apiKey)

    /** Null when not signed in to Dispatcharr; throws [SecurityException] for a non-admin user. */
    suspend fun installed(): List<InstalledPlugin>? {
        val s = session() ?: return null
        val r = http.get(url(s, "plugins/"), h(s))
        if (r.code == 401 || r.code == 403) throw SecurityException()
        return r.body.array("plugins").map { p ->
            InstalledPlugin(
                key = p.str("key").orEmpty(),
                name = p.str("name") ?: p.str("key").orEmpty(),
                description = p.str("description").orEmpty(),
                author = p.str("author").orEmpty(),
                version = p.str("version").orEmpty(),
                latestVersion = p.str("latest_version"),
                updateAvailable = p.bool("update_available"),
                enabled = p.bool("enabled"),
                // Actions tied to server events (e.g. "recording_end") are internal: not buttons.
                actions = p.array("actions").filter { it.child("events") == null }.map { a ->
                    PluginAction(
                        id = a.str("id").orEmpty(),
                        label = a.str("label") ?: a.str("id").orEmpty(),
                        description = a.str("description").orEmpty(),
                        button = a.str("button_label") ?: "Run",
                        confirm = a.child("confirm")?.let { c -> c.str("message") ?: c.str("title") ?: "Are you sure?" },
                    )
                },
                fields = p.array("fields").map { f ->
                    PluginField(
                        id = f.str("id").orEmpty(),
                        label = f.str("label") ?: f.str("id").orEmpty(),
                        type = f.str("type") ?: "string",
                        description = f.str("description") ?: f.str("help_text").orEmpty(),
                        default = f.child("default"),
                        options = f.array("options").mapNotNull { o -> o.str("value")?.let { it to (o.str("label") ?: it) } },
                        internal = f.bool("internal"),
                    )
                },
                settings = p.child("settings").obj() ?: JsonObject(emptyMap()),
            )
        }
    }

    suspend fun store(): List<StorePlugin> {
        val s = session() ?: return emptyList()
        val r = http.get(url(s, "repos/available/"), h(s))
        if (r.code == 401 || r.code == 403) throw SecurityException()
        return r.body.array("plugins").mapNotNull { p ->
            StorePlugin(
                slug = p.str("slug") ?: return@mapNotNull null,
                name = p.str("name") ?: p.str("slug").orEmpty(),
                description = p.str("description").orEmpty(),
                author = p.str("author").orEmpty(),
                repoId = p.int("repo_id") ?: return@mapNotNull null,
                repoName = p.str("repo_name").orEmpty(),
                official = p.bool("is_official_repo"),
                verified = p.bool("signature_verified"),
                version = p.str("latest_version") ?: return@mapNotNull null,
                downloadUrl = p.str("latest_url") ?: return@mapNotNull null,
                sha256 = p.str("latest_sha256"),
                minVersion = p.str("min_dispatcharr_version"),
                maxVersion = p.str("max_dispatcharr_version"),
                downloads = p.int("download_count"),
                status = p.str("install_status") ?: "not_installed",
                installedVersion = p.str("installed_version"),
            )
        }
    }

    suspend fun setEnabled(key: String, on: Boolean, allow: List<String> = emptyList()): PluginResult = post("plugins/$key/enabled/", buildJsonObject {
        put("enabled", on)
        if (allow.isNotEmpty()) put("acknowledge_capabilities", kotlinx.serialization.json.JsonArray(allow.map { JsonPrimitive(it) }))
    })

    /** Runs a plugin action; [params] go with it (e.g. the Viewarr plugin's undo_change takes {"id": …}). */
    suspend fun run(key: String, action: String, params: JsonObject = JsonObject(emptyMap())): PluginResult {
        val s = session() ?: return PluginResult(false, "Not signed in to Dispatcharr.")
        val r = runCatching { http.post(url(s, "plugins/$key/run/"), buildJsonObject { put("action", action); put("params", params) }, h(s)) }.getOrNull()
            ?: return PluginResult(false, "No answer from Dispatcharr.")
        if (r.code !in 200..299 || !r.body.bool("success")) return PluginResult(false, r.body.str("error") ?: "Failed (${r.code}).")
        // Plugins usually answer {status, message}; show the message.
        val res = r.body.child("result")
        val msg = res.str("message") ?: (res as? JsonPrimitive)?.content ?: "Done."
        return PluginResult(res.str("status") != "error", msg)
    }

    /** Saves the whole settings object (Dispatcharr replaces it), with [id] changed to [value]. */
    /** The provider (M3U account) names on the server, as Dispatcharr shows them (admins; empty otherwise). */
    suspend fun providerNames(): List<String> {
        val s = session() ?: return emptyList()
        val r = runCatching { http.get("${s.serverUrl.trimEnd('/')}/api/m3u/accounts/", h(s)) }.getOrNull() ?: return emptyList()
        if (r.code !in 200..299) return emptyList()
        val list = (r.body as? kotlinx.serialization.json.JsonArray) ?: r.body.array("results")
        return list.mapNotNull { it.str("name")?.trim()?.takeIf { n -> n.isNotEmpty() } }.distinct()
    }

    /** The server's channel group names (for plugin settings that list groups). */
    suspend fun groupNames(): List<String> {
        val s = session() ?: return emptyList()
        val r = runCatching { http.get("${s.serverUrl.trimEnd('/')}/api/channels/groups/", h(s)) }.getOrNull() ?: return emptyList()
        if (r.code !in 200..299) return emptyList()
        val list = (r.body as? kotlinx.serialization.json.JsonArray) ?: r.body.array("results")
        return list.mapNotNull { it.str("name")?.trim()?.takeIf { n -> n.isNotEmpty() } }.distinct().sortedBy { it.lowercase() }
    }

    /**
     * Saves one setting. Dispatcharr replaces a plugin's whole settings on each save, so they're read fresh from the
     * server first: saving from [p] as it was loaded put back anything changed since (on Dispatcharr's page, another
     * TV, or Settings → Live TV). [p]'s copy is used only when the server can't be read.
     */
    suspend fun saveSetting(p: InstalledPlugin, id: String, value: JsonElement): PluginResult {
        val fresh = runCatching { installed() }.getOrNull()?.firstOrNull { it.key == p.key }?.settings ?: p.settings
        return post("plugins/${p.key}/settings/", buildJsonObject { put("settings", JsonObject(fresh + (id to value))) })
    }

    /** (The long wait: the server downloads the plugin and loads it before it answers.) */
    suspend fun install(p: StorePlugin, allow: List<String> = emptyList()): PluginResult = post("repos/install/", slow = true, body = buildJsonObject {
        if (allow.isNotEmpty()) put("acknowledge_capabilities", kotlinx.serialization.json.JsonArray(allow.map { JsonPrimitive(it) }))
        put("repo_id", p.repoId)
        put("slug", p.slug)
        put("version", p.version)
        put("download_url", p.downloadUrl)
        p.sha256?.let { put("sha256", it) }
        p.minVersion?.let { put("min_dispatcharr_version", it) }
        p.maxVersion?.let { put("max_dispatcharr_version", it) }
    })

    private suspend fun post(path: String, body: JsonObject, slow: Boolean = false): PluginResult {
        val s = session() ?: return PluginResult(false, "Not signed in to Dispatcharr.")
        val r = runCatching { http.post(url(s, path), body, h(s), slow = slow) }.getOrNull()
            ?: return PluginResult(false, if (slow) "No answer from Dispatcharr yet: it may still be working. Look again in a minute." else "No answer from Dispatcharr.")
        if (r.code in 200..299 && r.body.child("success")?.let { (it as? JsonPrimitive)?.booleanOrNull } != false) return PluginResult(true, "Done.")
        // Its permissions question (409): what the plugin may do, to be allowed before it's switched on or updated.
        if (r.body.str("error_code") == "capability_confirmation_required") {
            val needs = r.body.array("capabilities").mapNotNull { c ->
                val id = c.str("id") ?: return@mapNotNull null
                id to listOfNotNull(c.str("label"), c.str("description")?.takeIf { it.isNotBlank() }).joinToString(": ").ifEmpty { id }
            }
            if (needs.isNotEmpty()) return PluginResult(false, "This needs your say-so first.", needs)
        }
        return PluginResult(false, r.body.str("error") ?: "Failed (${r.code}).")
    }

    private fun JsonElement?.bool(k: String) = (this.child(k) as? JsonPrimitive)?.booleanOrNull == true
}
