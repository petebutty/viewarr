package io.github.petebutty.viewarr.ui.setup

import androidx.compose.foundation.layout.offset
import io.github.petebutty.viewarr.ui.common.typeOnTap
import io.github.petebutty.viewarr.ui.theme.appBackground

import androidx.compose.foundation.focusGroup

import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.petebutty.viewarr.ui.common.Button
import androidx.tv.material3.MaterialTheme
import io.github.petebutty.viewarr.ui.common.OutlinedButton
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.data.accounts.Accounts
import io.github.petebutty.viewarr.data.session.Session
import io.github.petebutty.viewarr.ui.common.MenuItem
import io.github.petebutty.viewarr.ui.common.QrImage
import io.github.petebutty.viewarr.ui.setup.SetupViewModel.Companion.ADDON_URLS
import io.github.petebutty.viewarr.ui.setup.SetupViewModel.Companion.PASSWORD
import io.github.petebutty.viewarr.ui.setup.SetupViewModel.Companion.SERVER
import io.github.petebutty.viewarr.ui.setup.SetupViewModel.Companion.TMDB_KEY
import io.github.petebutty.viewarr.ui.setup.SetupViewModel.Companion.USER
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import androidx.compose.material3.Text as M3Text
import io.github.petebutty.viewarr.ui.settings.AddonSwitches
import io.github.petebutty.viewarr.ui.settings.LiveSourcesItems
import io.github.petebutty.viewarr.ui.settings.PlexServersItems

