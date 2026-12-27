package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.Cleaner
import com.androidexplorer.fs.DuplicateGroup
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.GroupCard
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.MessageState
import com.androidexplorer.ui.RowDivider
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatDay
import com.androidexplorer.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** Iskanje dvojnikov in praznih map na notranji shrambi. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CleanerScreen(vm: MainViewModel) {
    BackHandler { vm.closeOverlay() }
    val settings by vm.settings.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    var empty by remember { mutableStateOf<List<File>?>(null) }
    var status by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(emptySet<File>()) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val root = File(vm.registry.local.rootPath)
        withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]!!
            val e = Cleaner.emptyFolders(root) { job.ensureActive() }
            empty = e
            val g = Cleaner.duplicates(root, check = { job.ensureActive() }) { status = it }
            groups = g
            // Privzeto ostane najstarejši izvod, novejši so označeni za brisanje.
            selection = g.flatMap { it.files.drop(1) }.toSet()
        }
    }

    val candidates = if (tab == 0) groups?.flatMap { it.files } else empty
    val chosen = candidates.orEmpty().filter { it in selection }
    val bytes = if (tab == 0) groups.orEmpty().sumOf { g -> g.size * g.files.count { it in selection } } else 0L

    /** V vsaki skupini mora ostati vsaj en izvod. */
    fun toggle(f: File, group: DuplicateGroup?) {
        if (f in selection) selection = selection - f
        else if (group == null || group.files.count { it !in selection } > 1) selection = selection + f
        else vm.notify("Vsaj en izvod mora ostati")
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                BackTopBar("Čiščenje", onBack = vm::closeOverlay)
                SecondaryTabRow(tab, containerColor = MaterialTheme.colorScheme.background) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("Dvojniki" + (groups?.let { " (${it.size})" } ?: "")) })
                    Tab(tab == 1, { tab = 1 }, text = { Text("Prazne mape" + (empty?.let { " (${it.size})" } ?: "")) })
                }
            }
        },
        bottomBar = {
            if (!candidates.isNullOrEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                Button(onClick = { confirm = true }, enabled = chosen.isNotEmpty(), modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(52.dp)) {
                    Text(if (chosen.isEmpty()) "Izberite, kaj želite izbrisati" else "Izbriši ${countLabel(chosen.size)}" + if (bytes > 0) " (${formatSize(bytes)})" else "")
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                candidates == null -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Pregledujem notranjo shrambo", style = MaterialTheme.typography.titleSmall)
                    Text(status, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                candidates.isEmpty() -> MessageState(Icons.Filled.CheckCircle, if (tab == 0) "Ni dvojnikov" else "Ni praznih map")
                tab == 0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    items(groups.orEmpty(), key = { it.files[0].path }) { g ->
                        GroupCard(Modifier.padding(bottom = 12.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                FileThumb(remember(g) { vm.registry.local.toVFile(g.files[0]) }, settings, 44, selected = false)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.files[0].name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Enakih datotek: ${g.files.size}, vsaka ${formatSize(g.size)}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            g.files.forEach { f ->
                                RowDivider(14.dp)
                                PathRow(vm.locationLabel("local", f.parent ?: ""), "${f.name}  ·  ${formatDay(f.lastModified())}", f in selection) { toggle(f, g) }
                            }
                        }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    item {
                        GroupCard {
                            val list = empty.orEmpty()
                            PathRow("Izberi vse", null, list.all { it in selection }) { selection = if (list.all { it in selection }) selection - list.toSet() else selection + list }
                            list.forEach { f -> RowDivider(14.dp); PathRow(f.name, vm.locationLabel("local", f.parent ?: ""), f in selection) { toggle(f, null) } }
                        }
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog("Izbrišem ${countLabel(chosen.size)}?",
        if (settings.useTrash) "Premaknjeno bo v koš, od koder lahko obnovite. Prostor se sprosti, ko koš izpraznite." else "Brisanje je trajno in ga ni mogoče razveljaviti.",
        onDismiss = { confirm = false }) {
        confirm = false
        vm.delete(chosen.map(vm.registry.local::toVFile))
        vm.closeOverlay()
    }
}

@Composable
private fun PathRow(title: String, sub: String?, checked: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(checked, onCheckedChange = null, Modifier.padding(12.dp))
    }
