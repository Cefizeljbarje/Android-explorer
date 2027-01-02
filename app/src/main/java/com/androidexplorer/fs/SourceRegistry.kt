package com.androidexplorer.fs

import android.content.Context
import com.androidexplorer.data.ConnectionStore
import com.androidexplorer.data.ServerType
import com.androidexplorer.data.SettingsStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class SourceRegistry(
    context: Context,
    private val connections: ConnectionStore,
    settings: SettingsStore,
    val driveAuth: DriveAuth,
    val trash: TrashManager,
) {
    val local = LocalSource(context, trash) { settings.current.useTrash }
    val drive = DriveSource(driveAuth)
    val categories = CategorySource(context, local)
    private val archives = ConcurrentHashMap<String, ArchiveSource>()
    private val archiveTemp = File(context.cacheDir, "arctmp").apply { deleteRecursively() }
    private val remotes = ConcurrentHashMap<String, FileSource>()

    fun get(id: String): FileSource = when {
        id == LocalSource.ID -> local
        id == DriveSource.ID -> drive
        id == CategorySource.ID -> categories
        ArchiveSource.isArchiveId(id) -> archives.getOrPut(id) { ArchiveSource(ArchiveSource.fileOf(id), null, archiveTemp) }
        id.startsWith("srv:") -> remotes.getOrPut(id) {
            val cfg = connections.get(id.removePrefix("srv:")) ?: throw IllegalStateException("Povezava ne obstaja")
            if (cfg.type == ServerType.SFTP) {
                SftpSource(cfg) { fp -> connections.get(cfg.id)?.let { connections.save(it.copy(hostKeyFingerprint = fp)) } }
            } else FtpSource(cfg)
        }
        else -> throw IllegalArgumentException("Neznan vir: $id")
    }

    /** Pripravi arhiv za brskanje. [origin] je izvirna datoteka (lahko tudi oddaljena). */
    fun openArchive(file: File, origin: VFile, password: String?): ArchiveSource {
        val id = ArchiveSource.idFor(file)
        val keep = password ?: archives[id]?.password
        return ArchiveSource(file, origin, archiveTemp).also { it.password = keep; archives[id] = it }
    }

    private val cacheRoot = context.cacheDir.path + "/"
    /** Začasna kopija v predpomnilniku aplikacije, ne uporabnikova datoteka. */
    fun isCached(path: String) = path.startsWith(cacheRoot)

    fun archivePassword(file: File): String? = archives[ArchiveSource.idFor(file)]?.password

    fun invalidate(id: String) {
        remotes.remove(id)?.close()
    }
}
