package io.github.petebutty.viewarr.data.repository

import kotlinx.coroutines.launch
import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.withTransaction
import io.github.petebutty.viewarr.data.local.ChannelEntity
import io.github.petebutty.viewarr.data.local.GroupEntity
import io.github.petebutty.viewarr.data.local.GuideDatabases
import io.github.petebutty.viewarr.data.local.GuideProgram
import io.github.petebutty.viewarr.data.local.Packed
import io.github.petebutty.viewarr.data.local.ProgramEntity
import io.github.petebutty.viewarr.data.m3u.M3uClient
import io.github.petebutty.viewarr.data.profiles.Access
import io.github.petebutty.viewarr.data.remote.ApiFactory
import io.github.petebutty.viewarr.data.remote.DispatcharrApi
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.data.settings.appearanceStore
import io.github.petebutty.viewarr.data.xtream.XtreamClient
import io.github.petebutty.viewarr.ui.theme.AppColors
import io.github.petebutty.viewarr.ui.theme.UiOpts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(val message: String) : SyncState
    data class Failed(val message: String) : SyncState
}

@Singleton
class GuideRepository @Inject constructor(
    private val dbs: GuideDatabases,
    private val apiFactory: ApiFactory,
    private val xtream: XtreamClient,
    private val m3u: M3uClient,
    @ApplicationContext private val context: Context,
    /** The Viewarr plugin's list of guide pictures for the main channel groups (asked first, see [prefetchImages]). */
    private val pluginPictures: PluginGuidePictures,
) {
    private val prefs = context.getSharedPreferences("guide", Context.MODE_PRIVATE)
    /** How far ahead to fetch (Settings → Live TV → TV guide days ahead), read from the saved setting itself
     *  so a sync at start-up doesn't use the default before the appearance settings have loaded. */
    private suspend fun forwardMs(): Long = UiOpts.guideForwardMs(
        runCatching { context.appearanceStore.data.first()[intPreferencesKey("opt_" + UiOpts.GUIDE_DAYS)] }.getOrNull() ?: 0)
    private val mutex = Mutex()
    /** The active source's guide database (each saved source keeps its own; see GuideDatabases). */
    private val _db = MutableStateFlow(dbs.get(prefs.getString(KEY_SOURCE, null) ?: "none"))
    private val db get() = _db.value
    private val dao get() = db.guideDao()
    /** Which source the guide is showing (its sourceId). */
    private val activeSource get() = prefs.getString(KEY_SOURCE, null) ?: "none"
    /** This source's own record (last sync, how far back): each cached source has its own. */
    private fun k(key: String) = "$key|$activeSource"

    private val _sync = MutableStateFlow<SyncState>(SyncState.Idle)
    val sync = _sync.asStateFlow()

    // ------------------------------------------------------------------ Guide time offset
    // A provider's guide hours out (another time zone, summer time got wrong): every programme moved when it's saved,
    // so the times kept on the box are the real ones everywhere (guide, info bar, reminders, recordings sent to
    // Dispatcharr, catch-up). Per source (Settings → Live TV → Guide time offset), per channel's guide (hold OK in
    // the guide), plus an M3U channel's own tvg-shift, added together. Asking Dispatcharr about a programme by time
    // takes it back off. Minutes; a change takes effect at the next guide sync (started by the setting).

    /** Bumped when an offset changes (screens show the new marks; the setting starts a guide sync). */
    val shiftVersion = MutableStateFlow(0)
    fun sourceShiftMin(): Int = prefs.getInt(k(KEY_SHIFT), 0)
    // Changing an offset slides the programmes already saved on the box by the difference (the guide redraws from
    // them at once), rather than fetching the whole guide again. (2026-11-17: every change was a full guide
    // download.) The offset is saved, so programmes fetched later get it as they're saved, as before.
    private val shiftLock = kotlinx.coroutines.sync.Mutex()
    suspend fun setSourceShiftMin(min: Int) = shiftLock.withLock {
        val now = min.coerceIn(-12 * 60, 12 * 60)
        val by = now - sourceShiftMin()
        if (by == 0) return@withLock
        prefs.edit().putInt(k(KEY_SHIFT), now).apply(); shiftCache = null; shiftVersion.value++
        withContext(Dispatchers.IO) { runCatching { dao.shiftAllPrograms(by * 60_000L) } }
    }
    /**
     * A channel's offset (its guide key: channels sharing a guide move together): the one set by hand on this box,
     * else the house's from the Viewarr plugin ([setHouseShifts]; a "Guide times are out" report from any TV), else none.
     */
    fun channelShiftMin(guideKey: String): Int = shiftMap(k(KEY_TVG_SHIFT))[guideKey] ?: shiftMap(k(KEY_HOUSE_SHIFT))[guideKey] ?: 0
    suspend fun setChannelShiftMin(guideKey: String, min: Int) = shiftLock.withLock {
        val now = min.coerceIn(-12 * 60, 12 * 60)
        val m = shiftMap(k(KEY_TVG_SHIFT)).toMutableMap()
        // Reset ("None") takes this box's own offset away: the house's, if there is one, applies again.
        val after = if (now == 0) shiftMap(k(KEY_HOUSE_SHIFT))[guideKey] ?: 0 else now
        val by = after - channelShiftMin(guideKey)
        if (now == 0) m.remove(guideKey) else m[guideKey] = now
        prefs.edit().putString(k(KEY_TVG_SHIFT), encodeShifts(m)).apply(); shiftCache = null; shiftVersion.value++
        if (by == 0) return@withLock
        withContext(Dispatchers.IO) { runCatching { dao.shiftPrograms(guideKey, by * 60_000L) } }
    }
    /**
     * The house's guide offsets from the Viewarr plugin (viewarr_house.offsets, by guide key, minutes; data/report/
     * HouseSync): used for a channel with no offset of its own on this box. Kept, so a restart doesn't slide the saved
     * listings again; a change slides them by the difference, as a hand-set one does. (2026-11-19.)
     */
    suspend fun setHouseShifts(byKey: Map<String, Int>) = shiftLock.withLock {
        val old = shiftMap(k(KEY_HOUSE_SHIFT))
        if (old == byKey) return@withLock
        val own = shiftMap(k(KEY_TVG_SHIFT))
        prefs.edit().putString(k(KEY_HOUSE_SHIFT), encodeShifts(byKey)).apply(); shiftCache = null; shiftVersion.value++
        for (key in old.keys + byKey.keys) {
            if (own[key] != null) continue
            val by = (byKey[key] ?: 0) - (old[key] ?: 0)
            if (by != 0) withContext(Dispatchers.IO) { runCatching { dao.shiftPrograms(key, by * 60_000L) } }
        }
        Log.i("Guide", "house guide offsets: ${byKey.size} channel guide(s)")
    }
    private fun shiftMap(key: String): Map<String, Int> = prefs.getString(key, null).orEmpty().split('\u001E').mapNotNull {
        val k = it.substringBefore('\u001F', ""); val v = it.substringAfter('\u001F', "").toIntOrNull()
        if (k.isEmpty() || v == null) null else k to v
    }.toMap()
    private fun encodeShifts(m: Map<String, Int>) = m.entries.joinToString("\u001E") { "${it.key}\u001F${it.value}" }
    /** The last source's offsets read (the guide asks for every row it draws): cleared when any offset changes. */
    @Volatile private var shiftCache: Pair<String, (String) -> Long>? = null
    private fun shifter(sid: String): (String) -> Long {
        shiftCache?.takeIf { it.first == sid }?.let { return it.second }
        return readShifter(sid).also { shiftCache = sid to it }
    }
    /** Offset in ms for each guide key, for one source (its own keys, not the active source's). */
    private fun readShifter(sid: String): (String) -> Long {
        val base = prefs.getInt("$KEY_SHIFT|$sid", 0)
        val own = shiftMap("$KEY_TVG_SHIFT|$sid"); val m3u = shiftMap("$KEY_M3U_SHIFT|$sid"); val house = shiftMap("$KEY_HOUSE_SHIFT|$sid")
        if (base == 0 && own.isEmpty() && m3u.isEmpty() && house.isEmpty()) return { 0L }
        return { key -> (base + (own[key] ?: house[key] ?: 0) + (m3u[key] ?: 0)) * 60_000L }
    }
    private fun List<ProgramEntity>.shifted(sh: (String) -> Long): List<ProgramEntity> = map { p ->
        val o = sh(p.tvgId); if (o == 0L) p else p.copy(startTime = p.startTime + o, endTime = p.endTime + o)
    }

    /** Bumped after each full sync, which wipes any past programmes fetched on demand. */
    private val _generation = MutableStateFlow(0L)
    val generation = _generation.asStateFlow()
    private val pastLimiter = Semaphore(4)

    /** Start of the window covered by the last full sync; anything earlier is fetched on demand. */
    fun syncedFrom(): Long = prefs.getLong(k(KEY_SYNCED_FROM), System.currentTimeMillis() - LOOKBACK_MS)

    /** Fetches one past chunk for one guide key; only programmes starting inside the chunk and ending before
     *  the synced window are kept, so nothing overlaps what the full sync already stored. */
    suspend fun loadPastChunk(session: Session, tvgId: String, chunkStart: Long, chunkEnd: Long) = pastLimiter.withPermit {
        // This source's own guide and stamps for the whole run: switching source meanwhile changes what's on screen,
        // not where this writes (it used to follow the active source, mixing two sources' guides).
        val dao = dbs.get(sourceId(session)).guideDao(); fun k(key: String) = "$key|${sourceId(session)}"
        // IPTV providers: their guide file already includes the past days, loaded in the full sync.
        if (session.isDirect) return@withPermit Result.success(Unit)
        runCatching {
            val api = apiFactory.create(session.serverUrl, session.apiKey)
            imageBase = session.serverUrl
            val syncedFrom = prefs.getLong(k(KEY_SYNCED_FROM), System.currentTimeMillis() - LOOKBACK_MS)
            val rows = ArrayList<ProgramEntity>()
            // (Dispatcharr's own times are the unshifted ones: asked for that window, saved moved.)
            val off = shifter(sourceId(session))(tvgId)
            var page = api.searchPrograms(
                tvgId = tvgId,
                startAfter = Instant.ofEpochMilli(chunkStart - off).toString(),
                startBefore = Instant.ofEpochMilli(chunkEnd - off).toString(),
            )
            var pages = 0
            while (true) {
                page.results.forEach { p ->
                    val start = (parseTime(p.start) ?: return@forEach) + off
                    val end = (parseTime(p.end) ?: return@forEach) + off
                    // (The full sync kept what ended after syncedFrom in Dispatcharr's own times, so after the offset
                    // the past fetch takes everything ending before syncedFrom + offset: no gap, no overlap.)
                    if (start < chunkStart || start >= chunkEnd || end > syncedFrom + off || end <= start) return@forEach
                    rows += ProgramEntity(
                        tvgId = tvgId,
                        title = p.title.orEmpty(),
                        subTitle = p.subTitle?.takeIf { it.isNotBlank() },
                        description = Packed.of(p.description),
                        startTime = start,
                        endTime = end,
                        season = p.props?.intOrNull("season"),
                        episode = p.props?.intOrNull("episode"),
                        isNew = false,
                        isLive = false,
                        isPremiere = false,
                        image = programImage(p.props),
                    )
                }
                val next = page.next ?: break
                if (++pages >= 4) break
                page = api.searchPage(next)
            }
            // Replace rather than append: chunks persist across restarts but the "already fetched" set doesn't.
            dao.replacePastChunk(tvgId, chunkStart, chunkEnd, syncedFrom + off, rows)
        }
    }

    /**
     * A channel given another guide (Report a problem → Wrong programme guide, the right one picked): that guide's
     * programmes are fetched for this one channel and the channel pointed at them, so it shows within seconds, not at
     * the next full update. Dispatcharr reads a guide's programmes in only once a channel uses it, so the first asks
     * can come back empty: asked a few times over about a minute, then left to the next update. The channel keeps
     * its old guide until the new one has programmes. True: the new guide is showing.
     */
    suspend fun useGuide(session: Session, channelId: Int, tvgId: String): Boolean {
        if (session.isDirect || tvgId.isBlank()) return false
        val sid = sourceId(session); val db = dbs.get(sid); val dao = db.guideDao()
        for (wait in longArrayOf(1_500, 4_000, 10_000, 20_000, 40_000)) {
            delay(wait)
            val now = System.currentTimeMillis()
            // (Another channel already uses this guide: its programmes are here.)
            if (dao.programCountFor(tvgId, now) == 0) {
                val from = prefs.getLong("$KEY_SYNCED_FROM|$sid", now - LOOKBACK_MS)
                val off = shifter(sid)(tvgId)
                val rows = runCatching { guideFor(session, tvgId, from - off, now + forwardMs() - off, off) }
                    .onFailure { Log.w("Guide", "the new guide for channel $channelId: ${it.message}") }.getOrNull().orEmpty()
                if (rows.none { it.endTime > now }) continue
                db.withTransaction { dao.deleteProgramsFor(tvgId, from + off); dao.insertPrograms(rows) }
            }
            dao.setGuideKey(channelId, tvgId)
            Log.i("Guide", "channel $channelId now uses guide $tvgId")
            _generation.value++
            return true
        }
        Log.i("Guide", "channel $channelId: guide $tvgId has no programmes yet, left to the next update")
        return false
    }

    /** One guide's programmes starting in a window (Dispatcharr's own times; saved moved by [off]). */
    private suspend fun guideFor(session: Session, tvgId: String, from: Long, to: Long, off: Long): List<ProgramEntity> {
        val api = apiFactory.create(session.serverUrl, session.apiKey)
        val rows = ArrayList<ProgramEntity>()
        var page = api.searchPrograms(tvgId = tvgId, startAfter = Instant.ofEpochMilli(from).toString(), startBefore = Instant.ofEpochMilli(to).toString())
        var pages = 0
        while (true) {
            page.results.forEach { p ->
                val start = (parseTime(p.start) ?: return@forEach) + off
                val end = (parseTime(p.end) ?: return@forEach) + off
                if (end <= start) return@forEach
                rows += ProgramEntity(
                    tvgId = tvgId, title = p.title.orEmpty(), subTitle = p.subTitle?.takeIf { it.isNotBlank() }, description = Packed.of(p.description),
                    startTime = start, endTime = end, season = p.props?.intOrNull("season"), episode = p.props?.intOrNull("episode"),
                    isNew = false, isLive = false, isPremiere = false, image = programImage(p.props),
                )
            }
            val next = page.next ?: break
            if (++pages >= 6) break
            page = api.searchPage(next)
        }
        return rows
    }

    private fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    // Follow the active source's database: switching sources switches what these show, at once.
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeGroups() = _db.flatMapLatest { it.guideDao().observeGroups() }
    @OptIn(ExperimentalCoroutinesApi::class)
    // (Settings → Live TV → TV guide → Channel order: by number, or by name A to Z (2026-12-02). The list and the
    // guide's rows use the same order, so a row's programmes stay with its channel.)
    private val dbAndOrder = kotlinx.coroutines.flow.combine(_db, GuideOrder.byName, ::Pair)
    fun observeChannels(groupId: Int?) = dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeChannels(groupId, n) }
    /** [everyChannel]: hidden event channels too (Live now: the plugin or the guide says something's on them). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeChannelsIn(uuids: List<String>, ordered: Boolean = false, everyChannel: Boolean = false) =
        dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeChannelsIn(uuids, orderOf(uuids, ordered), everyChannel, n) }
    /** [uuids] as an order for the list queries ("|a|b|…|"); empty: channel order. */
    private fun orderOf(uuids: List<String>, ordered: Boolean) = if (ordered) uuids.joinToString("|", "|", "|") else ""
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeProgramBlockIn(uuids: List<String>, offset: Int, count: Int, start: Long, end: Long, ordered: Boolean = false, everyChannel: Boolean = false) =
        dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeProgramBlockIn(uuids, orderOf(uuids, ordered), everyChannel, offset, count, start, end, n) }
    /** Every channel, hidden event channels too (see [hiddenEventIds]): for finding one by id, never for a list. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeAllChannels() = _db.flatMapLatest { it.guideDao().observeAllChannels() }

    // ------------------------------------------------------------------ Event channels: only with a listing
    // Settings → Live TV → Event channels: only with a listing (on out of the box). The Viewarr plugin's quiet channels
    // (its event groups: TNT events, live football slots, PPV…; HouseSync passes them in) are listed only while the
    // guide has something for them on now or starting within 24 hours; a "Club TV" group's channels are quiet too but
    // always stay. The hidden ones go in the guide database's hidden_channels table, which the list, group and
    // guide-row queries leave out, so the Live TV hub, the guide, the channel list, favourites and channel numbers all
    // agree, and a group whose event channels are all hidden goes with them. Worked out again as the guide changes
    // (the DAO flow), when the plugin's data changes, and every five minutes (a programme starting brings a channel in,
    // one ending takes it out). Looking a channel up by id ([observeAllChannels]: links, reminders, recordings, the
    // Sports page) still finds it, so a hidden channel still plays. (2026-11-19.)
    // Without the plugin (ServerSports.pluginAlive false once it has been asked, or an IPTV login / playlist) the TV
    // works out the event channels itself (EventChannelRule: channels in event-style groups) and hides those with
    // nothing on now or in the next 24 hours the same way; with the plugin running its list is used, as before.
    // ("All features should be available to people also not using the Viewarr plugin": 2026-11-21.)

    /** The plugin's quiet channel ids (null: not told yet; the last hidden set saved in the database stays till then). */
    private val _quiet = MutableStateFlow<Set<Int>?>(null)
    /** The event channels hidden right now (empty with the setting off). */
    private val _hiddenEvents = MutableStateFlow<Set<Int>>(emptySet())
    val hiddenEventIds = _hiddenEvents.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** From HouseSync: the plugin's quiet channels (empty: no plugin, or signed out of Dispatcharr). */
    fun setQuietChannels(ids: Set<Int>) { _quiet.value = ids }

    init { scope.launch { hideEventChannels() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun hideEventChannels() {
        val on = snapshotFlow { AppColors.palette.opt(UiOpts.EVENT_ONLY_LISTED) == 0 }
        // (Looked at again every few minutes and after each guide update, not on every programme written: see
        // GuideDao.listedOrClub.)
        val tick = combine(flow { while (true) { emit(Unit); delay(EVENT_TICK_MS) } }, _generation) { _, g -> g }
        // The TV's own rule's groups while the plugin isn't running (looked at every 30 s, a cheap check); null: the plugin's list.
        val ownRule = combine(
            flow { while (true) { emit(io.github.petebutty.viewarr.data.sync.ServerSports.tvDoesJobs); delay(30_000) } }.distinctUntilChanged(),
            EventChannelRule.managedGroups,
        ) { own, managed -> if (own) managed else null }
        combine(_db, _quiet, on, tick, ownRule) { db, quiet, isOn, _, own -> EventInputs(db, quiet, isOn, own) }
            .flatMapLatest { (db, quiet, isOn, own) ->
                when {
                    own != null && !isOn -> flowOf(db to emptySet<Int>())
                    own != null -> {
                        val now = System.currentTimeMillis()
                        db.guideDao().observeAllChannels().map { chans ->
                            val keep = db.guideDao().listedOrClub(now, now + EVENT_AHEAD_MS)
                            db to (EventChannelRule.eventChannelIds(chans, own) - keep.toSet())
                        }
                    }
                    quiet == null -> flowOf<Pair<io.github.petebutty.viewarr.data.local.AppDatabase, Set<Int>>?>(null)
                    !isOn || quiet.isEmpty() -> flowOf(db to emptySet<Int>())
                    else -> {
                        val now = System.currentTimeMillis()
                        flow { emit(db to (quiet - db.guideDao().listedOrClub(now, now + EVENT_AHEAD_MS).toSet())) }
                    }
                }
            }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (db, hidden) ->
                runCatching { db.guideDao().replaceHidden(hidden) }.onFailure { Log.w("Guide", "hidden event channels: ${it.message}") }
                _hiddenEvents.value = hidden
                Log.i("Guide", "event channels without a listing hidden: ${hidden.size}")
            }
    }
    /** What [hideEventChannels] works from: [own] is the TV's own rule's managed groups, null while the plugin's list is used. */
    private data class EventInputs(
        val db: io.github.petebutty.viewarr.data.local.AppDatabase, val quiet: Set<Int>?, val isOn: Boolean, val own: Set<String>?,
    )

    /** Groups hidden from the channel groups list (hold OK → Hide), by name, per source. Their channels stay (All
     *  channels, numbers, links): only the list entry goes. Unlike "Choose groups", which leaves a group out entirely. */
    private val _menuHiddenGroups = MutableStateFlow(loadMenuHidden())
    val menuHiddenGroups = _menuHiddenGroups.asStateFlow()
    // (Favourites hidden used to be saved as "\u0000favourites": read as the new marker, see SideMenu FAV_HIDDEN.)
    private fun loadMenuHidden(): Set<String> = prefs.getStringSet(k("menu_hidden_groups"), emptySet()).orEmpty()
        .map { if (it == "\u0000favourites") "★ favourites (hidden)" else it }.toSet()
    fun setGroupMenuHidden(name: String, hidden: Boolean) {
        val now = _menuHiddenGroups.value.let { if (hidden) it + name else it - name }
        prefs.edit().putStringSet(k("menu_hidden_groups"), now).apply()
        _menuHiddenGroups.value = now
    }

    /** The channel groups' order as you've set it (hold OK on a group → move), by name; per Live TV source. */
    private val _groupOrder = MutableStateFlow(loadGroupOrder())
    val groupOrder = _groupOrder.asStateFlow()
    private fun loadGroupOrder(): List<String> = prefs.getString(k("group_order"), null)?.split('\u001F')?.filter { it.isNotEmpty() }.orEmpty()
    fun setGroupOrder(names: List<String>) {
        prefs.edit().putString(k("group_order"), names.joinToString("\u001F")).apply()
        _groupOrder.value = names
    }

    /** Favourite channels (their uuids), kept per Live TV source on this box; shared by every profile. */
    private val _favourites = MutableStateFlow(loadFavourites())
    val favourites = _favourites.asStateFlow()
    private fun loadFavourites(): Set<String> = prefs.getStringSet(k("favourites"), emptySet()).orEmpty().toSet()
    /** Adds or removes [uuid]; true if it's now a favourite. */
    fun toggleFavourite(uuid: String): Boolean {
        val now = _favourites.value.let { if (uuid in it) it - uuid else it + uuid }
        prefs.edit().putStringSet(k("favourites"), now).apply()
        _favourites.value = now
        return uuid in now
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeProgramBlock(groupId: Int?, offset: Int, count: Int, start: Long, end: Long) =
        dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeProgramBlock(groupId, offset, count, start, end, n) }

    /** The guide grid's reads: as [observeProgramBlock] / [observeProgramBlockIn], without synopses or pictures (see [programDetails]). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeGridBlock(groupId: Int?, offset: Int, count: Int, start: Long, end: Long) =
        dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeGridBlock(groupId, offset, count, start, end, n) }
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeGridBlockIn(uuids: List<String>, offset: Int, count: Int, start: Long, end: Long, ordered: Boolean = false, everyChannel: Boolean = false) =
        dbAndOrder.flatMapLatest { (db, n) -> db.guideDao().observeGridBlockIn(uuids, orderOf(uuids, ordered), everyChannel, offset, count, start, end, n) }

    /** The highlighted programme's synopsis and picture address (the grid's reads leave them out). */
    suspend fun programDetails(rowId: Long) = dao.programDetails(rowId)

    /**
     * The guide's day in memory (2026-12-08): every channel's programmes from a few hours back to a day ahead, as the
     * grid draws them, so moving round the guide reads no database at all within it (measured on a slower box: the
     * guide's database reads kept a core busy while it was browsed, and for seconds after). Read once the app has
     * opened, again every half hour (the day moves along), and 2 s after programmes or channels are written (a guide
     * update, earlier programmes fetched). Null: not read yet, or too big a guide to keep (the database is read as before).
     */
    @OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
    fun observeGridDay(): kotlinx.coroutines.flow.Flow<GridDay?> = _db.flatMapLatest { db ->
        val written = kotlinx.coroutines.flow.callbackFlow {
            val watcher = object : androidx.room.InvalidationTracker.Observer(arrayOf("programs", "channels")) {
                override fun onInvalidated(tables: Set<String>) { trySend(Unit) }
            }
            db.invalidationTracker.addObserver(watcher)
            awaitClose { db.invalidationTracker.removeObserver(watcher) }
        }.flowOn(Dispatchers.IO)
        val clock = flow { while (true) { emit(Unit); delay(30 * 60_000L) } }
        kotlinx.coroutines.flow.merge(clock, written.debounce(2_000L))
            .mapLatest {
                io.github.petebutty.viewarr.ui.common.AppStart.after(6_000) // (not while the app is still opening)
                val now = System.currentTimeMillis()
                val from = Math.floorDiv(now, GridDay.STEP_MS) * GridDay.STEP_MS - 2 * GridDay.STEP_MS
                val to = from + 30 * 3_600_000L
                runCatching { db.guideDao().gridDay(from, to, GridDay.MAX_ROWS + 1) }
                    .onFailure { Log.w("Guide", "guide day: ${it.message}") }
                    .getOrNull()
                    ?.takeIf { it.size <= GridDay.MAX_ROWS }
                    ?.let { rows -> GridDay(from, to, rows.groupBy { it.channelId }) }
            }
            // (Another source: none until its own day is read, never the last one's under its channel numbers.)
            .onStart { emit(null) }
            .flowOn(Dispatchers.IO)
    }

    // ---- Groups you've hidden (per source): their channels and guide aren't stored at all.

    /** Hidden groups of the active source, by name (group ids can change between syncs; names don't). */
    fun hiddenGroups(): Set<String> = prefs.getStringSet(k("hidden_groups"), emptySet()).orEmpty()
    fun setHiddenGroups(names: Set<String>) = prefs.edit().putStringSet(k("hidden_groups"), names).apply()

    /** Every group the active source has (shown or hidden), with its channel count, from the last sync. */
    fun allGroups(): List<Pair<String, Int>> = runCatching {
        val a = JSONArray(prefs.getString(k("all_groups"), "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { it.getString("n") to it.getInt("c") } }
    }.getOrDefault(emptyList())

    /** Records every group (for Choose groups), then leaves out the hidden ones and their channels. */
    private fun onlyShown(groups: List<GroupEntity>, channels: List<ChannelEntity>): Pair<List<GroupEntity>, List<ChannelEntity>> {
        val counts = channels.groupingBy { it.groupId }.eachCount()
        prefs.edit().putString(k("all_groups"), JSONArray().apply {
            groups.forEach { g -> put(JSONObject().put("n", g.name).put("c", counts[g.id] ?: 0)) }
        }.toString()).apply()
        val hidden = hiddenGroups()
        if (hidden.isEmpty()) return groups to channels
        val hiddenIds = groups.filter { it.name in hidden }.mapTo(HashSet()) { it.id }
        return groups.filter { it.id !in hiddenIds } to channels.filter { it.groupId !in hiddenIds }
    }

    /** The last channel watched on the active source. */
    // (A small file of its own: in "guide", with the group lists, every channel change rewrote ~40 KB. 2026-11-29.)
    fun rememberChannel(id: Int) = lastPrefs.edit().putInt(k("last_channel"), id).apply()
    private val lastPrefs by lazy { context.getSharedPreferences("guide_last_channel", Context.MODE_PRIVATE) }

    /**
     * Makes [session]'s guide the one shown: its own database (kept for the three most recent sources), so a source
     * switched back to shows straight away and is only refreshed when its guide is old.
     */
    @Synchronized
    private fun activate(session: Session) {
        val id = sourceId(session)
        if (prefs.getString(KEY_SOURCE, null) == id) return
        Log.i("Guide", "switching to source ${id.hashCode()}")
        prefs.edit().putString(KEY_SOURCE, id).apply()
        _db.value = dbs.get(id)
        // (Kept by programme row, and each source has its own rows: another source showed the last one's pictures and guides.)
        noImage.clear(); foundImages.clear(); guideRows = null
        _favourites.value = loadFavourites()
        _groupOrder.value = loadGroupOrder()
        _menuHiddenGroups.value = loadMenuHidden()
        _generation.value++
    }

    suspend fun searchPrograms(q: String, from: Long, limit: Int) = dao.searchPrograms(q, from, limit)

    /**
     * Catch-up search: programmes that have ended since [from] whose title matches [q], newest first, as
     * (guide key, programme without a channel yet). Dispatcharr searches its own guide (it keeps the last few days);
     * an IPTV login or playlist searches this TV's guide.
     */
    suspend fun searchPast(session: Session, q: String, from: Long, now: Long): List<Pair<String?, GuideProgram>> {
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val dao = dbs.get(sourceId(session)).guideDao()
        if (session.isDirect) return dao.searchPast(q, from, now, 60).map { null to it }
        return runCatching {
            val api = apiFactory.create(session.serverUrl, session.apiKey)
            imageBase = session.serverUrl
            val sh = shifter(sourceId(session))
            api.searchPast(title = q, startAfter = Instant.ofEpochMilli(from).toString(), endBefore = Instant.ofEpochMilli(now).toString())
                .results.mapNotNull { p ->
                    val off = p.tvgId?.let(sh) ?: 0L
                    val start = (parseTime(p.start) ?: return@mapNotNull null) + off
                    val end = (parseTime(p.end) ?: return@mapNotNull null) + off
                    p.tvgId to GuideProgram(
                        channelId = 0,
                        // Not a row of this TV's guide: a stand-in key, unique per showing.
                        rowId = -start,
                        title = p.title.orEmpty(),
                        subTitle = p.subTitle?.takeIf { it.isNotBlank() },
                        packedDescription = Packed.of(p.description),
                        startTime = start,
                        endTime = end,
                        season = p.props?.intOrNull("season"),
                        episode = p.props?.intOrNull("episode"),
                        isNew = false, isLive = false, isPremiere = false,
                        image = programImage(p.props),
                    )
                }
                .sortedByDescending { it.second.startTime }
        }.getOrDefault(emptyList())
    }
    suspend fun programsFor(channelId: Int, guideKey: String, from: Long, to: Long) = dao.programsFor(channelId, guideKey, from, to)
    suspend fun programsForChannels(channelIds: List<Int>, from: Long, to: Long) =
        // (SQLite takes up to 999 values in one IN list.)
        channelIds.chunked(900).flatMap { dao.programsForChannels(it, from, to) }
    suspend fun searchProgramsEnding(q: String, endFrom: Long, endTo: Long) = dao.searchProgramsEnding(q, endFrom, endTo)

    /** [maxAgeMs]: how old the guide may be (Settings → Live TV → TV guide refresh); null: only if it's empty. */
    suspend fun syncIfStale(session: Session, maxAgeMs: Long? = STALE_MS) {
        activate(session)
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val dao = dbs.get(sourceId(session)).guideDao(); fun k(key: String) = "$key|${sourceId(session)}"
        val age = System.currentTimeMillis() - prefs.getLong(k(KEY_LAST_SYNC), 0)
        val count = dao.programCount()
        // (No count of synopses here any more: it read every programme just for this line. 2026-11-29.)
        Log.i("Guide", "source ${activeSource.hashCode()}: guide ${age / 60_000} min old, $count programmes (${when { session.isXc -> "IPTV login"; session.isM3u -> "playlist"; else -> "Dispatcharr" }})")
        if (!((maxAgeMs != null && age > maxAgeMs) || count == 0)) return
        // An update that failed isn't tried again straight away (2026-12-03: with the last guide kept, a provider whose
        // guide wouldn't download was asked for its channels and whole guide every 15 minutes, ~96 times a day).
        // It waits 30 minutes, then 1, 2 and 4 hours, then every 6; a fresh guide resets it. Refresh in Settings
        // asks at once whatever this says.
        val fails = prefs.getInt(k(KEY_FAILS), 0)
        val now = System.currentTimeMillis()
        if (fails > 0) {
            tellFailedOnce(::k)
            val wait = minOf(30 * 60_000L shl (fails - 1).coerceAtMost(4), 6 * 3_600_000L)
            val since = now - prefs.getLong(k(KEY_FAILED_AT), 0)
            if (since in 0 until wait) { Log.i("Guide", "last update failed ${since / 60_000} min ago ($fails in a row): waiting ${wait / 60_000} min before trying again"); return }
        }
        sync(session)
        if (_sync.value is SyncState.Failed) {
            prefs.edit().putInt(k(KEY_FAILS), fails + 1).putLong(k(KEY_FAILED_AT), System.currentTimeMillis()).apply()
            tellFailedOnce(::k)
        } else if (fails > 0 && prefs.getLong(k(KEY_LAST_SYNC), 0) >= now) {
            prefs.edit().remove(k(KEY_FAILS)).remove(k(KEY_FAILED_AT)).remove(k(KEY_FAIL_TOLD)).apply()
        }
    }

    /** A note on screen, once for each run of failed updates (when the app's on screen; else the next time it is). */
    private fun tellFailedOnce(k: (String) -> String) {
        if (prefs.getBoolean(k(KEY_FAIL_TOLD), false) || !io.github.petebutty.viewarr.AppVisible.onScreen) return
        prefs.edit().putBoolean(k(KEY_FAIL_TOLD), true).apply()
        val had = (_sync.value as? SyncState.Failed)?.message
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, (had ?: "Couldn't update the TV guide.") + " It'll try again later; Settings → Refresh channels & guide tries now.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun sourceId(s: Session) = "${s.serverUrl}|${s.username}|${s.isXc}|${s.isM3u}|${s.m3uEpg}"

    /** The full update running now, and the source it's for: switching source stops it (see sync). */
    @Volatile private var running: Pair<String, Job>? = null

    /**
     * A full guide update for [session]'s source. Another source's update still running is stopped first: it's no
     * longer what's on screen, and this one would otherwise wait for it to finish. Only that update stops; whatever
     * started it carries on.
     */
    suspend fun sync(session: Session) {
        // Someone without Live TV: no guide to fetch (it's big, and slow from far away).
        if (!session.isDirect && !Access.liveTv) return
        val id = sourceId(session)
        running?.let { (src, job) -> if (src != id) job.cancel() }
        val job = Job(currentCoroutineContext()[Job])
        try {
            withContext(job) { syncLocked(session, job) }
        } catch (e: CancellationException) {
            // Stopped for another source: the caller carries on. (The caller's own cancellation still goes through.)
            if (!currentCoroutineContext().isActive) throw e
        } finally {
            if (running?.second === job) running = null
            job.complete()
        }
    }

    private suspend fun syncLocked(session: Session, job: Job) = mutex.withLock {
        running = sourceId(session) to job
        // Each source fills its own database (another source's stays as it is, for switching back).
        activate(session)
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val db = dbs.get(sourceId(session)); val dao = db.guideDao(); fun k(key: String) = "$key|${sourceId(session)}"
        if (session.isXc) return@withLock syncXc(session)
        if (session.isM3u) return@withLock syncM3u(session)
        try {
            _sync.value = SyncState.Running("Updating channels…")
            val api = apiFactory.create(session.serverUrl, session.apiKey)
            imageBase = session.serverUrl
            val (groupRows, channelRows) = dispatcharrChannels(api)
            // With groups hidden, only the shown channels' programmes are kept.
            val keep = if (hiddenGroups().isEmpty()) null else channelRows.flatMapTo(HashSet()) { listOf(it.guideKey, it.uuid) }

            _sync.value = SyncState.Running("Loading TV guide…")
            val now = System.currentTimeMillis()
            // A top-up when nothing has changed on the server (2026-11-19: the whole guide, ~220,000
            // programmes, was downloaded and stored again every few hours): the guide sources' refresh stamps and
            // the channel list are as at the last full update, and the saved guide still reaches past now. Then
            // only the new hours at the far end are fetched (and what's over is dropped); otherwise everything.
            val stamp = guideStamp(api)
            val shape = channelRows.fold(17L) { h, c -> h * 31 + c.id * 131L + c.guideKey.hashCode() } * 31 + (keep?.size ?: -1)
            val savedTo = prefs.getLong(k(KEY_SYNCED_TO), 0)
            val wantTo = now + forwardMs()
            val fullAge = now - prefs.getLong(k(KEY_FULL_SYNC), 0)
            if (stamp != null && stamp == prefs.getString(k(KEY_GUIDE_STAMP), null) && shape == prefs.getLong(k(KEY_GUIDE_SHAPE), 0) &&
                savedTo > now + 3_600_000L && fullAge < 24 * 3_600_000L && dao.programCount() > 0) {
                val t0 = System.currentTimeMillis()
                var added = 0
                if (wantTo > savedTo + 10 * 60_000L) api.grid(Instant.ofEpochMilli(savedTo).toString(), Instant.ofEpochMilli(wantTo).toString()).use { body ->
                    db.withTransaction {
                        dao.deleteProgramsAfter(savedTo)
                        val sh = shifter(sourceId(session))
                        parseGrid(body.byteStream()) { all ->
                            val batch = (if (keep == null) all else all.filter { it.tvgId in keep }).shifted(sh)
                            dao.insertPrograms(batch); added += batch.size
                        }
                    }
                    prefs.edit().putLong(k(KEY_SYNCED_TO), wantTo).apply()
                }
                Log.i("Guide", "top-up: $added programmes for ${(wantTo - savedTo) / 60_000} min more, in ${System.currentTimeMillis() - t0} ms (nothing changed on the server)")
                prefs.edit().putLong(k(KEY_LAST_SYNC), now).apply()
                _generation.value++
                _sync.value = SyncState.Idle
                return@withLock
            }
            val fullT0 = System.currentTimeMillis()
            val start = Instant.ofEpochMilli(now - LOOKBACK_MS).toString()
            val end = Instant.ofEpochMilli(wantTo).toString()
            api.grid(start, end).use { body ->
                db.withTransaction {
                    dao.clearPrograms()
                    dao.clearChannels()
                    dao.clearGroups()
                    dao.insertGroups(groupRows)
                    dao.insertChannels(channelRows)
                    var total = 0
                    val sh = shifter(sourceId(session))
                    parseGrid(body.byteStream()) { all ->
                        val batch = (if (keep == null) all else all.filter { it.tvgId in keep }).shifted(sh)
                        dao.insertPrograms(batch)
                        total += batch.size
                        _sync.value = SyncState.Running("Loading TV guide… %,d programmes".format(total))
                    }
                    dao.useUuidWhereGuideMissing()
                }
            }
            prefs.edit().putLong(k(KEY_LAST_SYNC), now).putLong(k(KEY_SYNCED_FROM), now - LOOKBACK_MS)
                .putLong(k(KEY_SYNCED_TO), wantTo).putLong(k(KEY_FULL_SYNC), now).putLong(k(KEY_GUIDE_SHAPE), shape)
                .putString(k(KEY_GUIDE_STAMP), stamp).apply()
            Log.i("Guide", "full update: ${dao.programCount()} programmes in ${System.currentTimeMillis() - fullT0} ms")
            _generation.value++
            _sync.value = SyncState.Idle
        } catch (e: CancellationException) {
            _sync.value = SyncState.Idle // (stopped part-way: the "Updating…" note mustn't stay up)
            throw e
        } catch (e: Exception) {
            _sync.value = SyncState.Failed("Couldn't update the TV guide: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Just the channel list again, not the guide (quick): a channel added on Dispatcharr since the last fetch shows up
     * at once, its programmes with the next guide fetch. (An IPTV login or playlist: the whole fetch, as there the
     * channels and guide come together.) At most once every 20 seconds, so outside links can't hammer the server.
     */
    suspend fun syncChannels(session: Session) {
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val db = dbs.get(sourceId(session)); val dao = db.guideDao()
        val now = System.currentTimeMillis()
        if (now - lastChannelSync < 20_000) return
        lastChannelSync = now
        if (session.isXc || session.isM3u) { sync(session); return }
        mutex.withLock {
            activate(session)
            try {
                _sync.value = SyncState.Running("Updating channels…")
                val api = apiFactory.create(session.serverUrl, session.apiKey)
                imageBase = session.serverUrl
                val (groupRows, channelRows) = dispatcharrChannels(api)
                db.withTransaction {
                    dao.clearChannels()
                    dao.clearGroups()
                    dao.insertGroups(groupRows)
                    dao.insertChannels(channelRows)
                    dao.useUuidWhereGuideMissing()
                }
                _generation.value++
                _sync.value = SyncState.Idle
            } catch (e: CancellationException) {
                // (Stopped part-way: the "Updating channels…" note mustn't stay up.)
                _sync.value = SyncState.Idle
                throw e
            } catch (e: Exception) {
                _sync.value = SyncState.Failed("Couldn't update the channels: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }
    private var lastChannelSync = 0L

    /**
     * Dispatcharr's groups and channels (each channel with its guide's key, else its uuid), hidden groups left out:
     * for the full sync and the channels-only one.
     */
    private suspend fun dispatcharrChannels(api: DispatcharrApi): Pair<List<GroupEntity>, List<ChannelEntity>> {
        val (channels, groups) = coroutineScope {
            val c = async { api.channels() }
            val g = async { api.groups() }
            c.await() to g.await()
        }
        // Dispatcharr's channel list gives an admin every channel, hidden or not: the channel profiles say which are
        // switched on (Event Channel Managarr hides idle event slots that way). Only those are kept (2026-11-19:
        // the guide was full of blank "TNT EVENTS 01:" slots Dispatcharr itself had hidden).
        val enabled = profileEnabledIds(api)
        val shown = if (enabled == null) channels else channels.filter { it.id in enabled }
        val referenced = shown.mapNotNull { it.epgDataId }.toSet()
        val epgTvgIds = withContext(Dispatchers.IO) { api.epgData().use { parseEpgData(it.byteStream(), referenced) } }
        val allChannelRows = shown.map {
            ChannelEntity(
                id = it.id, uuid = it.uuid, name = it.name, number = it.number, groupId = it.groupId, logoId = it.logoId,
                guideKey = it.epgDataId?.let(epgTvgIds::get) ?: it.uuid,
                catchupDays = if (it.isCatchup) it.catchupDays else 0,
            )
        }
        return onlyShown(groups.map { GroupEntity(it.id, it.name) }, allChannelRows)
    }

    /**
     * When Dispatcharr last refreshed its guide sources, as one text (each source's id and "updated_at"); null when it
     * can't be told (not an admin: then every update is a full one, as before).
     */
    private suspend fun guideStamp(api: DispatcharrApi): String? = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONArray(api.epgSources().use { it.string() })
            (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optBoolean("is_active", true) }
                .joinToString("|") { it.optInt("id").toString() + "@" + it.optString("updated_at") + "@" + it.optString("last_message").hashCode() }.ifEmpty { null }
        }.getOrNull()
    }

    /**
     * The channel ids switched on in this account's channel profiles (the profiles it's limited to; all of them for an
     * account limited to none, an admin say). Null when it can't be told (an older server, no profiles at all): then
     * nothing is filtered, as before.
     */
    private suspend fun profileEnabledIds(api: DispatcharrApi): Set<Int>? = withContext(Dispatchers.IO) {
        runCatching<Set<Int>?> {
            val profiles = JSONArray(api.channelProfiles().use { it.string() })
            if (profiles.length() == 0) return@runCatching null
            // (The profiles this account is limited to; none listed, an admin say: every profile counts.)
            val mine: Set<Int> = runCatching { api.me().channelProfiles.filter { it > 0 }.toSet() }.getOrDefault(emptySet())
            val ids = HashSet<Int>()
            for (i in 0 until profiles.length()) {
                val p = profiles.getJSONObject(i)
                if (mine.isNotEmpty() && p.optInt("id") !in mine) continue
                val ch = p.optJSONArray("channels") ?: continue
                for (j in 0 until ch.length()) ids += ch.optInt(j)
            }
            ids
        }.getOrNull()
    }

    /** IPTV provider (Xtream Codes): channels and groups from player_api.php, the guide from xmltv.php. */
    private suspend fun syncXc(session: Session) {
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val db = dbs.get(sourceId(session)); val dao = db.guideDao(); fun k(key: String) = "$key|${sourceId(session)}"
        try {
            _sync.value = SyncState.Running("Updating channels…")
            val (channels, groups) = coroutineScope {
                val c = async { xtream.liveStreams(session) }
                val g = async { xtream.liveCategories(session) }
                c.await() to g.await()
            }
            val groupIds = HashMap<String, Int>()
            fun groupId(id: String?) = id?.let { groupIds.getOrPut(it) { it.toIntOrNull() ?: (it.hashCode() and 0x3fffffff) } }
            val allGroupRows = groups.map { GroupEntity(groupId(it.id)!!, it.name) }.distinctBy { it.id }
            val allChannelRows = channels.distinctBy { it.streamId }.map {
                ChannelEntity(
                    id = it.streamId,
                    uuid = it.streamId.toString(),
                    name = it.name,
                    number = it.number,
                    groupId = groupId(it.categoryId),
                    logoId = null,
                    logoUrl = it.logo,
                    guideKey = it.epgId ?: it.streamId.toString(),
                    catchupDays = it.archiveDays,
                )
            }
            val (groupRows, channelRows) = onlyShown(allGroupRows, allChannelRows)
            _sync.value = SyncState.Running("Loading TV guide…")
            val now = System.currentTimeMillis()
            // Catch-up channels can go back days; keep up to two days of the past (the box has little room).
            val back = if (channelRows.any { it.catchupDays > 0 }) XC_LOOKBACK_MS else LOOKBACK_MS
            val wanted = channelRows.mapTo(HashSet()) { it.guideKey }
            var total = 0
            // All in one go: the old guide stays on screen until the new one is complete (it was cleared first and
            // filled bit by bit, empty meanwhile, and left empty if the download failed), and the guide screens are
            // told once, not after every batch. Providers without a guide still work: channels just show their names.
            val hadGuide = dao.programCountFrom(now) > 0
            db.withTransaction {
                dao.clearPrograms()
                dao.clearChannels()
                dao.clearGroups()
                dao.insertGroups(groupRows)
                dao.insertChannels(channelRows)
                runCatching {
                    val sh = shifter(sourceId(session))
                    xtream.guide(session, wanted, now - back, now + forwardMs()) { batch ->
                        dao.insertPrograms(batch.shifted(sh))
                        total += batch.size
                        _sync.value = SyncState.Running("Loading TV guide… %,d programmes".format(total))
                    }
                }.onFailure { if (it is CancellationException) throw it; if (hadGuide) throw GuideKept(it) }
                dao.useUuidWhereGuideMissing()
            }
            prefs.edit().putLong(k(KEY_LAST_SYNC), now).putLong(k(KEY_SYNCED_FROM), now - back).apply()
            _generation.value++
            _sync.value = SyncState.Idle
            io.github.petebutty.viewarr.data.accounts.AccountAlerts.working("iptv")
        } catch (e: CancellationException) {
            _sync.value = SyncState.Idle // (stopped part-way: the "Updating…" note mustn't stay up)
            throw e
        } catch (e: GuideKept) {
            _sync.value = SyncState.Failed("Couldn't load the TV guide (${e.cause?.message ?: "no answer"}); the last one is kept.")
        } catch (e: Exception) {
            _sync.value = SyncState.Failed("Couldn't update channels from your provider: ${e.message ?: e.javaClass.simpleName}")
            // (The provider turned the username and password down: the (i) button's sign-in problems.)
            if (e is io.github.petebutty.viewarr.data.xtream.XtreamException && e.message?.contains("didn't accept") == true)
                io.github.petebutty.viewarr.data.accounts.AccountAlerts.raise("iptv", "Your IPTV provider", "Your provider (${session.label}) didn't accept the username and password, so channels can't be updated. The account may have ended or its password changed.")
        }
    }

    /**
     * An M3U playlist: its live channels (numbered by tvg-chno, else in playlist order), groups from group-title,
     * and the guide from the XMLTV link given at sign-in or the playlist's own. The stream link is kept in the
     * channel's uuid (what plays). No catch-up: plain playlists don't describe it reliably.
     */
    private suspend fun syncM3u(session: Session) {
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val db = dbs.get(sourceId(session)); val dao = db.guideDao(); fun k(key: String) = "$key|${sourceId(session)}"
        try {
            _sync.value = SyncState.Running("Updating channels…")
            val playlist = m3u.load(session.serverUrl)
            val groupIds = LinkedHashMap<String, Int>()
            playlist.channels.forEach { c -> c.group?.let { g -> groupIds.getOrPut(g) { groupIds.size + 1 } } }
            val allGroupRows = groupIds.map { (name, id) -> GroupEntity(id, name) }
            val allChannelRows = playlist.channels.distinctBy { it.url }.mapIndexed { i, c ->
                ChannelEntity(
                    id = i + 1,
                    uuid = c.url,
                    name = c.name,
                    number = c.number ?: (i + 1).toDouble(),
                    groupId = c.group?.let { groupIds[it] },
                    logoId = null,
                    logoUrl = c.logo,
                    guideKey = c.tvgId ?: c.name,
                    catchupDays = 0,
                )
            }
            val (groupRows, channelRows) = onlyShown(allGroupRows, allChannelRows)
            // The playlist's own tvg-shift per channel's guide (kept for this source's offsets).
            prefs.edit().putString(k(KEY_M3U_SHIFT), encodeShifts(playlist.channels.filter { it.shiftMin != 0 }
                .associate { (it.tvgId ?: it.name) to it.shiftMin })).apply()
            shiftCache = null
            val now = System.currentTimeMillis()
            val guide = session.m3uEpg ?: playlist.guideUrl
            var total = 0
            // (In one go, as for IPTV providers: the old guide stays until the new one is complete.)
            val hadGuide = dao.programCountFrom(now) > 0
            db.withTransaction {
                dao.clearPrograms()
                dao.clearChannels()
                dao.clearGroups()
                dao.insertGroups(groupRows)
                dao.insertChannels(channelRows)
                if (guide != null) {
                    _sync.value = SyncState.Running("Loading TV guide…")
                    val wanted = channelRows.mapTo(HashSet()) { it.guideKey }
                    runCatching {
                        val sh = shifter(sourceId(session))
                        xtream.guideFromUrl(guide, wanted, now - LOOKBACK_MS, now + forwardMs()) { batch ->
                            dao.insertPrograms(batch.shifted(sh))
                            total += batch.size
                            _sync.value = SyncState.Running("Loading TV guide… %,d programmes".format(total))
                        }
                    }.onFailure { if (it is CancellationException) throw it; if (hadGuide) throw GuideKept(it) }
                }
            }
            prefs.edit().putLong(k(KEY_LAST_SYNC), now).putLong(k(KEY_SYNCED_FROM), now - LOOKBACK_MS).apply()
            _generation.value++
            _sync.value = SyncState.Idle
            io.github.petebutty.viewarr.data.accounts.AccountAlerts.working("iptv")
        } catch (e: CancellationException) {
            _sync.value = SyncState.Idle // (stopped part-way: the "Updating…" note mustn't stay up)
            throw e
        } catch (e: GuideKept) {
            _sync.value = SyncState.Failed("Couldn't load the TV guide (${e.cause?.message ?: "no answer"}); the last one is kept.")
        } catch (e: Exception) {
            _sync.value = SyncState.Failed("Couldn't load your playlist: ${e.message ?: e.javaClass.simpleName}")
            if (e is io.github.petebutty.viewarr.data.m3u.M3uException && e.message?.contains("refused") == true)
                io.github.petebutty.viewarr.data.accounts.AccountAlerts.raise("iptv", "Your IPTV playlist", "Your provider (${session.label}) refused the playlist link, so channels can't be updated. The account may have ended or the link changed.")
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dbs.deleteAll()
        _db.value = dbs.get("none")
        prefs.edit().clear().apply()
    }

    /** One of Dispatcharr's guides (an EPGData row): for the "Choose the right guide" picker. */
    data class GuideRow(val id: Int, val name: String, val tvgId: String, val sourceId: Int?)
    private var guideRows: Pair<Long, List<GuideRow>>? = null
    /**
     * The guide download failed with a guide still in hand: thrown out of the update so nothing of it is saved and the
     * last guide stays (it was wiped, or left part-filled, and marked as fresh). A provider with no guide at all, or
     * whose last one has run out, isn't held up: its channels are saved as before.
     */
    private class GuideKept(cause: Throwable) : Exception(cause)

    /**
     * Every guide Dispatcharr knows, streamed (the list endpoint has no search and no paging: ~28,000 rows here), kept
     * ten minutes so the picker's typing filters on the box. Empty when there's no Dispatcharr session.
     */
    suspend fun allGuides(session: io.github.petebutty.viewarr.data.session.Session): List<GuideRow> {
        guideRows?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000L }?.let { return it.second }
        if (session.isDirect) return emptyList()
        val api = apiFactory.create(session.serverUrl, session.apiKey)
        val rows = withContext(Dispatchers.IO) {
            runCatching {
                api.epgData().use { body ->
                    val out = ArrayList<GuideRow>(30_000)
                    JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { r ->
                        r.beginArray()
                        while (r.hasNext()) {
                            var id: Int? = null; var name: String? = null; var tvg: String? = null; var src: Int? = null
                            r.beginObject()
                            while (r.hasNext()) when (r.nextName()) {
                                "id" -> id = r.nextInt()
                                "name" -> name = r.nullableString()
                                "tvg_id" -> tvg = r.nullableString()
                                "epg_source" -> src = r.nullableInt()
                                else -> r.skipValue()
                            }
                            r.endObject()
                            if (id != null) out += GuideRow(id, name ?: tvg ?: "Guide $id", tvg.orEmpty(), src)
                        }
                        r.endArray()
                    }
                    out
                }
            }.getOrElse { emptyList() }
        }
        if (rows.isNotEmpty()) guideRows = System.currentTimeMillis() to rows
        return rows
    }

    private fun parseEpgData(stream: InputStream, wanted: Set<Int>): Map<Int, String> {
        val result = HashMap<Int, String>(wanted.size)
        JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id: Int? = null
                var tvgId: String? = null
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "id" -> id = r.nextInt()
                        "tvg_id" -> tvgId = r.nullableString()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (id != null && tvgId != null && id in wanted) result[id] = tvgId
            }
            r.endArray()
        }
        return result
    }

    private suspend fun parseGrid(stream: InputStream, onBatch: suspend (List<ProgramEntity>) -> Unit) {
        JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "data") {
                    r.skipValue()
                    continue
                }
                val batch = ArrayList<ProgramEntity>(BATCH)
                r.beginArray()
                while (r.hasNext()) {
                    readProgram(r)?.let(batch::add)
                    if (batch.size == BATCH) {
                        onBatch(batch.toList())
                        batch.clear()
                    }
                }
                r.endArray()
                if (batch.isNotEmpty()) onBatch(batch.toList())
            }
            r.endObject()
        }
    }

    private fun readProgram(r: JsonReader): ProgramEntity? {
        var tvgId: String? = null
        var title: String? = null
        var subTitle: String? = null
        var description: String? = null
        var start: Long? = null
        var end: Long? = null
        var season: Int? = null
        var episode: Int? = null
        var isNew = false
        var isLive = false
        var isPremiere = false
        var image: String? = null
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "tvg_id" -> tvgId = r.nullableString()
                "title" -> title = r.nullableString()
                "sub_title" -> subTitle = r.nullableString()
                "description" -> description = r.nullableString()
                "start_time" -> start = r.nullableString()?.let(::parseTime)
                "end_time" -> end = r.nullableString()?.let(::parseTime)
                "season" -> season = r.nullableInt()
                "episode" -> episode = r.nullableInt()
                "is_new" -> isNew = r.nullableBoolean()
                "is_live" -> isLive = r.nullableBoolean()
                "is_premiere" -> isPremiere = r.nullableBoolean()
                "custom_properties" -> image = readImage(r)
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (tvgId == null || start == null || end == null || end <= start) return null
        return ProgramEntity(
            tvgId = tvgId,
            title = title.orEmpty(),
            subTitle = subTitle?.takeIf { it.isNotBlank() },
            description = Packed.of(description),
            startTime = start,
            endTime = end,
            season = season,
            episode = episode,
            isNew = isNew,
            isLive = isLive,
            isPremiere = isPremiere,
            image = image,
        )
    }

    /** custom_properties as it streams past: the programme's picture ("icon", or the first of "images"). */
    private fun readImage(r: JsonReader): String? {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null }
        var icon: String? = null
        var first: String? = null
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "icon" -> icon = if (r.peek() == JsonToken.STRING) r.nextString() else { r.skipValue(); null }
                "images" -> if (r.peek() == JsonToken.BEGIN_ARRAY) {
                    r.beginArray()
                    while (r.hasNext()) {
                        if (r.peek() == JsonToken.BEGIN_OBJECT) {
                            r.beginObject()
                            while (r.hasNext()) {
                                if (r.nextName() == "url" && r.peek() == JsonToken.STRING) { val u = r.nextString(); if (first == null) first = u } else r.skipValue()
                            }
                            r.endObject()
                        } else r.skipValue()
                    }
                    r.endArray()
                } else r.skipValue()
                else -> r.skipValue()
            }
        }
        r.endObject()
        return usableImage(icon) ?: usableImage(first)
    }

    /** Programmes already asked about that Dispatcharr has no picture for (not asked again this session). */
    private val noImage = Collections.synchronizedSet(HashSet<Long>())
    /** Pictures looked up this run, by programme row (at most 2,000, the oldest dropped). */
    private val foundImages: MutableMap<Long, String> = Collections.synchronizedMap(object : LinkedHashMap<Long, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, String>?) = size > 2_000
    })

    /**
     * The highlighted programme's own picture from Dispatcharr. The guide grid (api/epg/grid/) leaves out
     * custom_properties, so programmes synced from it have no picture: this asks the programme search for just that
     * one programme (a few ms) and keeps the answer in the guide database, so it's asked once.
     */
    suspend fun lookupImage(session: Session, p: GuideProgram): String? {
        // This source's own guide and stamps for the whole run (see loadPastChunk).
        val dao = dbs.get(sourceId(session)).guideDao()
        if (session.isDirect || p.rowId in noImage) return null
        foundImages[p.rowId]?.let { return it }
        return runCatching {
            val tvgId = dao.tvgIdOf(p.rowId) ?: return null
            imageBase = session.serverUrl
            // (Dispatcharr's time for it: the guide offset taken back off.)
            val rawStart = p.startTime - shifter(sourceId(session))(tvgId)
            // (The plugin's list first: covered channels need no request.)
            pluginPictures.refresh(session)
            pluginPictures.lookup(tvgId, rawStart)?.let { hit ->
                val img = hit.url?.let(::usableImage)
                if (img != null) foundImages[p.rowId] = img else noImage += p.rowId
                return img
            }
            val api = apiFactory.create(session.serverUrl, session.apiKey)
            val page = withTimeoutOrNull(5_000) {
                api.searchPrograms(
                    tvgId = tvgId,
                    startAfter = Instant.ofEpochMilli(rawStart - 60_000).toString(),
                    startBefore = Instant.ofEpochMilli(rawStart + 60_000).toString(),
                    pageSize = 5,
                )
            } ?: return null
            val image = page.results.firstOrNull { parseTime(it.start) == rawStart }?.let { programImage(it.props) }
            // Kept in memory, not written to the guide: each write made the whole visible guide read again and redraw
            // as you moved along it (and a full guide sync replaces these rows anyway).
            if (image != null) foundImages[p.rowId] = image else noImage += p.rowId
            image
        }.getOrNull()
    }

    /**
     * Pictures for a whole screenful of programmes at once ([items]: row id, guide key, start), so they're there before
     * you move onto them: one small search per channel for its visible hours (Dispatcharr's guide grid sends none, and
     * [lookupImage] asked for one programme at a time, as each was highlighted). Kept with [lookupImage]'s.
     * (2026-11-17: Stage 4 of the server work, guide pictures ahead of time.)
     */
    suspend fun prefetchImages(session: Session, items: List<Triple<Long, String, Long>>) {
        if (session.isDirect) return
        val asked = items.filter { (row, _, _) -> row >= 0 && row !in noImage && !foundImages.containsKey(row) }
        if (asked.isEmpty()) return
        imageBase = session.serverUrl
        val shift = shifter(sourceId(session))
        // The plugin's list first (its main channel groups): no request at all for those. The rest are asked for below.
        pluginPictures.refresh(session)
        val todo = asked.filter { (row, tvgId, start) ->
            val hit = pluginPictures.lookup(tvgId, start - shift(tvgId)) ?: return@filter true
            val img = hit.url?.let(::usableImage)
            if (img != null) foundImages[row] = img else noImage += row
            false
        }
        if (todo.isEmpty()) return
        val api = apiFactory.create(session.serverUrl, session.apiKey)
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        kotlinx.coroutines.coroutineScope {
            todo.groupBy { it.second }.forEach { (tvgId, rows) ->
                launch {
                    gate.withPermit {
                        val off = shift(tvgId)
                        val first = rows.minOf { it.third } - off
                        val last = rows.maxOf { it.third } - off
                        val page = runCatching {
                            withTimeoutOrNull(6_000) {
                                api.searchPrograms(
                                    tvgId = tvgId,
                                    startAfter = Instant.ofEpochMilli(first - 60_000).toString(),
                                    startBefore = Instant.ofEpochMilli(last + 60_000).toString(),
                                    fields = "start_time,custom_properties",
                                )
                            }
                        }.getOrNull() ?: return@withPermit
                        val byStart = page.results.mapNotNull { r -> parseTime(r.start)?.let { it to programImage(r.props) } }.toMap()
                        // (One not in the answer at all is marked too: it was asked again on every screen.)
                        for ((row, _, start) in rows) {
                            val img = byStart[start - off]
                            if (img != null) foundImages[row] = img else noImage += row
                        }
                    }
                }
            }
        }
    }

    private fun programImage(props: JsonObject?): String? {
        props ?: return null
        val icon = (props["icon"] as? JsonPrimitive)?.contentOrNull
        val first = (props["images"] as? JsonArray)?.firstOrNull()
            ?.let { (it as? JsonObject)?.get("url") as? JsonPrimitive }?.contentOrNull
        return usableImage(icon) ?: usableImage(first)
    }

    /** The Dispatcharr server the guide is coming from: pictures given as a path on it are fetched from there. */
    @Volatile private var imageBase: String? = null

    /**
     * Web addresses only, and not ones inside the server's own Docker network (the TV can't reach those). Some guides
     * give a picture as "//host/path" (no http) or as a path on the server: those are made into full addresses
     * (they were skipped, so some Dispatcharr guides, e.g. from a .xml.gz, showed no programme pictures).
     */
    private fun usableImage(url: String?): String? {
        val raw = url?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("data:") } ?: return null
        val base = imageBase?.trimEnd('/')
        val full = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") && base != null -> base + raw
            else -> null
        }
        val u = full ?: return null
        val host = u.substringAfter("://").substringBefore('/').substringBefore(':')
        val octets = host.split('.').mapNotNull { it.toIntOrNull() }
        val dockerNet = octets.size == 4 && octets[0] == 172 && octets[1] in 16..31
        if (dockerNet || host == "localhost" || host.startsWith("127.")) return null
        return u
    }

    private fun parseTime(s: String): Long? = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    private fun JsonReader.nullableString(): String? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()

    private fun JsonReader.nullableInt(): Int? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.NUMBER -> nextInt()
        JsonToken.STRING -> nextString().toIntOrNull()
        else -> { skipValue(); null }
    }

    private fun JsonReader.nullableBoolean(): Boolean = when (peek()) {
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NULL -> { nextNull(); false }
        else -> { skipValue(); false }
    }

    private companion object {
        const val KEY_LAST_SYNC = "last_sync"
        const val KEY_FAILS = "sync_fails"
        const val KEY_FAILED_AT = "sync_failed_at"
        const val KEY_FAIL_TOLD = "sync_fail_told"
        /** Guide top-ups: how far the saved guide reaches, the last full update, and what the server looked like then. */
        const val KEY_SYNCED_TO = "synced_to"
        const val KEY_FULL_SYNC = "full_sync"
        const val KEY_GUIDE_STAMP = "guide_stamp"
        const val KEY_GUIDE_SHAPE = "guide_shape"
        const val KEY_SYNCED_FROM = "synced_from"
        const val KEY_SHIFT = "time_shift"
        const val KEY_TVG_SHIFT = "tvg_shift"
        const val KEY_M3U_SHIFT = "m3u_shift"
        const val KEY_HOUSE_SHIFT = "house_shift"
        const val KEY_SOURCE = "synced_source"
        const val STALE_MS = 4 * 3_600_000L
        const val LOOKBACK_MS = 3_600_000L
        const val XC_LOOKBACK_MS = 48 * 3_600_000L
        const val BATCH = 1000
        /** Event channels: listed with a programme on now or starting within this; looked at again this often. */
        const val EVENT_AHEAD_MS = 24 * 3_600_000L
        const val EVENT_TICK_MS = 5 * 60_000L
    }
}


/** Settings → Live TV → TV guide → Channel order: true = by name (A to Z), else by number. Set from the look (MainActivity). */
object GuideOrder {
    val byName = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/** The guide's day kept in memory (GuideRepository.observeGridDay): each channel's programmes from [from] to [to]. */
class GridDay(val from: Long, val to: Long, val byChannel: Map<Int, List<io.github.petebutty.viewarr.data.local.GuideProgram>>) {
    companion object {
        const val STEP_MS = 2 * 3_600_000L
        /** More programmes than this (a very big channel list): not kept, the database read as before (~20 MB at most). */
        const val MAX_ROWS = 150_000
    }
}
