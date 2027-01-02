package com.androidexplorer.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.androidexplorer.data.AppSettings
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.BatchRenameDialog
import com.androidexplorer.ui.BrowserState
import com.androidexplorer.ui.CompressDialog
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.NameDialog
import com.androidexplorer.ui.SortDialog
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.FileOpener
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatSize
import java.io.File

internal sealed interface BDialog {
    data object NewFolder : BDialog
    data object NewFile : BDialog
    data object Sort : BDialog
    data class Rename(val f: VFile) : BDialog
    data class Delete(val items: List<VFile>) : BDialog
    data class Compress(val items: List<VFile>) : BDialog
    data class BatchRename(val items: List<VFile>) : BDialog
    data class MergePdf(val items: List<VFile>) : BDialog
    data class ImagesPdf(val items: List<VFile>) : BDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(vm: MainViewModel, taskPanel: @Composable () -> Unit) {
    val s by vm.state.collectAsState()
    val settings by vm.settings.collectAsState()
    val clip by vm.clipboard.collectAsState()
    val ctx = LocalContext.current
    var dialog by remember { mutableStateOf<BDialog?>(null) }
    var menu by remember { mutableStateOf(false) }
    var selMenu by remember { mutableStateOf(false) }
    val selecting = s.selection.isNotEmpty()
    val selected = s.files.filter { it.key in s.selection }

    val uploader = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.uploadUris(uris) }

    fun requestDelete(items: List<VFile>) {
        if (settings.confirmDelete) dialog = BDialog.Delete(items) else vm.delete(items)
    }