/** First-run setup, or (Manage) the Settings → Accounts & sources screen: same steps either way. */
@Composable
fun SetupWizard(
    mode: SetupMode = SetupMode.FirstRun,
    onClose: () -> Unit = {},
    vm: SetupViewModel = hiltViewModel(key = "setup-${mode.name}"),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(mode) { if (mode == SetupMode.Manage) vm.openManage() }
    LaunchedEffect(state.phoneFinished) { if (state.phoneFinished) vm.finish(onClose) }
    LaunchedEffect(state.step, state.plexChoices.size) {
        // Two frames: after a step change the new screen's buttons aren't attached on the first one.
        awaitFrame()
        awaitFrame()
        // The hub places focus itself (on the service you just set up).
        if (state.step != SetupStep.Choose) runCatching { firstFocus.requestFocus() }
    }
    val atRoot = state.step == SetupStep.Choose
    BackHandler(enabled = !atRoot) { vm.back() }
    BackHandler(enabled = mode == SetupMode.Manage && state.step == SetupStep.Choose) { vm.finish(onClose) }

    Row(
        modifier = Modifier.fillMaxSize().appBackground().padding(horizontal = 64.dp, vertical = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(0.36f).padding(end = 40.dp)) {
            Text("Viewarr", style = MaterialTheme.typography.titleLarge, color = AppColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            Text(if (state.step == SetupStep.SignIn && state.xc) "Sign in to your IPTV provider" else titleFor(state.step, mode), style = MaterialTheme.typography.displaySmall, color = AppColors.TextPrimary)
            Spacer(Modifier.height(14.dp))
            Text(bodyFor(state), style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary)
        }
        Column(
            Modifier
                .weight(0.64f)
                .background(AppColors.Panel, RoundedCornerShape(16.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (state.step) {
                SetupStep.Phone -> PhoneStep(state, accounts, session, firstFocus, vm, onClose)
                SetupStep.Welcome -> {
                    Text(
                        "You'll choose what to connect: live TV from Dispatcharr, and films and shows from Plex, addons, " +
                            "Jellyfin or Emby, with TMDB and Trakt for discovery. Anything you skip can be added later in Settings → Accounts & sources.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AppColors.TextPrimary,
                    )
                    Button(onClick = vm::start, modifier = Modifier.focusRequester(firstFocus)) { Text("Get started") }
                }
                SetupStep.Choose -> ChooseStep(state, accounts, session, firstFocus, vm, onClose)
                SetupStep.Server -> TextStep(
                    qrUrl = null,
                    fields = { WizardField(state.serverInput, vm::onServerInput, "Server address", firstFocus, KeyboardType.Uri, ImeAction.Done, vm::submit) },
                    actions = { Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else "Continue") } },
                )
                SetupStep.SignIn -> TextStep(
                    // Dispatcharr's Users page, where the API key is: open it on the phone (same Wi-Fi) and copy the key.
                    // API key: Dispatcharr's Users page, where the key is (phone on the same Wi-Fi).
                    // Username & password: the phone setup page, straight at the Dispatcharr sign-in, to type them there.
                    qrUrl = if (!state.xc && state.useKey) state.serverUrl?.trimEnd('/')?.plus("/users")
                    else state.qrUrl?.let { u -> u.substringBefore('#') + "?go=livetv&pw=" + (if (state.xc) "xc" else "1") + "#" + u.substringAfter('#') },
                    qrCaption = if (!state.xc && state.useKey) "Scan to open Dispatcharr's Users page on your phone (on your home Wi-Fi), then edit your user to see the API key."
                    else "Scan to type your username and password on your phone instead.",
                    fields = {
                        if (!state.xc && state.useKey) {
                            WizardField(state.fields[SetupViewModel.API_KEY].orEmpty(), { vm.onField(SetupViewModel.API_KEY, it) }, "API key", firstFocus, KeyboardType.Text, ImeAction.Done, vm::submit)
                        } else {
                            WizardField(state.username, vm::onUsername, "Username", firstFocus, KeyboardType.Text, ImeAction.Next) {}
                            WizardField(state.password, vm::onPassword, "Password", null, KeyboardType.Password, ImeAction.Done, vm::submit, password = true)
                        }
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Signing in…" else "Sign in") }
                        if (!state.xc) OutlinedButton(onClick = vm::toggleKey, enabled = !state.busy) {
                            Text(if (state.useKey) "Use username & password instead" else "Use API key instead")
                        }
                    },
                )
                SetupStep.Tmdb -> TextStep(
                    qrUrl = "https://www.themoviedb.org/settings/api",
                    qrCaption = "Scan to open TMDB on your phone: sign in, copy your API key, then type it here.",
                    fields = {
                        WizardField(state.fields[TMDB_KEY].orEmpty(), { vm.onField(TMDB_KEY, it) }, "TMDB API key", firstFocus, KeyboardType.Text, ImeAction.Done, vm::submit)
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else "Save") }
                        OutlinedButton(onClick = vm::advance) { Text("Skip") }
                    },
                )
                SetupStep.Mdblist -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=mdblist#" + u.substringAfter('#') },
                    qrCaption = "Scan to paste your MDBList key from your phone (easier than typing).",
                    fields = {
                        WizardField(state.fields[SetupViewModel.MDBLIST_KEY].orEmpty(), { vm.onField(SetupViewModel.MDBLIST_KEY, it) }, "MDBList API key", firstFocus, KeyboardType.Password, ImeAction.Done, vm::submit)
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else "Save") }
                        OutlinedButton(onClick = vm::advance) { Text("Skip") }
                    },
                )
                SetupStep.Trakt, SetupStep.Plex -> CodeStep(state, firstFocus, vm)
                // Music: off unless you turn it on; then which servers' music to use, and Navidrome (its own step).
                SetupStep.Music -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=music#" + u.substringAfter('#') },
                    qrCaption = "Scan to set up Music from your phone (easier for typing a Navidrome login).",
                    fields = {
                        val on = accounts.musicOn
                        MenuItem(
                            text = "Music section", trailing = if (on) "On" else "Off", selected = false,
                            onClick = { vm.setMusic(!on) }, modifier = Modifier.focusRequester(firstFocus),
                        )
                        if (on) {
                            val servers = state.musicServers
                            Text(
                                when {
                                    servers == null -> "Looking for music libraries on your servers…"
                                    servers.isEmpty() -> "None of your connected servers (Plex, Jellyfin, Emby) has a music library."
                                    else -> "Your servers' music libraries:"
                                },
                                fontSize = 14.sp, color = AppColors.TextSecondary,
                                modifier = Modifier.padding(start = 12.dp, top = 6.dp),
                            )
                            servers.orEmpty().forEach { (id, name) ->
                                val use = id !in accounts.musicOff
                                MenuItem(text = "$name music", trailing = if (use) "On" else "Off", selected = false, dim = !use, onClick = { vm.toggleMusicServer(id) })
                            }
                            Text("Navidrome / Subsonic:", fontSize = 14.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
                            val nd = accounts.navidrome
                            if (nd == null) MenuItem(text = "Add a Navidrome server", trailing = "›", selected = false, onClick = vm::openNavidrome)
                            else {
                                MenuItem(text = "Navidrome: ${nd.user}", trailing = "Change", selected = false, onClick = vm::openNavidrome)
                                MenuItem(text = "Remove Navidrome", selected = false, onClick = { vm.removeNavidrome() })
                            }
                        }
                    },
                    actions = {
                        Button(onClick = vm::advance) { Text(if (accounts.musicOn) "Done" else "Continue without Music") }
                        if (accounts.musicOn) OutlinedButton(onClick = { vm.skipMusic() }) { Text("No music") }
                    },
                )
                SetupStep.Navidrome -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=music#" + u.substringAfter('#') },
                    qrCaption = "Scan to type the address and login on your phone instead.",
                    fields = {
                        WizardField(state.fields[SERVER].orEmpty(), { vm.onField(SERVER, it) }, "Navidrome address", firstFocus, KeyboardType.Uri, ImeAction.Next) {}
                        WizardField(state.fields[USER].orEmpty(), { vm.onField(USER, it) }, "Username", null, KeyboardType.Text, ImeAction.Next) {}
                        WizardField(state.fields[PASSWORD].orEmpty(), { vm.onField(PASSWORD, it) }, "Password", null, KeyboardType.Password, ImeAction.Done, vm::submit, password = true)
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Connecting…" else "Sign in") }
                        OutlinedButton(onClick = vm::backToMusic) { Text("Back") }
                    },
                )
                SetupStep.Radarr, SetupStep.Sonarr -> {
                    val name = if (state.step == SetupStep.Radarr) "Radarr" else "Sonarr"
                    TextStep(
                        qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=${name.lowercase()}#" + u.substringAfter('#') },
                        qrCaption = "Scan to paste the address and API key from your phone (easier than typing).",
                        fields = {
                            WizardField(state.fields[SetupViewModel.SERVER].orEmpty(), { vm.onField(SetupViewModel.SERVER, it) }, "$name address", firstFocus, KeyboardType.Uri, ImeAction.Next, {})
                            WizardField(state.fields[SetupViewModel.API_KEY].orEmpty(), { vm.onField(SetupViewModel.API_KEY, it) }, "$name API key", null, KeyboardType.Password, ImeAction.Done, vm::submit)
                        },
                        actions = {
                            Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else "Save") }
                            OutlinedButton(onClick = vm::advance) { Text("Skip") }
                        },
                    )
                }
                SetupStep.Seerr -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=seerr#" + u.substringAfter('#') },
                    qrCaption = "Scan to paste the address and API key from your phone (easier than typing).",
                    fields = {
                        WizardField(state.fields[SetupViewModel.SERVER].orEmpty(), { vm.onField(SetupViewModel.SERVER, it) }, "Seerr address", firstFocus, KeyboardType.Uri, ImeAction.Next, {})
                        WizardField(state.fields[SetupViewModel.API_KEY].orEmpty(), { vm.onField(SetupViewModel.API_KEY, it) }, "Seerr API key", null, KeyboardType.Password, ImeAction.Next, {})
                        // (Or, with no key: one of Seerr's users. Requests are then made and seen as that person.)
                        WizardField(state.fields[SetupViewModel.USER].orEmpty(), { vm.onField(SetupViewModel.USER, it) }, "Or a Seerr user name / email", null, KeyboardType.Email, ImeAction.Next, {})
                        WizardField(state.fields[SetupViewModel.PASSWORD].orEmpty(), { vm.onField(SetupViewModel.PASSWORD, it) }, "and its password", null, KeyboardType.Password, ImeAction.Done, vm::submit, password = true)
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else "Save") }
                        OutlinedButton(onClick = vm::advance) { Text("Skip") }
                    },
                )
                SetupStep.Stremio -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=stremio#" + u.substringAfter('#') },
                    qrCaption = "Scan to paste addon links from your phone (easier than typing).",
                    fields = {
                        // OK on an addon: Update link (its link changed: the next link typed takes its place, keeping its
                        // place and its on / off switch) or Remove.
                        val replacing = state.fields[SetupViewModel.ADDON_REPLACE]?.takeIf { old -> accounts.addons.any { it.baseUrl == old } }
                        var addonMenu by remember { mutableStateOf<io.github.petebutty.viewarr.data.accounts.AddonInfo?>(null) }
                        accounts.addons.forEach { addon ->
                            MenuItem(text = addon.name, selected = replacing == addon.baseUrl, trailing = if (replacing == addon.baseUrl) "Type its new link below" else "OK: update link or remove",
                                onClick = { addonMenu = addon })
                        }
                        WizardField(state.fields[ADDON_URLS].orEmpty(), { vm.onField(ADDON_URLS, it) },
                            replacing?.let { old -> "New link for ${accounts.addons.first { it.baseUrl == old }.name} (manifest.json)" } ?: "Addon URL (manifest.json)",
                            firstFocus, KeyboardType.Uri, ImeAction.Done, vm::submit)
                        addonMenu?.let { addon ->
                            io.github.petebutty.viewarr.ui.common.OptionsPopup(
                                title = addon.name,
                                subtitle = runCatching { android.net.Uri.parse(addon.baseUrl).host }.getOrNull(),
                                options = listOfNotNull(
                                    if (replacing == addon.baseUrl) io.github.petebutty.viewarr.ui.common.PopupOption("Keep its link as it is") { vm.onField(SetupViewModel.ADDON_REPLACE, "") }
                                    else io.github.petebutty.viewarr.ui.common.PopupOption("Update link") { vm.onField(SetupViewModel.ADDON_REPLACE, addon.baseUrl); runCatching { firstFocus.requestFocus() } },
                                    // (Then the highlight to the link box: the row went from under it. And no "Update" left waiting for a link
                                    // to an addon that's gone.)
                                    io.github.petebutty.viewarr.ui.common.PopupOption("Remove", destructive = true) {
                                        if (replacing == addon.baseUrl) vm.onField(SetupViewModel.ADDON_REPLACE, "")
                                        vm.removeAddon(addon.baseUrl); runCatching { firstFocus.requestFocus() }
                                    },
                                ),
                                onClose = { addonMenu = null },
                            )
                        }
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Checking…" else if (state.fields[SetupViewModel.ADDON_REPLACE].isNullOrBlank()) "Add" else "Update") }
                        OutlinedButton(onClick = vm::advance) { Text(if (accounts.addons.isEmpty()) "Skip" else "Continue") }
                    },
                )
                SetupStep.Jellyfin, SetupStep.Emby -> TextStep(
                    qrUrl = state.qrUrl?.let { u -> u.substringBefore('#') + "?go=" + (if (state.step == SetupStep.Emby) "emby" else "jellyfin") + "#" + u.substringAfter('#') },
                    qrCaption = "Scan to do this on your phone: easier for typing the address and password.",
                    fields = {
                        WizardField(state.fields[SERVER].orEmpty(), { vm.onField(SERVER, it) }, "Server address", firstFocus, KeyboardType.Uri, ImeAction.Next) {}
                        WizardField(state.fields[USER].orEmpty(), { vm.onField(USER, it) }, "Username", null, KeyboardType.Text, ImeAction.Next) {}
                        WizardField(state.fields[PASSWORD].orEmpty(), { vm.onField(PASSWORD, it) }, "Password", null, KeyboardType.Password, ImeAction.Done, vm::submit, password = true)
                        state.code?.let { BigCode(it) }
                    },
                    actions = {
                        Button(onClick = vm::submit, enabled = !state.busy) { Text(if (state.busy) "Connecting…" else "Sign in") }
                        if (state.step == SetupStep.Jellyfin) OutlinedButton(onClick = vm::startQuickConnect) { Text("Quick Connect") }
                        OutlinedButton(onClick = vm::advance) { Text("Skip") }
                    },
                )
                SetupStep.Vod -> {
                    val count = state.vodCount
                    when {
                        count == null && state.error == null -> Text("Checking your Dispatcharr server…", color = AppColors.TextSecondary)
                        count != null && count > 0 -> {
                            Text("Your server has $count films and series from your provider.", color = AppColors.TextPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { vm.setVod(true) }, modifier = Modifier.focusRequester(firstFocus)) { Text("Turn on") }
                                OutlinedButton(onClick = { vm.setVod(false) }) { Text("Leave off") }
                            }
                        }
                        else -> {
                            Text(
                                "Your Dispatcharr server has no films or series from your provider, so there's nothing to add. " +
                                    "If your provider adds VOD later, turn it on here.",
                                color = AppColors.TextPrimary,
                            )
                            Button(onClick = { vm.setVod(false) }, modifier = Modifier.focusRequester(firstFocus)) { Text("Continue") }
                        }
                    }
                }
                SetupStep.Done -> {
                    Text(summary(accounts, session).ifEmpty { "Nothing connected yet. You can add sources any time in Settings → Accounts & sources." }, color = AppColors.TextPrimary)
                    Button(onClick = { vm.finish(onClose) }, modifier = Modifier.focusRequester(firstFocus)) { Text("Start watching") }
                }
            }
            state.info?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Accent) }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Error) }
        }
    }
}

