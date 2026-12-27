package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.TrashEntry
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.IconTile
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.MessageState
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatSize

@Composable
fun TrashScreen(vm: MainViewModel) {
    val items by vm.trash.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<TrashEntry?>(null) }
    BackHandler { vm.closeOverlay() }
    LaunchedEffect(Unit) { vm.refreshHome() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        BackTopBar("Koš", if (items.isEmpty()) null else "${countLabel(items.size)} · ${formatSize(items.sumOf { it.size })}", onBack = vm::closeOverlay) {
            if (items.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Izprazni", color = MaterialTheme.colorScheme.error) }
        }
    }) { pad ->
        if (items.isEmpty()) {
            Box(Modifier.padding(pad)) { MessageState(Icons.Filled.Delete, "Koš je prazen", "Izbrisane datoteke z notranje shrambe počakajo tukaj, dokler jih ne obnovite ali koša ne izpraznite.") }
        } else LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            items(items, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val kind = MimeUtil.kindOf(VFile("trash", e.id, e.name, e.isDirectory))
                    IconTile(kind.icon(), kind.tint(), 46.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatSize(e.size)} · izbrisano ${formatDate(e.deletedAt)}\n${vm.locationLabel("local", e.originalPath)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { vm.restore(listOf(e)) }) { Icon(Icons.Filled.RestoreFromTrash, "Obnovi") }
                    IconButton(onClick = { confirmOne = e }) { Icon(Icons.Filled.DeleteForever, "Trajno izbriši") }
                }
            }
        }
    }
    if (confirmEmpty) ConfirmDialog("Izprazni koš", "Vsi elementi v košu bodo trajno izbrisani.", "Izprazni", onDismiss = { confirmEmpty = false }) {
        vm.emptyTrash(); confirmEmpty = false
    }
    confirmOne?.let { e ->
        ConfirmDialog("Trajno izbriši", "»${e.name}« bo trajno izbrisan.", onDismiss = { confirmOne = null }) { vm.deleteForever(e); confirmOne = null }
    }
}
