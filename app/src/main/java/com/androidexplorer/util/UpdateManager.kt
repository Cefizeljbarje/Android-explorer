package com.androidexplorer.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.androidexplorer.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class UpdateInfo(val versionCode: Int, val versionName: String, val notes: String, val apkUrl: String, val size: Long)

/**
 * Samodejne posodobitve iz GitHub Releases.
 * CI ob vsakem pushu na main objavi izdajo z oznako "build-N" in priloženim APK-jem.
 */
class UpdateManager(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    val currentVersion: Int get() = BuildConfig.VERSION_CODE
    val currentName: String get() = BuildConfig.VERSION_NAME

    var lastCheck: Long
        get() = prefs.getLong("lastCheck", 0)
        private set(v) { prefs.edit().putLong("lastCheck", v).apply() }

    var skippedVersion: Int
        get() = prefs.getInt("skipped", 0)
        set(v) { prefs.edit().putInt("skipped", v).apply() }

    /** Ali je čas za samodejno preverjanje (največ enkrat na 12 ur). */
    fun shouldAutoCheck() = System.currentTimeMillis() - lastCheck > 12 * 60 * 60 * 1000L

    /** Vrne podatke o novejši različici ali null, če je nameščena zadnja. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = http.newCall(req).execute().use { r ->
            when {
                r.code == 404 -> throw IOException("Ni objavljenih izdaj ali pa je repozitorij zaseben")
                !r.isSuccessful -> throw IOException("GitHub je vrnil napako ${r.code}")
                else -> r.body?.string().orEmpty()
            }
        }
        lastCheck = System.currentTimeMillis()
        val o = JSONObject(body)
        val tag = o.optString("tag_name")
        val code = tag.substringAfterLast('-').toIntOrNull() ?: return@withContext null
        val assets = o.optJSONArray("assets") ?: return@withContext null
        var url: String? = null
        var size = 0L
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); size = a.optLong("size"); break }
        }
        if (url == null || code <= currentVersion) null
        else UpdateInfo(code, o.optString("name").ifBlank { "1.0.$code" }, o.optString("body"), url, size)
    }

    /** Prenese APK v predpomnilnik in sproti poroča napredek (0..1). */
    suspend fun download(info: UpdateInfo, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "Raziskovalec-${info.versionCode}.apk")
        http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Prenos ni uspel (${r.code})")
            val body = r.body ?: throw IOException("Prazen odgovor")
            val total = body.contentLength().takeIf { it > 0 } ?: info.size
            body.byteStream().use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf); if (n < 0) break
                        os.write(buf, 0, n); done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
        }
        out
    }

    /** Ali sme aplikacija nameščati APK-je (Android 8+ zahteva dovoljenje). */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** Odpre sistemski namestitveni program za preneseni APK. */
    fun install(apk: File) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(FileOpener.uriFor(context, apk), "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
