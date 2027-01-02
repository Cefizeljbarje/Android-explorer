package com.androidexplorer.util

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import java.io.File

/** Sličica prve strani dokumenta PDF. */
class PdfThumbFetcher(private val file: File, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(0).use { p ->
                    val w = 200
                    val h = (w.toFloat() * p.height / p.width).toInt().coerceIn(1, 800)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return DrawableResult(BitmapDrawable(options.context.resources, bmp), true, DataSource.DISK)
                }
            }
        }
    }
    class Factory : Fetcher.Factory<File> {
        override fun create(data: File, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.extension.equals("pdf", true)) PdfThumbFetcher(data, options) else null
    }
}

/** Ikona aplikacije iz datoteke APK. */
class ApkIconFetcher(private val file: File, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val pm = options.context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, 0)?.applicationInfo ?: return null
        info.sourceDir = file.path
        info.publicSourceDir = file.path
        return DrawableResult(info.loadIcon(pm), false, DataSource.DISK)
    }
    class Factory : Fetcher.Factory<File> {
        override fun create(data: File, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.extension.equals("apk", true)) ApkIconFetcher(data, options) else null
    }
}
