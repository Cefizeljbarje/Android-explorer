package com.androidexplorer

import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.fs.BulkRename
import com.androidexplorer.fs.Cleaner
import com.androidexplorer.fs.LetterCase
import com.androidexplorer.fs.RenameRule
import com.androidexplorer.fs.TaskManager
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.screens.archiveFolder
import com.androidexplorer.util.TextDocument
import com.androidexplorer.util.UpdateManager
import com.androidexplorer.util.countLabel
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tree(): File = tmp.newFolder("vir").apply {
        File(this, "a.txt").writeText("prva")
        File(this, "mapa/globoko").mkdirs()
        File(this, "mapa/šumniki čšž.txt").writeText("druga")
        File(this, "mapa/globoko/b.bin").writeBytes(ByteArray(300_000) { (it % 251).toByte() })
        File(this, "prazna").mkdirs()
    }

    private fun assertSameTree(expected: File, actual: File) {
        fun list(root: File) = root.walkTopDown().map { it.relativeTo(root).path }.filter { it.isNotEmpty() }.sorted().toList()
        assertEquals(list(expected), list(actual))
        expected.walkTopDown().filter { it.isFile }.forEach { assertTrue(it.name, it.readBytes().contentEquals(File(actual, it.relativeTo(expected).path).readBytes())) }
    }

    // ------------------------------------------------------------------ arhivi

    @Test fun zipRoundTrip() {
        val src = tree(); val zip = File(tmp.root, "x.zip"); val out = tmp.newFolder("out")
        ArchiveUtil.create(listOf(src), zip, ArchiveFormat.ZIP)
        assertFalse(ArchiveUtil.needsPassword(zip))
        ArchiveUtil.extract(zip, out)
        assertSameTree(src, File(out, "vir"))
    }

    @Test fun encryptedZip() {
        val src = tree(); val zip = File(tmp.root, "x.zip")
        ArchiveUtil.create(listOf(src), zip, ArchiveFormat.ZIP, "skrivnost")
        assertTrue(ArchiveUtil.needsPassword(zip))
        assertEquals(7, ArchiveUtil.entries(zip).size)
        assertFalse(assertThrows(ArchivePasswordException::class.java) { ArchiveUtil.extract(zip, tmp.newFolder("o1")) }.wrong)
        assertTrue(assertThrows(ArchivePasswordException::class.java) { ArchiveUtil.extract(zip, tmp.newFolder("o2"), "napačno") }.wrong)
        val out = tmp.newFolder("o3")
        ArchiveUtil.extract(zip, out, "skrivnost")
        assertSameTree(src, File(out, "vir"))
    }

    @Test fun failedZipLeavesNothingBehind() {
        val src = tree(); val dir = tmp.newFolder("cilj"); val zip = File(dir, "x.zip")
        assertThrows(IllegalStateException::class.java) { ArchiveUtil.create(listOf(src), zip, ArchiveFormat.ZIP) { error("preklic") } }
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun tarGzAndSevenZ() {
        val src = tree()
        val tgz = File(tmp.root, "x.tar.gz")
        TarArchiveOutputStream(GzipCompressorOutputStream(tgz.outputStream()), "UTF-8").use { t ->
            t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            src.walkTopDown().drop(1).forEach { f ->
                t.putArchiveEntry(TarArchiveEntry(f, f.relativeTo(src).path)); if (f.isFile) f.inputStream().use { it.copyTo(t) }; t.closeArchiveEntry()
            }
        }
        val o1 = tmp.newFolder("o1"); ArchiveUtil.extract(tgz, o1); assertSameTree(src, o1)

        for (pass in listOf(null, "geslo")) {
            val z = File(tmp.root, "x$pass.7z")
            SevenZOutputFile(z, pass?.toCharArray()).use { o ->
                src.walkTopDown().drop(1).forEach { f ->
                    o.putArchiveEntry(o.createArchiveEntry(f, f.relativeTo(src).path)); if (f.isFile) o.write(f.readBytes()); o.closeArchiveEntry()
                }
            }
            val out = tmp.newFolder("o7$pass"); ArchiveUtil.extract(z, out, pass); assertSameTree(src, out)
            if (pass != null) assertThrows(ArchivePasswordException::class.java) { ArchiveUtil.extract(z, tmp.newFolder("o8")) }
        }
        assertEquals("x", ArchiveUtil.baseName("x.tar.gz"))
    }

    @Test fun zipSlipIsRejected() {
        val zip = File(tmp.root, "zlo.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("../pobeg.txt")); it.write(1); it.closeEntry() }
        val out = tmp.newFolder("out")
        assertThrows(IOException::class.java) { ArchiveUtil.extract(zip, out) }
        assertFalse(File(tmp.root, "pobeg.txt").exists())
    }

    @Test fun partialExtraction() {
        val zip = File(tmp.root, "x.zip"); ArchiveUtil.create(listOf(tree()), zip, ArchiveFormat.ZIP)
        val out = tmp.newFolder("out")
        ArchiveUtil.extract(zip, out, only = setOf("vir/mapa"), strip = "vir")
        assertEquals(listOf("mapa"), out.list()!!.toList())
        assertTrue(File(out, "mapa/globoko/b.bin").exists())
        val root = archiveFolder(ArchiveUtil.entries(zip), "vir").map { it.path.substringAfterLast('/') to it.isDirectory }
        assertEquals(listOf("mapa" to true, "prazna" to true, "a.txt" to false), root)
    }

    // -------------------------------------------------------------- preimenovanje

    private fun v(name: String, dir: Boolean = false) = VFile("local", "/x/$name", name, dir, parent = "/x")

    @Test fun bulkRenameRules() {
        val files = listOf(v("IMG 1.JPG"), v("IMG 2.JPG"))
        assertEquals(listOf("izlet_01.JPG", "izlet_02.JPG"), BulkRename.preview(files, RenameRule("izlet_{n}"), emptySet()).map { it.newName })
        assertEquals(listOf("foto-1.JPG", "foto-2.JPG"), BulkRename.preview(files, RenameRule(find = "IMG ", replace = "foto-"), emptySet()).map { it.newName })
        assertEquals("img 1.JPG", BulkRename.preview(files, RenameRule(case = LetterCase.LOWER), emptySet())[0].newName)
        // Oznaka v izvirnem imenu se ne razširi.
        assertEquals("{n}.txt", BulkRename.preview(listOf(v("{n}.txt")), RenameRule(), emptySet())[0].newName)
    }

    @Test fun bulkRenameDetectsCollisions() {
        val files = listOf(v("a.txt"), v("b.txt"))
        assertTrue(BulkRename.preview(files, RenameRule("isto"), emptySet()).all { it.error != null })
        assertEquals("Ime že obstaja", BulkRename.preview(files, RenameRule("c{n}", digits = 1), setOf("a.txt", "b.txt", "C1.txt"))[0].error)
        assertEquals("Nedovoljen znak", BulkRename.preview(files, RenameRule("a/{n}"), emptySet())[0].error)
        assertEquals("Prazno ime", BulkRename.preview(files.take(1), RenameRule(""), emptySet())[0].error)
        assertNull(BulkRename.preview(files, RenameRule(), setOf("a.txt", "b.txt"))[0].error)
    }

    // ------------------------------------------------------------------- čiščenje

    @Test fun duplicates() {
        val root = tmp.newFolder("shramba")
        val data = ByteArray(200_000) { (it % 97).toByte() }
        val other = data.copyOf().also { it[199_999] = 1 }
        File(root, "a").mkdirs(); File(root, ".skrito").mkdirs(); File(root, "Android").mkdirs()
        File(root, "a/1.jpg").writeBytes(data); File(root, "2.jpg").writeBytes(data); File(root, "3.jpg").writeBytes(other)
        File(root, ".skrito/4.jpg").writeBytes(data); File(root, "Android/5.jpg").writeBytes(data)
        File(root, "a/1.jpg").setLastModified(1_000_000); File(root, "2.jpg").setLastModified(9_000_000)
        val g = Cleaner.duplicates(root).single()
        assertEquals(listOf("1.jpg", "2.jpg"), g.files.map { it.name })
        assertEquals(200_000L, g.wasted)
    }

    @Test fun emptyFolders() {
        val root = tmp.newFolder("shramba")
        listOf("DCIM", "Music/prazna/vgnezdena", "Docs/polna", "Docs/prazna").forEach { File(root, it).mkdirs() }
        File(root, "Docs/polna/x").writeText("x")
        assertEquals(listOf("Docs/prazna", "Music/prazna"), Cleaner.emptyFolders(root).map { it.relativeTo(root).path })
    }

    // --------------------------------------------------------------------- ostalo

    @Test fun textEncodingSurvivesRoundTrip() {
        val cs = charset("windows-1250")
        val bytes = "Črna žaba šepeta".toByteArray(cs)
        val doc = TextDocument.decode(bytes)
        assertEquals("Črna žaba šepeta", doc.text)
        assertTrue(bytes.contentEquals(doc.encode(doc.text)))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "čšž".toByteArray()
        assertTrue(bom.contentEquals(TextDocument.decode(bom).run { encode(text) }))
        // Znak, ki ga windows-1250 nima, ne sme izginiti.
        assertEquals("日本", String(doc.encode("日本"), Charsets.UTF_8))
    }

    @Test fun releaseParsing() {
        val json = """{"tag_name":"build-120","name":"Raziskovalec 2.0.120","body":"Novo","assets":[
            {"name":"x.txt","browser_download_url":"https://e/x.txt"},
            {"name":"R.apk","size":5,"digest":"sha256:AB12","browser_download_url":"https://e/R.apk"}]}"""
        val i = UpdateManager.parseRelease(json)!!
        assertEquals(120, i.versionCode); assertEquals("2.0.120", i.versionName); assertEquals("ab12", i.sha256); assertEquals("https://e/R.apk", i.apkUrl)
        assertNull(UpdateManager.parseRelease("""{"tag_name":"v2","assets":[]}"""))
    }

    @Test fun names() {
        assertEquals("a (2).txt", TaskManager.uniqueName("a.txt", false) { it in setOf("a.txt", "a (1).txt") })
        assertEquals("v1.0 (1)", TaskManager.uniqueName("v1.0", true) { it == "v1.0" })
        assertEquals(listOf("1 element", "2 elementa", "3 elementi", "5 elementov", "101 element", "0 elementov"), listOf(1, 2, 3, 5, 101, 0).map(::countLabel))
    }
}
