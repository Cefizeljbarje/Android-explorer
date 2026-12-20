package com.androidexplorer

import android.app.Application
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

class ExplorerApp : Application(), ImageLoaderFactory {
    lateinit var settings: SettingsStore
    lateinit var connections: ConnectionStore
    lateinit var bookmarks: BookmarkStore
    lateinit var registry: SourceRegistry
    lateinit var tasks: TaskManager

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        connections = ConnectionStore(this)
        bookmarks = BookmarkStore(this)
        registry = SourceRegistry(this, connections, settings, DriveAuth(this), TrashManager())
        tasks = TaskManager(registry)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(VideoFrameDecoder.Factory()) }
        .crossfade(true)
        .build()
}
