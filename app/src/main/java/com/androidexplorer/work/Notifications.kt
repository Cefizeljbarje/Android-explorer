package com.androidexplorer.work

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.androidexplorer.MainActivity
import com.androidexplorer.R

object Notifications {
    const val CHANNEL_TASKS = "tasks"
    const val CHANNEL_UPDATES = "updates"
    const val ID_TASKS = 1
    const val ID_UPDATE = 2
    /** MainActivity ob tem dodatku pokaže okno za posodobitev. */
    const val EXTRA_SHOW_UPDATE = "showUpdate"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_TASKS, "Opravila", NotificationManager.IMPORTANCE_LOW)
            .apply { description = "Napredek kopiranja, prenosov in stiskanja" })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_UPDATES, "Posodobitve", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "Nove različice aplikacije" })
    }

    fun openApp(context: Context, showUpdate: Boolean = false): PendingIntent = PendingIntent.getActivity(
        context, if (showUpdate) 1 else 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_SHOW_UPDATE, showUpdate),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun update(context: Context, title: String, text: String, intent: PendingIntent) = post(
        context, ID_UPDATE,
        NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(intent).setAutoCancel(true)
            .build(),
    )

    fun post(context: Context, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(id, n)
    }
}
