package com.androidexplorer.fs

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/** Vnos v arhivu. Pot je vedno z "/" in brez končne poševnice. */
data class ArchiveItem(val path: String, val size: Long, val isDirectory: Boolean, val modified: Long = 0)

/** Arhiv je zaščiten z geslom (ali pa je vneseno geslo napačno). */
class ArchivePasswordException(val wrong: Boolean) : IOException(if (wrong) "Napačno geslo" else "Arhiv je zaščiten z geslom")

/** Branje arhivov ZIP, 7z, TAR (gz/bz2/xz) in stisnjenih datotek ter ustvarjanje ZIP (po želji s šifriranjem AES-256). */
object ArchiveUtil {
    private enum class Format { ZIP, SEVEN_Z, TAR, SINGLE }

    private fun formatOf(name: String): Format? {
        val n = name.lowercase()
        return when {
            n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") -> Format.ZIP
            n.endsWith(".7z") -> Format.SEVEN_Z
            listOf(".tar", ".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz").any(n::endsWith) -> Format.TAR
            n.endsWith(".gz") || n.endsWith(".bz2") || n.endsWith(".xz") -> Format.SINGLE
            else -> null
        }
    }

    fun isSupported(name: String) = formatOf(name) != null

    /** Ime mape, v katero se arhiv razširi (npr. "slike.tar.gz" → "slike"). */
    fun baseName(name: String): String {
        val n = name.lowercase()
        val ext = listOf(".tar.gz", ".tar.bz2", ".tar.xz").firstOrNull(n::endsWith)
        return if (ext != null) name.dropLast(ext.length) else name.substringBeforeLast('.')
    }

    // --------------------------------------------------------------- ustvarjanje

    /** Stisne datoteke v ZIP. Najprej piše v začasno datoteko, da ob prekinitvi ne ostane pokvarjen arhiv. */
    fun zip(files: List<File>, dest: File, password: String? = null, status: (String) -> Unit = {}, progress: (Long) -> Unit = {}) {
        val tmp = File(dest.parentFile, ".${dest.name}.part")
        try {
            val out = BufferedOutputStream(FileOutputStream(tmp))
            val zos = if (password.isNullOrEmpty()) ZipOutputStream(out) else ZipOutputStream(out, password.toCharArray())
            zos.use {
                for (f in files) {
                    val base = f.parentFile ?: f
                    f.walkTopDown().forEach { item ->
                        if (item == tmp || item == dest) return@forEach
                        val rel = item.relativeTo(base).invariantSeparatorsPath
                        status(rel)
                        val params = ZipParameters().apply {
                            fileNameInZip = if (item.isDirectory) "$rel/" else rel
                            lastModifiedFileTime = item.lastModified()
                            compressionLevel = CompressionLevel.NORMAL
                            if (!password.isNullOrEmpty() && !item.isDirectory) {
                                isEncryptFiles = true
                                encryptionMethod = EncryptionMethod.AES
                                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                            }
                        }
                        zos.putNextEntry(params)
                        if (!item.isDirectory) FileInputStream(item).use { copyStream(it, zos, progress) }
                        zos.closeEntry()
                    }
                }
            }
            if (!tmp.renameTo(dest)) throw IOException("Arhiva ni mogoče shraniti")
        } finally {
            tmp.delete()
        }
    }

    // -------------------------------------------------------------------- branje

    /** Ali so v arhivu ZIP šifrirani vnosi (seznam je pri ZIP viden tudi brez gesla). */
    fun isEncryptedZip(file: File): Boolean =
        formatOf(file.name) == Format.ZIP && runCatching { ZipFile(file).use { z -> z.fileHeaders.any { it.isEncrypted } } }.getOrDefault(false)

    fun entries(file: File, password: String? = null): List<ArchiveItem> {
        val out = ArrayList<ArchiveItem>()
        forEach(file, password, readContent = false) { item, _ -> out += item }
        return out
    }