@Composable
private fun ColumnScope.ChooseStep(
    state: SetupUiState,
    accounts: Accounts,
    session: Session?,
    firstFocus: FocusRequester,
    vm: SetupViewModel,
    onClose: () -> Unit,
) {
    val manage = state.mode == SetupMode.Manage
    // Provider VOD is Dispatcharr's: an IPTV login already includes its films and series.
    val items = SetupItem.entries.filter { it.available && (it != SetupItem.Vod || (session != null && !session.isDirect)) }
    val anything = summary(accounts, session).isNotEmpty()
    // The hub: one row per service. OK runs that service's steps and comes back here. Buttons stay on top.
    val itemFocus = remember { HashMap<SetupItem, FocusRequester>() }
    val doneFocus = remember { FocusRequester() }
    // OK on a connected service: change it, or disconnect it (asks twice).
    var options by remember { mutableStateOf<SetupItem?>(null) }
    LaunchedEffect(state.lastItem) {
        // Back from a service: focus returns to it. First visit: Live TV (first run) or the phone button.
        kotlinx.coroutines.android.awaitFrame()
        runCatching { (state.lastItem?.let { itemFocus[it] } ?: if (manage) firstFocus else itemFocus[items.first()])?.requestFocus() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = vm::openPhone, modifier = Modifier.focusRequester(firstFocus)) { Text("Set up on your phone") }
        if (manage) OutlinedButton(onClick = { vm.finish(onClose) }, modifier = Modifier.focusRequester(doneFocus)) { Text("Done") }
        else OutlinedButton(onClick = { vm.finish(onClose) }, enabled = anything, modifier = Modifier.focusRequester(doneFocus)) {
            Text(if (anything) "Start watching" else "Connect something first")
        }
    }
    Column(Modifier.weight(1f, fill = false).offset(x = (-10).dp, y = (-10).dp).verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item ->
            val status = statusFor(item, accounts, session)
            MenuItem(
                text = item.label,
                selected = false,
                trailing = status ?: "Not set up",
                onClick = { if (status != null) options = item else vm.open(item) },
                modifier = Modifier.focusRequester(itemFocus.getOrPut(item) { FocusRequester() })
                    .then(if (i == 0) Modifier.focusProperties { up = firstFocus } else Modifier),
            )
            Text(item.description, fontSize = 12.sp, color = AppColors.TextSecondary, modifier = Modifier.padding(start = 12.dp, bottom = 6.dp))
        }
    }
    options?.let { item ->
        ServiceOptions(
            item = item,
            status = statusFor(item, accounts, session).orEmpty(),
            onChange = { options = null; vm.open(item) },
            onDisconnect = { options = null; vm.disconnect(item) },
            onClose = { options = null; runCatching { itemFocus[item]?.requestFocus() } },
        )
    }
}

