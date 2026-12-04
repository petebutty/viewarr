package io.github.petebutty.viewarr.data.homeassistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * What the Home page shows (2026-12-03), read from Home Assistant: its areas with their lights, switches, fans,
 * covers and helpers, its scenes and scripts, and its robot vacuums with their rooms. Off to start with (Settings →
 * Home Assistant → Home page).
 */
object HaHome {
    /** One thing in Home Assistant, with what it's doing now. */
    data class Thing(val id: String, val name: String, val state: String, val attrs: JsonObject) {
        val domain get() = id.substringBefore('.')
        val on get() = state == "on" || state == "open" || state == "cleaning"
        val gone get() = state == "unavailable" || state == "unknown"
        val brightnessPct: Int? get() = (attrs["brightness"] as? JsonPrimitive)?.doubleOrNull?.let { (it / 2.55).toInt().coerceIn(1, 100) }
        fun attr(k: String): String? = (attrs[k] as? JsonPrimitive)?.contentOrNull
    }
    data class Room(val id: String, val name: String, val things: List<Thing>)
    /** A robot vacuum: its own mode list (when its integration has one) and rooms (from its rooms list). */
    data class Vacuum(val thing: Thing, val mode: Thing?, val roomPick: Thing?, val rooms: List<Pair<String, String>>)
    class Model(val rooms: List<Room>, val elsewhere: List<Thing>, val scenes: List<Thing>, val scripts: List<Thing>, val vacuums: List<Vacuum>, val byId: Map<String, Thing>,
                /** Each room's main lights: its group lights, and any light that isn't in one of them. */
                val mainLights: List<Thing> = emptyList(),
                /** For the top row while nothing's pinned: helpers (like Movie lighting) and plugs not in a room. */
                val quick: List<Thing> = emptyList())