    /**
     * Razširi arhiv v [destDir]. Če je podan [only], razširi samo te poti (mape vključno z vsebino).
     * [strip] je predpona, ki se odstrani (trenutna mapa v predogledu arhiva).
     */
    fun extract(
        file: File, destDir: File, password: String? = null, only: Set<String>? = null, strip: String = "",
        status: (String) -> Unit = {}, progress: (Long) -> Unit = {},
    ) {
        destDir.mkdirs()
        val root = destDir.canonicalPath + File.separator
        forEach(file, password, readContent = true) { item, open ->
            if (only != null && only.none { item.path == it || item.path.startsWith("$it/") }) return@forEach
            val out = File(destDir, item.path.removePrefix(strip).trimStart('/'))
            // Zaščita pred "zip slip": vnos ne sme pisati zunaj ciljne mape.
            if (!(out.canonicalPath + File.separator).startsWith(root)) throw IOException("Neveljavna pot v arhivu: ${item.path}")
            status(item.path)
            if (item.isDirectory) {
                out.mkdirs()
            } else {
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { copyStream(open(), it, progress) }
                if (item.modified > 0) out.setLastModified(item.modified)
            }
        }
    }

    private fun forEach(file: File, password: String?, readContent: Boolean, visit: (ArchiveItem, () -> InputStream) -> Unit) {
        when (formatOf(file.name) ?: throw IOException("Ta vrsta arhiva ni podprta")) {
            Format.ZIP -> forEachZip(file, password, readContent, visit)
            Format.SEVEN_Z -> forEachSevenZ(file, password, visit)
            Format.TAR -> tarStream(file).use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    // Povezave in posebne datoteke preskočimo (varnost in omejitve shrambe).
                    if (!e.isDirectory && !e.isFile) continue
                    if (e.isSymbolicLink || e.isLink) continue
                    visit(ArchiveItem(clean(e.name), e.size.coerceAtLeast(0), e.isDirectory, e.modTime?.time ?: 0)) { tar }
                }
            }
            Format.SINGLE -> {
                val item = ArchiveItem(file.name.substringBeforeLast('.'), -1, false, file.lastModified())
                if (!readContent) visit(item) { throw IllegalStateException() } else decompress(file).use { s -> visit(item) { s } }
            }
        }
    }

    private fun forEachZip(file: File, password: String?, readContent: Boolean, visit: (ArchiveItem, () -> InputStream) -> Unit) {
        try {
            ZipFile(file).use { zip ->
                val headers = zip.fileHeaders
                if (readContent && headers.any { it.isEncrypted }) {
                    if (password.isNullOrEmpty()) throw ArchivePasswordException(wrong = false)
                    zip.setPassword(password.toCharArray())
                }
                for (h in headers) {
                    var stream: InputStream? = null
                    try {
                        visit(ArchiveItem(clean(h.fileName), h.uncompressedSize.coerceAtLeast(0), h.isDirectory, h.lastModifiedTimeEpoch)) {
                            zip.getInputStream(h).also { stream = it }
                        }
                    } finally {
                        runCatching { stream?.close() }
                    }
                }
            }
        } catch (e: ZipException) {
            if (e.type == ZipException.Type.WRONG_PASSWORD) throw ArchivePasswordException(wrong = true)
            throw IOException("Arhiva ni mogoče prebrati: ${e.message}", e)
        }
    }

    private fun forEachSevenZ(file: File, password: String?, visit: (ArchiveItem, () -> InputStream) -> Unit) {
        try {
            val b = SevenZFile.builder().setFile(file)
            if (!password.isNullOrEmpty()) b.setPassword(password.toCharArray())
            b.get().use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val modified = if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0L
                    visit(ArchiveItem(clean(e.name ?: baseName(file.name)), e.size, e.isDirectory, modified)) {
                        object : InputStream() {
                            override fun read(): Int = z.read()
                            override fun read(b: ByteArray, off: Int, len: Int): Int = z.read(b, off, len)
                        }
                    }
                }
            }
        } catch (e: PasswordRequiredException) {
            throw ArchivePasswordException(wrong = false)
        } catch (e: IOException) {
            // 7z napačnega gesla ne javi posebej; razširjanje se konča z napako v podatkih.
            if (!password.isNullOrEmpty() && e !is ArchivePasswordException) throw ArchivePasswordException(wrong = true)
            throw e
        }
    }

    private fun decompress(file: File): InputStream {
        val input = BufferedInputStream(FileInputStream(file), 256 * 1024)
        val n = file.name.lowercase()
        return try {
            when {
                n.endsWith("gz") -> GzipCompressorInputStream(input, true)
                n.endsWith("bz2") -> BZip2CompressorInputStream(input, true)
                n.endsWith("xz") -> XZCompressorInputStream(input, true)
                else -> input
            }
        } catch (e: IOException) {
            input.close(); throw e
        }
    }

    private fun tarStream(file: File) = TarArchiveInputStream(decompress(file), "UTF-8")

    private fun clean(name: String) = name.replace('\\', '/').removePrefix("./").trimEnd('/')
}
