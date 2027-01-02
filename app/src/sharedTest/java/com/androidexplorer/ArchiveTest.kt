package com.androidexplorer

import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.fs.archiveBaseName
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class ArchiveTest {
    @get:Rule val tmp = TemporaryFolder()

    private val blob = Random(7).nextBytes(700_000)

    private fun sample(): File = tmp.newFolder("vir").apply {
        File(this, "Mapa/Čšž prazna").mkdirs()
        File(this, "Mapa/besedilo čšž.txt").writeText("Pozdravljen, svet! ".repeat(5000))
        File(this, "Mapa/blob.bin").writeBytes(blob)
        File(this, "Mapa/prazna.txt").createNewFile()
    }

    private fun rar(name: String) = File(tmp.root, name).apply { writeBytes(ArchiveTest::class.java.getResource("/rar/$name")!!.readBytes()) }

    private fun contents(f: File, pw: String? = null): Map<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>()
        ArchiveUtil.read(f, pw, { !it.isDirectory }) { e, w -> m[e.path] = ByteArrayOutputStream().also(w).toByteArray() }
        return m
    }

    private fun roundTrip(format: ArchiveFormat, pw: String?, level: ArchiveLevel = ArchiveLevel.NORMAL) {
        val src = sample()
        val arc = File(tmp.root, "a" + format.ext)
        var bytes = 0L
        ArchiveUtil.create(listOf(File(src, "Mapa")), arc, format, pw, level, onBytes = { bytes += it })
        assertEquals(File(src, "Mapa").walk().filter { it.isFile }.sumOf { it.length() }, bytes)
        val names = ArchiveUtil.list(arc, pw).map { it.path }.toSet()
        assertEquals(setOf("Mapa", "Mapa/Čšž prazna", "Mapa/besedilo čšž.txt", "Mapa/blob.bin", "Mapa/prazna.txt"), names)
        ArchiveUtil.checkPassword(arc, pw)
        val out = tmp.newFolder("cilj")
        ArchiveUtil.extract(arc, out, pw)
        assertArrayEquals(blob, File(out, "Mapa/blob.bin").readBytes())
        assertEquals(File(src, "Mapa/besedilo čšž.txt").readText(), File(out, "Mapa/besedilo čšž.txt").readText())
        assertTrue(File(out, "Mapa/Čšž prazna").isDirectory)
        assertEquals(0L, File(out, "Mapa/prazna.txt").length())
        if (pw != null) {
            assertFalse(assertThrows(ArchivePasswordException::class.java) { ArchiveUtil.checkPassword(arc, null) }.wrong)
            assertTrue(assertThrows(ArchivePasswordException::class.java) { ArchiveUtil.checkPassword(arc, "napačno") }.wrong)
        }
    }

    @Test fun zip() = roundTrip(ArchiveFormat.ZIP, null)
    @Test fun zipAes() = roundTrip(ArchiveFormat.ZIP, "gesloč")
    @Test fun sevenZ() = roundTrip(ArchiveFormat.SEVEN_Z, null, ArchiveLevel.MAX)
    @Test fun sevenZEncrypted() = roundTrip(ArchiveFormat.SEVEN_Z, "gesloč")
    @Test fun tarGz() = roundTrip(ArchiveFormat.TAR_GZ, null)
    @Test fun tarXz() = roundTrip(ArchiveFormat.TAR_XZ, null, ArchiveLevel.FAST)

    @Test fun rar5() {
        val c = contents(rar("rar5.rar"))
        assertEquals(setOf("FILE1.TXT", "FILE2.TXT"), c.keys)
        assertEquals("file1", String(c.getValue("FILE1.TXT")).trim())
    }

    @Test fun rar5Solid() {
        val f = rar("rar5-solid.rar")
        val sizes = ArchiveUtil.list(f).filter { !it.isDirectory }.associate { it.path to it.size }
        assertTrue(sizes.size > 1)
        assertEquals(sizes, contents(f).mapValues { it.value.size.toLong() })
        // Zadnji vnos strnjenega arhiva mora biti dosegljiv tudi posebej.
        val last = sizes.keys.last()
        var got = 0
        ArchiveUtil.read(f, null, { it.path == last }) { _, w -> got = ByteArrayOutputStream().also(w).size() }
        assertEquals(sizes[last], got.toLong())
    }

    @Test fun rarPasswords() {
        for (n in listOf("rar5-password-junrar.rar", "rar5-encrypted-junrar.rar", "rar4-password-junrar.rar", "rar4-encrypted-junrar.rar")) {
            val f = rar(n)
            assertFalse(n, assertThrows(n, ArchivePasswordException::class.java) { ArchiveUtil.checkPassword(f, null) }.wrong)
            assertTrue(n, assertThrows(n, ArchivePasswordException::class.java) { ArchiveUtil.checkPassword(f, "narobe") }.wrong)
            ArchiveUtil.checkPassword(f, "junrar")
            assertTrue(n, contents(f, "junrar").values.any { it.isNotEmpty() })
        }
    }

    @Test fun cancelStopsAndRemovesPartialFile() {
        val src = sample()
        for (fmt in ArchiveFormat.entries) {
            val arc = File(tmp.root, "p" + fmt.ext)
            assertThrows(CancellationException::class.java) { ArchiveUtil.create(listOf(File(src, "Mapa")), arc, fmt, onBytes = { throw CancellationException() }) }
            assertFalse(arc.exists())
            ArchiveUtil.create(listOf(File(src, "Mapa")), arc, fmt)
            val out = File(tmp.root, "px" + fmt.name)
            assertThrows(CancellationException::class.java) { ArchiveUtil.extract(arc, out, null, progress = { throw CancellationException() }) }
            assertTrue(out.walk().none { it.isFile && it.length() > 0 })
        }
        assertThrows(CancellationException::class.java) { ArchiveUtil.extract(rar("rar5.rar"), File(tmp.root, "pr"), null, progress = { throw CancellationException() }) }
    }

    @Test fun zipSlipIsRejected() {
        val evil = File(tmp.root, "zlo.zip")
        ZipOutputStream(evil.outputStream()).use { it.putNextEntry(ZipEntry("../../pobeg.txt")); it.write(1); it.closeEntry() }
        assertThrows(IOException::class.java) { ArchiveUtil.extract(evil, File(tmp.root, "a/b"), null) }
        assertFalse(File(tmp.root, "pobeg.txt").exists())
    }

    @Test fun hostileRarLinksStayInside() {
        val out = File(tmp.root, "x/y")
        runCatching { ArchiveUtil.extract(rar("rar5-links-hostile.rar"), out, null) }
        assertTrue(out.walk().none { java.nio.file.Files.isSymbolicLink(it.toPath()) })
        assertEquals(setOf("y"), File(tmp.root, "x").list()!!.toSet())
    }

    /** Stari Windows ZIP: ime v CP852 brez oznake UTF-8. */
    @Test fun legacyZipNames() {
        val f = File(tmp.root, "star.zip")
        ZipOutputStream(f.outputStream(), charset("Cp852")).use { it.putNextEntry(ZipEntry("Račun žaga.txt")); it.write(65); it.closeEntry() }
        assertEquals(listOf("Račun žaga.txt"), ArchiveUtil.list(f).map { it.path })
        assertEquals("A", String(contents(f).getValue("Račun žaga.txt")))
    }

    @Test fun bzip2Zip() {
        val f = File(tmp.root, "bz.zip")
        org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(f).use { z ->
            val data = "abc".repeat(1000).toByteArray()
            val comp = ByteArrayOutputStream().also { o -> org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(o).use { it.write(data) } }.toByteArray()
            val e = org.apache.commons.compress.archivers.zip.ZipArchiveEntry("x.txt").apply {
                method = 12; size = data.size.toLong(); compressedSize = comp.size.toLong(); crc = CRC32().apply { update(data) }.value
            }
            z.addRawArchiveEntry(e, comp.inputStream())
        }
        assertEquals("abc".repeat(1000), String(contents(f).getValue("x.txt")))
    }

    @Test fun singleGzAndWrongExtension() {
        val gz = File(tmp.root, "dnevnik.log.gz")
        GZIPOutputStream(gz.outputStream()).use { it.write("vrstica".toByteArray()) }
        assertEquals(mapOf("dnevnik.log" to "vrstica"), contents(gz).mapValues { String(it.value) })
        val fake = rar("rar5.rar").copyTo(File(tmp.root, "preimenovan.zip"))
        assertEquals(2, ArchiveUtil.list(fake).size)
        val junk = File(tmp.root, "smeti.7z").apply { writeText("to ni arhiv") }
        assertThrows(IOException::class.java) { ArchiveUtil.list(junk) }
    }

    @Test fun baseNames() {
        assertEquals("a", archiveBaseName("a.tar.gz"))
        assertEquals("b", archiveBaseName("b.part1.rar"))
        assertEquals("c", archiveBaseName("c.7z.001"))
        assertEquals("d.e", archiveBaseName("d.e.zip"))
    }

}