/** A connected service's choices. Disconnect needs a second press so it can't happen by accident. */
@Composable
private fun ServiceOptions(item: SetupItem, status: String, onChange: () -> Unit, onDisconnect: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    var confirm by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); runCatching { first.requestFocus() } }
    // (The shared pop-up: was a raw Dialog. 2026-11-17.)
    io.github.petebutty.viewarr.ui.common.PopupPanel(onClose = onClose, width = io.github.petebutty.viewarr.ui.theme.Tokens.PopupStandard) {
        io.github.petebutty.viewarr.ui.common.PopupTitle(item.label, status)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MenuItem(text = when (item) { SetupItem.Stremio -> "Add or remove addons"; SetupItem.LiveTv -> "Add another source"; else -> "Change" }, selected = false, onClick = onChange, modifier = Modifier.focusRequester(first))
            // Several Dispatcharr instances / IPTV logins / playlists: switch between them here (or from the menu).
            if (item == SetupItem.LiveTv) LiveSourcesItems(fallback = first)
            // The on/off switches that belong with the service: each Plex server, each Stremio addon.
            if (item == SetupItem.Plex) PlexServersItems()
            if (item == SetupItem.Stremio) AddonSwitches()
            // (Trakt's Sync now and Copy watched to Plex: Settings → Playback → Watch progress. 2026-11-18.)
            // Live TV: sources are removed one by one in the list above.
            if (item != SetupItem.LiveTv) MenuItem(
                text = if (confirm) "Press OK again to disconnect" else "Disconnect",
                selected = false,
                onClick = { if (confirm) onDisconnect() else confirm = true },
                modifier = Modifier.onFocusChanged { if (!it.isFocused) confirm = false },
            )
            MenuItem(text = "Back", selected = false, onClick = onClose)
        }
    }
}

