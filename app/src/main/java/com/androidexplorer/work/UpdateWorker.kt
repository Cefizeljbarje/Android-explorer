package com.androidexplorer.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.androidexplorer.ExplorerApp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.UpdateMode
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** Občasno preveri izdaje in novo različico glede na nastavitve namesti ali o njej obvesti. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as ExplorerApp
        val mode = app.settings.current.updateMode
        if (mode == UpdateMode.OFF) return Result.success()
        val updater = app.updater
        try {
            val info = updater.check() ?: return Result.success()
            if (info.versionCode == updater.skippedVersion) return Result.success()
            // Ko je aplikacija odprta, novo različico pokaže sama.
            if (app.inForeground) return Result.success()
            if (mode == UpdateMode.AUTO) {
                val apk = updater.download(info)
                // Namestitev zapre aplikacijo, zato ne sme prekiniti opravil ali zavreči neshranjenega besedila.
                val idle = !app.inForeground && !app.tasks.busy && !app.unsavedChanges
                if (idle && updater.supportsSilentInstall && updater.canInstall()) {
                    updater.install(apk)
                    return Result.success()
                }
            }
            if (!app.inForeground) Notifications.update(app, "Nova različica ${info.versionName}",
                if (mode == UpdateMode.AUTO) "Prenesena je in pripravljena za namestitev." else "Tapnite za ogled in namestitev.",
                Notifications.openApp(app, showUpdate = true))
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val NAME = "updates"

        fun schedule(context: Context, s: AppSettings) {
            val wm = WorkManager.getInstance(context)
            if (s.updateMode == UpdateMode.OFF) { wm.cancelUniqueWork(NAME); return }
            val net = if (s.updateWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            wm.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                    .setInitialDelay(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(net).setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        }
    }
}