    /** The lights a group light switches (a light group's entity_id list, or Zigbee2MQTT's group_entities). */
    private fun members(t: Thing): List<String> = ((t.attrs["entity_id"] ?: t.attrs["group_entities"]) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private val ROOM_KINDS = setOf("light", "switch", "fan", "cover", "input_boolean", "media_player")
    // (A plug's own settings show up as switches: its child lock, its light. Not things to switch from the sofa.)
    // (Speakers' and screens' own settings come through as switches too: shuffle, repeat, loudness… Left out; anything
    // else unwanted, hold OK → Hide.)
    private val NOT_THINGS = Regex("child.?lock|indicator|\\bled\\b|do not disturb|power outage|auto.?off|\\bupdate\\b|shuffle|repeat|cross.?fade|gradient|dream ?view|maintenance mode|tag ?reader|loudness|autoplay|ungroup|amazon kids|subwoofer|surround|night sound|speech enhancement|touch controls|status light|\\bdisplay\\b|follow.?up|microphone|camera|motion detection|screensaver|kiosk|keep screen on", RegexOption.IGNORE_CASE)
    // (Container and server switches from a server's own integration: by their entity id. Hide others with hold OK.)
    private val NOT_IDS = Regex("^switch\\.(minipc|unraid|docker|container)_|_power_switch$")

    /** Pieces of a light (a strip's segments, its gradient switch): not lights to switch from the sofa. */
    private val LIGHT_PARTS = Regex("segment \\d+|gradient|adaptive brightness|remote access", RegexOption.IGNORE_CASE)

    /**
     * Rooms show the everyday things (whole lights, plugs, fans, blinds and helpers); [everything]: also speakers and
     * devices' own settings (a switch with its own icon is a setting: the vacuum's Auto Empty, a speaker's Loudness).
     * Left-over things Home Assistant only remembers ("restored") never.
     */
    suspend fun load(cfg: HaConfig, everything: Boolean = false): Model? {
        val states = HaClient.get(cfg, "/api/states") ?: return null
        // Which rooms things are in changes rarely: asked for once in ten minutes, not with every refresh.
        val areasText = areasFor(cfg)
        // (Read and sorted off the main thread: a big Home Assistant sends a megabyte or two.)
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { build(states, areasText, everything) }
    }

    @Volatile private var areasKept: Triple<String, Long, String>? = null
    private suspend fun areasFor(cfg: HaConfig): String? {
        val now = System.currentTimeMillis()
        areasKept?.let { (addr, at, text) -> if (addr == cfg.address && now - at < 600_000L) return text }
        return HaClient.template(cfg, AREAS)?.also { areasKept = Triple(cfg.address, now, it) } ?: areasKept?.third
    }

    private fun build(states: String, areasText: String?, everything: Boolean): Model? {
        val all = runCatching { Json.parseToJsonElement(states).jsonArray }.getOrNull() ?: return null
        val things = all.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["entity_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val attrs = o["attributes"]?.jsonObject ?: JsonObject(emptyMap())
            Thing(id, (attrs["friendly_name"] as? JsonPrimitive)?.contentOrNull ?: id, o["state"]?.jsonPrimitive?.contentOrNull.orEmpty(), attrs)
        }
        val byId = things.associateBy { it.id }
        // Each area and what's in it, in one go (a template: Home Assistant's REST API has no area list of its own).
        val areas = areasText?.let { runCatching { Json.parseToJsonElement(it).jsonArray }.getOrNull() } ?: JsonArray(emptyList())
        val placed = HashSet<String>()
        fun wanted(t: Thing): Boolean {
            if (t.domain !in ROOM_KINDS || t.attrs["restored"] != null) return false
            if (everything) return !(t.domain == "media_player" && t.gone)
            return when (t.domain) {
                "media_player" -> false
                "light" -> !LIGHT_PARTS.containsMatchIn(t.name)
                "switch" -> t.attrs["icon"] == null && !NOT_THINGS.containsMatchIn(t.name) && !NOT_IDS.containsMatchIn(t.id)
                else -> true
            }
        }
        val rooms = areas.mapNotNull { a ->
            val arr = a as? JsonArray ?: return@mapNotNull null
            val id = arr.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = arr.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: id
            val inIt = (arr.getOrNull(2) as? JsonArray).orEmpty().mapNotNull { byId[it.jsonPrimitive.contentOrNull] }.filter(::wanted)
            inIt.forEach { placed += it.id }
            Room(id, name, inIt.sortedWith(compareBy({ it.domain != "light" }, { it.name.lowercase() }))).takeIf { inIt.isNotEmpty() }
        }.sortedBy { it.name.lowercase() }
        val elsewhere = things.filter { wanted(it) && it.id !in placed && it.domain != "media_player" }.sortedBy { it.name.lowercase() }
        val vacuums = things.filter { it.domain == "vacuum" }.map { v ->
            val obj = v.id.substringAfter('.')
            val rooms = (v.attrs["rooms"] as? JsonArray).orEmpty().mapNotNull { r ->
                val o = r as? JsonObject ?: return@mapNotNull null
                val rid = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                rid to ((o["name"] as? JsonPrimitive)?.contentOrNull ?: "Room $rid")
            }
            Vacuum(v, byId["select.${obj}_cleaning_mode"], byId["select.${obj}_clean_room"], rooms)
        }
        val main = rooms.flatMap { r ->
            val lights = r.things.filter { it.domain == "light" }
            val inGroups = lights.flatMap(::members).toSet()
            lights.filter { members(it).isNotEmpty() || it.id !in inGroups }
        }
        val quick = things.filter { it.domain == "input_boolean" && it.attrs["restored"] == null }.sortedBy { it.name.lowercase() } +
            elsewhere.filter { it.domain == "switch" }
        return Model(rooms, elsewhere,
            things.filter { it.domain == "scene" }.sortedBy { it.name.lowercase() },
            things.filter { it.domain == "script" }.sortedBy { it.name.lowercase() },
            vacuums, byId, main, quick)
    }

    private const val AREAS = "{% set ns = namespace(out=[]) %}{% for a in areas() %}{% set ns.out = ns.out + [[a, area_name(a), area_entities(a)]] %}{% endfor %}{{ ns.out | tojson }}"

    private fun target(id: String) = buildJsonObject { put("entity_id", JsonPrimitive(id)) }

    /** OK on a thing: switched (a scene or script: run; a cover: opened or closed). */
    suspend fun press(cfg: HaConfig, t: Thing): Boolean = when (t.domain) {
        "scene", "script" -> HaClient.call(cfg, t.domain, "turn_on", target(t.id))
        "cover" -> HaClient.call(cfg, "cover", "toggle", target(t.id))
        "media_player" -> HaClient.call(cfg, "media_player", "media_play_pause", target(t.id))
        else -> HaClient.call(cfg, t.domain, "toggle", target(t.id))
    }

    /** A room's lights all on, or all off when any is on. */
    suspend fun roomLights(cfg: HaConfig, r: Room): Boolean {
        val lights = r.things.filter { it.domain == "light" }.ifEmpty { r.things.filter { it.domain == "switch" } }
        if (lights.isEmpty()) return false
        val service = if (lights.any { it.on }) "turn_off" else "turn_on"
        val data = buildJsonObject { put("entity_id", JsonArray(lights.map { JsonPrimitive(it.id) })) }
        return HaClient.call(cfg, lights.first().domain, service, data)
    }

    suspend fun brightness(cfg: HaConfig, id: String, pct: Int): Boolean =
        HaClient.call(cfg, "light", "turn_on", buildJsonObject { put("entity_id", JsonPrimitive(id)); put("brightness_pct", JsonPrimitive(pct)) })

    /** The vacuum: start, in [mode] first when its integration has a mode list ("Vacuum", "Vacuum and mop"). */
    suspend fun vacuumStart(cfg: HaConfig, v: Vacuum, mode: String?): Boolean {
        if (mode != null && v.mode != null) {
            HaClient.call(cfg, "select", "select_option", buildJsonObject { put("entity_id", JsonPrimitive(v.mode.id)); put("option", JsonPrimitive(mode)) })
            kotlinx.coroutines.delay(2_000)
        }
        return HaClient.call(cfg, "vacuum", "start", target(v.thing.id))
    }

    suspend fun vacuum(cfg: HaConfig, v: Vacuum, service: String): Boolean = HaClient.call(cfg, "vacuum", service, target(v.thing.id))

    /** One room cleaned: by the vacuum's own room picker (eufy and others list "Kitchen (ID: 2)"), else Home Assistant's
     *  room command. */
    suspend fun vacuumRoom(cfg: HaConfig, v: Vacuum, roomId: String, roomName: String): Boolean {
        val pick = v.roomPick
        if (pick != null) {
            val options = (pick.attrs["options"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val option = options.firstOrNull { it.contains("ID: $roomId)") } ?: options.firstOrNull { it.startsWith(roomName) }
            if (option != null) return HaClient.call(cfg, "select", "select_option", buildJsonObject { put("entity_id", JsonPrimitive(pick.id)); put("option", JsonPrimitive(option)) })
        }
        return HaClient.call(cfg, "vacuum", "send_command", buildJsonObject {
            put("entity_id", JsonPrimitive(v.thing.id)); put("command", JsonPrimitive("app_segment_clean"))
            put("params", JsonArray(listOf(JsonPrimitive(roomId.toIntOrNull() ?: 0))))
        })
    }

    /** The vacuum's modes, as its integration lists them (empty: none). */
    fun modes(v: Vacuum): List<String> = (v.mode?.attrs?.get("options") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
}
