package com.androidexplorer.fs

import com.github.junrar.Archive
import com.github.junrar.exception.InitDeciphererFailedException
import com.github.junrar.exception.MissingNextVolumeException
import com.github.junrar.exception.MissingPreviousVolumeException
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.exception.WrongPasswordException
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPOutputStream

/** Vnos v arhivu. Pot uporablja '/' in je brez začetne ali končne poševnice. */
data class ArcEntry(val path: String, val isDirectory: Boolean, val size: Long, val modified: Long, val encrypted: Boolean)

/** Vnos za prikaz v seznamu; velikost -1 pomeni, da ni znana. */
data class ArchiveItem(val path: String, val size: Long, val isDirectory: Boolean, val modified: Long = 0)

/** Ime brez arhivske končnice: "a.tar.gz" → "a", "b.part1.rar" → "b", "c.7z.001" → "c". */
internal fun archiveBaseName(name: String): String =
    name.replace(Regex("(\\.tar\\.[^.]+|\\.part\\d+\\.rar|\\.(7z|zip)\\.\\d{3}|\\.[^.]+)$", RegexOption.IGNORE_CASE), "").ifEmpty { name + "_razširjeno" }

/** Arhiv je zaščiten z geslom; [wrong] pove, ali je bilo podano napačno geslo. */
class ArchivePasswordException(val wrong: Boolean) : IOException(if (wrong) "Napačno geslo" else "Arhiv je zaščiten z geslom")

enum class ArchiveFormat(val label: String, val ext: String, val password: Boolean) {
    ZIP("ZIP", ".zip", true), SEVEN_Z("7Z", ".7z", true), TAR_GZ("TAR.GZ", ".tar.gz", false), TAR_XZ("TAR.XZ", ".tar.xz", false)
}

enum class ArchiveLevel(val label: String) { FAST("Hitro"), NORMAL("Običajno"), MAX("Najmanjše") }

/**
 * Branje (ZIP, RAR do različice 7, 7Z, TAR, GZ, BZ2, XZ) in pisanje (ZIP, 7Z, TAR.GZ, TAR.XZ) arhivov.
 * Vrsta se prepozna po vsebini, ne po končnici.
 */
object ArchiveUtil {
    private enum class Type { ZIP, RAR, SEVEN_Z, TAR, GZ, BZ2, XZ }

    private const val BUF = 128 * 1024

    private val extensions = listOf(".zip", ".jar", ".apk", ".rar", ".7z", ".7z.001", ".tar", ".tgz", ".tbz2", ".txz", ".gz", ".bz2", ".xz", ".cbz", ".cbr")

    fun isSupported(name: String) = extensions.any { name.endsWith(it, ignoreCase = true) }

    fun baseName(name: String) = archiveBaseName(name)

    // ------------------------------------------------------------------ branje

    fun entries(file: File, password: String? = null): List<ArchiveItem> =
        list(file, password).map { ArchiveItem(it.path, it.size, it.isDirectory, it.modified) }

    /** Ali je za branje vsebine potrebno geslo. */
    fun needsPassword(file: File): Boolean = try { checkPassword(file, null); false } catch (e: ArchivePasswordException) { true }

    fun list(file: File, password: String? = null): List<ArcEntry> {
        val out = ArrayList<ArcEntry>()
        // Posamezno stisnjena datoteka: velikosti ne računamo vnaprej, ker bi morali razširiti vse.
        open(file, password) { reader -> reader.list { out += it } }
        return out
    }

    /**
     * Gre enkrat skozi arhiv (pomembno za strnjene arhive RAR in 7Z) in za vsak želeni vnos pokliče [visit].
     * Vsebina se zapiše s klicem podane funkcije.
     */
    fun read(file: File, password: String?, want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) =
        open(file, password) { reader -> reader.read(want, visit) }

