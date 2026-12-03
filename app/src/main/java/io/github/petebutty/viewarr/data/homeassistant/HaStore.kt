package io.github.petebutty.viewarr.data.homeassistant

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.petebutty.viewarr.data.session.KeystoreCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Settings → This TV → Home Assistant: where it is and the long-lived access token. [ready] once both are set; nothing
 * Home Assistant does runs before that. [sendPlaying] and [popups] start On, so it works as soon as it's connected.
 */
/** One info bar button: the Home Assistant thing ([id], e.g. input_boolean.movie_lighting) and its name on the bar. */
data class HaButton(val id: String = "", val name: String = "") { val set: Boolean get() = id.isNotBlank() }

data class HaConfig(
    val address: String = "",
    val token: String = "",
    val sendPlaying: Boolean = true,
    val popups: Boolean = true,
    /** The info bar's Home Assistant buttons (HaQuickSwitch), up to [HaQuickSwitch.SLOTS]: what each switches or
     *  runs, and its name; a blank id: that one isn't set up. */
    val buttons: List<HaButton> = List(4) { HaButton() },
    /** The Home page (HaHomePage): off to start with, a tile on Previewarr's home screen when on. */
    val homePage: Boolean = false,
    /** On the Home page: things hidden (hold OK → Hide), and pinned to its top row. */
    val homeHidden: Set<String> = emptySet(),
    val homePinned: Set<String> = emptySet(),
) {
    val ready: Boolean get() = address.isNotBlank() && token.isNotBlank()
}

/**
 * Kept in a store of its own ("home_assistant"), on this TV only, with the token encrypted by the box's key store (as
 * the other sign-ins are). Settings codes, Backup & sync and reports only ever read their own stores (appearance,
 * playback, remote, row_layout and the accounts), so none of this is ever copied, uploaded or sent anywhere.
 */
private val Context.haStore by preferencesDataStore(name = "home_assistant")

object HaStore {
    private val ADDRESS = stringPreferencesKey("address")
    private val TOKEN = stringPreferencesKey("token_enc")
    private val SEND = booleanPreferencesKey("send_playing")
    private val POPUPS = booleanPreferencesKey("popups")
    private val HOME_PAGE = booleanPreferencesKey("home_page")
    private val HOME_HIDDEN = androidx.datastore.preferences.core.stringSetPreferencesKey("home_hidden")
    private val HOME_PINNED = androidx.datastore.preferences.core.stringSetPreferencesKey("home_pinned")
    private fun btnId(n: Int) = stringPreferencesKey("btn${n}_id")
    private fun btnName(n: Int) = stringPreferencesKey("btn${n}_name")

    /** Background work for Home Assistant (sending events, reading the store): never on the main thread. */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _config = MutableStateFlow(HaConfig())
    /** As saved now (blank until [start] has read it). */
    val config: StateFlow<HaConfig> = _config.asStateFlow()

    private val started = AtomicBoolean(false)
    private var app: Context? = null
    /** The app, once [start] has run (for a note on screen from code without a screen of its own). */
    internal val appContext: Context? get() = app

    /** Reads the store and follows it (once; later calls do nothing). */
    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val c = context.applicationContext
        app = c
        scope.launch {
            c.haStore.data.collect { p ->
                _config.value = HaConfig(
                    address = p[ADDRESS].orEmpty(),
                    token = p[TOKEN]?.let(KeystoreCipher::decrypt).orEmpty(),
                    sendPlaying = p[SEND] ?: true,
                    popups = p[POPUPS] ?: true,
                    buttons = List(4) { i -> HaButton(p[btnId(i + 1)].orEmpty(), p[btnName(i + 1)].orEmpty()) },
                    homePage = p[HOME_PAGE] ?: false,
                    homeHidden = p[HOME_HIDDEN].orEmpty(),
                    homePinned = p[HOME_PINNED].orEmpty(),
                )
            }
        }
    }

    fun setAddress(raw: String) = edit { p -> normalise(raw).let { if (it.isEmpty()) p.remove(ADDRESS) else p[ADDRESS] = it } }
    fun setToken(raw: String) = edit { p -> raw.trim().let { if (it.isEmpty()) p.remove(TOKEN) else p[TOKEN] = KeystoreCipher.encrypt(it) } }
    fun setSendPlaying(on: Boolean) = edit { it[SEND] = on }
    fun setPopups(on: Boolean) = edit { it[POPUPS] = on }
    fun setHomePage(on: Boolean) = edit { it[HOME_PAGE] = on }
    /** Home page: [id] hidden or not. */
    fun setHomeHidden(id: String, hide: Boolean) = edit { p -> p[HOME_HIDDEN] = p[HOME_HIDDEN].orEmpty().let { if (hide) it + id else it - id } }
    /** Home page: [id] pinned to the top or not. */
    fun setHomePinned(id: String, pin: Boolean) = edit { p -> p[HOME_PINNED] = p[HOME_PINNED].orEmpty().let { if (pin) it + id else it - id } }
    fun clearHomeHidden() = edit { it.remove(HOME_HIDDEN) }
    /** Info bar button [n] (1-4): what it does and its name ([id] blank: removes it). */
    fun setButton(n: Int, id: String, name: String) = edit { p -> if (id.isBlank()) { p.remove(btnId(n)); p.remove(btnName(n)) } else { p[btnId(n)] = id; p[btnName(n)] = name.ifBlank { id } } }
    /** Forget Home Assistant on this TV: address, token and both switches. */
    fun clear() = edit { it.clear() }

    private fun edit(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        val c = app ?: return
        scope.launch { runCatching { c.haStore.edit(change) }.onFailure { android.util.Log.w(TAG, "not saved: ${it.javaClass.simpleName}") } }
    }

    /** "192.168.1.10:8123/" → "http://192.168.1.10:8123" (no slash or /api on the end; http:// when no scheme is given). */
    fun normalise(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if (s.endsWith("/api")) s = s.removeSuffix("/api").trimEnd('/')
        if (!s.contains("://")) s = "http://$s"
        return s
    }

    @Volatile private var name: String? = null

    /**
     * This TV's name in events (so automations can tell TVs apart): the name set in Android TV's settings, else its
     * maker and model. The same name Backup & sync shows for this TV.
     */
    fun tvName(context: Context): String = name ?: run {
        val cr = context.applicationContext.contentResolver
        (listOf("device_name", "bluetooth_name").firstNotNullOfOrNull { k ->
            runCatching { Settings.Global.getString(cr, k) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { Settings.Secure.getString(cr, k) }.getOrNull()?.takeIf { it.isNotBlank() }
        } ?: (Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL)).also { name = it }
    }

    /** [tvName] once [start] has run ("" before). */
    fun tvName(): String = name ?: app?.let(::tvName).orEmpty()

    internal const val TAG = "HomeAssistant"
}
