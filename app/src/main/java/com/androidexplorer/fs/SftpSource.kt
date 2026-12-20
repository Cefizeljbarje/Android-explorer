package com.androidexplorer.fs

import com.androidexplorer.data.ServerConfig
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * SFTP vir (JSch). Gostiteljev ključ se ob prvi povezavi zapomni (TOFU),
 * ob spremembi ključa pa povezava ni dovoljena.
 */
class SftpSource(
    private val cfg: ServerConfig,
    private val onHostKey: (String) -> Unit,
) : FileSource {
    override val id = cfg.sourceId
    override val displayName = cfg.title
    override val rootPath = cfg.initialPath.ifBlank { "/" }
    override val isRemote = true

    private val mutex = Mutex()
    private var session: Session? = null
    private var channel: ChannelSftp? = null
    private val jsch = JSch()
    private var knownFingerprint = cfg.hostKeyFingerprint

    private fun ensureSession(): Session {
        session?.takeIf { it.isConnected }?.let { return it }
        if (cfg.privateKey.isNotBlank()) {
            jsch.removeAllIdentity()
            jsch.addIdentity("key", cfg.privateKey.toByteArray(), null, cfg.password.takeIf { it.isNotEmpty() }?.toByteArray())
        }
        val s = jsch.getSession(cfg.username, cfg.host, cfg.port)
        if (cfg.privateKey.isBlank()) s.setPassword(cfg.password)
        // Preverjanje ključa izvajamo sami spodaj (TOFU).
        s.setConfig("StrictHostKeyChecking", "no")
        s.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password")
        s.timeout = 30_000
        s.connect(15_000)
        val fp = s.hostKey.getFingerPrint(jsch)
        if (knownFingerprint.isNotEmpty() && knownFingerprint != fp) {
            s.disconnect()
            throw IOException("Gostiteljev ključ se je spremenil! Pričakovan: $knownFingerprint, prejet: $fp. Če je sprememba pričakovana, uredite povezavo in pobrišite prstni odtis.")
        }
        if (knownFingerprint.isEmpty()) {
            knownFingerprint = fp
            onHostKey(fp)
        }
        session = s
        return s
    }

    private fun newChannel(): ChannelSftp {
        val ch = ensureSession().openChannel("sftp") as ChannelSftp
        ch.connect(15_000)
        return ch
    }

    private suspend fun <T> withChannel(block: (ChannelSftp) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            var ch = channel
            if (ch == null || !ch.isConnected || session?.isConnected != true) {
                runCatching { ch?.disconnect() }
                ch = newChannel()
                channel = ch
            }
            try {
                block(ch)
            } catch (e: SftpException) {
                throw IOException(e.message ?: "SFTP napaka", e)
            } catch (e: com.jcraft.jsch.JSchException) {
                runCatching { ch.disconnect() }
                channel = null
                throw IOException(e.message ?: "SSH napaka", e)
            }
        }
    }

    private fun toVFile(parent: String, name: String, a: SftpATTRS): VFile = VFile(
        source = id, path = childPath(parent, name), name = name, isDirectory = a.isDir,
        size = if (a.isDir) 0 else a.size, modified = a.mTime * 1000L,
        mime = if (a.isDir) null else MimeUtil.mimeOf(name), parent = parent, permissions = a.permissionsString,
    )

    override suspend fun list(path: String): List<VFile> = withChannel { ch ->
        @Suppress("UNCHECKED_CAST")
        val entries = ch.ls(path) as java.util.Vector<ChannelSftp.LsEntry>
        entries.filter { it.filename != "." && it.filename != ".." }.map { e ->
            var attrs = e.attrs
            if (attrs.isLink) runCatching { attrs = ch.stat(childPath(path, e.filename)) }
            toVFile(path, e.filename, attrs)
        }
    }

    override suspend fun stat(path: String): VFile? = withChannel { ch ->
        runCatching { ch.stat(path) }.getOrNull()?.let {
            val parent = parentOf(path) ?: "/"
            toVFile(parent, path.trimEnd('/').substringAfterLast('/'), it)
        }
    }

    override suspend fun mkdir(parent: String, name: String): VFile = withChannel { ch ->
        val p = childPath(parent, name)
        ch.mkdir(p)
        VFile(id, p, name, true, parent = parent)
    }

    override suspend fun delete(file: VFile) {
        if (file.isDirectory) {
            for (c in list(file.path)) delete(c)
            withChannel { it.rmdir(file.path) }
        } else withChannel { it.rm(file.path) }
    }

    override suspend fun rename(file: VFile, newName: String): VFile = withChannel { ch ->
        val parent = file.parent ?: parentOf(file.path) ?: "/"
        val dest = childPath(parent, newName)
        ch.rename(file.path, dest)
        file.copy(path = dest, name = newName)
    }

    override suspend fun move(file: VFile, destParent: String): VFile? = withChannel { ch ->
        val dest = childPath(destParent, file.name)
        runCatching { ch.rename(file.path, dest) }.map { file.copy(path = dest, parent = destParent) }.getOrNull()
    }

    override suspend fun openInput(file: VFile): InputStream = withContext(Dispatchers.IO) {
        val ch = mutex.withLock { newChannel() }
        val stream = try { ch.get(file.path) } catch (e: SftpException) {
            ch.disconnect(); throw IOException(e.message, e)
        }
        object : FilterInputStream(stream) {
            override fun close() {
                runCatching { super.close() }
                runCatching { ch.disconnect() }
            }
        }
    }

    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile =
        withContext(Dispatchers.IO) {
            val ch = mutex.withLock { newChannel() }
            try {
                val p = childPath(parent, name)
                ch.put(p, ChannelSftp.OVERWRITE).use { out -> copyStream(input, out, progress) }
                VFile(id, p, name, false, size = size, modified = System.currentTimeMillis(), mime = MimeUtil.mimeOf(name), parent = parent)
            } catch (e: SftpException) {
                throw IOException(e.message, e)
            } finally {
                ch.disconnect()
            }
        }

    override fun close() {
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        channel = null
        session = null
    }
}
