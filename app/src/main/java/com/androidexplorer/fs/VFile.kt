package com.androidexplorer.fs

import java.io.InputStream

/** Datoteka ali mapa v poljubnem viru (lokalno, FTP, SFTP, Google Drive ...). */
data class VFile(
    /** ID vira, ki mu datoteka pripada (npr. "local", "drive", "srv:abc"). */
    val source: String,
    /** Pot znotraj vira. Pri Google Drive je to ID datoteke. */
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long = 0L,
    val modified: Long = 0L,
    val mime: String? = null,
    /** Pot starša znotraj vira (pri Drive ID starša). */
    val parent: String? = null,
    val permissions: String? = null,
    val childCount: Int = -1,
) {
    val hidden: Boolean get() = name.startsWith(".")
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val key: String get() = "$source|$path"
}

data class Crumb(val path: String, val name: String)

data class StorageInfo(val total: Long, val used: Long)

class AuthRequiredException(message: String) : Exception(message)

/** Skupni vmesnik za vse vire datotek. */
interface FileSource {
    val id: String
    val displayName: String
    val rootPath: String
    val isRemote: Boolean
    val readOnly: Boolean get() = false

    suspend fun list(path: String): List<VFile>
    suspend fun stat(path: String): VFile?
    suspend fun mkdir(parent: String, name: String): VFile
    suspend fun createFile(parent: String, name: String): VFile =
        upload(parent, name, ByteArray(0).inputStream(), 0L) {}

    suspend fun delete(file: VFile)
    suspend fun rename(file: VFile, newName: String): VFile
    suspend fun openInput(file: VFile): InputStream

    /** Naloži vsebino kot novo datoteko (obstoječa z istim imenom se prepiše, kjer je to mogoče). */
    suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile

    /** Prepiše vsebino obstoječe datoteke. */
    suspend fun overwrite(file: VFile, input: InputStream, size: Long, progress: (Long) -> Unit = {}): VFile =
        upload(file.parent ?: rootPath, file.name, input, size, progress)

    /** Hiter premik znotraj istega vira. Vrne null, če ni podprt. */
    suspend fun move(file: VFile, destParent: String): VFile? = null

    /** Hitro kopiranje znotraj istega vira. Vrne null, če ni podprto. */
    suspend fun copyWithin(file: VFile, destParent: String, newName: String): VFile? = null

    suspend fun search(path: String, query: String, limit: Int = 500): List<VFile> {
        val out = ArrayList<VFile>()
        val q = query.lowercase()
        suspend fun walk(p: String, depth: Int) {
            if (out.size >= limit || depth > 12) return
            val children = runCatching { list(p) }.getOrDefault(emptyList())
            for (c in children) {
                if (out.size >= limit) return
                if (c.name.lowercase().contains(q)) out += c
                if (c.isDirectory) walk(c.path, depth + 1)
            }
        }
        walk(path, 0)
        return out
    }

    fun crumbs(path: String): List<Crumb> {
        val root = Crumb(rootPath, displayName)
        if (path == rootPath) return listOf(root)
        val rel = path.removePrefix(rootPath).trim('/')
        val result = mutableListOf(root)
        var acc = rootPath.trimEnd('/')
        for (part in rel.split('/').filter { it.isNotEmpty() }) {
            acc = "$acc/$part"
            result += Crumb(acc, part)
        }
        return result
    }

    fun parentOf(path: String): String? {
        if (path == rootPath || path.trimEnd('/') == rootPath.trimEnd('/')) return null
        val p = path.trimEnd('/').substringBeforeLast('/', "")
        return if (p.isEmpty()) "/" else p
    }

    fun childPath(parent: String, name: String): String =
        if (parent.endsWith("/")) parent + name else "$parent/$name"

    suspend fun storageInfo(): StorageInfo? = null

    fun close() {}
}
