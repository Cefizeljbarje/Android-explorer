package com.androidexplorer.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import com.androidexplorer.BuildConfig
import com.androidexplorer.work.UpdateReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class UpdateInfo(
    val versionCode: Int, val versionName: String, val notes: String, val apkUrl: String, val size: Long,
    /** SHA-256 priloge, kot ga objavi GitHub (null, če ni na voljo). */
    val sha256: String? = null,
)

/**
 * Samodejne posodobitve iz GitHub Releases.
 * CI ob vsakem pushu na main objavi izdajo z oznako "build-N" in priloženim APK-jem.
 */
class UpdateManager(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val downloadLock = Mutex()

    val currentVersion: Int get() = BuildConfig.VERSION_CODE
    val currentName: String get() = BuildConfig.VERSION_NAME

    var lastCheck: Long
        get() = prefs.getLong("lastCheck", 0)
        private set(v) { prefs.edit().putLong("lastCheck", v).apply() }

    var skippedVersion: Int
        get() = prefs.getInt("skipped", 0)
        set(v) { prefs.edit().putInt("skipped", v).apply() }

    /** Ali je čas za preverjanje ob zagonu (največ enkrat na 6 ur; v ozadju preverja UpdateWorker). */
    fun shouldAutoCheck() = System.currentTimeMillis() - lastCheck > 6 * 60 * 60 * 1000L

    /** Vrne podatke o novejši različici ali null, če je nameščena zadnja. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = http.newCall(req).execute().use { r ->
            when {
                r.code == 404 -> throw IOException("Izdaje niso javno dostopne (repozitorij je zaseben ali brez izdaj)")
                !r.isSuccessful -> throw IOException("GitHub je vrnil napako ${r.code}")
                else -> r.body?.string().orEmpty()
            }
        }
        lastCheck = System.currentTimeMillis()
        parseRelease(body)?.takeIf { it.versionCode > currentVersion }
    }

    private fun fileFor(info: UpdateInfo) = File(File(context.cacheDir, "updates"), "Raziskovalec-${info.versionCode}.apk")

    /** Že prenesen in preverjen APK za to različico ali null. */
    suspend fun downloaded(info: UpdateInfo): File? = withContext(Dispatchers.IO) {
        fileFor(info).takeIf { it.exists() && runCatching { verify(it, info) }.isSuccess }
    }

    /** Prenese APK v predpomnilnik, preveri njegovo pristnost in sproti poroča napredek (0..1). */
    suspend fun download(info: UpdateInfo, progress: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        downloadLock.withLock {
            downloaded(info)?.let { return@withLock it }
            val out = fileFor(info)
            out.parentFile?.apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val tmp = File(out.path + ".part")
            http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Prenos ni uspel (${r.code})")
                val body = r.body ?: throw IOException("Prazen odgovor")
                val total = body.contentLength().takeIf { it > 0 } ?: info.size
                body.byteStream().use { input ->
                    tmp.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf); if (n < 0) break
                            os.write(buf, 0, n); done += n
                            if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                        }
                    }
                }
            }
            try { verify(tmp, info) } catch (e: IOException) { tmp.delete(); throw e }
            if (!tmp.renameTo(out)) throw IOException("Posodobitve ni mogoče shraniti")
            out
        }
    }

    /** Kontrolna vsota, ime paketa in različica se morajo ujemati; podpis preveri sistem ob namestitvi. */
    private fun verify(apk: File, info: UpdateInfo) {
        if (info.sha256 != null) {
            val md = MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            if (md.digest().joinToString("") { "%02x".format(it) } != info.sha256) throw IOException("Kontrolna vsota posodobitve se ne ujema")
        }
        val pkg = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: throw IOException("Preneseni APK je poškodovan")
        if (pkg.packageName != context.packageName || PackageInfoCompat.getLongVersionCode(pkg) <= currentVersion) {
            throw IOException("Preneseni APK ni posodobitev te aplikacije")
        }
    }

    /** Ali sme aplikacija nameščati APK-je (dovoljenje »Nameščanje neznanih aplikacij«). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** Tiha namestitev je mogoča od Androida 12; na starejših sistem vedno zahteva potrditev. */
    val supportsSilentInstall get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * Preda APK sistemu. Od Androida 12 se aplikacija lahko posodobi brez potrditve; če sistem
     * potrditev vseeno zahteva, to sporoči prek [UpdateReceiver].
     */
    suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (supportsSilentInstall) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        // Odstranimo ostanke prejšnjih neuspelih namestitev.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("raziskovalec.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_STATUS)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    companion object {
        /** Prebere odgovor GitHub API; vrne null, če izdaja nima številke gradnje ali APK-ja. */
        fun parseRelease(body: String): UpdateInfo? {
            val o = JSONObject(body)
            val code = o.optString("tag_name").substringAfterLast('-').toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (!a.optString("name").endsWith(".apk")) continue
                val url = a.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: continue
                val sha = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
                val name = o.optString("name").removePrefix("Raziskovalec").trim().ifBlank { "2.0.$code" }
                return UpdateInfo(code, name, o.optString("body").trim(), url, a.optLong("size"), sha)
            }
            return null
        }
    }
}
