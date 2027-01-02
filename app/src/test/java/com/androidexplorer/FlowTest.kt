package com.androidexplorer

import android.os.Environment
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.ui.Location
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.UiEvent
import com.androidexplorer.ui.screens.BrowserScreen
import com.androidexplorer.ui.theme.ExplorerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Poteki skozi ViewModel: odpiranje, brskanje in razširjanje arhivov, preimenovanje. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class FlowTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var root: File
    private lateinit var vm: MainViewModel

    @Before fun setUp() {
        root = File(Environment.getExternalStorageDirectory(), "Test").apply { deleteRecursively(); mkdirs() }
        File(root, "Projekt/podmapa").mkdirs()
        File(root, "Projekt/opis.txt").writeText("opis")
        File(root, "Projekt/podmapa/nacrt.pdf").writeBytes(ByteArray(5000))
        vm = MainViewModel(ApplicationProvider.getApplicationContext())
        vm.open(Location("local", root.path))
        await { vm.state.value.files.isNotEmpty() }
    }

    private fun await(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) {
            ShadowLooper.idleMainLooper()
            if (System.currentTimeMillis() > end) throw AssertionError("Čas je potekel: ${vm.state.value}")
            Thread.sleep(20)
        }
    }
    private fun file(name: String): com.androidexplorer.fs.VFile { await { vm.state.value.files.any { it.name == name } }; return vm.state.value.files.first { it.name == name } }
    /** Mapa Projekt je tudi zunaj arhiva, zato najprej počakamo, da se arhiv odpre. */
    private fun awaitArchive() = await { vm.state.value.run { location?.sourceId?.startsWith("arc:") == true && !loading && files.isNotEmpty() } }
    private fun archive(name: String, fmt: ArchiveFormat, pw: String? = null) {
        ArchiveUtil.create(listOf(File(root, "Projekt")), File(root, name), fmt, pw)
        vm.refresh()
    }

    @Test fun browseCopyAndLeaveArchive() {
        archive("a.7z", ArchiveFormat.SEVEN_Z)
        vm.onClick(file("a.7z"))
        awaitArchive()
        vm.onClick(file("Projekt"))
        file("podmapa").let { assertEquals(1, it.childCount) }
        assertTrue(vm.state.value.readOnly)
        vm.onLongClick(file("podmapa"))
        compose.setContent { ExplorerTheme(ThemeMode.LIGHT, false) { Surface { BrowserScreen(vm) {} } } }
        compose.onRoot().captureRoboImage("build/screenshots/archive.png")
        vm.copySelection(false)
        // Besedilo iz arhiva se odpre v urejevalniku, PDF v bralniku.
        vm.onClick(file("opis.txt"))
        assertEquals("opis", runBlocking { vm.loadText((vm.overlays.value.last() as Overlay.Editor).file).text })
        vm.closeOverlay()
        vm.onClick(file("podmapa"))
        vm.onClick(file("nacrt.pdf"))
        await { vm.overlays.value.lastOrNull() is Overlay.Pdf }
        assertEquals(5000L, (vm.overlays.value.last() as Overlay.Pdf).local.length())
        vm.closeOverlay()
        // Gor do korena arhiva in ven v mapo z arhivom.
        repeat(3) { vm.goUp() }
        assertEquals(root.path, vm.state.value.location!!.path)
        vm.paste()
        await { File(root, "podmapa/nacrt.pdf").length() == 5000L }
    }

    @Test fun passwordIsRequested() {
        archive("z.zip", ArchiveFormat.ZIP, "skrito")
        val f = file("z.zip")
        fun ask() = runBlocking { withTimeout(10_000) { vm.events.first { it is UiEvent.AskPassword } } as UiEvent.AskPassword }
        vm.onClick(f); await { vm.busy.value == null }
        assertFalse(ask().wrong)
        vm.openArchive(f, "narobe"); await { vm.busy.value == null }
        assertTrue(ask().wrong)
        vm.openArchive(f, "skrito")
        awaitArchive()
        file("Projekt")
        vm.goUp()
        // Geslo si zapomni do konca seje.
        vm.extract(f)
        await { File(root, "z/Projekt/podmapa/nacrt.pdf").length() == 5000L }
    }

    @Test fun compressFromMenu() {
        vm.compress(listOf(file("Projekt")), "paket", ArchiveFormat.TAR_GZ, null, ArchiveLevel.NORMAL)
        file("paket.tar.gz")
        await { vm.tasks.tasks.value.all { it.finished } }
        vm.compress(listOf(file("Projekt")), "paket", ArchiveFormat.TAR_GZ, null, ArchiveLevel.NORMAL)
        // Obstoječega arhiva ne prepiše.
        file("paket (1).tar.gz")
    }

    @Test fun batchRenameHandlesSwappedNames() {
        listOf("1", "2", "3").forEach { File(root, "$it.txt").writeText("vsebina $it") }
        vm.refresh()
        val items = listOf(file("1.txt"), file("2.txt"), file("3.txt"))
        vm.batchRename(items, listOf("2.txt", "3.txt", "1.txt"))
        await { runCatching { File(root, "2.txt").readText() == "vsebina 1" && File(root, "1.txt").readText() == "vsebina 3" }.getOrDefault(false) }
        assertEquals("vsebina 2", File(root, "3.txt").readText())
    }

    @Test fun copyReplacesNothingAndKeepsDate() {
        val src = File(root, "Projekt/opis.txt").apply { setLastModified(1_600_000_000_000) }
        File(root, "opis.txt").writeText("drugo")
        vm.tasks.transfer(listOf(vm.registry.local.toVFile(src)), "local", root.path, false)
        val copy = file("opis (1).txt")
        assertEquals(1_600_000_000_000, copy.modified)
        assertEquals("drugo", File(root, "opis.txt").readText())
    }
}