    Scaffold(
        topBar = {
            Column {
                when {
                    selecting -> TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Prekliči izbiro") } },
                        title = { Text("${s.selection.size} izbranih") },
                        actions = {
                            IconButton(onClick = { vm.copySelection(false) }) { Icon(Icons.Filled.ContentCopy, "Kopiraj") }
                            if (!s.readOnly || selected.all { it.source == LocalSource.ID }) {
                                IconButton(onClick = { vm.copySelection(true) }) { Icon(Icons.Filled.ContentCut, "Izreži") }
                                IconButton(onClick = { requestDelete(selected) }) { Icon(Icons.Filled.Delete, "Izbriši") }
                            }
                            Box {
                                IconButton(onClick = { selMenu = true }) { Icon(Icons.Filled.MoreVert, "Več") }
                                DropdownMenu(expanded = selMenu, onDismissRequest = { selMenu = false }) {
                                    val single = selected.singleOrNull()
                                    MenuItem("Izberi vse", Icons.Filled.SelectAll) { selMenu = false; vm.selectAll() }
                                    MenuItem("Obrni izbiro", Icons.Filled.SelectAll) { selMenu = false; vm.invertSelection() }
                                    if (single != null) {
                                        MenuItem("Preimenuj", Icons.Filled.DriveFileRenameOutline) { selMenu = false; dialog = BDialog.Rename(single) }
                                        MenuItem("Lastnosti", Icons.Filled.Info) { selMenu = false; vm.showProperties(single); vm.clearSelection() }
                                        if (!single.isDirectory) MenuItem("Odpri z …", Icons.AutoMirrored.Filled.OpenInNew) { selMenu = false; vm.clearSelection(); vm.openFile(single, true) }
                                    }
                                    SelectionTools(vm, s, selected, close = { selMenu = false }) { dialog = it }
                                    if (selected.none { it.isDirectory }) MenuItem("Deli", Icons.Filled.Share) { selMenu = false; vm.share(selected) }
                                    if (selected.any { it.source != LocalSource.ID })
                                        MenuItem("Prenesi v Prenosi", Icons.Filled.Download) { selMenu = false; vm.downloadToLocal(selected) }
                                    if (single != null && single.source == LocalSource.ID)
                                        MenuItem("Kopiraj pot", Icons.Filled.Link) { selMenu = false; FileOpener.copyText(ctx, "pot", single.path); vm.clearSelection() }
                                }
                            }
                        },
                    )
                    s.searchQuery != null -> SearchBar(s.searchQuery!!, onQuery = vm::search, onClose = vm::closeSearch)
                    else -> TopAppBar(
                        navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                        title = {
                            Column {
                                Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                s.location?.let {
                                    Text(vm.sourceName(it.sourceId), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        actions = {
                            if (vm.isArchiveLocation(s.location)) IconButton(onClick = vm::extractOpened) { Icon(Icons.Filled.Unarchive, "Razširi vse") }
                            IconButton(onClick = vm::startSearch) { Icon(Icons.Filled.Search, "Iskanje") }
                            IconButton(onClick = vm::toggleBookmark) {
                                Icon(if (s.bookmarked) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    if (s.bookmarked) "Odstrani iz priljubljenih" else "Dodaj med priljubljene")
                            }
                            IconButton(onClick = vm::toggleDual) { Icon(Icons.Filled.VerticalSplit, "Razdeljen pogled") }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Več") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    if (!s.readOnly) {
                                        MenuItem("Nova mapa", Icons.Filled.CreateNewFolder) { menu = false; dialog = BDialog.NewFolder }
                                        MenuItem("Nova datoteka", Icons.Filled.NoteAdd) { menu = false; dialog = BDialog.NewFile }
                                        MenuItem("Naloži datoteke sem", Icons.Filled.Upload) { menu = false; uploader.launch(arrayOf("*/*")) }
                                    }
                                    MenuItem("Razvrsti in prikaz", Icons.Filled.Sort) { menu = false; dialog = BDialog.Sort }
                                    MenuItem("Izberi vse", Icons.Filled.SelectAll) { menu = false; vm.selectAll() }
                                    MenuItem(if (settings.grid) "Pogled: seznam" else "Pogled: mreža",
                                        if (settings.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView) {
                                        menu = false; vm.settingsStore.update { it.copy(grid = !it.grid) }
                                    }
                                    MenuItem("Mapa višje", Icons.Filled.ArrowUpward) { menu = false; vm.goUp() }
                                    MenuItem("Osveži", Icons.Filled.Refresh) { menu = false; vm.refresh() }
                                    MenuItem("Domov", Icons.Filled.Home) { menu = false; vm.goHome() }
                                }
                            }
                        },
                    )
                }
                if (s.searchQuery == null) Breadcrumbs(s.crumbs) { c -> s.location?.let { vm.open(it.copy(path = c)) } }
                if (s.loading || s.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        floatingActionButton = {
            if (!selecting && !s.readOnly && clip == null && s.searchQuery == null) {
                FloatingActionButton(onClick = { dialog = BDialog.NewFolder }) { Icon(Icons.Filled.CreateNewFolder, "Nova mapa") }
            }
        },
        bottomBar = {
            Column {
                clip?.let { c ->
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, tonalElevation = 3.dp) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (c.cut) Icons.Filled.ContentCut else Icons.Filled.ContentCopy, null)
                            Spacer(Modifier.width(12.dp))
                            Text("${c.items.size} v odložišču", Modifier.weight(1f))
                            TextButton(onClick = vm::clearClipboard) { Text("Prekliči") }
                            Button(onClick = vm::paste, enabled = !s.readOnly) {
                                Icon(Icons.Filled.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(if (c.cut) "Premakni sem" else "Prilepi")
                            }
                        }
                    }
                }
                taskPanel()
            }
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = false, onRefresh = { vm.refresh() }, modifier = Modifier.padding(pad).fillMaxSize()) {
            when {
                s.error != null && s.files.isEmpty() -> ErrorState(s.error!!, s.authRequired, onRetry = { vm.refresh() }, onAuth = vm::connectDrive)
                !s.loading && !s.searching && s.files.isEmpty() -> EmptyState(if (s.searchQuery != null) "Ni zadetkov" else "Mapa je prazna")
                settings.grid -> FileGrid(s.files, s.selection, settings, onClick = { vm.onClick(it) }, onLong = { vm.onLongClick(it) })
                else -> FileList(s.files, s.selection, settings, showParent = s.searchQuery != null || s.location?.sourceId == "category",
                    onClick = { vm.onClick(it) }, onLong = { vm.onLongClick(it) },
                    menu = { f, close ->
                        ItemMenu(f, s.readOnly, close, vm,
                            onRename = { dialog = BDialog.Rename(f) },
                            onDelete = { requestDelete(listOf(f)) },
                            onCompress = { dialog = BDialog.Compress(listOf(f)) })
                    })
            }
        }
    }

    BrowserDialogs(vm, settings, dialog) { dialog = it }
}


/** Pogovorna okna brskalnika (skupna za enojni in razdeljeni pogled). */
@Composable
internal fun BrowserDialogs(vm: MainViewModel, settings: AppSettings, dialog: BDialog?, setDialog: (BDialog?) -> Unit) {
    when (val d = dialog) {
        BDialog.NewFolder -> NameDialog("Nova mapa", confirm = "Ustvari", onDismiss = { setDialog(null) }) { vm.mkdir(it); setDialog(null) }
        BDialog.NewFile -> NameDialog("Nova datoteka", "novo.txt", "Ustvari", selectBaseName = true, onDismiss = { setDialog(null) }) { vm.newFile(it); setDialog(null) }
        BDialog.Sort -> SortDialog(settings, onDismiss = { setDialog(null) }) { vm.settingsStore.update(it) }
        is BDialog.Rename -> NameDialog("Preimenuj", d.f.name, "Preimenuj", selectBaseName = !d.f.isDirectory, onDismiss = { setDialog(null) }) {
            if (it != d.f.name) vm.rename(d.f, it); setDialog(null)
        }
        is BDialog.Delete -> ConfirmDialog(
            "Izbriši",
            (if (d.items.size == 1) "Izbrišem »${d.items[0].name}«?" else "Izbrišem ${d.items.size} elementov?") +
                when {
                    d.items.all { it.source == LocalSource.ID } && settings.useTrash -> "\nElementi bodo premaknjeni v koš."
                    d.items.all { it.source == "drive" } -> "\nElementi bodo premaknjeni v koš Google Drive."
                    d.items.any { it.source != LocalSource.ID } -> "\nBrisanje na strežniku je trajno!"
                    else -> "\nBrisanje je trajno!"
                },
            onDismiss = { setDialog(null) },
        ) { vm.delete(d.items); setDialog(null) }
        is BDialog.Compress -> CompressDialog(d.items.singleOrNull()?.let { if (it.isDirectory) it.name else it.name.substringBeforeLast('.') } ?: "arhiv",
            onDismiss = { setDialog(null) }) { name, format, pw, level -> vm.compress(d.items, name, format, pw, level); setDialog(null) }
        is BDialog.BatchRename -> {
            val all by vm.state.collectAsState()
            val keys = remember(d) { d.items.map { it.key }.toSet() }
            BatchRenameDialog(d.items, all.files.filter { it.key !in keys }.map { it.name }.toSet(), onDismiss = { setDialog(null) }) { vm.batchRename(d.items, it); setDialog(null) }
        }
        is BDialog.MergePdf -> NameDialog("Združi ${d.items.size} PDF", "zdruzeno.pdf", "Združi", selectBaseName = true, onDismiss = { setDialog(null) }) { vm.pdfMerge(d.items, it); setDialog(null) }
        is BDialog.ImagesPdf -> NameDialog("PDF iz slik", "slike.pdf", "Ustvari", selectBaseName = true, onDismiss = { setDialog(null) }) { vm.imagesToPdf(d.items, it); setDialog(null) }
        null -> {}
    }
}

/** Orodja za izbrane datoteke, skupna enojnemu in razdeljenemu pogledu. */
@Composable
internal fun SelectionTools(vm: MainViewModel, s: BrowserState, selected: List<VFile>, close: () -> Unit, open: (BDialog) -> Unit) {
    if (selected.isEmpty()) return
    val local = selected.all { it.source == LocalSource.ID }
    val kinds = selected.map { MimeUtil.kindOf(it) }.toSet()
    if (selected.size > 1 && !s.readOnly) MenuItem("Preimenuj vse …", Icons.Filled.DriveFileRenameOutline) { close(); open(BDialog.BatchRename(selected)) }
    if (local && FileKind.ARCHIVE in kinds) MenuItem("Razširi", Icons.Filled.Unarchive) { close(); vm.extractAll(selected) }
    if (local) MenuItem("Stisni …", Icons.Filled.Archive) { close(); open(BDialog.Compress(selected)) }
    if (local && selected.size > 1 && kinds == setOf(FileKind.PDF)) MenuItem("Združi PDF", Icons.Filled.PictureAsPdf) { close(); open(BDialog.MergePdf(selected)) }
    if (local && kinds == setOf(FileKind.IMAGE)) MenuItem("Ustvari PDF", Icons.Filled.PictureAsPdf) { close(); open(BDialog.ImagesPdf(selected)) }
}

@Composable
internal fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
internal fun ItemMenu(
    f: VFile, readOnly: Boolean, close: () -> Unit, vm: MainViewModel,
    onRename: () -> Unit, onDelete: () -> Unit, onCompress: () -> Unit,
) {
    val local = f.source == LocalSource.ID
    val canWrite = !readOnly || local
    if (f.isDirectory) MenuItem("Odpri", Icons.Filled.FolderOpen) { close(); vm.onClick(f) }
    else MenuItem("Odpri z …", Icons.AutoMirrored.Filled.OpenInNew) { close(); vm.openFile(f, true) }
    if (readOnly && f.parent != null) MenuItem("Pokaži v mapi", Icons.Filled.FolderOpen) { close(); vm.openLocationOf(f) }
    MenuItem("Kopiraj", Icons.Filled.ContentCopy) { close(); vm.copyItems(listOf(f), false) }
    if (canWrite) {
        MenuItem("Izreži", Icons.Filled.ContentCut) { close(); vm.copyItems(listOf(f), true) }
        MenuItem("Preimenuj", Icons.Filled.DriveFileRenameOutline) { close(); onRename() }
        MenuItem("Izbriši", Icons.Filled.Delete) { close(); onDelete() }
    }
    if (!f.isDirectory) MenuItem("Deli", Icons.Filled.Share) { close(); vm.share(listOf(f)) }
    if (local && vm.isArchive(f)) MenuItem("Razširi sem", Icons.Filled.Unarchive) { close(); vm.extract(f) }
    if (local) MenuItem("Stisni …", Icons.Filled.Archive) { close(); onCompress() }
    if (!local) MenuItem("Prenesi v Prenosi", Icons.Filled.Download) { close(); vm.downloadToLocal(listOf(f)) }
    HorizontalDivider()
    MenuItem("Lastnosti", Icons.Filled.Info) { close(); vm.showProperties(f) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(query) }
    val focus = remember { FocusRequester() }
    TopAppBar(
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zapri iskanje") } },
        title = {
            TextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Išči v tej mapi in podmapah …") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onQuery(text) }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        actions = {
            IconButton(onClick = { onQuery(text) }) { Icon(Icons.Filled.Search, "Išči") }
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun Breadcrumbs(crumbs: List<com.androidexplorer.fs.Crumb>, onClick: (String) -> Unit) {
    if (crumbs.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(crumbs) { state.scrollToItem((crumbs.size - 1).coerceAtLeast(0)) }
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(crumbs) { i, c ->
            if (i > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onClick(c.path) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(c.name, maxLines = 1, fontWeight = if (i == crumbs.lastIndex) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

private val thumbKinds = setOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.PDF, FileKind.APK)

@Composable
internal fun FileThumb(f: VFile, settings: AppSettings, size: Int, selected: Boolean) {
    val kind = MimeUtil.kindOf(f)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        if (selected) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
        } else if (settings.showThumbnails && f.source == LocalSource.ID && kind in thumbKinds) {
            Box(Modifier.fillMaxSize().background(kind.tint().copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(kind.icon(), null, tint = kind.tint())
                AsyncImage(model = File(f.path), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        } else {
            Box(Modifier.fillMaxSize().background(kind.tint().copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(kind.icon(), null, tint = kind.tint(), modifier = Modifier.size((size * 0.6).dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileList(
    files: List<VFile>, selection: Set<String>, settings: AppSettings, showParent: Boolean,
    onClick: (VFile) -> Unit, onLong: (VFile) -> Unit,
    compact: Boolean = false,
    menu: @Composable (VFile, () -> Unit) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        items(files, key = { it.key }) { f ->
            val sel = f.key in selection
            var open by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth()
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .combinedClickable(onClick = { onClick(f) }, onLongClick = { onLong(f) })
                    .padding(start = if (compact) 8.dp else 16.dp, top = if (compact) 3.dp else 8.dp, bottom = if (compact) 3.dp else 8.dp, end = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileThumb(f, settings, if (compact) 32 else 44, sel)
                Spacer(Modifier.width(if (compact) 8.dp else 14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                        color = if (f.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    val info = buildList {
                        if (f.isDirectory) { if (f.childCount >= 0) add("${f.childCount} el.") } else add(formatSize(f.size))
                        if (f.modified > 0) add(formatDate(f.modified))
                    }.joinToString("  ·  ")
                    Text(if (showParent && f.parent != null) "$info\n${f.parent}" else info,
                        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Možnosti", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu(f) { open = false } }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileGrid(files: List<VFile>, selection: Set<String>, settings: AppSettings, onClick: (VFile) -> Unit, onLong: (VFile) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 88.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(files, key = { it.key }) { f ->
            val sel = f.key in selection
            Column(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .combinedClickable(onClick = { onClick(f) }, onLongClick = { onLong(f) })
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) { FileThumb(f, settings, 84, sel) }
                Spacer(Modifier.height(4.dp))
                Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun EmptyState(text: String) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.FolderOpen, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ErrorState(error: String, auth: Boolean, onRetry: () -> Unit, onAuth: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Napaka", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
                Text(error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                if (auth) Button(onClick = onAuth) { Text("Prijava v Google Drive") }
                else Button(onClick = onRetry) { Text("Poskusi znova") }
            }
        }
    }
}
