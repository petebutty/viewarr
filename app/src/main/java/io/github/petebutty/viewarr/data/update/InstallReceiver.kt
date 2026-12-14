package io.github.petebutty.viewarr.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Android's answers about an install (an update, or a plugin being installed or removed): shows its confirmation screen when needed, reports failures. */
@AndroidEntryPoint
class InstallReceiver : BroadcastReceiver() {
    @Inject lateinit var updates: UpdateManager
    @Inject lateinit var plugins: io.github.petebutty.viewarr.data.plugins.PluginManager

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        // A plugin's install or removal (Settings → Plugins) answers here too, marked with which plugin.
        val plugin = intent.getStringExtra(io.github.petebutty.viewarr.data.plugins.PluginManager.EXTRA_PLUGIN)
        if (plugin != null) plugins.onResult(plugin, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        else updates.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
