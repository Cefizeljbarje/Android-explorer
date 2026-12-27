package com.androidexplorer.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Google Drive vir prek REST API v3. Pot = ID datoteke. */
class DriveSource(private val auth: DriveAuth) : FileSource {
    override val id = ID
    override val displayName = "Google Drive"
    override val rootPath = ROOT
    override val isRemote = true

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private data class Meta(val name: String, val parent: String?)
    private val cache = ConcurrentHashMap<String, Meta>().apply {
        put(ROOT, Meta("Moj Drive", null))
        put(SHARED, Meta("Deljeno z mano", null))
        put(STARRED, Meta("Z zvezdico", null))
    }

    private val api = "https://www.googleapis.com/drive/v3"
    private val upApi = "https://www.googleapis.com/upload/drive/v3"
    private val fields = "id,name,mimeType,size,modifiedTime,parents,starred"
    private val json = "application/json; charset=utf-8".toMediaType()

    private suspend fun exec(build: (Request.Builder) -> Request.Builder): Response = withContext(Dispatchers.IO) {
        var token = auth.token()
        var resp = http.newCall(build(Request.Builder()).header("Authorization", "Bearer $token").build()).execute()
        if (resp.code == 401) {
            resp.close()
            token = auth.token(forceRefresh = true)
            resp = http.newCall(build(Request.Builder()).header("Authorization", "Bearer $token").build()).execute()
        }
        if (!resp.isSuccessful) {
            val body = resp.body?.string().orEmpty()
            resp.close()
            val msg = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault(body.take(200))
            throw IOException("Drive napaka ${resp.code}: $msg")
        }
        resp
    }

    private suspend fun execJson(build: (Request.Builder) -> Request.Builder): JSONObject =
        exec(build).use { r -> JSONObject(r.body?.string().orEmpty().ifEmpty { "{}" }) }

    private fun toVFile(o: JSONObject, parentHint: String?): VFile {
        val mime = o.optString("mimeType")
        val parents = o.optJSONArray("parents")
        val parent = parentHint ?: parents?.optString(0)
        val id = o.getString("id")
        val name = o.optString("name")
        cache[id] = Meta(name, parents?.optString(0) ?: parentHint)
        return VFile(
            source = ID, path = id, name = name, isDirectory = mime == FOLDER_MIME,
            size = o.optString("size").toLongOrNull() ?: 0L,
            modified = o.optString("modifiedTime").takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
            mime = mime, parent = parent,
        )
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private suspend fun query(q: String, parentHint: String?, limit: Int = Int.MAX_VALUE): List<VFile> {
        val out = ArrayList<VFile>()
        var pageToken: String? = null
        do {
            val url = "$api/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter("fields", "nextPageToken,files($fields)")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
                .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                .build()
            val o = execJson { it.url(url) }
            val arr = o.optJSONArray("files") ?: JSONArray()
            for (i in 0 until arr.length()) out += toVFile(arr.getJSONObject(i), parentHint)
            pageToken = o.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (pageToken != null && out.size < limit)
        return out
    }

    override suspend fun list(path: String): List<VFile> = when (path) {
        SHARED -> query("sharedWithMe = true and trashed = false", null)
        STARRED -> query("starred = true and trashed = false", null)
        else -> query("'${esc(path)}' in parents and trashed = false", path)
    }

    override suspend fun stat(path: String): VFile? = runCatching {
        toVFile(execJson { it.url("$api/files/$path?fields=$fields&supportsAllDrives=true") }, null)
    }.getOrNull()

    override suspend fun mkdir(parent: String, name: String): VFile {
        val body = JSONObject().put("name", name).put("mimeType", FOLDER_MIME).put("parents", JSONArray().put(realParent(parent)))
        return toVFile(execJson { it.url("$api/files?fields=$fields&supportsAllDrives=true").post(body.toString().toRequestBody(json)) }, parent)
    }

    private fun realParent(p: String) = if (p == SHARED || p == STARRED) ROOT else p

    /** Brisanje premakne datoteko v koš Google Drive. */
    override suspend fun delete(file: VFile) {
        val body = JSONObject().put("trashed", true).toString().toRequestBody(json)
        exec { it.url("$api/files/${file.path}?supportsAllDrives=true").patch(body) }.close()
    }

    override suspend fun rename(file: VFile, newName: String): VFile {
        val body = JSONObject().put("name", newName).toString().toRequestBody(json)
        return toVFile(execJson { it.url("$api/files/${file.path}?fields=$fields&supportsAllDrives=true").patch(body) }, file.parent)
    }

    override suspend fun move(file: VFile, destParent: String): VFile? {
        val dest = realParent(destParent)
        val url = "$api/files/${file.path}".toHttpUrl().newBuilder()
            .addQueryParameter("addParents", dest)
            .apply { file.parent?.takeIf { it != SHARED && it != STARRED }?.let { addQueryParameter("removeParents", it) } }
            .addQueryParameter("fields", fields)
            .addQueryParameter("supportsAllDrives", "true")
            .build()
        return toVFile(execJson { it.url(url).patch("{}".toRequestBody(json)) }, dest)
    }

    override suspend fun copyWithin(file: VFile, destParent: String, newName: String): VFile? {
        if (file.isDirectory) return null
        val body = JSONObject().put("name", newName).put("parents", JSONArray().put(realParent(destParent)))
        return toVFile(execJson { it.url("$api/files/${file.path}/copy?fields=$fields&supportsAllDrives=true").post(body.toString().toRequestBody(json)) }, destParent)
    }

    override suspend fun openInput(file: VFile): InputStream {
        val export = EXPORTS[file.mime]
        val url: HttpUrl = if (export != null) {
            "$api/files/${file.path}/export".toHttpUrl().newBuilder().addQueryParameter("mimeType", export.first).build()
        } else {
            "$api/files/${file.path}".toHttpUrl().newBuilder().addQueryParameter("alt", "media")
                .addQueryParameter("supportsAllDrives", "true").build()
        }
        val resp = exec { it.url(url) }
        val body = resp.body ?: throw IOException("Prazen odgovor")
        return object : FilterInputStream(body.byteStream()) {
            override fun close() { runCatching { super.close() }; resp.close() }
        }
    }

    /** Ime, pod katerim se datoteka shrani lokalno (Google Dokumenti se izvozijo). */
    fun localName(file: VFile): String {
        val export = EXPORTS[file.mime] ?: return file.name
        return if (file.name.endsWith(".${export.second}")) file.name else "${file.name}.${export.second}"
    }

    private class StreamBody(private val input: InputStream, private val type: MediaType?, private val len: Long, private val progress: (Long) -> Unit) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = if (len > 0) len else -1
        override fun writeTo(sink: BufferedSink) {
            copyStream(input, sink.outputStream(), progress)
        }
    }

    private suspend fun resumable(sessionReq: (Request.Builder) -> Request.Builder, input: InputStream, size: Long, mime: String, progress: (Long) -> Unit, parentHint: String?): VFile {
        val location = exec(sessionReq).use { it.header("Location") } ?: throw IOException("Drive ni vrnil naslova za nalaganje")
        val body = StreamBody(input, mime.toMediaType(), size, progress)
        // Nalaganje vsebine na URL seje (žeton je že vključen v seji, a ga pošljemo še enkrat).
        val r = exec { it.url(location).put(body) }
        return r.use { toVFile(JSONObject(it.body?.string().orEmpty()), parentHint) }
    }

    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile {
        val mime = MimeUtil.mimeOf(name)
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(realParent(parent)))
        return resumable({
            it.url("$upApi/files?uploadType=resumable&fields=$fields&supportsAllDrives=true")
                .header("X-Upload-Content-Type", mime)
                .apply { if (size > 0) header("X-Upload-Content-Length", size.toString()) }
                .post(meta.toString().toRequestBody(json))
        }, input, size, mime, progress, parent)
    }

