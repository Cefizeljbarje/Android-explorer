package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import com.androidexplorer.fs.TrashEntry
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vm: MainViewModel) {
    val items by vm.trash.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<TrashEntry?>(null) }
    BackHandler { vm.closeOverlay() }
    LaunchedEffect(Unit) { vm.refreshHome() }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = { Text("Koš") },
            actions = { if (items.isNotEmpty()) IconButton(onClick = { confirmEmpty = true }) { Icon(Icons.Filled.DeleteSweep, "Izprazni koš") } },
        )
    }) { pad ->
        if (items.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { Text("Koš je prazen") }
        } else LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            items(items, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (e.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.secondary)
                    androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatSize(e.size)} · izbrisano ${formatDate(e.deletedAt)}\n${e.originalPath}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { vm.restore(e) }) { Icon(Icons.Filled.RestoreFromTrash, "Obnovi") }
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
