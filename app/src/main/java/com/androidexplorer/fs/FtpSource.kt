package com.androidexplorer.fs

import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.ServerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Duration

/** FTP / FTPS vir na osnovi Apache Commons Net. */
class FtpSource(private val cfg: ServerConfig) : FileSource {
    override val id = cfg.sourceId
    override val displayName = cfg.title
    override val rootPath = cfg.initialPath.ifBlank { "/" }
    override val isRemote = true

    private val mutex = Mutex()
    private var client: FTPClient? = null

    private fun connect(): FTPClient {
        val c: FTPClient = when (cfg.type) {
            ServerType.FTPS -> FTPSClient(false)
            ServerType.FTPS_IMPLICIT -> FTPSClient(true)
            else -> FTPClient()
        }
        c.controlEncoding = cfg.encoding
        c.connectTimeout = 15_000
        c.setDefaultTimeout(30_000)
        c.setDataTimeout(Duration.ofSeconds(60))
        c.setControlKeepAliveTimeout(Duration.ofSeconds(60))
        c.connect(cfg.host, cfg.port)
        if (!FTPReply.isPositiveCompletion(c.replyCode)) {
            c.disconnect()
            throw IOException("Strežnik je zavrnil povezavo (${c.replyCode})")
        }
        val user = if (cfg.anonymous) "anonymous" else cfg.username
        val pass = if (cfg.anonymous) "anonymous@" else cfg.password
        if (!c.login(user, pass)) {
            c.disconnect()
            throw IOException("Prijava ni uspela: ${c.replyString?.trim()}")
        }
        if (c is FTPSClient) {
            c.execPBSZ(0)
            c.execPROT("P")
        }
        if (cfg.passive) c.enterLocalPassiveMode() else c.enterLocalActiveMode()
        c.setFileType(FTP.BINARY_FILE_TYPE)
        c.isRemoteVerificationEnabled = false
        return c
    }

    private suspend fun <T> withClient(block: (FTPClient) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            var c = client
            val alive = c != null && c.isConnected && runCatching { c!!.sendNoOp() }.getOrDefault(false)
            if (!alive) {
                runCatching { c?.disconnect() }
                c = connect()
                client = c
            }
            try {
                block(c!!)
            } catch (e: IOException) {
                runCatching { c?.disconnect() }
                client = null
                throw e
            }
        }
    }

    private fun check(c: FTPClient, ok: Boolean, what: String) {
        if (!ok) throw IOException("$what: ${c.replyString?.trim()}")
    }

    private fun toVFile(parent: String, f: FTPFile): VFile {
        val path = childPath(parent, f.name)
        return VFile(
            source = id, path = path, name = f.name, isDirectory = f.isDirectory,
            size = if (f.isDirectory) 0 else f.size, modified = f.timestamp?.timeInMillis ?: 0L,
            mime = if (f.isDirectory) null else MimeUtil.mimeOf(f.name), parent = parent,
            permissions = f.rawListing?.takeWhile { !it.isWhitespace() }?.takeIf { it.length == 10 },
        )
    }

    override suspend fun list(path: String): List<VFile> = withClient { c ->
        val files = c.listFiles(path) ?: throw IOException("Seznama ni mogoče prebrati")
        if (!FTPReply.isPositiveCompletion(c.replyCode) && files.isEmpty()) check(c, false, "Branje mape")
        files.filterNotNull().filter { it.name != "." && it.name != ".." }.map { toVFile(path, it) }
    }

    override suspend fun stat(path: String): VFile? {
        val parent = parentOf(path) ?: return VFile(id, path, displayName, true)
        val name = path.trimEnd('/').substringAfterLast('/')
        return list(parent).firstOrNull { it.name == name }
    }

    override suspend fun mkdir(parent: String, name: String): VFile = withClient { c ->
        val p = childPath(parent, name)
        check(c, c.makeDirectory(p), "Ustvarjanje mape")
        VFile(id, p, name, true, parent = parent)
    }

    override suspend fun delete(file: VFile) {
        if (file.isDirectory) {
            for (child in list(file.path)) delete(child)
            withClient { c -> check(c, c.removeDirectory(file.path), "Brisanje mape") }
        } else {
            withClient { c -> check(c, c.deleteFile(file.path), "Brisanje") }
        }
    }

    override suspend fun rename(file: VFile, newName: String): VFile = withClient { c ->
        val parent = file.parent ?: parentOf(file.path) ?: "/"
        val dest = childPath(parent, newName)
        check(c, c.rename(file.path, dest), "Preimenovanje")
        file.copy(path = dest, name = newName)
    }

    override suspend fun move(file: VFile, destParent: String): VFile? = withClient { c ->
        val dest = childPath(destParent, file.name)
        if (c.rename(file.path, dest)) file.copy(path = dest, parent = destParent) else null
    }

    /** Za prenos uporabimo ločeno povezavo, da lahko brskanje teče vzporedno. */
    override suspend fun openInput(file: VFile): InputStream = withContext(Dispatchers.IO) {
        val c = connect()
        val stream = c.retrieveFileStream(file.path)
        if (stream == null) {
            val msg = c.replyString?.trim()
            runCatching { c.disconnect() }
            throw IOException("Prenos ni uspel: $msg")
        }
        object : FilterInputStream(stream) {
            override fun close() {
                runCatching { super.close() }
                runCatching { c.completePendingCommand() }
                runCatching { c.logout(); c.disconnect() }
            }
        }
    }

    override suspend fun upload(parent: String, name: String, input: InputStream, size: Long, progress: (Long) -> Unit): VFile =
        withContext(Dispatchers.IO) {
            val c = connect()
            try {
                val p = childPath(parent, name)
                val out = c.storeFileStream(p) ?: throw IOException("Nalaganje ni uspelo: ${c.replyString?.trim()}")
                out.use { copyStream(input, it, progress) }
                check(c, c.completePendingCommand(), "Nalaganje")
                VFile(id, p, name, false, size = size, modified = System.currentTimeMillis(), mime = MimeUtil.mimeOf(name), parent = parent)
            } finally {
                runCatching { c.logout(); c.disconnect() }
            }
        }

    override fun close() {
        runCatching { client?.logout(); client?.disconnect() }
        client = null
    }
}
