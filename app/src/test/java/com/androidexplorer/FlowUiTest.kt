package com.androidexplorer

import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.ui.Overlay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** RAR, gesla, stiskanje v druge oblike, orodja PDF in odpiranje iz drugih aplikacij. */
@OptIn(ExperimentalTestApi::class)
class FlowUiTest : UiTest() {
    private fun rar(name: String) = File(root, "Download/$name").apply { writeBytes(FlowUiTest::class.java.getResource("/rar/$name")!!.readBytes()) }
    private fun waitFor(cond: () -> Boolean) { repeat(60) { if (cond()) return; settle() }; throw AssertionError("Čas je potekel") }

    @Test fun rarIsBrowsedAndExtracted() {
        launch(); rar("rar5.rar")
        open("Download"); tap("rar5.rar")
        compose.onNodeWithText("FILE1.TXT").assertExists()
        shot("30_rar")
        tap("Razširi vse")
        waitFor { File(root, "Download/rar5/FILE2.TXT").exists() }
    }

    // Pogovorna okna z vnosnim poljem v okolju Robolectric ne obmirujejo, zato ta dela preverimo brez njih.
    @Test fun wrongPasswordIsReportedBeforeExtracting() {
        launch(); val f = rar("rar5-password-junrar.rar")
        fun wrong(p: String?) = runBlocking { try { vm.checkArchivePassword(f, p); null } catch (e: ArchivePasswordException) { e.wrong } }
        assertEquals(listOf(false, true, null), listOf(wrong(null), wrong("narobe"), wrong("junrar")))
        vm.extractArchive(f, "junrar")
        waitFor { File(root, "Download/rar5-password-junrar").walk().any { it.isFile && it.length() > 0 } }
    }

    @Test fun compressToTarXzKeepsExisting() {
        launch(); open("Documents")
        val items = vm.state.value.files.filter { it.name == "zapiski.txt" }
        for (name in listOf("zapiski", "zapiski.tar.xz")) {
            vm.compress(items, name, null, ArchiveFormat.TAR_XZ, ArchiveLevel.FAST)
            waitFor { vm.tasks.tasks.value.all { it.finished } }
        }
        assertEquals(setOf("zapiski.txt", "zapiski.tar.xz", "zapiski (1).tar.xz"), File(root, "Documents").list()!!.filter { it.contains("zapiski") }.toSet())
    }

    @Test fun pdfMergeIsOffered() {
        launch(); File(root, "Documents/drugi.pdf").writeBytes(ByteArray(10))
        open("Documents"); hold("porocilo.pdf"); tap("drugi.pdf"); tap("Več")
        shot("33_pdf_orodja")
        compose.onNodeWithText("Združi v en PDF …").assertExists()
    }

    @Test fun fileFromOtherAppOpensAndCloses() {
        launch()
        val f = File(root, "Documents/zapiski.txt")
        scenario.onActivity { vm.openExternal(Uri.fromFile(f), "text/plain") }; settle()
        assertEquals(f.path, (vm.overlays.value.last() as Overlay.Editor).file.path)
        vm.closeOverlay()
        // Dokumenti Office gredo v vgrajeni predogled.
        vm.openExternal(Uri.fromFile(File(root, "Documents/tabela.xlsx")), null); settle()
        assertTrue(vm.overlays.value.last() is Overlay.Document)
    }
}