@Composable
private fun PhoneStep(
    state: SetupUiState,
    accounts: Accounts,
    session: Session?,
    firstFocus: FocusRequester,
    vm: SetupViewModel,
    onClose: () -> Unit,
) {
    val manage = state.mode == SetupMode.Manage
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.Top) {
        val url = state.qrUrl
        if (url != null) QrImage(url, Modifier.size(250.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "1. Open the camera on your phone",
                "2. Point it at this code and tap the link",
                "3. Follow the steps on your phone",
            ).forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = AppColors.TextPrimary) }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    state.phoneConnected -> "📱 Phone connected" + (state.phoneActivity?.let { " · $it" } ?: "")
                    else -> "Waiting for your phone… It needs to be on the same Wi-Fi as this TV."
                },
                fontSize = 14.sp,
                color = if (state.phoneConnected) AppColors.Accent else AppColors.TextSecondary,
            )
            val connected = summary(accounts, session)
            if (connected.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(connected.lines().joinToString("\n") { "✓ $it" }, fontSize = 13.sp, color = AppColors.TextSecondary)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (manage) {
            OutlinedButton(onClick = vm::back, modifier = Modifier.focusRequester(firstFocus)) { Text("Back") }
        } else {
            OutlinedButton(onClick = vm::back, modifier = Modifier.focusRequester(firstFocus)) { Text("Back: set up with the remote") }
            if (summary(accounts, session).isNotEmpty()) Button(onClick = { vm.finish(onClose) }) { Text("Start watching") }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TextStep(qrUrl: String?, qrCaption: String = "Or scan with your phone to type it there", fields: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields()
            // Moving down onto the buttons always lands on the first (main) one, not whichever is nearest.
            val primary = remember { FocusRequester() }
            Row(Modifier.focusProperties { enter = { primary } }.focusGroup()) {
                Row(Modifier.focusRequester(primary), horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
            }
        }
        if (qrUrl != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(190.dp)) {
                QrImage(qrUrl, Modifier.size(170.dp))
                Spacer(Modifier.height(8.dp))
                Text(qrCaption, fontSize = 12.sp, color = AppColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun CodeStep(state: SetupUiState, firstFocus: FocusRequester, vm: SetupViewModel) {
    if (state.plexChoices.isNotEmpty()) {
        state.plexChoices.forEachIndexed { i, choice ->
            val on = choice.machineId in state.plexOn
            MenuItem(
                text = (if (on) "☑  " else "☐  ") + choice.name,
                selected = false,
                trailing = choice.url.substringAfter("://").substringBefore('/'),
                onClick = { vm.togglePlexServer(choice.machineId) },
                modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
        val merge by vm.mergeRows.collectAsStateWithLifecycle()
        MenuItem(
            text = "Combine rows from different servers",
            trailing = if (merge) "On" else "Off",
            selected = false,
            onClick = { vm.setMergeRows(!merge) },
        )
        Text(
            "On: one Continue watching and one Recently added per library, instead of a row for each server.",
            fontSize = 12.sp, color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = vm::confirmPlex, enabled = state.plexOn.isNotEmpty()) {
            Text(if (state.plexOn.size > 1) "Continue with ${state.plexOn.size} servers" else "Continue")
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val url = state.codeUrl?.removePrefix("https://")
            if (state.code != null && url != null) {
                Text("On your phone or computer, go to", color = AppColors.TextSecondary)
                Text(url, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("and enter", color = AppColors.TextSecondary)
                BigCode(state.code)
                Text("Waiting for you to approve…", fontSize = 13.sp, color = AppColors.TextSecondary)
            } else if (state.codeUrl != null) {
                Text("Scan the code with your phone and sign in to Plex.", fontSize = 18.sp, color = AppColors.TextPrimary)
                Text("This TV links itself as soon as you've signed in.", color = AppColors.TextSecondary)
                Text("Waiting for you to sign in…", fontSize = 13.sp, color = AppColors.TextSecondary)
            } else if (state.busy) {
                Text("Getting a code…", color = AppColors.TextSecondary)
            }
            OutlinedButton(onClick = vm::advance, modifier = Modifier.focusRequester(firstFocus)) { Text("Skip") }
        }
        state.codeUrl?.let { QrImage(it, Modifier.size(200.dp)) }
    }
}

@Composable
private fun BigCode(code: String) {
    Text(
        code,
        fontSize = 40.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        color = AppColors.Accent,
        modifier = Modifier.background(AppColors.Background, RoundedCornerShape(8.dp)).padding(horizontal = 18.dp, vertical = 6.dp),
        maxLines = 1, softWrap = false,
    )
}

@Composable
private fun WizardField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    focus: FocusRequester?,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    password: Boolean = false,
    onIme: () -> Unit,
) {
    // TV text box rules: the keyboard opens only when you press OK on the box (not just by landing on it), and
    // Up / Down always leave the box, so the buttons below can be reached with the remote.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    val kbScope = androidx.compose.runtime.rememberCoroutineScope()
    // Keys, codes and addresses: a "password"-type keyboard has no suggestions or autocorrect (the TV keyboard
    // ignores the autocorrect flag on ordinary text). Shown as plain text unless it really is a password.
    val noSuggestions = keyboardType == KeyboardType.Text || keyboardType == KeyboardType.Uri
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { M3Text(label) },
        singleLine = true,
        // Read-only until OK is pressed on it: landing on a box (e.g. moving Down from the one above) must not
        // bring the keyboard up, or the next OK types a letter instead of opening it.
        readOnly = !editing,
        modifier = (if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .fillMaxWidth()
            .typeOnTap { editing = true }
            .onFocusChanged { f ->
                if (f.isFocused && !editing) keyboard?.hide()
                if (!f.isFocused) editing = false
            }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { keyboard?.hide(); editing = false; focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down); true }
                    Key.DirectionUp -> { keyboard?.hide(); editing = false; focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up); true }
                    // Always ours: after Back closed the keyboard, editing was still on, so OK went to the box (and
                    // Enter could submit) instead of opening the keyboard again. Its own Done key still runs the action.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        editing = true
                        kbScope.launch { kotlinx.coroutines.android.awaitFrame(); keyboard?.show() }
                        true
                    }
                    else -> false
                }
            },
        // Passwords: all dots. API keys and tokens: dots except the last 4 characters, so it's clear which key it is
        // (and what you've just typed) without the whole key on screen for anyone in the room, or a photo, to see.
        visualTransformation = when {
            password -> PasswordVisualTransformation()
            Regex("(?i)\\b(api key|token|secret)\\b").containsMatchIn(label) -> MaskAllButLast(4)
            else -> VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (noSuggestions && label.contains("key", ignoreCase = true)) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onAny = { editing = false; keyboard?.hide(); onIme() }),
    )
    // Landing on the box (e.g. when a step opens) must not pop the keyboard up over the screen.
    LaunchedEffect(Unit) { kotlinx.coroutines.android.awaitFrame(); if (!editing) keyboard?.hide() }
}

@Composable
internal fun WizardField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    focus: FocusRequester?,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    onIme: () -> Unit,
    password: Boolean = false,
) = WizardField(value, onValueChange, label, focus, keyboardType, imeAction, password, onIme)

private fun statusFor(item: SetupItem, a: Accounts, session: Session?) = statusText(item, a, session)

private fun summary(a: Accounts, session: Session?): String = SetupItem.entries
    .mapNotNull { item -> statusFor(item, a, session)?.let { "${item.label}: $it" } }
    .joinToString("\n")

internal fun titleFor(step: SetupStep, mode: SetupMode) = when (step) {
    SetupStep.Phone -> if (mode == SetupMode.Manage) "Set up on your phone" else "Welcome to Viewarr"
    SetupStep.Welcome -> "Welcome"
    SetupStep.Choose -> if (mode == SetupMode.Manage) "Accounts & sources" else "Set up Viewarr"
    SetupStep.Server -> "Live TV: your server or playlist"
    SetupStep.SignIn -> "Sign in"
    SetupStep.Tmdb -> "Connect TMDB"
    SetupStep.Trakt -> "Sign in to Trakt"
    SetupStep.Plex -> "Link Plex"
    SetupStep.Stremio -> "Add addons"
    SetupStep.Jellyfin -> "Connect Jellyfin"
    SetupStep.Emby -> "Connect Emby"
    SetupStep.Vod -> "IPTV films & series"
    SetupStep.Seerr -> "Connect Seerr"
    SetupStep.Radarr -> "Connect Radarr"
    SetupStep.Sonarr -> "Connect Sonarr"
    SetupStep.Music -> "Add music?"
    SetupStep.Navidrome -> "Connect Navidrome"
    SetupStep.Mdblist -> "MDBList ratings"
    SetupStep.Done -> "You're all set"
}

internal fun bodyFor(state: SetupUiState) = when (state.step) {
    SetupStep.Phone -> "Scan the code to set everything up on your phone: live TV, films and shows, and the accounts that go with them. " +
        "Typing passwords and links there is much easier than with the remote."
    SetupStep.Welcome -> "Let's connect this TV to your services. It only takes a few minutes."
    SetupStep.Choose -> if (state.mode == SetupMode.Manage) "Choose a service to connect, change or check."
    else if (true) "Pick each service you use and connect it, one at a time. Live TV works with Dispatcharr (found by itself), an IPTV login or an M3U playlist. " +
        "Or set everything up from your phone. When you're done, choose Start watching."
    else "Tick everything you use. Movies & Shows need TMDB, so it's added automatically when you pick a film or TV source."
    SetupStep.Server -> "Dispatcharr: the address you open it at in a browser, for example 192.168.1.50:9191 (9191 is tried if you leave out the port). " +
        "No Dispatcharr? Type your IPTV provider's server address from their welcome email (Xtream Codes / XC login), or paste an M3U playlist link. " +
        "Long links are easier from your phone (Set up on your phone)."
    SetupStep.SignIn -> if (state.xc) "That isn't a Dispatcharr server, so Viewarr will sign in to it as an IPTV provider (Xtream Codes). " +
        "Use the username and password from your provider. You'll get channels, the guide, catch-up and the provider's films and series; " +
        "recordings need Dispatcharr." else if (state.useKey) "Found Dispatcharr ${state.serverVersion} at ${state.serverUrl}. Enter your API key: in Dispatcharr, " +
        "open Users, edit your user and copy the API Key (don't press Regenerate). Long keys are easier to paste from the phone setup."
        else "Found Dispatcharr ${state.serverVersion} at ${state.serverUrl}. Use your Dispatcharr website login, not the XC password your IPTV apps use. " +
        "The password isn't stored on this TV."
    SetupStep.Tmdb -> "Your free TMDB API key is at themoviedb.org → Settings → API. Long keys are easier to type on your phone."
    SetupStep.Trakt -> "Trakt keeps your watchlist and history in sync with your other apps."
    SetupStep.Plex -> "Link this TV to your Plex account. Viewarr then plays straight from your Plex server."
    SetupStep.Stremio -> "Paste the manifest link from your addon's configure page (for AIOStreams, the 'Copy manifest URL' button)."
    SetupStep.Jellyfin -> "Viewarr looks for Jellyfin on your network. Then approve it with Quick Connect (no password), or sign in."
    SetupStep.Emby -> "Viewarr looks for Emby on your network. Then sign in with your Emby username and password."
    SetupStep.Vod -> "Films and series from your IPTV provider, served through Dispatcharr."
    SetupStep.Mdblist -> "Optional: a free MDBList key adds IMDb, Rotten Tomatoes, Metacritic and Letterboxd ratings to every film and show. " +
        "Sign in at mdblist.com, open Preferences → API access, and copy your API key."
    SetupStep.Radarr -> "For whoever runs the server. Your Radarr address (for example 192.168.1.50:7878) and its API key from Radarr → Settings → General. The key is long: the phone setup is easier. The Requests page then shows film downloads as Radarr has them, what's stuck and why, and can search again or take a download off."
    SetupStep.Sonarr -> "For whoever runs the server. Your Sonarr address (for example 192.168.1.50:8989) and its API key from Sonarr → Settings → General. The key is long: the phone setup is easier. The Requests page then lists your shows' downloads as Sonarr has them, what's stuck and why, and can search again or take a download off."
    SetupStep.Seerr -> "Your Seerr address (for example 192.168.1.50:5055), then either its API key from Seerr → Settings → General (the key is long: the phone setup is easier; it acts as Seerr's admin) or, leaving the key empty, a Seerr user name and password, to request as that person. Seerr signs a user out after about a month."
    SetupStep.Music -> "A Music section with your albums, artists and playlists, a visualiser while it plays, and music in search. It's off unless you turn it on here: then choose which servers' music to use, and add Navidrome if you have it."
    SetupStep.Navidrome -> "Viewarr looks for Navidrome on your network (port 4533). Then your username and password; only a secure token is kept, never the password."
    SetupStep.Done -> "Everything you connected is ready. You can change any of it in Settings → Accounts & sources."
}

/** A key shown as dots except its last [keep] characters ("••••••••3f9a"). */
internal class MaskAllButLast(private val keep: Int) : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val n = text.length
        val shown = if (n <= keep) text.text else "\u2022".repeat(n - keep) + text.text.takeLast(keep)
        return androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(shown), androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}
