package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.ArchiveItem
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.IconTile
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.MessageState
import com.androidexplorer.ui.PasswordDialog
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatDay
import com.androidexplorer.util.formatSize
import java.io.File

/** Vsebina ene mape v arhivu; mape brez lastnega vnosa izpelje iz poti datotek. */
internal fun archiveFolder(entries: List<ArchiveItem>, dir: String): List<ArchiveItem> {
    val prefix = if (dir.isEmpty()) "" else "$dir/"
    val out = LinkedHashMap<String, ArchiveItem>()
    for (e in entries) {
        if (e.path.isEmpty() || !e.path.startsWith(prefix) || e.path.length == prefix.length) continue
        val rest = e.path.substring(prefix.length)
        val name = rest.substringBefore('/')
        val path = prefix + name
        if (rest.contains('/')) out.putIfAbsent(path, ArchiveItem(path, 0, true)) else out[path] = e
    }
    return out.values.sortedWith(compareBy<ArchiveItem> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.path })
}

private sealed interface ArchiveAction {
    data class Extract(val only: Set<String>?) : ArchiveAction
    data class Open(val item: ArchiveItem) : ArchiveAction
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(vm: MainViewModel, file: File) {
    var entries by remember { mutableStateOf<List<ArchiveItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    /** Poveča se ob vsakem vnosu gesla, da tudi enako geslo sproži nov poskus. */
    var attempt by remember { mutableIntStateOf(0) }
    /** Seznam je berljiv, vsebina pa zaščitena. */
    var locked by remember { mutableStateOf(false) }
    var askPassword by remember { mutableStateOf<Boolean?>(null) }
    var pending by remember { mutableStateOf<ArchiveAction?>(null) }
    var dir by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(emptySet<String>()) }

    fun perform(a: ArchiveAction, pass: String?) {
        when (a) {
            is ArchiveAction.Extract -> { vm.extractArchive(file, pass, a.only, strip = if (a.only == null) "" else dir); selection = emptySet() }
            is ArchiveAction.Open -> vm.openArchiveItem(file, a.item, pass)
        }
    }
    LaunchedEffect(file, attempt) {
        try {
            if (entries == null) {
                val list = vm.archiveEntries(file, password)
                locked = try { vm.checkArchivePassword(file, password); false } catch (e: ArchivePasswordException) { if (password != null) throw e; true }
                entries = list
            } else {
                vm.checkArchivePassword(file, password)
                locked = false
            }
            if (!locked) pending?.let { perform(it, password) }
            pending = null
        } catch (e: ArchivePasswordException) {
            askPassword = e.wrong
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = e.message ?: "Datoteka je poškodovana"
        }
    }

    /** Seznam je pogosto berljiv brez gesla, vsebina pa ne, zato zanj vprašamo šele ob dejanju. */
    fun request(a: ArchiveAction) {
        if (locked) { pending = a; askPassword = false } else perform(a, password)
    }
    fun back() {
        when {
            selection.isNotEmpty() -> selection = emptySet()
            dir.isNotEmpty() -> dir = dir.substringBeforeLast('/', "")
            else -> vm.closeOverlay()
        }
    }
    BackHandler { back() }

    val all = entries
    val shown = remember(all, dir) { all?.let { archiveFolder(it, dir) }.orEmpty() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val sub = if (dir.isNotEmpty()) dir else all?.let { l -> "${countLabel(l.count { !it.isDirectory })} · ${formatSize(l.sumOf { it.size.coerceAtLeast(0) })}" }
            BackTopBar(if (selection.isEmpty()) file.name else "Izbrano: ${selection.size}", sub, onBack = ::back)
        },
        bottomBar = {
            if (!all.isNullOrEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                Button(onClick = { request(ArchiveAction.Extract(selection.takeIf { it.isNotEmpty() })) },
                    modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(52.dp)) {
                    Text(if (selection.isEmpty()) "Razširi vse" else "Razširi izbrano (${selection.size})")
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                error != null -> MessageState(Icons.Filled.ErrorOutline, "Arhiva ni mogoče odpreti", error, error = true)
                all == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                shown.isEmpty() -> MessageState(Icons.Filled.FolderOpen, "Mapa je prazna")
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(shown, key = { it.path }) { e ->
                        val name = e.path.substringAfterLast('/')
                        val sel = e.path in selection
                        val kind = MimeUtil.kindOf(VFile("archive", e.path, name, e.isDirectory))
                        fun toggle() { selection = if (sel) selection - e.path else selection + e.path }
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .combinedClickable(onLongClick = ::toggle, onClick = {
                                    when {
                                        selection.isNotEmpty() -> toggle()
                                        e.isDirectory -> dir = e.path
                                        else -> request(ArchiveAction.Open(e))
                                    }
                                }).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile(if (sel) Icons.Filled.Check else kind.icon(), if (sel) MaterialTheme.colorScheme.primary else kind.tint(), 46.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val info = listOfNotNull(if (e.isDirectory) "Mapa" else if (e.size >= 0) formatSize(e.size) else null, formatDay(e.modified).ifEmpty { null })
                                Text(info.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    askPassword?.let { wrong ->
        PasswordDialog(wrong, onDismiss = { askPassword = null; pending = null; if (entries == null) vm.closeOverlay() }) { p ->
            askPassword = null
            password = p
            attempt++
        }
    }
}
