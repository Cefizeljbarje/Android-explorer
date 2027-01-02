package com.androidexplorer.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Vsebina arhiva kot navidezna mapa (samo za branje). Poti so oblike "/mapa/datoteka".
 * [origin] je datoteka, iz katere je bil arhiv odprt (pri oddaljenih arhivih ni enaka lokalni kopiji).
 */
class ArchiveSource(val file: File, val origin: VFile?, private val tempDir: File) : FileSource {
    override val id = idFor(file)
    override val displayName: String get() = origin?.name ?: file.name
    override val rootPath = "/"
    override val isRemote = false
    override val readOnly = true

    @Volatile var password: String? = null

    private val mutex = Mutex()
    private var index: Map<String, Map<String, VFile>>? = null
    private var stamp = 0L to 0L

    private suspend fun index(): Map<String, Map<String, VFile>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!file.exists()) throw IOException("Arhiv ne obstaja več: ${file.name}")
            val now = file.lastModified() to file.length()
            index?.takeIf { stamp == now }?.let { return@withLock it }
            build(ArchiveUtil.list(file, password)).also { index = it; stamp = now }
        }
    }

    private fun build(entries: List<ArcEntry>): Map<String, Map<String, VFile>> {
        val dirs = HashMap<String, LinkedHashMap<String, VFile>>()
        dirs["/"] = LinkedHashMap()
        /** Doda mapo in vse njene starše (arhivi jih pogosto ne navedejo). */
        fun dir(path: String, modified: Long): LinkedHashMap<String, VFile> {
            dirs[path]?.let { return it }
            val parent = path.substringBeforeLast('/').ifEmpty { "/" }
            val name = path.substringAfterLast('/')
            dir(parent, modified)[name] = VFile(id, path, name, true, modified = modified, parent = parent)
            return LinkedHashMap<String, VFile>().also { dirs[path] = it }
        }
        for (e in entries) {
            if (e.path.split('/').any { it == ".." }) continue
            val path = "/" + e.path
            if (e.isDirectory) { dir(path, e.modified); continue }
            val parent = path.substringBeforeLast('/').ifEmpty { "/" }
            val name = path.substringAfterLast('/')
            dir(parent, e.modified)[name] =
                VFile(id, path, name, false, size = e.size, modified = e.modified, mime = MimeUtil.mimeOf(name), parent = parent)
        }
        return dirs.mapValues { (_, m) -> m.mapValues { (_, f) -> if (f.isDirectory) f.copy(childCount = dirs[f.path]?.size ?: 0) else f } }
    }

    override suspend fun list(path: String): List<VFile> =
        (index()[path] ?: throw IOException("Mapa v arhivu ne obstaja: $path")).values.toList()

    override suspend fun stat(path: String): VFile? {
        if (path == "/") return VFile(id, "/", displayName, true)
        return index()[path.substringBeforeLast('/').ifEmpty { "/" }]?.get(path.substringAfterLast('/'))
    }

    /** Razširi en vnos v podano datoteko. */
    suspend fun extractTo(f: VFile, out: File) = withContext(Dispatchers.IO) {
        val wanted = f.path.trimStart('/')
        var found = false
        var ok = false
        try {
            ArchiveUtil.read(file, password, { !found && !it.isDirectory && it.path == wanted }) { _, write ->
                found = true
                out.outputStream().buffered(128 * 1024).use { write(it) }
            }
            ok = found
        } finally {
            if (!ok) out.delete()
        }
        if (!found) throw IOException("Datoteke ni v arhivu: ${f.name}")
    }

    /** Razširi izbrane vnose v enem prehodu. Ključ je pot v arhivu, vrednost ime v ciljni mapi. */
    suspend fun extractMany(items: Map<String, String>, dest: File, onFile: (String) -> Unit, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        // Mape brez lastnega vnosa ustvarimo sami, sicer bi prazna izbira ostala brez rezultata.
        for ((path, name) in items) if (stat(path)?.isDirectory == true) File(dest, name).mkdirs()
        val map = items.mapKeys { it.key.trimStart('/') }
        ArchiveUtil.extract(file, dest, password, { p ->
            val parts = p.split('/')
            // Najdaljši starš, ki je med izbranimi.
            (parts.size downTo 1).firstNotNullOfOrNull { n ->
                map[parts.take(n).joinToString("/")]?.let { name -> (listOf(name) + parts.drop(n)).joinToString("/") }
            }
        }, onFile, onBytes)
    }

    override suspend fun openInput(file: VFile): InputStream {
        tempDir.mkdirs()
        val tmp = withContext(Dispatchers.IO) { File.createTempFile("arc", null, tempDir) }
        extractTo(file, tmp)
        return object : FilterInputStream(FileInputStream(tmp)) {
            override fun close() { super.close(); tmp.delete() }
        }
    }

    private fun ro(): Nothing = throw IOException("Vsebine arhiva ni mogoče spreminjati; datoteke najprej razširite")
    override suspend fun mkdir(parent: String, name: String): VFile = ro()
    override suspend fun delete(file: VFile) = ro()
    override suspend fun rename(file: VFile, newName: String): VFile = ro()
    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile = ro()

    companion object {
        private const val PREFIX = "arc:"
        fun idFor(file: File) = PREFIX + file.absolutePath
        fun isArchiveId(id: String) = id.startsWith(PREFIX)
        fun fileOf(id: String) = File(id.removePrefix(PREFIX))
    }
}
