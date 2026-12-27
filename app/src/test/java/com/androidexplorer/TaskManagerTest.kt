package com.androidexplorer

import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.androidexplorer.fs.ConflictPolicy
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.TaskState
import com.androidexplorer.fs.VFile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Kopiranje, premikanje in brisanje na pravih datotekah: noben podatek se ne sme izgubiti. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskManagerTest {
    private val app get() = ApplicationProvider.getApplicationContext<ExplorerApp>()
    private lateinit var a: File
    private lateinit var b: File

    @Before fun setUp() {
        val root = Environment.getExternalStorageDirectory().apply { mkdirs() }
        a = File(root, "a").apply { mkdirs() }; b = File(root, "b").apply { mkdirs() }
    }

    private fun v(f: File): VFile = app.registry.local.toVFile(f)

    private fun finish(start: () -> Int): TaskState = runBlocking {
        val done = async(start = CoroutineStart.UNDISPATCHED) { app.tasks.completed.first() }
        start()
        withTimeout(10_000) { done.await() }
    }

    private fun transfer(items: List<File>, move: Boolean, policy: ConflictPolicy = ConflictPolicy.KEEP_BOTH, dest: File = b) =
        finish { app.tasks.transfer(items.map(::v), LocalSource.ID, dest.path, move, policy) }

    @Test fun copyKeepsTimeAndReportsProgress() {
        val f = File(a, "x.bin").apply { writeBytes(ByteArray(500_000)); setLastModified(1_600_000_000_000) }
        val t = transfer(listOf(f), move = false)
        assertNull(t.error); assertEquals(500_000L, t.bytesDone); assertEquals(1, t.filesDone)
        assertEquals(1_600_000_000_000, File(b, "x.bin").lastModified())
        assertTrue(f.exists())
        assertEquals("brez začasnih datotek", listOf("x.bin"), b.list()!!.toList())
    }

    @Test fun keepBothNeverOverwrites() {
        File(a, "x.txt").writeText("novo"); File(b, "x.txt").writeText("staro")
        transfer(listOf(File(a, "x.txt")), move = true)
        assertEquals("staro", File(b, "x.txt").readText()); assertEquals("novo", File(b, "x (1).txt").readText())
        assertFalse(File(a, "x.txt").exists())
    }

    @Test fun replaceOverwrites() {
        File(a, "x.txt").writeText("novo"); File(b, "x.txt").writeText("staro")
        transfer(listOf(File(a, "x.txt")), move = false, ConflictPolicy.REPLACE)
        assertEquals("novo", File(b, "x.txt").readText())
        assertEquals(1, b.list()!!.size)
    }

    @Test fun skipDuringMoveKeepsSkippedSource() {
        File(a, "m").mkdirs(); File(b, "m").mkdirs()
        File(a, "m/isti.txt").writeText("izvor"); File(a, "m/drug.txt").writeText("drug"); File(b, "m/isti.txt").writeText("cilj")
        val t = transfer(listOf(File(a, "m")), move = true, ConflictPolicy.SKIP)
        assertEquals(1, t.skipped)
        assertEquals("cilj", File(b, "m/isti.txt").readText()); assertEquals("drug", File(b, "m/drug.txt").readText())
        assertEquals("preskočena datoteka ostane na izvoru", "izvor", File(a, "m/isti.txt").readText())
        assertFalse(File(a, "m/drug.txt").exists())
    }

    @Test fun moveMergesAndRemovesSource() {
        File(a, "m/n").mkdirs(); File(b, "m").mkdirs()
        File(a, "m/1.txt").writeText("novo"); File(a, "m/n/2.txt").writeText("2"); File(b, "m/1.txt").writeText("staro"); File(b, "m/3.txt").writeText("3")
        transfer(listOf(File(a, "m")), move = true, ConflictPolicy.REPLACE)
        assertFalse(File(a, "m").exists())
        assertEquals(listOf("novo", "2", "3"), listOf("1.txt", "n/2.txt", "3.txt").map { File(b, "m/$it").readText() })
    }

    @Test fun sameFolder() {
        val f = File(a, "x.txt").apply { writeText("x") }
        transfer(listOf(f), move = true, ConflictPolicy.REPLACE, dest = a)
        assertEquals("premik v isto mapo ne naredi nič", listOf("x.txt"), a.list()!!.toList())
        transfer(listOf(f), move = false, ConflictPolicy.REPLACE, dest = a)
        assertEquals(setOf("x.txt", "x (1).txt"), a.list()!!.toSet())
        assertEquals("x", f.readText())
        runBlocking { assertEquals(emptyList<String>(), app.tasks.conflicts(listOf(v(f)), LocalSource.ID, a.path)) }
    }

    @Test fun conflictsIgnoreCase() {
        File(a, "Foto.JPG").writeText("x"); File(b, "foto.jpg").writeText("y")
        runBlocking { assertEquals(listOf("Foto.JPG"), app.tasks.conflicts(listOf(v(File(a, "Foto.JPG"))), LocalSource.ID, b.path)) }
    }

    @Test fun folderIntoItselfFails() {
        File(a, "m").mkdirs(); File(a, "m/x").writeText("x")
        assertNotNull(transfer(listOf(File(a, "m")), move = true, dest = File(a, "m")).error)
        assertEquals("x", File(a, "m/x").readText())
    }

    @Test fun deleteGoesToTrashAndCanBeUndone() {
        val f = File(a, "x.txt").apply { writeText("vsebina") }
        val t = finish { app.tasks.delete(listOf(v(f))) }
        assertFalse(f.exists()); assertEquals(1, t.trashed.size)
        assertTrue(app.registry.trash.restore(t.trashed[0]))
        assertEquals("vsebina", f.readText())
    }

    @Test fun trashPurgeRespectsAge() {
        val f = File(a, "x.txt").apply { writeText("x") }
        val e = app.registry.trash.moveToTrash(f)!!
        app.registry.trash.purge(0, e.deletedAt + 999L * 86_400_000)
        app.registry.trash.purge(30, e.deletedAt + 29L * 86_400_000)
        assertTrue(app.registry.trash.entries().any { it.id == e.id })
        app.registry.trash.purge(30, e.deletedAt + 31L * 86_400_000)
        assertFalse(app.registry.trash.entries().any { it.id == e.id })
    }

    @Test fun renameSwapsOverlappingNames() {
        listOf("1", "2", "3").forEach { File(a, "$it.txt").writeText(it) }
        val t = finish { app.tasks.rename(listOf("1" to "2", "2" to "3", "3" to "1").map { (o, n) -> v(File(a, "$o.txt")) to "$n.txt" }) }
        assertNull(t.error)
        assertEquals(listOf("3", "1", "2"), listOf("1", "2", "3").map { File(a, "$it.txt").readText() })
        assertEquals(3, a.list()!!.size)
    }

    @Test fun failedExtractionLeavesNoFolder() {
        val zip = File(a, "pokvarjen.zip").apply { writeBytes(ByteArray(1000) { 7 }) }
        assertNotNull(finish { app.tasks.extract(zip, a.path) }.error)
        assertEquals(listOf("pokvarjen.zip"), a.list()!!.toList())
    }

    @Test fun compressDoesNotOverwriteExistingArchive() {
        File(a, "x.txt").writeText("x"); File(a, "x.zip").writeText("obstoječ")
        assertNull(finish { app.tasks.compress(listOf(v(File(a, "x.txt"))), a.path, "x.zip") }.error)
        assertEquals("obstoječ", File(a, "x.zip").readText()); assertTrue(File(a, "x (1).zip").length() > 0)
    }
}