    /** Preveri geslo s poskusnim branjem; če je potrebno ali napačno, sproži [ArchivePasswordException]. */
    fun checkPassword(file: File, password: String?) {
        val type = detect(file)
        val files = list(file, password).filter { !it.isDirectory && it.size > 0 }
        val probe = when (type) {
            Type.ZIP -> files.filter { it.encrypted }.minByOrNull { it.size }
            // V strnjenem arhivu je hitro dosegljiv le začetek.
            Type.RAR -> files.firstOrNull { it.encrypted }
            // 7Z šifriranja vsebine ne navede v seznamu, pokaže se šele ob branju.
            Type.SEVEN_Z -> files.firstOrNull()
            else -> null
        } ?: return
        if (password.isNullOrEmpty() && probe.encrypted) throw ArchivePasswordException(false)
        try {
            read(file, password, { it.path == probe.path }) { _, write -> write(ProbeOutput()); throw EnoughRead() }
        } catch (e: EnoughRead) {
            // Prebrano je bilo dovolj brez napake.
        } catch (e: ArchivePasswordException) {
            throw e
        } catch (e: IOException) {
            // Poškodovana ali nepodprta vsebina: seznam datotek naj bo vseeno dosegljiv.
        }
    }

    private class EnoughRead : java.util.concurrent.CancellationException()

    /**
     * Razširi arhiv v [dest]. Če je podan [only], razširi samo te poti (mape vključno z vsebino).
     * [strip] je predpona, ki se odstrani (trenutna mapa v predogledu arhiva).
     */
    fun extract(
        file: File, dest: File, password: String? = null, only: Set<String>? = null, strip: String = "",
        status: (String) -> Unit = {}, progress: (Long) -> Unit = {},
    ) {
        fun map(path: String): String? =
            if (only != null && only.none { path == it || path.startsWith("$it/") }) null
            else path.removePrefix(strip).trimStart('/').ifEmpty { null }
        dest.mkdirs()
        val dirs = ArrayList<Pair<File, Long>>()
        read(file, password, { map(it.path) != null }) { e, write ->
            val out = resolve(dest, map(e.path)!!)
            if (e.isDirectory) {
                out.mkdirs()
                dirs += out to e.modified
            } else {
                status(e.path)
                out.parentFile?.mkdirs()
                var ok = false
                try {
                    FileOutputStream(out).use { fos -> BufferedOutputStream(CountingOutput(fos, progress), BUF).use { write(it) } }
                    ok = true
                } finally {
                    if (!ok) out.delete()
                }
                if (e.modified > 0) out.setLastModified(e.modified)
            }
        }
        dirs.asReversed().forEach { (d, t) -> if (t > 0) d.setLastModified(t) }
    }

