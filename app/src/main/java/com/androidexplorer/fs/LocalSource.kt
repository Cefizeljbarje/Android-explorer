package com.androidexplorer.fs

import android.content.Context
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

data class StorageVolumeInfo(val name: String, val path: String, val total: Long, val free: Long, val removable: Boolean)

class LocalSource(
    private val context: Context,
    private val trash: TrashManager,
    private val useTrash: () -> Boolean,
) : FileSource {
    override val id = ID
    override val displayName = "Notranja shramba"
    override val rootPath: String = Environment.getExternalStorageDirectory().absolutePath
    override val isRemote = false

    fun toVFile(f: File): VFile = VFile(
        source = id,
        path = f.absolutePath,
        name = f.name.ifEmpty { f.absolutePath },
        isDirectory = f.isDirectory,
        size = if (f.isFile) f.length() else 0L,
        modified = f.lastModified(),
        mime = if (f.isFile) MimeUtil.mimeOf(f.name) else null,
        parent = f.parent,
        permissions = buildString {
            append(if (f.isDirectory) 'd' else '-')
            append(if (f.canRead()) 'r' else '-')
            append(if (f.canWrite()) 'w' else '-')
            append(if (f.canExecute()) 'x' else '-')
        },
        childCount = if (f.isDirectory) (f.list()?.size ?: -1) else -1,
    )

    override suspend fun list(path: String): List<VFile> = withContext(Dispatchers.IO) {
        val dir = File(path)
        if (!dir.exists()) throw IOException("Mapa ne obstaja: $path")
        val files = dir.listFiles() ?: throw IOException("Ni dovoljenja za branje: $path")
        files.map { toVFile(it) }
    }

    override suspend fun stat(path: String): VFile? = withContext(Dispatchers.IO) {
        File(path).takeIf { it.exists() }?.let { toVFile(it) }
    }

    override suspend fun mkdir(parent: String, name: String): VFile = withContext(Dispatchers.IO) {
        val f = File(parent, name)
        if (!f.exists() && !f.mkdirs()) throw IOException("Mape ni mogoče ustvariti: ${f.path}")
        toVFile(f)
    }

    override suspend fun createFile(parent: String, name: String): VFile = withContext(Dispatchers.IO) {
        val f = File(parent, name)
        if (f.exists()) throw IOException("Datoteka že obstaja")
        if (!f.createNewFile()) throw IOException("Datoteke ni mogoče ustvariti")
        toVFile(f)
    }

    override suspend fun delete(file: VFile) { deleteOrTrash(file) }

    /** Ali bi brisanje datoteko premaknilo v koš (koš obstaja samo na notranji shrambi). */
    fun goesToTrash(file: VFile) = useTrash() && trash.canTrash(File(file.path))

    /**
     * Izbriše datoteko in vrne vnos v košu ali null, če je bila izbrisana trajno.
     * Če premik v koš ne uspe, datoteke namesto tega ne izbriše trajno.
     */
    suspend fun deleteOrTrash(file: VFile): TrashEntry? = withContext(Dispatchers.IO) {
        val f = File(file.path)
        if (goesToTrash(file)) return@withContext trash.moveToTrash(f) ?: throw IOException("Premik v koš ni uspel: ${f.name}")
        if (!f.deleteRecursively()) throw IOException("Brisanje ni uspelo: ${f.name}")
        null
    }

    suspend fun deletePermanently(file: VFile) = withContext(Dispatchers.IO) {
        if (!File(file.path).deleteRecursively()) throw IOException("Brisanje ni uspelo: ${file.name}")
    }

    override suspend fun rename(file: VFile, newName: String): VFile = withContext(Dispatchers.IO) {
        val f = File(file.path)
        val dest = File(f.parentFile, newName)
        // Lokalna shramba ne loči velikosti črk, zato je "foto.jpg" → "Foto.jpg" ista datoteka.
        if (dest.exists() && !Files.isSameFile(f.toPath(), dest.toPath())) throw IOException("Ime že obstaja: $newName")
        if (!f.renameTo(dest)) throw IOException("Preimenovanje ni uspelo")
        toVFile(dest)
    }

    override suspend fun openInput(file: VFile): InputStream = withContext(Dispatchers.IO) {
        FileInputStream(File(file.path))
    }

    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile =
        withContext(Dispatchers.IO) {
            write(File(parent, name), input, progress)
        }

    /** Piše v začasno datoteko in jo na koncu preimenuje, da ob napaki ne ostane okrnjena vsebina. */
    private fun write(f: File, input: InputStream, progress: (Long) -> Unit): VFile {
        val tmp = File(f.parentFile, ".${f.name.take(200)}.part")
        try {
            FileOutputStream(tmp).use { out -> copyStream(input, out, progress) }
            if (!tmp.renameTo(f)) throw IOException("Datoteke ni mogoče shraniti: ${f.name}")
        } finally {
            tmp.delete()
        }
        return toVFile(f)
    }

    override suspend fun overwrite(file: VFile, input: InputStream, size: Long, progress: (Long) -> Unit): VFile =
        withContext(Dispatchers.IO) { write(File(file.path), input, progress) }

    override suspend fun move(file: VFile, destParent: String): VFile? = withContext(Dispatchers.IO) {
        val src = File(file.path)
        val dest = File(destParent, src.name)
        if (dest.exists()) return@withContext null
        if (src.renameTo(dest)) toVFile(dest) else null
    }

    override suspend fun search(path: String, query: String, limit: Int): List<VFile> = withContext(Dispatchers.IO) {
        val q = query.lowercase()
        File(path).walkTopDown()
            .onEnter { !it.name.startsWith(".") || it.absolutePath == path }
            .filter { it.absolutePath != path && it.name.lowercase().contains(q) }
            .take(limit)
            .map { toVFile(it) }
            .toList()
    }

    override fun crumbs(path: String): List<Crumb> {
        val vol = volumes().firstOrNull { path.startsWith(it.path) }
        val rootP = vol?.path ?: "/"
        val rootName = vol?.name ?: "/"
        val result = mutableListOf(Crumb(rootP, rootName))
        var acc = rootP.trimEnd('/')
        for (part in path.removePrefix(rootP).split('/').filter { it.isNotEmpty() }) {
            acc = "$acc/$part"
            result += Crumb(acc, part)
        }
        return result
    }

    override fun parentOf(path: String): String? {
        if (volumes().any { it.path == path } || path == "/") return null
        return File(path).parent
    }

    override suspend fun storageInfo(): StorageInfo? = runCatching {
        val st = StatFs(rootPath)
        StorageInfo(st.totalBytes, st.totalBytes - st.availableBytes)
    }.getOrNull()

    /** Seznam vseh pomnilniških nosilcev (notranja shramba, SD kartica, USB). */
    fun volumes(): List<StorageVolumeInfo> {
        val out = mutableListOf<StorageVolumeInfo>()
        val primary = Environment.getExternalStorageDirectory().absolutePath
        val roots = context.getExternalFilesDirs(null).filterNotNull().map { dir ->
            dir.absolutePath.substringBefore("/Android/data/")
        }.distinct()
        val all = (listOf(primary) + roots).distinct()
        var sd = 0
        for (r in all) {
            val st = runCatching { StatFs(r) }.getOrNull() ?: continue
            val removable = r != primary
            val name = if (!removable) "Notranja shramba" else if (++sd == 1) "SD kartica" else "Zunanja shramba $sd"
            out += StorageVolumeInfo(name, r, st.totalBytes, st.availableBytes, removable)
        }
        return out
    }

    companion object {
        const val ID = "local"
    }
}

fun copyStream(input: InputStream, out: java.io.OutputStream, progress: (Long) -> Unit): Long {
    val buf = ByteArray(128 * 1024)
    var total = 0L
    while (true) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
        progress(n.toLong())
    }
    out.flush()
    return total
}

/** Rekurzivna velikost lokalne mape. */
fun File.totalSize(): Pair<Long, Int> {
    var size = 0L
    var count = 0
    walkTopDown().forEach { if (it.isFile) { size += it.length(); count++ } }
    return size to count
}
