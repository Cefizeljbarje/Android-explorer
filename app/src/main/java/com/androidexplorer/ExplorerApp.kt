package com.androidexplorer

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.androidexplorer.data.BookmarkStore
import com.androidexplorer.data.ConnectionStore
import com.androidexplorer.data.SettingsStore
import com.androidexplorer.fs.DriveAuth
import com.androidexplorer.fs.SourceRegistry
import com.androidexplorer.fs.TaskManager
import com.androidexplorer.fs.TrashManager
import com.androidexplorer.util.ApkIcon
import com.androidexplorer.util.ApkIconFetcher
import com.androidexplorer.util.PdfThumbFetcher
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import java.io.File
import com.androidexplorer.util.UpdateManager
import com.androidexplorer.work.Notifications
import com.androidexplorer.work.TaskService
import com.androidexplorer.work.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

class ExplorerApp : Application(), ImageLoaderFactory {
    lateinit var settings: SettingsStore
    lateinit var connections: ConnectionStore
    lateinit var bookmarks: BookmarkStore
    lateinit var registry: SourceRegistry
    lateinit var tasks: TaskManager
    lateinit var updater: UpdateManager

    private var startedActivities = 0
    /** Ali uporabnik aplikacijo trenutno vidi. */
    val inForeground get() = startedActivities > 0
    /** Urejevalnik ima neshranjene spremembe; takrat se aplikacija ne sme posodobiti v ozadju. */
    @Volatile var unsavedChanges = false

    override fun onCreate() {
        super.onCreate()
        // Ostanki začasnih kopij, če je sistem aplikacijo ustavil med odpiranjem dokumenta.
        File(cacheDir, "pdf").deleteRecursively()
        settings = SettingsStore(this)
        connections = ConnectionStore(this)
        bookmarks = BookmarkStore(this)
        registry = SourceRegistry(this, connections, settings, DriveAuth(this), TrashManager())
        tasks = TaskManager(registry) { TaskService.start(this) }
        updater = UpdateManager(this)
        Notifications.createChannels(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { startedActivities++ }
            override fun onActivityStopped(a: Activity) { startedActivities-- }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            settings.state.distinctUntilChangedBy { it.updateMode to it.updateWifiOnly }.collect { s ->
                runCatching { UpdateWorker.schedule(this@ExplorerApp, s) }
            }
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(VideoFrameDecoder.Factory()); add(ApkIcon.CacheKey); add(ApkIconFetcher.Factory(this@ExplorerApp))
            add(PdfThumbFetcher.Factory()); add(SvgDecoder.Factory())
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
