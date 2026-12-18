package io.github.petebutty.viewarr.ui.launcher

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.Text
import io.github.petebutty.viewarr.ui.common.AppPill
import io.github.petebutty.viewarr.ui.common.FocusCard
import io.github.petebutty.viewarr.ui.common.PopupPanel
import io.github.petebutty.viewarr.ui.common.PopupTitle
import io.github.petebutty.viewarr.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The box's own notifications in Previewarr (2026-12-16): what Android and the other apps on the box post (an update,
 * storage running low, a finished download), which a TV's own home screen mostly hides. A bell by the clock while
 * there are any; behind it a list: OK opens what one points to, hold OK dismisses it, Clear all.
 *
 * Android only hands them to an app given "notification access" (once, in the box's settings; many TV boxes have no
 * page for it, so the panel also says the adb command). What they say can be private: it's held in memory only while
 * the app runs, and never written down, logged, reported or synced.
 */
internal object BoxNotifications {
    class Note(val key: String, val pkg: String, val app: String, val title: String, val text: String, val at: Long, val clearable: Boolean, val opens: PendingIntent?)

    val notes = MutableStateFlow<List<Note>>(emptyList())
    var open by mutableStateOf(false)
    @Volatile internal var service: BoxNotificationService? = null

    /** Whether Android lets Previewarr see them. */
    fun allowed(c: Context): Boolean =
        android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().split(':').any { it.startsWith(c.packageName + "/") }

    /** The one line that allows it from a computer, for boxes with no settings page for it. */
    fun adbLine(c: Context) = "adb shell cmd notification allow_listener ${c.packageName}/${BoxNotificationService::class.java.name}"

    /** Android's own page for it; false when the box has none. */
    fun openSettings(c: Context): Boolean = runCatching {
        c.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    fun dismiss(n: Note) { runCatching { service?.cancelNotification(n.key) } }
    fun clearAll() { runCatching { service?.cancelAllNotifications() } }
    /**
     * Opens what the notification points to; true if it did. Only then is it cleared (one with nothing to open was
     * deleted anyway). (Android 14 on: let the app's own page start from here, as the launcher on screen.)
     */
    private fun follow(c: Context, n: Note): Boolean {
        val pi = n.opens ?: return false
        val sent = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val o = android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(c, 0, null, null, null, null, o.toBundle())
            } else pi.send()
        }.isSuccess
        if (sent && n.clearable) dismiss(n)
        return sent
    }

    /**
     * Closes the panel with the highlight on the sliders button: the bell it was opened from goes once there are no
     * notifications, and Quick settings' chip went with the strip, so nothing on the home screen was highlighted.
     */
    fun close() { open = false; runCatching { QuickSettings.button.requestFocus() } }

    internal fun noteOf(c: Context, s: StatusBarNotification): Note? {
        if (s.packageName == c.packageName) return null
        val n = s.notification ?: return null
        // Not the ones that only say something is running (a download service, "USB debugging connected", what's
        // playing), nor a group's heading (its members are listed themselves).
        if (s.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (n.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        val app = runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(s.packageName, 0)).toString() }.getOrDefault(s.packageName)
        return Note(s.key, s.packageName, app, title.take(120), text.take(400), s.postTime, s.isClearable, n.contentIntent)
    }

    @Composable
    fun Panel() {
        val c = androidx.compose.ui.platform.LocalContext.current
        val list by notes.collectAsState()
        val ok = remember(open) { allowed(c) }
        val first = remember { FocusRequester() }
        // (Also when the highlighted one goes, dismissed or cleared: nothing in the panel was highlighted.)
        var inside by remember { mutableStateOf(false) }
        LaunchedEffect(list.size, ok) { awaitFrame(); awaitFrame(); if (!inside) runCatching { first.requestFocus() } }
        PopupPanel(onClose = ::close, width = 620.dp, modifier = Modifier.onFocusChanged { inside = it.hasFocus }) {
            if (!ok) {
                PopupTitle("Notifications", "Android only shows an app the box's notifications once it's been allowed to see them. Allow Previewarr in the box's settings; if the box has no page for it, run this once from a computer:")
                Text(adbLine(c), fontSize = 12.sp, color = AppColors.TextPrimary, modifier = Modifier.padding(bottom = 12.dp))
                AppPill("Open the box's settings", selected = false, modifier = Modifier.focusRequester(first), onClick = {
                    if (!openSettings(c)) android.widget.Toast.makeText(c, "This box has no page for it: use the adb line", android.widget.Toast.LENGTH_LONG).show()
                    close()
                })
                return@PopupPanel
            }
            PopupTitle("Notifications", if (list.isEmpty()) "Nothing just now." else "OK opens one; hold OK dismisses it.")
            if (list.isEmpty()) { AppPill("Close", selected = false, modifier = Modifier.focusRequester(first), onClick = ::close); return@PopupPanel }
            AppPill("Clear all", selected = false, modifier = Modifier.focusRequester(first), onClick = { clearAll() })
            Column(Modifier.padding(top = 10.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { n ->
                    FocusCard(onClick = { if (follow(c, n)) close() else android.widget.Toast.makeText(c, "This one has nothing to open", android.widget.Toast.LENGTH_SHORT).show() }, onLongClick = { dismiss(n) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), containerColor = AppColors.Panel) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val icon = remember(n.pkg) { runCatching { c.packageManager.getApplicationIcon(n.pkg).toBitmap(72, 72).asImageBitmap() }.getOrNull() }
                            icon?.let { androidx.compose.foundation.Image(it, null, modifier = Modifier.size(30.dp)) }
                            Column(Modifier.weight(1f)) {
                                Text(listOf(n.app, ago(n.at)).joinToString("  ·  "), fontSize = 11.sp, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (n.title.isNotEmpty()) Text(n.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (n.text.isNotEmpty()) Text(n.text, fontSize = 13.sp, color = AppColors.TextPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun ago(at: Long): String {
        val m = ((System.currentTimeMillis() - at) / 60_000).coerceAtLeast(0)
        return when { m < 1 -> "now"; m < 60 -> "$m min ago"; m < 1_440 -> "${m / 60} h ago"; else -> "${m / 1_440} d ago" }
    }
}

/** Android's hand-over of the box's notifications, once Previewarr is allowed (BoxNotifications). */
class BoxNotificationService : NotificationListenerService() {
    private fun reread() {
        val all = runCatching { activeNotifications }.getOrNull().orEmpty()
        BoxNotifications.notes.value = all.mapNotNull { BoxNotifications.noteOf(this, it) }.sortedByDescending { it.at }
    }

    override fun onListenerConnected() { BoxNotifications.service = this; reread() }
    override fun onListenerDisconnected() { if (BoxNotifications.service === this) BoxNotifications.service = null; BoxNotifications.notes.value = emptyList() }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val known = sbn?.key?.let { k -> BoxNotifications.notes.value.any { it.key == k } } ?: true
        reread()
        // A card for a new one, where that's switched on (Settings → Notifications; off to start, like every kind).
        if (!known && io.github.petebutty.viewarr.ui.common.Notify.box) BoxNotifications.notes.value.firstOrNull { it.key == sbn?.key }?.let { n ->
            io.github.petebutty.viewarr.ui.common.AlertBanner.show(listOf(n.app, n.title.ifEmpty { n.text }).joinToString(": ").take(140))
        }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = reread()
}
