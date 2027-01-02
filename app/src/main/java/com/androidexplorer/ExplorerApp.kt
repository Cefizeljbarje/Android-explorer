package com.androidexplorer

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.decode.VideoFrameDecoder
import com.androidexplorer.data.BookmarkStore
import com.androidexplorer.data.ConnectionStore
import com.androidexplorer.data.SettingsStore
import com.androidexplorer.fs.DriveAuth
import com.androidexplorer.fs.SourceRegistry
import com.androidexplorer.fs.TaskManager
import com.androidexplorer.fs.TrashManager
import com.androidexplorer.util.ApkIconFetcher
import com.androidexplorer.util.PdfThumbFetcher
import java.io.File

class ExplorerApp : Application(), ImageLoaderFactory {
    lateinit var settings: SettingsStore
    lateinit var connections: ConnectionStore
    lateinit var bookmarks: BookmarkStore
    lateinit var registry: SourceRegistry
    lateinit var tasks: TaskManager

    override fun onCreate() {
        super.onCreate()
        // Ostanki začasnih kopij, če je sistem aplikacijo ustavil med odpiranjem dokumenta.
        File(cacheDir, "pdf").deleteRecursively()
        settings = SettingsStore(this)
        connections = ConnectionStore(this)
        bookmarks = BookmarkStore(this)
        registry = SourceRegistry(this, connections, settings, DriveAuth(this), TrashManager())
        tasks = TaskManager(registry)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(PdfThumbFetcher.Factory())
            add(ApkIconFetcher.Factory())
            add(VideoFrameDecoder.Factory())
            add(SvgDecoder.Factory())
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
