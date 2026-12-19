package com.androidexplorer.fs

import android.content.Context
import com.androidexplorer.data.ConnectionStore
import com.androidexplorer.data.ServerType
import com.androidexplorer.data.SettingsStore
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
    private val remotes = ConcurrentHashMap<String, FileSource>()

    fun get(id: String): FileSource = when {
        id == LocalSource.ID -> local
        id == DriveSource.ID -> drive
        id == CategorySource.ID -> categories
        id.startsWith("srv:") -> remotes.getOrPut(id) {
            val cfg = connections.get(id.removePrefix("srv:")) ?: throw IllegalStateException("Povezava ne obstaja")
            if (cfg.type == ServerType.SFTP) {
                SftpSource(cfg) { fp -> connections.get(cfg.id)?.let { connections.save(it.copy(hostKeyFingerprint = fp)) } }
            } else FtpSource(cfg)
        }
        else -> throw IllegalArgumentException("Neznan vir: $id")
    }

    fun invalidate(id: String) {
        remotes.remove(id)?.close()
    }
}
