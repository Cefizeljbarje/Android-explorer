package com.androidexplorer.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import com.androidexplorer.BuildConfig
import com.androidexplorer.ExplorerApp

/** Sprejme rezultat namestitve posodobitve in po uspešni posodobitvi obvesti uporabnika. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED ->
                Notifications.update(context, "Raziskovalec je posodobljen", "Nameščena je različica ${BuildConfig.VERSION_NAME}.", Notifications.openApp(context))
            ACTION_STATUS -> onStatus(context, intent)
        }
    }

    private fun onStatus(context: Context, intent: Intent) {
        val foreground = (context.applicationContext as ExplorerApp).inForeground
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (foreground) context.startActivity(confirm)
                else Notifications.update(context, "Posodobitev je pripravljena", "Tapnite za potrditev namestitve.",
                    PendingIntent.getActivity(context, 2, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> {
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "različica ni združljiva z nameščeno"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "ni dovolj prostora"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "namestitev je blokirana"
                    else -> intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "neznana napaka"
                }
                if (foreground) Toast.makeText(context, "Posodobitev ni uspela: $reason", Toast.LENGTH_LONG).show()
                else Notifications.update(context, "Posodobitev ni uspela", reason, Notifications.openApp(context, showUpdate = true))
            }
        }
    }

    companion object { const val ACTION_STATUS = "com.androidexplorer.UPDATE_STATUS" }
}
