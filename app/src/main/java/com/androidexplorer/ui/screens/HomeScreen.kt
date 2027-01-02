package com.androidexplorer.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.Bookmark
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.ServerType
import com.androidexplorer.fs.Category
import com.androidexplorer.fs.CategorySource
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.StorageVolumeInfo
import com.androidexplorer.ui.ActionSheet
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.DriveState
import com.androidexplorer.ui.GroupCard
import com.androidexplorer.ui.IconTile
import com.androidexplorer.ui.ListRow
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.NameDialog
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.RowDivider
import com.androidexplorer.ui.SectionTitle
import com.androidexplorer.ui.SegmentedMeter
import com.androidexplorer.ui.SheetAction
import com.androidexplorer.ui.UpdateState
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, taskPanel: @Composable () -> Unit) {
    val volumes by vm.volumes.collectAsState()
    val drive by vm.drive.collectAsState()
    val servers by vm.servers.collectAsState()
    val bookmarks by vm.bookmarks.collectAsState()
    val trash by vm.trash.collectAsState()
    val recent by vm.recent.collectAsState()
    val usage by vm.usage.collectAsState()
    val update by vm.update.collectAsState()
    val settings by vm.settings.collectAsState()
    var editServer by remember { mutableStateOf<ServerConfig?>(null) }
    var newServer by remember { mutableStateOf(false) }
    var driveSheet by remember { mutableStateOf(false) }
    var confirmDriveOff by remember { mutableStateOf(false) }
    var addFav by remember { mutableStateOf(false) }
    var favMenu by remember { mutableStateOf<Bookmark?>(null) }
    var favRename by remember { mutableStateOf<Bookmark?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Raziskovalec", style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    IconButton(onClick = vm::toggleDual) { Icon(Icons.Filled.VerticalSplit, "Razdeljen pogled") }
                    IconButton(onClick = { vm.pushOverlay(Overlay.Settings) }) { Icon(Icons.Filled.Settings, "Nastavitve") }
                },
            )
        },
        bottomBar = taskPanel,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 28.dp),
        ) {
            item { SearchField { vm.openSource(LocalSource.ID); vm.startSearch() } }
            item { UpdateBanner(update, vm::showUpdateDialog) }
            volumes.firstOrNull()?.let { v ->
                item {
                    StorageHero(v, usage, onOpen = { vm.openSource(LocalSource.ID, v.path) },
                        onAnalyse = { vm.pushOverlay(Overlay.Storage) }, onClean = { vm.pushOverlay(Overlay.Cleaner) })
                }
            }
            item { Spacer(Modifier.height(16.dp)); CategoryGrid { vm.openSource(CategorySource.ID, it.key) } }

            if (recent.isNotEmpty()) {
                item {
                    SectionTitle("Nedavno", Modifier.padding(top = 16.dp)) {
                        TextButton(onClick = { vm.openSource(CategorySource.ID, Category.RECENT.key) }) { Text("Pokaži vse") }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { it.key }) { f ->
                            Column(Modifier.width(84.dp).clip(MaterialTheme.shapes.medium).clickable { vm.openRecent(f) }) {
                                FileThumb(f, settings, 84, selected = false)
                                Text(f.name, Modifier.padding(horizontal = 4.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            item {
                SectionTitle("Priljubljeno", Modifier.padding(top = 16.dp)) {
                    IconButton(onClick = { addFav = true }) { Icon(Icons.Filled.Add, "Dodaj pot med priljubljene") }
                }
            }
            item {
                GroupCard {
                    if (bookmarks.isEmpty()) Text("V poljubni mapi tapnite zvezdico in mapa bo na voljo tukaj.", Modifier.padding(18.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    bookmarks.forEachIndexed { i, b ->
                        if (i > 0) RowDivider()
                        ListRow(Icons.Filled.FolderSpecial, b.name, vm.locationLabel(b.sourceId, b.path), MaterialTheme.colorScheme.tertiary,
                            onLongClick = { favMenu = b },
                            trailing = { IconButton(onClick = { favMenu = b }) { Icon(Icons.Filled.MoreVert, "Možnosti", tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
                        ) { vm.openSource(b.sourceId, b.path) }
                    }
                }
            }

            item {
                SectionTitle("Oblak in strežniki", Modifier.padding(top = 16.dp)) {
                    IconButton(onClick = { newServer = true }) { Icon(Icons.Filled.Add, "Dodaj strežnik") }
                }
            }
            item {
                GroupCard {
                    DriveRow(drive, onConnect = vm::connectDrive, onMenu = { driveSheet = true }) { vm.openSource(DriveSource.ID, DriveSource.ROOT) }
                    servers.forEach { s ->
                        RowDivider()
                        ListRow(
                            if (s.type == ServerType.SFTP) Icons.Filled.Terminal else Icons.Filled.Dns, s.title,
                            "${s.type.name.substringBefore('_')} · ${if (s.anonymous) "anonimno" else s.username} · ${s.host}", MaterialTheme.colorScheme.secondary,
                            onLongClick = { editServer = s },
                            trailing = { IconButton(onClick = { editServer = s }) { Icon(Icons.Filled.Edit, "Uredi povezavo", tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
                        ) { vm.openSource(s.sourceId) }
                    }
                    if (servers.isEmpty()) {
                        RowDivider()
                        ListRow(Icons.Filled.Dns, "Dodaj strežnik", "FTP, FTPS ali SFTP", MaterialTheme.colorScheme.secondary) { newServer = true }
                    }
                }
            }

            item { SectionTitle("Naprava", Modifier.padding(top = 16.dp)) }
            item {
                GroupCard {
                    volumes.drop(1).forEach { v ->
                        ListRow(Icons.Filled.SdCard, v.name, "Prosto ${formatSize(v.free)} od ${formatSize(v.total)}") { vm.openSource(LocalSource.ID, v.path) }
                        RowDivider()
                    }
                    ListRow(Icons.Filled.Delete, "Koš", if (trash.isEmpty()) "Prazen" else "${countLabel(trash.size)} · ${formatSize(trash.sumOf { it.size })}",
                        MaterialTheme.colorScheme.secondary) { vm.pushOverlay(Overlay.Trash) }
                    RowDivider()
                    ListRow(Icons.Filled.Storage, "Korenska mapa sistema", "/", MaterialTheme.colorScheme.secondary) { vm.openSource(LocalSource.ID, "/") }
                }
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
    if (driveSheet) ActionSheet("Google Drive", drive.email, onDismiss = { driveSheet = false }) {
        SheetAction(Icons.Outlined.FolderShared, "Deljeno z mano") { driveSheet = false; vm.openSource(DriveSource.ID, DriveSource.SHARED) }
        SheetAction(Icons.Filled.Star, "Z zvezdico") { driveSheet = false; vm.openSource(DriveSource.ID, DriveSource.STARRED) }
        SheetAction(Icons.Filled.LinkOff, "Odklopi Google Drive", danger = true) { driveSheet = false; confirmDriveOff = true }
    }
    if (addFav) AddFavoriteDialog(volumes.firstOrNull()?.path ?: "/", onDismiss = { addFav = false }) { name, path ->
        vm.addFavoritePath(name, path).also { if (it == null) addFav = false }
    }
    favMenu?.let { b ->
        val idx = bookmarks.indexOfFirst { it.sourceId == b.sourceId && it.path == b.path }
        ActionSheet(b.name, vm.locationLabel(b.sourceId, b.path), onDismiss = { favMenu = null }) {
            SheetAction(Icons.Filled.DriveFileRenameOutline, "Preimenuj") { favRename = b; favMenu = null }
            SheetAction(Icons.Filled.ArrowUpward, "Premakni gor", enabled = idx > 0) { vm.moveBookmark(b, -1); favMenu = null }
            SheetAction(Icons.Filled.ArrowDownward, "Premakni dol", enabled = idx in 0 until bookmarks.lastIndex) { vm.moveBookmark(b, 1); favMenu = null }
            SheetAction(Icons.Filled.Delete, "Odstrani iz priljubljenih", danger = true) { vm.removeBookmark(b); favMenu = null }
        }
    }
    favRename?.let { b ->
        NameDialog("Preimenuj priljubljeno", b.name, "Shrani", onDismiss = { favRename = null }) { vm.renameBookmark(b, it); favRename = null }
    }
    if (confirmDriveOff) {
        ConfirmDialog("Odklopi Google Drive", "Aplikacija bo pozabila povezavo z Google Drive. Datoteke na Drivu ostanejo.", "Odklopi",
            onDismiss = { confirmDriveOff = false }) { vm.disconnectDrive(); confirmDriveOff = false }
    }
}

@Composable
private fun SearchField(onClick: () -> Unit) =
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Text("Išči po napravi", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable
private fun UpdateBanner(state: UpdateState, onClick: () -> Unit) {
    val (title, text) = when (state) {
        is UpdateState.Available -> "Na voljo je različica ${state.info.versionName}" to "Tapnite za ogled novosti"
        is UpdateState.Downloading -> "Prenašam različico ${state.info.versionName}" to "${(state.progress * 100).toInt()} %"
        is UpdateState.Ready -> "Različica ${state.info.versionName} je pripravljena" to "Tapnite za namestitev"
        else -> return
    }
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SystemUpdate, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (state is UpdateState.Downloading) LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun StorageHero(v: StorageVolumeInfo, usage: Map<String, Long>, onOpen: () -> Unit, onAnalyse: () -> Unit, onClean: () -> Unit) {
    val used = v.total - v.free
    val parts = usageSegments(usage, used)
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(v.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Odpri", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatSize(v.free), style = MaterialTheme.typography.headlineMedium)
                Text("prosto od ${formatSize(v.total)}", Modifier.padding(start = 8.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            SegmentedMeter(parts.map { it.color to (it.size.toFloat() / v.total.coerceAtLeast(1)) }, height = 12.dp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroButton(Icons.Filled.Storage, "Analiza", Modifier.weight(1f), onAnalyse)
                HeroButton(Icons.Filled.CleaningServices, "Počisti", Modifier.weight(1f), onClean)
            }
        }
    }
}

@Composable
private fun HeroButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) =
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }

private class Tile(val category: Category, val label: String, val icon: ImageVector, val kind: FileKind)

private val tiles = listOf(
    Tile(Category.IMAGES, "Slike", FileKind.IMAGE.icon(), FileKind.IMAGE),
    Tile(Category.VIDEOS, "Videi", FileKind.VIDEO.icon(), FileKind.VIDEO),
    Tile(Category.AUDIO, "Glasba", FileKind.AUDIO.icon(), FileKind.AUDIO),
    Tile(Category.DOCUMENTS, "Dokumenti", FileKind.DOC.icon(), FileKind.DOC),
    Tile(Category.DOWNLOADS, "Prenosi", Icons.Filled.Download, FileKind.SHEET),
    Tile(Category.ARCHIVES, "Arhivi", FileKind.ARCHIVE.icon(), FileKind.ARCHIVE),
    Tile(Category.APKS, "Aplikacije", FileKind.APK.icon(), FileKind.APK),
    Tile(Category.RECENT, "Nedavno", Icons.Filled.History, FileKind.SLIDES),
)

@Composable
private fun CategoryGrid(onClick: (Category) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    tiles.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { t ->
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable { onClick(t.category) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    IconTile(t.icon, t.kind.tint(), 54.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(t.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DriveRow(drive: DriveState, onConnect: () -> Unit, onMenu: () -> Unit, onOpen: () -> Unit) {
    val quota = drive.quota?.takeIf { it.total > 0 }
    val sub = when {
        !drive.connected -> "Ni povezan"
        quota != null -> "${formatSize(quota.used)} od ${formatSize(quota.total)}"
        else -> drive.email ?: "Povezan"
    }
    ListRow(Icons.Filled.Cloud, "Google Drive", sub,
        trailing = {
            if (drive.connected) IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, "Možnosti", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            else TextButton(onClick = onConnect) { Text("Poveži") }
        }) { if (drive.connected) onOpen() else onConnect() }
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
