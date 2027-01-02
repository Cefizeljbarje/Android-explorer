package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.SwitchRow
import com.androidexplorer.ui.UpdateState
import com.androidexplorer.util.formatSize
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    BackHandler { vm.closeOverlay() }
    val s by vm.settings.collectAsState()
    val ctx = LocalContext.current
    fun upd(f: (com.androidexplorer.data.AppSettings) -> com.androidexplorer.data.AppSettings) = vm.settingsStore.update(f)
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = { Text("Nastavitve") },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Header("Videz")
            Text("Tema")
            Row {
                ThemeMode.entries.forEach { m ->
                    FilterChip(selected = s.theme == m, onClick = { upd { it.copy(theme = m) } }, label = { Text(m.label) }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            SwitchRow("Dinamične barve", s.dynamicColor, "Barve iz ozadja (Android 12+)") { v -> upd { it.copy(dynamicColor = v) } }
            SwitchRow("Sličice slik in videov", s.showThumbnails) { v -> upd { it.copy(showThumbnails = v) } }
            SwitchRow("Mrežni pogled", s.grid) { v -> upd { it.copy(grid = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Datoteke")
            SwitchRow("Prikaži skrite datoteke", s.showHidden) { v -> upd { it.copy(showHidden = v) } }
            SwitchRow("Mape najprej", s.foldersFirst) { v -> upd { it.copy(foldersFirst = v) } }
            SwitchRow("Vgrajeni pregledovalniki", s.internalViewers, "PDF, dokumente, video in glasbo odpri v aplikaciji") { v -> upd { it.copy(internalViewers = v) } }
            SwitchRow("Uporabljaj koš", s.useTrash, "Lokalno izbrisane datoteke gredo v koš") { v -> upd { it.copy(useTrash = v) } }
            SwitchRow("Potrdi brisanje", s.confirmDelete) { v -> upd { it.copy(confirmDelete = v) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Predpomnilnik")
            val caches = listOf("remote", "incoming").map { File(ctx.cacheDir, it) }
            val size = caches.sumOf { c -> c.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            Row(Modifier.fillMaxWidth()) {
                Text("Začasne kopije datotek: ${formatSize(size)}", Modifier.weight(1f).padding(top = 12.dp))
                TextButton(onClick = { caches.forEach { it.deleteRecursively() }; vm.closeOverlay() }) { Text("Počisti") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("Posodobitve")
            val update by vm.update.collectAsState()
            Text("Nameščena različica: ${vm.updater.currentName}", style = MaterialTheme.typography.bodyMedium)
            SwitchRow("Samodejno preverjaj posodobitve", s.autoUpdate, "Ob zagonu, največ dvakrat na dan") { v -> upd { it.copy(autoUpdate = v) } }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    when (val u = update) {
                        UpdateState.Idle -> ""
                        UpdateState.Checking -> "Preverjam …"
                        UpdateState.UpToDate -> "Imate zadnjo različico."
                        is UpdateState.Available -> "Na voljo je ${u.info.versionName}."
                        is UpdateState.Downloading -> "Prenašam ${(u.progress * 100).toInt()} % …"
                        is UpdateState.Ready -> "Prenesena ${u.info.versionName}."
                        is UpdateState.Error -> "Napaka: ${u.message}"
                    },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                when (update) {
                    is UpdateState.Available, is UpdateState.Ready -> TextButton(onClick = vm::showUpdateDialog) { Text("Posodobi") }
                    else -> TextButton(onClick = { vm.checkUpdates(manual = true) }, enabled = update !is UpdateState.Checking) { Text("Preveri zdaj") }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header("O aplikaciji")
            Text("Raziskovalec ${vm.updater.currentName} — upravitelj datotek z dostopom do Google Drive, FTP, FTPS in SFTP, bralnikom PDF ter podporo za ZIP, RAR, 7Z in TAR.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
private fun Header(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
