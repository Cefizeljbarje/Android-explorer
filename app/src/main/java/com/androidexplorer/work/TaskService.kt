package com.androidexplorer.work

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.androidexplorer.ExplorerApp
import com.androidexplorer.R
import com.androidexplorer.fs.TaskState
import com.androidexplorer.util.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Drži aplikacijo pri življenju, dokler tečejo opravila, in kaže njihov napredek v obvestilu. */
class TaskService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val tasks get() = (application as ExplorerApp).tasks
    private var watching = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) tasks.cancelAll()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        // Sistem lahko zažene servis v ozadju zavrne; opravilo takrat teče naprej brez obvestila.
        val ok = runCatching { ServiceCompat.startForeground(this, Notifications.ID_TASKS, build(active()), type) }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }
        if (!watching) {
            watching = true
            scope.launch {
                tasks.tasks.takeWhile { l -> l.any { !it.finished } }.collect {
                    Notifications.post(this@TaskService, Notifications.ID_TASKS, build(active()))
                    delay(500)
                }
                watching = false
                // stopSelf z zadnjim ID-jem servisa ne ustavi, če je medtem prispel nov zagon.
                if (!tasks.busy) {
                    ServiceCompat.stopForeground(this@TaskService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf(lastStartId)
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 omeji trajanje te vrste servisa; po izteku ga je treba takoj ustaviti. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun active() = tasks.tasks.value.filter { !it.finished }

    private fun build(active: List<TaskState>): Notification {
        val t = active.firstOrNull()
        val cancel = PendingIntent.getService(this, 0, Intent(this, TaskService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notifications.CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (active.size > 1) "${active.size} opravil v teku" else t?.title ?: "Opravila")
            .setContentText(if (t != null && t.bytesTotal > 0) "${formatSize(t.bytesDone)} od ${formatSize(t.bytesTotal)}" else t?.current)
            .setProgress(100, ((t?.fraction ?: 0f) * 100).toInt(), t?.fraction == null)
            .setContentIntent(Notifications.openApp(this))
            .addAction(0, if (active.size > 1) "Prekliči vse" else "Prekliči", cancel)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .build()
    }

    companion object {
        private const val ACTION_CANCEL = "cancel"
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, TaskService::class.java)) }
        }
    }
}
