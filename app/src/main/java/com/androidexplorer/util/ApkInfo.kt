package com.androidexplorer.util

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.core.content.pm.PackageInfoCompat
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options

/** Model za Coil: ikona aplikacije iz datoteke APK. */
data class ApkIcon(val path: String, val modified: Long) {
    object CacheKey : Keyer<ApkIcon> {
        override fun key(data: ApkIcon, options: Options) = "apk:${data.path}:${data.modified}"
    }
}

data class ApkInfo(val label: String, val packageName: String, val version: String, val installedVersion: String?)

private fun archiveInfo(context: Context, path: String): Pair<android.content.pm.PackageInfo, ApplicationInfo>? {
    val info = context.packageManager.getPackageArchiveInfo(path, 0) ?: return null
    val app = info.applicationInfo ?: return null
    app.sourceDir = path; app.publicSourceDir = path
    return info to app
}

fun readApkInfo(context: Context, path: String): ApkInfo? = runCatching {
    val pm = context.packageManager
    val (info, app) = archiveInfo(context, path) ?: return null
    val installed = runCatching { pm.getPackageInfo(info.packageName, 0).versionName }.getOrNull()
    ApkInfo(app.loadLabel(pm).toString(), info.packageName, "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})", installed)
}.getOrNull()

class ApkIconFetcher(private val context: Context, private val data: ApkIcon) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val (_, app) = archiveInfo(context, data.path) ?: return null
        return DrawableResult(app.loadIcon(context.packageManager), isSampled = false, dataSource = DataSource.DISK)
    }

    class Factory(private val context: Context) : Fetcher.Factory<ApkIcon> {
        override fun create(data: ApkIcon, options: Options, imageLoader: ImageLoader): Fetcher = ApkIconFetcher(context, data)
    }
}
