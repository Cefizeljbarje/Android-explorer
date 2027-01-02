package com.androidexplorer.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.Accent
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Density
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.data.UpdateMode
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.GroupCard
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.RowDivider
import com.androidexplorer.ui.SectionTitle
import com.androidexplorer.ui.SwitchRow
import com.androidexplorer.ui.UpdateState
import com.androidexplorer.ui.theme.LocalDarkTheme
import com.androidexplorer.ui.theme.swatch
import com.androidexplorer.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    BackHandler { vm.closeOverlay() }
    val s by vm.settings.collectAsState()
    fun upd(f: (AppSettings) -> AppSettings) = vm.settingsStore.update(f)

    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("Nastavitve", onBack = vm::closeOverlay) }) { pad ->
        Column(Modifier.padding(top = pad.calculateTopPadding()).fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SectionTitle("Posodobitve")
            UpdateCard(vm, s, ::upd)

            SectionTitle("Videz", Modifier.padding(top = 16.dp))
            GroupCard {
                Column(Modifier.padding(18.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { i, m ->
                            SegmentedButton(selected = s.theme == m, onClick = { upd { it.copy(theme = m) } },
                                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(m.label) }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Barva: ${s.accent.label}", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.widthIn(max = 420.dp)) {
                        Accent.entries.filter { it != Accent.DYNAMIC || Build.VERSION.SDK_INT >= 31 }.forEach { a -> Swatch(a, s.accent == a, Modifier.weight(1f)) { upd { it.copy(accent = a) } } }
                    }
                }
                RowDivider(18.dp)
                if (LocalDarkTheme.current) SwitchRow("Povsem črno ozadje", s.amoled, "Varčuje z baterijo na zaslonih OLED") { v -> upd { it.copy(amoled = v) } }
                SwitchRow("Predogledi slik, videov in aplikacij", s.showThumbnails) { v -> upd { it.copy(showThumbnails = v) } }
                SwitchRow("Prikaži kot mrežo", s.grid) { v -> upd { it.copy(grid = v) } }
                SwitchRow("Strnjen seznam", s.density == Density.COMPACT) { v -> upd { it.copy(density = if (v) Density.COMPACT else Density.COMFORTABLE) } }
            }

            SectionTitle("Datoteke", Modifier.padding(top = 16.dp))
            GroupCard {
                SwitchRow("Skrite datoteke", s.showHidden) { v -> upd { it.copy(showHidden = v) } }
                SwitchRow("Mape najprej", s.foldersFirst) { v -> upd { it.copy(foldersFirst = v) } }
                SwitchRow("Vgrajeni pregledovalniki", s.internalViewers, "PDF, dokumenti, video in zvok se odprejo kar tukaj") { v -> upd { it.copy(internalViewers = v) } }
                SwitchRow("Vprašaj pred brisanjem", s.confirmDelete) { v -> upd { it.copy(confirmDelete = v) } }
                SwitchRow("Uporabljaj koš", s.useTrash, "Velja za notranjo shrambo") { v -> upd { it.copy(useTrash = v) } }
                if (s.useTrash) {
                    RowDivider(18.dp)
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Text("Samodejno izprazni koš", style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Nikoli", 7 to "7 dni", 30 to "30 dni", 90 to "90 dni").forEach { (d, l) ->
                                FilterChip(selected = s.trashDays == d, onClick = { upd { it.copy(trashDays = d) } }, label = { Text(l) })
                            }
                        }
                    }
                }
            }

            SectionTitle("Predpomnilnik", Modifier.padding(top = 16.dp))
            GroupCard { CacheRow() }

            Text("Raziskovalec ${vm.updater.currentName}", Modifier.padding(start = 4.dp, top = 24.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UpdateCard(vm: MainViewModel, s: AppSettings, upd: ((AppSettings) -> AppSettings) -> Unit) {
    val update by vm.update.collectAsState()
    GroupCard {
        Row(Modifier.heightIn(min = 64.dp).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Različica ${vm.updater.currentName}", style = MaterialTheme.typography.titleSmall)
                val u = update
                Text(
                    when (u) {
                        UpdateState.Idle -> "Izdaje se prenašajo iz GitHuba"
                        UpdateState.Checking -> "Preverjam …"
                        UpdateState.UpToDate -> "Imate zadnjo različico"
                        is UpdateState.Available -> "Na voljo je ${u.info.versionName}"
                        is UpdateState.Downloading -> "Prenašam ${u.info.versionName}: ${(u.progress * 100).toInt()} %"
                        is UpdateState.Ready -> "${u.info.versionName} je pripravljena za namestitev"
                        is UpdateState.Error -> u.message
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (u is UpdateState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (update) {
                is UpdateState.Available, is UpdateState.Ready, is UpdateState.Downloading -> TextButton(onClick = vm::showUpdateDialog) { Text("Pokaži") }
                else -> TextButton(onClick = { vm.checkUpdates(manual = true) }, enabled = update !is UpdateState.Checking) { Text("Preveri zdaj") }
            }
        }
        RowDivider(18.dp)
        UpdateMode.entries.forEach { m ->
            Row(Modifier.fillMaxWidth().selectable(s.updateMode == m, role = Role.RadioButton) { upd { it.copy(updateMode = m) } }
                .heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(m.label, style = MaterialTheme.typography.bodyLarge)
                    val sub = if (m == UpdateMode.AUTO && !vm.updater.supportsSilentInstall) "Prenese v ozadju, namestitev potrdite sami" else m.description
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RadioButton(selected = s.updateMode == m, onClick = null)
            }
        }
        if (s.updateMode == UpdateMode.AUTO && vm.needsInstallPermission()) {
            RowDivider(18.dp)
            Row(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Za samodejno namestitev je potrebno dovoljenje za nameščanje aplikacij.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                TextButton(onClick = vm::requestInstallPermission) { Text("Dovoli") }
            }
        }
        if (s.updateMode != UpdateMode.OFF) SwitchRow("Samo prek omrežja Wi-Fi", s.updateWifiOnly) { v -> upd { it.copy(updateWifiOnly = v) } }
    }
}

@Composable
private fun Swatch(a: Accent, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent
    Box(modifier.height(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = a.label },
        contentAlignment = Alignment.Center) { Box(
        Modifier.size(44.dp).border(2.dp, ring, CircleShape).padding(5.dp).clip(CircleShape)
            .background(if (a == Accent.DYNAMIC) MaterialTheme.colorScheme.surfaceContainerHighest else a.swatch()),
        contentAlignment = Alignment.Center,
    ) {
        when {
            a == Accent.DYNAMIC -> Icon(Icons.Filled.Wallpaper, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            selected -> Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Color.White)
        }
    } }
}

@Composable
private fun CacheRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dirs = remember { listOf("remote", "archive", "incoming").map { File(ctx.cacheDir, it) } }
    var size by remember { mutableLongStateOf(0L) }
    suspend fun measure() { size = withContext(Dispatchers.IO) { dirs.sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } } } }
    LaunchedEffect(Unit) { measure() }
    Row(Modifier.heightIn(min = 60.dp).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Začasno prenesene datoteke", style = MaterialTheme.typography.bodyLarge)
            Text(formatSize(size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(enabled = size > 0, onClick = { scope.launch { withContext(Dispatchers.IO) { dirs.forEach { it.deleteRecursively() } }; measure() } }) { Text("Počisti") }
    }
}
