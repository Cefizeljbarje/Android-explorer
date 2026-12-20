package com.androidexplorer

import android.os.Environment
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.androidexplorer.ui.Location
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.screens.DualScreen
import com.androidexplorer.ui.screens.HomeScreen
import com.androidexplorer.ui.theme.ExplorerTheme
import com.androidexplorer.data.ThemeMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Izriše glavne zaslone v PNG (build/screenshots) za vizualni pregled. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun sampleFiles(): File {
        val root = Environment.getExternalStorageDirectory().apply { mkdirs() }
        listOf("DCIM", "Download", "Documents", "Music", "Projekti").forEach { File(root, it).mkdirs() }
        File(root, "Documents/porocilo.pdf").writeBytes(ByteArray(240_000))
        File(root, "Documents/zapiski.txt").writeText("Pozdravljen")
        File(root, "Documents/tabela.xlsx").writeBytes(ByteArray(54_000))
        File(root, "Download/slike.zip").writeBytes(ByteArray(3_200_000))
        File(root, "Download/app.apk").writeBytes(ByteArray(8_000_000))
        File(root, "Download/pesem.mp3").writeBytes(ByteArray(4_100_000))
        File(root, "Projekti/main.kt").writeText("fun main() {}")
        return root
    }

    private fun settle() {
        repeat(5) { ShadowLooper.idleMainLooper(); Thread.sleep(150) }
        compose.waitForIdle()
    }

    @Test
    fun home() {
        val root = sampleFiles()
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        vm.addFavoritePath("Projekti", File(root, "Projekti").path)
        vm.addFavoritePath("Prenosi", File(root, "Download").path)
        compose.setContent { ExplorerTheme(ThemeMode.LIGHT, false) { HomeScreen(vm) {} } }
        settle()
        compose.onRoot().captureRoboImage("build/screenshots/home.png")
    }

    @Test
    fun dual() {
        val root = sampleFiles()
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        vm.settingsStore.update { it.copy(dualPane = true) }
        vm.panes[0].open(Location("local", root.path))
        vm.panes[1].open(Location("local", File(root, "Download").path))
        compose.setContent { ExplorerTheme(ThemeMode.LIGHT, false) { DualScreen(vm) {} } }
        settle()
        vm.panes[0].state.value.files.firstOrNull { it.name == "Documents" }?.let { vm.onLongClick(it, vm.panes[0]) }
        settle()
        compose.onRoot().captureRoboImage("build/screenshots/dual.png")
    }

    @Test
    @Config(qualifiers = "w860dp-h400dp-land-xxhdpi")
    fun dualLandscape() {
        val root = sampleFiles()
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        vm.settingsStore.update { it.copy(dualPane = true) }
        vm.panes[0].open(Location("local", File(root, "Documents").path))
        vm.panes[1].goHome()
        compose.setContent { ExplorerTheme(ThemeMode.DARK, false) { DualScreen(vm) {} } }
        settle()
        compose.onRoot().captureRoboImage("build/screenshots/dual_land.png")
    }
}
