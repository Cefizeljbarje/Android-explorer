package com.androidexplorer

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.ui.Location
import com.androidexplorer.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** Ostali zasloni: arhivi, čiščenje, nastavitve, urejevalnik, predvajalnik, dve plošči. */
@OptIn(ExperimentalTestApi::class)
class ScreensUiTest : UiTest() {
    @Test fun archive() {
        launch()
        open("Download"); tap("varnostna kopija.zip")
        shot("15_arhiv")
        tap("Documents"); hold("zapiski.txt")
        shot("16_arhiv_izbor")
        tap("Razširi izbrano (1)")
        assertEquals("zapiski", File(root, "Download/varnostna kopija").walk().single { it.isFile }.nameWithoutExtension)
    }

    @Test fun cleaner() {
        launch(); vm.pushOverlay(Overlay.Cleaner); settle()
        shot("17_ciscenje")
        tap("Prazne mape (1)") // standardna mapa Music je zaščitena
        shot("18_prazne_mape")
    }

    @Test fun settingsStorageTrash() {
        launch()
        vm.pushOverlay(Overlay.Settings); shot("19_nastavitve"); vm.closeOverlay()
        vm.pushOverlay(Overlay.Storage); shot("20_shramba"); vm.closeOverlay()
        vm.pushOverlay(Overlay.Trash); shot("21_kos_prazen"); vm.closeOverlay()
    }

    @Test fun editorAndSearch() {
        launch()
        open("Documents"); tap("zapiski.txt")
        shot("22_besedilo"); vm.closeOverlay(); settle()
        open("")
        tapIcon("Iskanje")
        compose.onNode(hasSetTextAction()).performTextInput("zahod")
        compose.mainClock.advanceTimeBy(400)
        shot("23_iskanje")
        assertEquals(2, vm.panes[0].state.value.files.size)
    }

    @Test fun player() {
        launch(); vm.pushOverlay(Overlay.Player(listOf(File(root, "Download/pesem.mp3")), 0, video = false))
        shot("24_predvajalnik")
    }

    @Test fun dual() {
        launch { it.copy(dualPane = true) }
        vm.panes[0].open(Location("local", root.path)); vm.panes[1].open(Location("local", File(root, "Download").path)); settle()
        vm.panes[0].state.value.files.first { it.name == "Documents" }.let { vm.onLongClick(it, vm.panes[0]) }
        shot("25_dve_plosci")
    }

    @Test
    @Config(qualifiers = "w860dp-h400dp-land-xhdpi")
    fun dualLandscape() {
        launch { it.copy(dualPane = true, theme = ThemeMode.DARK) }
        vm.panes[0].open(Location("local", File(root, "Documents").path)); vm.panes[1].goHome()
        shot("26_dve_plosci_lezece")
    }

    @Test fun permissionScreen() {
        // Zaslon brez dovoljenja za datoteke.
        compose.runOnIdle {}
        sampleFiles(); allowStorage(false)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        shot("27_dovoljenje")
        compose.onNodeWithText("Dostop do datotek").assertExists()
    }
}