    /** Ciljna datoteka z zaščito pred potmi, ki kažejo izven ciljne mape ("zip slip"). */
    private fun resolve(dest: File, path: String): File {
        val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) throw IOException("Neveljavna pot v arhivu: $path")
        val out = File(dest, parts.joinToString("/") { safeName(it) })
        if (!out.canonicalPath.startsWith(dest.canonicalPath + File.separator)) throw IOException("Neveljavna pot v arhivu: $path")
        return out
    }

    /** Znaki, ki jih pomnilnik Android ne dovoli v imenih. */
    private fun safeName(n: String) = n.replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001f]"), "_")

    private interface Reader {
        fun list(add: (ArcEntry) -> Unit)
        fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit)
    }

    private fun <T> open(file: File, password: String?, block: (Reader) -> T): T {
        val pw = password?.takeIf { it.isNotEmpty() }
        try {
            return when (detect(file)) {
                Type.ZIP -> openZip(file, pw, block)
                Type.RAR -> openRar(firstRarVolume(file), pw, block)
                Type.SEVEN_Z -> openSevenZ(file, pw, block)
                Type.TAR -> block(TarReader { BufferedInputStream(FileInputStream(file), BUF) })
                Type.GZ -> openCompressed(file, block) { GzipCompressorInputStream(it, true) }
                Type.BZ2 -> openCompressed(file, block) { BZip2CompressorInputStream(it, true) }
                Type.XZ -> openCompressed(file, block) { XZInputStream(it) }
                null -> throw IOException("Nepodprta ali poškodovana oblika arhiva")
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("Arhiv zahteva preveč pomnilnika za to napravo", e)
        }
    }

    private fun detect(file: File): Type? {
        val h = ByteArray(512)
        val n = FileInputStream(file).use { s -> readUpTo(s, h) }
        fun at(pos: Int, vararg b: Int) = n >= pos + b.size && b.indices.all { h[pos + it] == b[it].toByte() }
        return when {
            at(0, 'P'.code, 'K'.code) -> Type.ZIP
            at(0, 'R'.code, 'a'.code, 'r'.code, '!'.code) || at(0, 'R'.code, 'E'.code, 0x7E, 0x5E) -> Type.RAR
            at(0, '7'.code, 'z'.code, 0xBC, 0xAF, 0x27, 0x1C) -> Type.SEVEN_Z
            at(0, 0x1F, 0x8B) -> Type.GZ
            at(0, 'B'.code, 'Z'.code, 'h'.code) -> Type.BZ2
            at(0, 0xFD, '7'.code, 'z'.code, 'X'.code, 'Z'.code) -> Type.XZ
            isTar(h, n) -> Type.TAR
            // Samorazširljivi arhivi in stari formati brez podpisa na začetku.
            file.name.endsWith(".zip", true) -> Type.ZIP
            file.name.endsWith(".rar", true) -> Type.RAR
            else -> null
        }
    }

    private fun readUpTo(s: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        return n
    }

    /** Glava TAR: podpis "ustar" ali veljavna kontrolna vsota (stari format). */
    private fun isTar(h: ByteArray, n: Int): Boolean {
        if (n < 512) return false
        if (String(h, 257, 5, Charsets.US_ASCII) == "ustar") return true
        val stored = String(h, 148, 8, Charsets.US_ASCII).trim { it == ' ' || it == '\u0000' }.toLongOrNull(8) ?: return false
        var sum = 0L
        for (i in 0 until 512) sum += if (i in 148..155) 32 else (h[i].toInt() and 0xFF)
        return h[0] != 0.toByte() && sum == stored
    }

    private fun norm(name: String): String =
        name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")

    // --------------------------------------------------------------------- ZIP

    private fun <T> openZip(file: File, pw: String?, block: (Reader) -> T): T {
        val zip = net.lingala.zip4j.ZipFile(file, pw?.toCharArray())
        val headers = try {
            zip.use { z -> z.fileHeaders }
        } catch (e: ZipException) {
            // Način stiskanja, ki ga zip4j ne pozna.
            return openZipFallback(file, block)
        }
        // Deflate64, BZip2 ... (Windows za velike datoteke uporablja Deflate64)
        val plain = setOf(CompressionMethod.STORE, CompressionMethod.DEFLATE, CompressionMethod.AES_INTERNAL_ONLY)
        if (headers.none { it.isEncrypted } && headers.any { it.compressionMethod !in plain }) return openZipFallback(file, block)
        return net.lingala.zip4j.ZipFile(file, pw?.toCharArray()).use { block(ZipReader(it, pw)) }
    }

    private class ZipReader(private val zip: net.lingala.zip4j.ZipFile, private val pw: String?) : Reader {
        private fun entry(h: FileHeader) =
            ArcEntry(norm(zipName(h.fileName, h.isFileNameUTF8Encoded)), h.isDirectory || h.fileName.endsWith("\\"), h.uncompressedSize.coerceAtLeast(0), h.lastModifiedTimeEpoch, h.isEncrypted)

        override fun list(add: (ArcEntry) -> Unit) = zip.fileHeaders.forEach { h -> entry(h).let { if (it.path.isNotEmpty()) add(it) } }

        override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) {
            for (h in zip.fileHeaders) {
                val e = entry(h)
                if (e.path.isEmpty() || !want(e)) continue
                if (!e.isDirectory && e.encrypted && pw == null) throw ArchivePasswordException(false)
                visit(e) { out ->
                    try {
                        zip.getInputStream(h).use { it.copyTo(out, BUF) }
                    } catch (x: ZipException) {
                        if (x.type == ZipException.Type.WRONG_PASSWORD) throw ArchivePasswordException(true)
                        throw x
                    } catch (x: IOException) {
                        // Pri starem šifriranju (ZipCrypto) se napačno geslo lahko pokaže šele kot napaka v podatkih.
                        if (e.encrypted && isDataError(x)) throw ArchivePasswordException(true)
                        throw x
                    }
                }
            }
        }

        private fun isDataError(x: IOException): Boolean =
            generateSequence<Throwable>(x) { it.cause }.any {
                it is java.util.zip.DataFormatException || it is java.util.zip.ZipException ||
                    (it is ZipException && it.type == ZipException.Type.CHECKSUM_MISMATCH) || it.message?.contains("crc", true) == true
            }
    }

    private fun <T> openZipFallback(file: File, block: (Reader) -> T): T =
        org.apache.commons.compress.archivers.zip.ZipFile.builder().setFile(file).get().use { z ->
            block(object : Reader {
                private fun entry(e: org.apache.commons.compress.archivers.zip.ZipArchiveEntry) =
                    ArcEntry(norm(e.name), e.isDirectory, e.size.coerceAtLeast(0), e.time.coerceAtLeast(0), e.generalPurposeBit.usesEncryption())
                override fun list(add: (ArcEntry) -> Unit) = z.entries.asSequence().map { entry(it) }.filter { it.path.isNotEmpty() }.forEach(add)
                override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) {
                    for (raw in z.entries) {
                        val e = entry(raw)
                        if (e.path.isNotEmpty() && want(e)) visit(e) { out -> z.getInputStream(raw).use { it.copyTo(out, BUF) } }
                    }
                }
            })
        }

    private val cp437: Charset? = runCatching { Charset.forName("Cp437") }.getOrNull()
    private val cp852: Charset? = runCatching { Charset.forName("Cp852") }.getOrNull()

    /**
     * Starejši programi imen ne označijo kot UTF-8. Če bajti niso veljaven UTF-8,
     * predpostavimo srednjeevropsko kodno stran DOS (Č, Š, Ž v arhivih iz Windows).
     */
    internal fun zipName(name: String, utf8: Boolean): String {
        if (utf8 || name.all { it.code < 128 } || cp437 == null) return name
        val bytes = name.toByteArray(cp437)
        return decodeStrict(bytes, Charsets.UTF_8) ?: cp852?.let { String(bytes, it) } ?: name
    }

    // --------------------------------------------------------------------- RAR

    /** Če je odprt poznejši del večdelnega arhiva, poišče prvega. */
    private fun firstRarVolume(file: File): File {
        val m = Regex("^(.*\\.part)(\\d+)(\\.rar)$", RegexOption.IGNORE_CASE).find(file.name) ?: return file
        if (m.groupValues[2].toInt() == 1) return file
        val first = File(file.parentFile, m.groupValues[1] + "1".padStart(m.groupValues[2].length, '0') + m.groupValues[3])
        return if (first.exists()) first else file
    }

    /** RAR4 s šifriranimi glavami; nima preverjanja gesla, zato ga moramo prepoznati sami. */
    private fun rar4HeadersEncrypted(file: File): Boolean {
        val h = ByteArray(12)
        val n = FileInputStream(file).use { readUpTo(it, h) }
        return n == 12 && h[6] == 0.toByte() && h[9] == 0x73.toByte() && (h[10].toInt() and 0x80) != 0
    }

    private fun <T> openRar(file: File, pw: String?, block: (Reader) -> T): T = rarErrors(pw) {
        val hidden = rar4HeadersEncrypted(file)
        if (hidden && pw == null) throw ArchivePasswordException(false)
        val archive = try { Archive(file, pw) } catch (e: RarException) {
            if (hidden) throw ArchivePasswordException(true)
            throw e
        }
        archive.use { rar ->
            if (hidden && (rar.fileHeaders.isEmpty() || rar.hasBrokenHeaders())) throw ArchivePasswordException(true)
            block(object : Reader {
                private fun entry(h: com.github.junrar.rarfile.FileHeader) =
                    ArcEntry(norm(h.fileName), h.isDirectory, if (h.isUnpSizeUnknown) 0 else h.fullUnpackSize.coerceAtLeast(0), h.lastModifiedTime?.toMillis() ?: 0, h.isEncrypted)

                /** Brez simbolnih povezav in nadaljevanj iz prejšnjega dela arhiva. */
                private fun headers() = rar.fileHeaders.filter { it.redirection == null && !it.isSplitBefore && it.fileName.isNotEmpty() }

                override fun list(add: (ArcEntry) -> Unit) = headers().forEach { add(entry(it)) }

                override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) {
                    for (h in headers()) {
                        val e = entry(h)
                        if (!want(e)) continue
                        if (!e.isDirectory && e.encrypted && pw == null) throw ArchivePasswordException(false)
                        visit(e) { out ->
                            try {
                                rarErrors(pw) { rar.extractFile(h, out) }
                            } catch (x: IOException) {
                                // RAR4 nima preverjanja gesla, zato se napačno geslo pokaže kot napačna vsota.
                                if (e.encrypted && generateSequence<Throwable>(x) { it.cause }.any { it is RarException }) throw ArchivePasswordException(true)
                                throw x
                            }
                        }
                    }
                }
            })
        }
    }

    private fun <T> rarErrors(pw: String?, block: () -> T): T = try {
        block()
    } catch (e: RarException) {
        // Napaka ali preklic med pisanjem v izhodni tok je lahko zavita v RarException.
        generateSequence(e.cause) { it.cause }.firstOrNull { it is java.util.concurrent.CancellationException }?.let { throw it }
        when (e) {
            is WrongPasswordException, is UnsupportedRarEncryptedException, is InitDeciphererFailedException -> throw ArchivePasswordException(pw != null)
            is MissingNextVolumeException, is MissingPreviousVolumeException -> throw IOException("Manjka del večdelnega arhiva RAR", e)
            else -> throw IOException("Napaka arhiva RAR: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    // ---------------------------------------------------------------------- 7Z

    private fun <T> openSevenZ(file: File, pw: String?, block: (Reader) -> T): T {
        val b = SevenZFile.builder()
        if (file.name.endsWith(".001")) {
            val base = file.name.removeSuffix("001")
            val parts = generateSequence(1) { it + 1 }.map { File(file.parentFile, base + "%03d".format(it)) }.takeWhile { it.exists() }.toList()
            b.setSeekableByteChannel(MultiReadOnlySeekableByteChannel.forFiles(*parts.toTypedArray()))
        } else b.setFile(file)
        if (pw != null) b.setPassword(pw.toCharArray())
        val z = try {
            b.get()
        } catch (e: org.apache.commons.compress.PasswordRequiredException) {
            throw ArchivePasswordException(false)
        } catch (e: IOException) {
            // Šifrirana glava z napačnim geslom da nesmiselne podatke.
            if (pw != null) throw ArchivePasswordException(true)
            throw e
        }
        return z.use { block(SevenZReader(it, pw)) }
    }

    private class SevenZReader(private val z: SevenZFile, private val pw: String?) : Reader {
        private fun entry(e: SevenZArchiveEntry) = ArcEntry(
            norm(e.name ?: z.defaultName ?: "datoteka"), e.isDirectory, e.size,
            if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0L,
            e.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true,
        )

        override fun list(add: (ArcEntry) -> Unit) = z.entries.forEach { if (!it.isAntiItem) add(entry(it)) }

        override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) {
            while (true) {
                val raw = try { z.nextEntry } catch (e: org.apache.commons.compress.PasswordRequiredException) {
                    throw ArchivePasswordException(false)
                } ?: break
                if (raw.isAntiItem) continue
                val e = entry(raw)
                if (!want(e)) continue
                // Metode šifriranja so znane šele, ko je vnos odprt.
                val enc = e.encrypted || pw != null
                visit(e) { out ->
                    try {
                        val buf = ByteArray(BUF)
                        while (true) { val n = readPart(buf, enc); if (n < 0) break; out.write(buf, 0, n) }
                    } catch (x: org.apache.commons.compress.PasswordRequiredException) {
                        throw ArchivePasswordException(false)
                    }
                }
            }
        }

        /** Napake branja ločimo od napak pisanja (poln disk ni napačno geslo). */
        private fun readPart(buf: ByteArray, encrypted: Boolean): Int = try {
            z.read(buf)
        } catch (x: org.apache.commons.compress.PasswordRequiredException) {
            throw x
        } catch (x: IOException) {
            if (x.message?.startsWith("Unsupported compression") == true) throw IOException("Način stiskanja v arhivu 7Z ni podprt", x)
            if (encrypted) throw ArchivePasswordException(true)
            throw x
        }
    }

    // ------------------------------------------------------ TAR in stisnjene datoteke

    private class TarReader(private val open: () -> InputStream) : Reader {
        private inline fun walk(f: (TarArchiveInputStream, TarArchiveEntry) -> Unit) =
            TarArchiveInputStream(open(), "UTF-8").use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if ((e.isDirectory || e.isFile) && !e.isLink && !e.isSymbolicLink && norm(e.name).isNotEmpty()) f(tar, e)
                }
            }
        private fun entry(e: TarArchiveEntry) = ArcEntry(norm(e.name), e.isDirectory, e.size, e.lastModifiedDate.time, false)
        override fun list(add: (ArcEntry) -> Unit) = walk { _, e -> add(entry(e)) }
        override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) = walk { tar, raw ->
            val e = entry(raw)
            if (want(e)) visit(e) { out -> tar.copyTo(out, BUF) }
        }
    }

    private fun <T> openCompressed(file: File, block: (Reader) -> T, wrap: (InputStream) -> InputStream): T {
        fun stream() = BufferedInputStream(wrap(BufferedInputStream(FileInputStream(file), BUF)), BUF)
        val head = ByteArray(512)
        val n = stream().use { readUpTo(it, head) }
        if (isTar(head, n)) return block(TarReader { stream() })
        val name = file.name.substringBeforeLast('.').ifEmpty { file.name + ".razsirjeno" }
        val e = ArcEntry(name, false, -1, file.lastModified(), false)
        return block(object : Reader {
            override fun list(add: (ArcEntry) -> Unit) = add(e)
            override fun read(want: (ArcEntry) -> Boolean, visit: (ArcEntry, (OutputStream) -> Unit) -> Unit) {
                if (want(e)) visit(e) { out -> stream().use { it.copyTo(out, BUF) } }
            }
        })
    }

    // ------------------------------------------------------------------ pisanje

    /** Ustvari arhiv. Piše v začasno datoteko, da ob prekinitvi ne ostane pokvarjen arhiv. */
    fun create(
        files: List<File>, target: File, format: ArchiveFormat, password: String? = null, level: ArchiveLevel = ArchiveLevel.NORMAL,
        onFile: (String) -> Unit = {}, onBytes: (Long) -> Unit = {},
    ) {
        val pw = password?.takeIf { it.isNotEmpty() && format.password }
        val dest = File(target.absoluteFile.parentFile, ".${target.name}.part")
        val items = files.flatMap { f ->
            val base = f.absoluteFile.parentFile ?: f
            f.walkTopDown().filter { it.absoluteFile != dest && it.absoluteFile != target.absoluteFile }.map { it to it.relativeTo(base).invariantSeparatorsPath }
        }
        fun copy(f: File, write: (ByteArray, Int) -> Unit) = FileInputStream(f).use { input ->
            val buf = ByteArray(BUF)
            while (true) { val n = input.read(buf); if (n < 0) break; write(buf, n); onBytes(n.toLong()) }
        }
        var ok = false
        try {
            when (format) {
                ArchiveFormat.ZIP -> ZipOutputStream(BufferedOutputStream(FileOutputStream(dest), BUF), pw?.toCharArray(), Charsets.UTF_8).use { zos ->
                    for ((f, rel) in items) {
                        val dir = f.isDirectory
                        if (!dir) onFile(rel)
                        zos.putNextEntry(ZipParameters().apply {
                            fileNameInZip = if (dir) "$rel/" else rel
                            lastModifiedFileTime = f.lastModified()
                            compressionLevel = when (level) {
                                ArchiveLevel.FAST -> CompressionLevel.FASTEST
                                ArchiveLevel.NORMAL -> CompressionLevel.NORMAL
                                ArchiveLevel.MAX -> CompressionLevel.ULTRA
                            }
                            if (pw != null && !dir) {
                                isEncryptFiles = true
                                encryptionMethod = EncryptionMethod.AES
                                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                            }
                        })
                        if (!dir) copy(f) { b, n -> zos.write(b, 0, n) }
                        zos.closeEntry()
                    }
                }
                ArchiveFormat.SEVEN_Z -> (if (pw != null) SevenZOutputFile(dest, pw.toCharArray()) else SevenZOutputFile(dest)).use { z ->
                    z.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, lzma(level))))
                    for ((f, rel) in items) {
                        if (!f.isDirectory) onFile(rel)
                        z.putArchiveEntry(SevenZArchiveEntry().apply {
                            name = rel; isDirectory = f.isDirectory
                            setLastModifiedDate(java.util.Date(f.lastModified()))
                        })
                        if (!f.isDirectory) copy(f) { b, n -> z.write(b, 0, n) }
                        z.closeArchiveEntry()
                    }
                }
                ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_XZ -> {
                    val raw = BufferedOutputStream(FileOutputStream(dest), BUF)
                    val comp = if (format == ArchiveFormat.TAR_XZ) XZOutputStream(raw, lzma(level)) else object : GZIPOutputStream(raw, BUF) {
                        init { def.setLevel(when (level) { ArchiveLevel.FAST -> 1; ArchiveLevel.NORMAL -> 6; ArchiveLevel.MAX -> 9 }) }
                    }
                    TarArchiveOutputStream(comp, "UTF-8").use { tar ->
                        tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                        tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                        for ((f, rel) in items) {
                            if (!f.isDirectory) onFile(rel)
                            val size = if (f.isDirectory) 0 else f.length()
                            tar.putArchiveEntry(TarArchiveEntry(if (f.isDirectory) "$rel/" else rel).apply {
                                this.size = size
                                setModTime(f.lastModified())
                            })
                            if (!f.isDirectory) copy(f) { b, n -> tar.write(b, 0, n) }
                            tar.closeArchiveEntry()
                        }
                    }
                }
            }
            if (!dest.renameTo(target)) throw IOException("Arhiva ni mogoče shraniti")
            ok = true
        } catch (e: OutOfMemoryError) {
            throw IOException("Premalo pomnilnika; izberite nižjo stopnjo stiskanja ali ZIP", e)
        } finally {
            if (!ok) dest.delete()
        }
    }

    /** Zmeren slovar, da stiskanje deluje tudi na telefonih z malo pomnilnika. */
    private fun lzma(level: ArchiveLevel) = LZMA2Options(when (level) { ArchiveLevel.FAST -> 1; ArchiveLevel.NORMAL -> 4; ArchiveLevel.MAX -> 6 })

    /** Zavrže podatke in po 8 MB prekine branje. */
    private class ProbeOutput : OutputStream() {
        private var left = 8L * 1024 * 1024
        override fun write(b: Int) = count(1)
        override fun write(b: ByteArray, off: Int, len: Int) = count(len)
        private fun count(n: Int) { left -= n; if (left < 0) throw EnoughRead() }
    }

    private class CountingOutput(private val out: OutputStream, private val onBytes: (Long) -> Unit) : OutputStream() {
        override fun write(b: Int) { out.write(b); onBytes(1) }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); onBytes(len.toLong()) }
        override fun flush() = out.flush()
    }
}

/** Dekodira bajte le, če so v celoti veljavni v danem naboru znakov. */
internal fun decodeStrict(bytes: ByteArray, cs: Charset): String? = runCatching {
    cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
}.getOrNull()
