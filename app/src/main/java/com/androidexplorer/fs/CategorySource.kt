package com.androidexplorer.fs

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

enum class Category(val key: String, val title: String) {
    IMAGES("images", "Slike"), VIDEOS("videos", "Videi"), AUDIO("audio", "Glasba"),
    DOCUMENTS("documents", "Dokumenti"), ARCHIVES("archives", "Arhivi"), APKS("apks", "Aplikacije (APK)"),
    DOWNLOADS("downloads", "Prenosi"), RECENT("recent", "Nedavno"), LARGE("large", "Velike datoteke");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/**
 * Navidezni vir, ki prikaže datoteke po kategorijah (MediaStore).
 * Vrnjene datoteke pripadajo viru "local", zato vse operacije delujejo kot običajno.
 */
class CategorySource(private val context: Context, private val local: LocalSource) : FileSource {
    override val id = ID
    override val displayName = "Kategorije"
    override val rootPath = ""
    override val isRemote = false
    override val readOnly = true

    private val docExt = listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "txt", "rtf", "csv", "md", "epub")
    private val archExt = listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

    override suspend fun list(path: String): List<VFile> = withContext(Dispatchers.IO) {
        val cat = Category.of(path) ?: return@withContext emptyList()
        if (cat == Category.DOWNLOADS) {
            val d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return@withContext local.list(d.absolutePath)
        }
        val (sel, args, order) = when (cat) {
            Category.IMAGES -> Triple("${MediaStore.Files.FileColumns.MEDIA_TYPE}=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()), "date_modified DESC")
            Category.VIDEOS -> Triple("${MediaStore.Files.FileColumns.MEDIA_TYPE}=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()), "date_modified DESC")
            Category.AUDIO -> Triple("${MediaStore.Files.FileColumns.MEDIA_TYPE}=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()), "title ASC")
            Category.DOCUMENTS -> extSelection(docExt)
            Category.ARCHIVES -> extSelection(archExt)
            Category.APKS -> extSelection(listOf("apk"))
            Category.RECENT -> Triple("${MediaStore.Files.FileColumns.MEDIA_TYPE}!=0", null, "date_modified DESC LIMIT 200")
            Category.LARGE -> Triple("_size > ?", arrayOf((50L * 1024 * 1024).toString()), "_size DESC LIMIT 300")
            Category.DOWNLOADS -> error("unreachable")
        }
        queryFiles(sel, args, order)
    }

    private fun extSelection(exts: List<String>): Triple<String, Array<String>, String> {
        val sel = exts.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DATA} LIKE ?" }
        return Triple(sel, exts.map { "%.$it" }.toTypedArray(), "date_modified DESC")
    }

    @Suppress("DEPRECATION")
    private fun queryFiles(sel: String, args: Array<String>?, order: String): List<VFile> {
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA)
        val out = ArrayList<VFile>()
        val sortOrder = if (android.os.Build.VERSION.SDK_INT >= 30 && order.contains(" LIMIT ")) order.substringBefore(" LIMIT ") else order
        val limit = order.substringAfter(" LIMIT ", "").toIntOrNull() ?: Int.MAX_VALUE
        context.contentResolver.query(uri, proj, sel, args, sortOrder)?.use { c ->
            val idx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            while (c.moveToNext() && out.size < limit) {
                val p = c.getString(idx) ?: continue
                val f = File(p)
                if (f.exists() && f.isFile) out += local.toVFile(f)
            }
        }
        return out
    }

    /** Skupna velikost po kategorijah za analizo shrambe. */
    fun sizeByMediaType(): Map<String, Long> {
        val uri = MediaStore.Files.getContentUri("external")
        val map = linkedMapOf("Slike" to 0L, "Videi" to 0L, "Glasba" to 0L, "Dokumenti" to 0L, "APK" to 0L, "Arhivi" to 0L)
        @Suppress("DEPRECATION")
        context.contentResolver.query(uri, arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATA), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(0)
                val size = c.getLong(1)
                val ext = (c.getString(2) ?: "").substringAfterLast('.', "").lowercase()
                val key = when {
                    type == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> "Slike"
                    type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> "Videi"
                    type == MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> "Glasba"
                    ext == "apk" -> "APK"
                    ext in archExt -> "Arhivi"
                    ext in docExt -> "Dokumenti"
                    else -> null
                }
                if (key != null) map[key] = map.getValue(key) + size
            }
        }
        return map
    }

    override fun crumbs(path: String) = listOf(Crumb(path, Category.of(path)?.title ?: path))
    override fun parentOf(path: String): String? = null
    override suspend fun stat(path: String): VFile? = null
    private fun ro(): Nothing = throw IOException("Kategorija je samo za branje")
    override suspend fun mkdir(parent: String, name: String): VFile = ro()
    override suspend fun delete(file: VFile) = ro()
    override suspend fun rename(file: VFile, newName: String): VFile = ro()
    override suspend fun openInput(file: VFile): InputStream = ro()
    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile = ro()

    companion object { const val ID = "category" }
}
