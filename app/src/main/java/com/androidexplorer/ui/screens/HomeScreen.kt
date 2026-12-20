package com.androidexplorer.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import com.androidexplorer.data.Bookmark
import com.androidexplorer.ui.NameDialog
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.ServerType
import com.androidexplorer.fs.Category
import com.androidexplorer.fs.CategorySource
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.util.formatSize

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(vm: MainViewModel, taskPanel: @Composable () -> Unit) {
    val volumes by vm.volumes.collectAsState()
    val drive by vm.drive.collectAsState()
    val servers by vm.servers.collectAsState()
    val bookmarks by vm.bookmarks.collectAsState()
    val trash by vm.trash.collectAsState()
    var editServer by remember { mutableStateOf<ServerConfig?>(null) }
    var newServer by remember { mutableStateOf(false) }
    var confirmDriveOff by remember { mutableStateOf(false) }
    var addFav by remember { mutableStateOf(false) }
    var favMenu by remember { mutableStateOf<Bookmark?>(null) }
    var favRename by remember { mutableStateOf<Bookmark?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Raziskovalec", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = vm::toggleDual) { Icon(Icons.Filled.VerticalSplit, "Razdeljen pogled (Commander)") }
                    IconButton(onClick = { vm.pushOverlay(Overlay.Storage) }) { Icon(Icons.Filled.PieChart, "Analiza shrambe") }
                    IconButton(onClick = { vm.pushOverlay(Overlay.Settings) }) { Icon(Icons.Filled.Settings, "Nastavitve") }
                },
            )
        },
        bottomBar = taskPanel,
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            section("Priljubljeno")
            if (bookmarks.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Še ni priljubljenih map. V mapi tapnite ☆ ali dodajte pot spodaj.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(bookmarks, span = { GridItemSpan(maxLineSpan) }) { b ->
                ListCard(Icons.Filled.Star, b.name, vm.sourceName(b.sourceId) + " · " + b.path,
                    trailing = { IconButton(onClick = { favMenu = b }) { Icon(Icons.Filled.MoreVert, "Možnosti") } },
                    onLongClick = { favMenu = b }) { vm.openSource(b.sourceId, b.path) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(onClick = { addFav = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Dodaj pot med priljubljene")
                }
            }

            section("Shramba")
            items(volumes, span = { GridItemSpan(maxLineSpan) }) { v ->
                StorageCard(
                    icon = if (v.removable) Icons.Filled.SdCard else Icons.Filled.PhoneAndroid,
                    title = v.name, used = v.total - v.free, total = v.total,
                ) { vm.openSource("local", v.path) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListCard(Icons.Filled.Storage, "Korenska mapa sistema", "/") { vm.openSource("local", "/") }
            }

            section("Kategorije")
            items(categoryTiles) { (cat, icon, color) ->
                CategoryTile(cat.title, icon, color) { vm.openSource(CategorySource.ID, cat.key) }
            }

            section("Oblak")
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconCircle(if (drive.connected) Icons.Filled.Cloud else Icons.Filled.CloudOff, Color(0xFF1E88E5))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Google Drive", style = MaterialTheme.typography.titleMedium)
                                Text(if (drive.connected) (drive.email ?: "Povezan") else "Ni povezan",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (drive.connected) TextButton(onClick = { confirmDriveOff = true }) { Text("Odklopi") }
                            else OutlinedButton(onClick = { vm.connectDrive() }) { Text("Poveži") }
                        }
                        drive.quota?.takeIf { it.total > 0 }?.let { q ->
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(progress = { (q.used.toFloat() / q.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${formatSize(q.used)} od ${formatSize(q.total)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                        if (drive.connected) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.openSource(DriveSource.ID, DriveSource.ROOT) }) { Text("Moj Drive") }
                                OutlinedButton(onClick = { vm.openSource(DriveSource.ID, DriveSource.SHARED) }) {
                                    Icon(Icons.Filled.FolderShared, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Deljeno")
                                }
                                IconButton(onClick = { vm.openSource(DriveSource.ID, DriveSource.STARRED) }) { Icon(Icons.Filled.Star, "Z zvezdico") }
                            }
                        }
                    }
                }
            }

            section("Strežniki (FTP / FTPS / SFTP)")
            items(servers, span = { GridItemSpan(maxLineSpan) }) { s ->
                ListCard(
                    if (s.type == ServerType.SFTP) Icons.Filled.Terminal else Icons.Filled.Dns,
                    s.title, "${s.type.label} · ${if (s.anonymous) "anonymous" else s.username}@${s.host}:${s.port}",
                    trailing = { IconButton(onClick = { editServer = s }) { Icon(Icons.Filled.Edit, "Uredi") } },
                    onLongClick = { editServer = s },
                ) { vm.openSource(s.sourceId) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(onClick = { newServer = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Dodaj strežnik")
                }
            }

            section("Orodja")
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListCard(Icons.Filled.Delete, "Koš", if (trash.isEmpty()) "Prazen" else "${trash.size} elementov · ${formatSize(trash.sumOf { it.size })}") {
                    vm.pushOverlay(Overlay.Trash)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListCard(Icons.Filled.PieChart, "Analiza shrambe", "Kaj zaseda prostor") { vm.pushOverlay(Overlay.Storage) }
            }
        }
    }

    if (newServer || editServer != null) {
        ServerDialog(
            initial = editServer,
            onTest = { vm.testServer(it) },
            onDelete = { vm.deleteServer(it); editServer = null },
            onDismiss = { newServer = false; editServer = null },
            onSave = { vm.saveServer(it); newServer = false; editServer = null },
        )
    }
    if (addFav) AddFavoriteDialog(vm.volumes.value.firstOrNull()?.path ?: "/", onDismiss = { addFav = false }) { name, path ->
        vm.addFavoritePath(name, path).also { if (it == null) addFav = false }
    }
    favMenu?.let { b ->
        val idx = bookmarks.indexOfFirst { it.sourceId == b.sourceId && it.path == b.path }
        AlertDialog(
            onDismissRequest = { favMenu = null },
            title = { Text(b.name) },
            text = {
                Column {
                    Text(vm.sourceName(b.sourceId) + " · " + b.path, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { favRename = b; favMenu = null }) { Text("Preimenuj") }
                    TextButton(enabled = idx > 0, onClick = { vm.moveBookmark(b, -1); favMenu = null }) { Text("Premakni gor") }
                    TextButton(enabled = idx < bookmarks.lastIndex, onClick = { vm.moveBookmark(b, 1); favMenu = null }) { Text("Premakni dol") }
                    TextButton(onClick = { vm.removeBookmark(b); favMenu = null }) { Text("Odstrani", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { favMenu = null }) { Text("Zapri") } },
        )
    }
    favRename?.let { b ->
        NameDialog("Preimenuj priljubljeno", b.name, "Shrani", onDismiss = { favRename = null }) { vm.renameBookmark(b, it); favRename = null }
    }
    if (confirmDriveOff) {
        ConfirmDialog("Odklopi Google Drive", "Aplikacija bo pozabila povezavo z Google Drive.", "Odklopi",
            onDismiss = { confirmDriveOff = false }) { vm.disconnectDrive(); confirmDriveOff = false }
    }
}

private val categoryTiles = listOf(
    Triple(Category.IMAGES, Icons.Filled.Image, Color(0xFF43A047)),
    Triple(Category.VIDEOS, Icons.Filled.VideoFile, Color(0xFFE53935)),
    Triple(Category.AUDIO, Icons.Filled.AudioFile, Color(0xFF8E24AA)),
    Triple(Category.DOCUMENTS, Icons.Filled.Description, Color(0xFF1E88E5)),
    Triple(Category.DOWNLOADS, Icons.Filled.Download, Color(0xFF00897B)),
    Triple(Category.ARCHIVES, Icons.Filled.Archive, Color(0xFF6D4C41)),
    Triple(Category.APKS, Icons.Filled.Android, Color(0xFF7CB342)),
    Triple(Category.RECENT, Icons.Filled.History, Color(0xFFFB8C00)),
    Triple(Category.LARGE, Icons.Filled.Storage, Color(0xFF5E35B1)),
)

private fun LazyGridScope.section(title: String) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
    }
}

@Composable
private fun AddFavoriteDialog(initialPath: String, onDismiss: () -> Unit, onAdd: (String, String) -> String?) {
    var name by remember { mutableStateOf("") }
    var path by remember { mutableStateOf(initialPath.trimEnd('/') + "/") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dodaj priljubljeno pot") },
        text = {
            Column {
                OutlinedTextField(path, { path = it; error = null }, label = { Text("Pot do mape") }, singleLine = true,
                    isError = error != null, supportingText = error?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(name, { name = it }, label = { Text("Ime (neobvezno)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Mape na Drive ali strežniku dodate z ☆ v zgornji vrstici, ko ste v mapi.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(enabled = path.isNotBlank(), onClick = { error = onAdd(name.trim(), path.trim()) }) { Text("Dodaj") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
private fun IconCircle(icon: ImageVector, color: Color) {
    Box(Modifier.size(40.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        Surface(color = color.copy(alpha = 0.15f), modifier = Modifier.fillMaxSize()) {}
        Icon(icon, null, tint = color)
    }
}

@Composable
private fun StorageCard(icon: ImageVector, title: String, used: Long, total: Long, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(icon, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { if (total > 0) used.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
                Text("Zasedeno ${formatSize(used)} od ${formatSize(total)} · prosto ${formatSize(total - used)}",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListCard(
    icon: ImageVector, title: String, subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clip(CardDefaults.shape).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(icon, MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun CategoryTile(title: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clip(CardDefaults.shape).clickable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconCircle(icon, color)
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