    override suspend fun overwrite(file: VFile, input: InputStream, size: Long, progress: (Long) -> Unit): VFile {
        val mime = file.mime ?: MimeUtil.mimeOf(file.name)
        return resumable({
            it.url("$upApi/files/${file.path}?uploadType=resumable&fields=$fields&supportsAllDrives=true")
                .header("X-Upload-Content-Type", mime)
                .patch("{}".toRequestBody(json))
        }, input, size, mime, progress, file.parent)
    }

    override suspend fun search(path: String, query: String, limit: Int): List<VFile> =
        query("name contains '${esc(query)}' and trashed = false", null, limit).take(limit)

    override fun crumbs(path: String): List<Crumb> {
        val out = ArrayList<Crumb>()
        var cur: String? = path
        var guard = 0
        while (cur != null && guard++ < 50) {
            val m = cache[cur]
            out += Crumb(cur, m?.name ?: "…")
            if (cur == ROOT || cur == SHARED || cur == STARRED) break
            cur = m?.parent
        }
        if (out.lastOrNull()?.path !in setOf(ROOT, SHARED, STARRED)) out += Crumb(ROOT, cache[ROOT]!!.name)
        return out.reversed()
    }

    override fun parentOf(path: String): String? =
        if (path == ROOT || path == SHARED || path == STARRED) null else cache[path]?.parent ?: ROOT

    override fun childPath(parent: String, name: String): String = parent

    override suspend fun storageInfo(): StorageInfo? = runCatching {
        val q = execJson { it.url("$api/about?fields=storageQuota") }.getJSONObject("storageQuota")
        StorageInfo(q.optString("limit").toLongOrNull() ?: 0L, q.optString("usage").toLongOrNull() ?: 0L)
    }.getOrNull()

    companion object {
        const val ID = "drive"
        const val ROOT = "root"
        const val SHARED = "@shared"
        const val STARRED = "@starred"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        val EXPORTS = mapOf(
            "application/vnd.google-apps.document" to ("application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx"),
            "application/vnd.google-apps.spreadsheet" to ("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx"),
            "application/vnd.google-apps.presentation" to ("application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx"),
            "application/vnd.google-apps.drawing" to ("image/png" to "png"),
        )
    }
}
