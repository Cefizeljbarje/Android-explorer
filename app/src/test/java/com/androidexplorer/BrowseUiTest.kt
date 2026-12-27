package com.androidexplorer

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.androidexplorer.data.Accent
import com.androidexplorer.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Brskanje, izbiranje, brisanje in kopiranje prek pravega vmesnika. */
@OptIn(ExperimentalTestApi::class)
class BrowseUiTest : UiTest() {
    @Test fun home() {
        launch()
        shot("01_domov")
        vm.settingsStore.update { it.copy(theme = ThemeMode.DARK) }
        shot("02_domov_temno")
        vm.settingsStore.update { it.copy(amoled = true, accent = Accent.TEAL) }
        shot("03_domov_oled")
    }

    @Test fun browseAndSelect() {
        launch()
        open("Download")
        shot("04_mapa")
        tapIcon("Možnosti za zahod.jpg")
        shot("05_dejanja")
        tap("Lastnosti")
        shot("06_lastnosti")
        vm.closeProperties(); settle()
        hold("zahod.jpg"); compose.onNodeWithText("pesem.mp3").performClick()
        shot("07_izbor")
        assertEquals(2, vm.panes[0].state.value.selection.size)
        tap("Več"); tap("Preimenuj vse …")
        compose.onAllNodesWithText("Predloga imena", useUnmergedTree = false).onFirst().performTextInput("_{n}")
        shot("08_mnozicno_preimenovanje")
    }

    @Test fun gridAndSort() {
        launch { it.copy(grid = true, theme = ThemeMode.DARK) }
        open("Download")
        shot("09_mreza_temno")
        vm.settingsStore.update { it.copy(grid = false, theme = ThemeMode.LIGHT) }; settle()
        compose.onNodeWithText("Ime").performClick()
        shot("10_razvrscanje")
    }

    @Test fun deleteAndUndo() {
        launch { it.copy(confirmDelete = true) }
        open("Documents")
        hold("tabela.xlsx"); tap("Izbriši")
        shot("11_brisanje")
        compose.onAllNodesWithText("Izbriši").run { get(fetchSemanticsNodes().size - 1).performClick() }
        settle()
        assertFalse(File(root, "Documents/tabela.xlsx").exists())
        shot("12_razveljavi")
        assertEquals("končano opravilo ne pusti kartice", 0, vm.tasks.tasks.value.size)
        tap("Razveljavi")
        assertTrue(File(root, "Documents/tabela.xlsx").exists())
    }

    @Test fun conflictOnPaste() {
        launch()
        File(root, "Projekti/zahod.jpg").writeText("druga vsebina")
        open("Download"); hold("zahod.jpg"); tap("Kopiraj")
        open("Projekti")
        shot("13_lepljenje")
        tap("Kopiraj sem")
        shot("14_konflikt")
        assertEquals("druga vsebina", File(root, "Projekti/zahod.jpg").readText())
        tap("Obdrži oboje")
        assertTrue(File(root, "Projekti/zahod (1).jpg").exists())
        assertEquals("druga vsebina", File(root, "Projekti/zahod.jpg").readText())
    }
}
