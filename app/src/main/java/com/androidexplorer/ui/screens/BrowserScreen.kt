package com.androidexplorer.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Density
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.fs.CategorySource
import com.androidexplorer.fs.Crumb
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.TypeFilter
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.ActionSheet
import com.androidexplorer.ui.BrowserState
import com.androidexplorer.ui.BulkRenameSheet
import com.androidexplorer.ui.Clipboard
import com.androidexplorer.ui.CompressDialog
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.Location
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.MessageState
import com.androidexplorer.ui.NameDialog
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.Pane
import com.androidexplorer.ui.SheetAction
import com.androidexplorer.ui.SortSheet
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.ApkIcon
import com.androidexplorer.util.FileOpener
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatDay
import com.androidexplorer.util.formatSize
import java.io.File
import kotlinx.coroutines.delay

internal sealed interface BDialog {
    data object NewFolder : BDialog
    data object NewFile : BDialog
    data object Sort : BDialog
    data class Rename(val f: VFile) : BDialog
    data class BulkRename(val items: List<VFile>) : BDialog
    /** List z dejanji za en element oziroma za izbiro. */
    data class Item(val f: VFile) : BDialog
    data class Selection(val items: List<VFile>, val location: Location?) : BDialog
    data class Delete(val items: List<VFile>) : BDialog
    data class Compress(val items: List<VFile>) : BDialog
    /** Nov PDF iz izbranih dokumentov PDF ali slik. */
    data class MakePdf(val items: List<VFile>, val merge: Boolean) : BDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(vm: MainViewModel, taskPanel: @Composable () -> Unit) {
    val s by vm.panes[0].state.collectAsState()
    val settings by vm.settings.collectAsState()
    val clip by vm.clipboard.collectAsState()
    var dialog by remember { mutableStateOf<BDialog?>(null) }
    var menu by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    val selecting = s.selection.isNotEmpty()
    val selected = remember(s.files, s.selection) { s.files.filter { it.key in s.selection } }
    val loc = s.location

    val uploader = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.uploadUris(uris) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                when {
                    selecting -> SelectionTopBar(selected, s.files.size, vm::clearSelection, vm::selectAll)
                    s.searchQuery != null -> SearchBar(s.searchQuery!!, live = !s.isRemote, onQuery = vm::search, onClose = vm::closeSearch)
                    else -> TopAppBar(
                        colors = browserBarColors(),
                        navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                        title = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        actions = {
                            IconButton(onClick = vm::startSearch) { Icon(Icons.Filled.Search, "Iskanje") }
                            IconButton(onClick = vm::toggleBookmark) {
                                Icon(if (s.bookmarked) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    if (s.bookmarked) "Odstrani iz priljubljenih" else "Dodaj med priljubljene",
                                    tint = if (s.bookmarked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Več") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    MenuItem("Izberi vse", Icons.Filled.SelectAll) { menu = false; vm.selectAll() }
                                    MenuItem("Osveži", Icons.Filled.Refresh) { menu = false; vm.refresh() }
                                    MenuItem("Razdeljen pogled", Icons.Filled.VerticalSplit) { menu = false; vm.toggleDual() }
                                    MenuItem("Mapa višje", Icons.Filled.ArrowUpward) { menu = false; vm.goUp() }
                                    MenuItem("Domov", Icons.Filled.Home) { menu = false; vm.goHome() }
                                }
                            }
                        },
                    )
                }
                if (s.searchQuery == null && !selecting) Breadcrumbs(s.crumbs, home = vm::goHome) { c -> loc?.let { vm.open(it.copy(path = c)) } }
                ViewBar(s, settings, onSort = { dialog = BDialog.Sort }, onFilter = vm.panes[0]::setFilter) {
                    vm.settingsStore.update { it.copy(grid = !it.grid) }
                }
                Box(Modifier.height(3.dp)) { if (s.loading || s.searching) LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
        },
        floatingActionButton = {
            if (!selecting && !s.readOnly && clip == null && s.searchQuery == null && s.error == null) {
                FloatingActionButton(onClick = { create = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Filled.Add, "Dodaj") }
            }
        },
        bottomBar = {
            Column {
                when {
                    selecting -> SelectionBar(vm, s.readOnly, loc, selected) { dialog = it }
                    clip != null -> ClipboardBar(clip!!, enabled = !s.readOnly && s.searchQuery == null, onClear = vm::clearClipboard, onPaste = vm::paste)
                }
                taskPanel()
            }
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = false, onRefresh = { vm.refresh() }, modifier = Modifier.padding(pad).fillMaxSize()) {
            FilePane(vm, vm.panes[0], s, compact = settings.density == Density.COMPACT, onMore = { dialog = BDialog.Item(it) })
        }
    }

    if (create) ActionSheet("Dodaj v »${s.title}«", onDismiss = { create = false }) {
        SheetAction(Icons.Filled.CreateNewFolder, "Nova mapa") { create = false; dialog = BDialog.NewFolder }
        SheetAction(Icons.AutoMirrored.Filled.NoteAdd, "Nova besedilna datoteka") { create = false; dialog = BDialog.NewFile }
        SheetAction(Icons.Filled.Upload, "Naloži datoteke sem") { create = false; uploader.launch(arrayOf("*/*")) }
    }
    BrowserDialogs(vm, settings, s.readOnly, dialog) { dialog = it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun browserBarColors() = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)

/** Vsebina ene plošče: datoteke, prazno stanje ali napaka. */
@Composable
internal fun FilePane(vm: MainViewModel, pane: Pane, s: BrowserState, compact: Boolean, onMore: (VFile) -> Unit) {
    val settings by vm.settings.collectAsState()
    val loc = s.location ?: return
    when {
        s.error != null && s.files.isEmpty() ->
            if (s.authRequired) MessageState(Icons.Filled.Lock, "Potrebna je prijava", s.error) { Button(onClick = vm::connectDrive) { Text("Prijava v Google Drive") } }
            else MessageState(Icons.Filled.ErrorOutline, "Mape ni mogoče odpreti", s.error, error = true) { Button(onClick = { pane.refresh() }) { Text("Poskusi znova") } }
        s.files.isEmpty() && (s.loading || s.searching) -> {}
        s.files.isEmpty() -> when {
            s.searchQuery.isNullOrBlank() -> MessageState(Icons.Filled.FolderOpen, "Mapa je prazna")
            else -> MessageState(Icons.Filled.Search, "Ni zadetkov", "Nobeno ime ne vsebuje »${s.searchQuery}«.")
        }
        settings.grid && !compact -> FileGrid(s.files, s.selection, settings, pane.gridState(loc), onClick = { vm.onClick(it, pane) }, onLong = { vm.onLongClick(it, pane) })
        else -> FileList(
            s.files, s.selection, settings, pane.listState(loc), compact = compact,
            subtitle = if (s.searchQuery != null || loc.sourceId == CategorySource.ID) { f -> f.parent?.let { vm.locationLabel(f.source, it) } } else { _ -> null },
            onClick = { vm.onClick(it, pane) }, onLong = { vm.onLongClick(it, pane) }, onMore = onMore,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionTopBar(selected: List<VFile>, total: Int, onClear: () -> Unit, onAll: () -> Unit) = TopAppBar(
    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer, navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer),
    navigationIcon = { IconButton(onClick = onClear) { Icon(Icons.Filled.Close, "Prekliči izbiro") } },
    title = {
        Column {
            Text("Izbrano: ${selected.size} od $total", maxLines = 1)
            val size = selected.sumOf { it.size }
            if (size > 0) Text(formatSize(size), style = MaterialTheme.typography.labelMedium)
        }
    },
    actions = { if (selected.size < total) IconButton(onClick = onAll) { Icon(Icons.Filled.SelectAll, "Izberi vse") } },
)

/** Vrstica z razvrščanjem, filtri vrst in preklopom med seznamom in mrežo. */
@Composable
private fun ViewBar(s: BrowserState, settings: AppSettings, onSort: () -> Unit, onFilter: (TypeFilter?) -> Unit, onToggleGrid: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onSort, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text(settings.sortBy.label)
            Spacer(Modifier.width(4.dp))
            Icon(if (settings.ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                if (settings.ascending) "naraščajoče" else "padajoče", Modifier.size(16.dp))
        }
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
            // En sam filter nima smisla: seznam bi ostal skoraj enak.
            if (s.filters.size > 1 || s.filter != null) items(s.filters) { f ->
                FilterChip(selected = s.filter == f, onClick = { onFilter(if (s.filter == f) null else f) }, label = { Text(f.label) })
            }
        }
        IconButton(onClick = onToggleGrid) {
            Icon(if (settings.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                if (settings.grid) "Prikaži kot seznam" else "Prikaži kot mrežo", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable
private fun SelectionBar(vm: MainViewModel, readOnly: Boolean, loc: Location?, selected: List<VFile>, setDialog: (BDialog) -> Unit) {
    val local = selected.all { it.source == LocalSource.ID }
    val writable = !readOnly || local
    val settings by vm.settings.collectAsState()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 4.dp)) {
            BarAction(Icons.Filled.ContentCopy, "Kopiraj") { vm.copySelection(false) }
            if (writable) BarAction(Icons.AutoMirrored.Filled.DriveFileMove, "Premakni") { vm.copySelection(true) }
            if (selected.none { it.isDirectory }) BarAction(Icons.Filled.Share, "Deli") { vm.share(selected) }
            if (writable) BarAction(Icons.Filled.Delete, "Izbriši") { if (settings.confirmDelete) setDialog(BDialog.Delete(selected)) else vm.delete(selected) }
            BarAction(Icons.Filled.MoreHoriz, "Več") { setDialog(BDialog.Selection(selected, loc)) }
        }
    }
}

@Composable
private fun RowScope.BarAction(icon: ImageVector, label: String, onClick: () -> Unit) =
    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }

@Composable
private fun ClipboardBar(c: Clipboard, enabled: Boolean, onClear: () -> Unit, onPaste: () -> Unit) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) { Icon(Icons.Filled.Close, "Prekliči") }
            Column(Modifier.weight(1f)) {
                Text(if (c.items.size == 1) c.items[0].name else countLabel(c.items.size), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Odprite ciljno mapo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onPaste, enabled = enabled) { Text(if (c.cut) "Premakni sem" else "Kopiraj sem") }
        }
    }

/** Pogovorna okna brskalnika (skupna za enojni in razdeljeni pogled). */
@Composable
internal fun BrowserDialogs(vm: MainViewModel, settings: AppSettings, readOnly: Boolean, dialog: BDialog?, setDialog: (BDialog?) -> Unit) {
    val close = { setDialog(null) }
    fun requestDelete(items: List<VFile>) { if (settings.confirmDelete) setDialog(BDialog.Delete(items)) else { close(); vm.delete(items) } }
    when (val d = dialog) {
        BDialog.NewFolder -> NameDialog("Nova mapa", confirm = "Ustvari", onDismiss = close) { vm.mkdir(it); close() }
        BDialog.NewFile -> NameDialog("Nova datoteka", "novo.txt", "Ustvari", selectBaseName = true, onDismiss = close) { vm.newFile(it); close() }
        BDialog.Sort -> SortSheet(settings, onDismiss = close) { vm.settingsStore.update(it) }
        is BDialog.Rename -> NameDialog("Preimenuj", d.f.name, "Preimenuj", selectBaseName = !d.f.isDirectory, onDismiss = close) {
            if (it != d.f.name) vm.rename(d.f, it); close()
        }
        is BDialog.BulkRename -> BulkRenameSheet(vm, d.items, onDismiss = close)
        is BDialog.Delete -> {
            val trashed = d.items.count { it.source == LocalSource.ID && vm.registry.local.goesToTrash(it) || it.source == DriveSource.ID }
            ConfirmDialog(
                if (d.items.size == 1) "Izbrišem »${d.items[0].name}«?" else "Izbrišem ${countLabel(d.items.size)}?",
                when (trashed) {
                    d.items.size -> if (d.items.all { it.source == DriveSource.ID }) "Premaknjeno bo v koš Google Drive." else "Premaknjeno bo v koš, od koder lahko obnovite."
                    0 -> "Brisanje je trajno in ga ni mogoče razveljaviti."
                    else -> "V koš jih bo šlo $trashed, ostali bodo izbrisani trajno."
                },
                "Izbriši", onDismiss = close,
            ) { vm.delete(d.items); close() }
        }
        is BDialog.Compress -> CompressDialog((if (d.items.size == 1) d.items[0].name.substringBeforeLast('.') else "arhiv"), onDismiss = close) { name, pass, format, level ->
            vm.compress(d.items, name, pass, format, level); close()
        }
        is BDialog.MakePdf -> NameDialog(if (d.merge) "Združi v en PDF" else "Slike v PDF", if (d.merge) "Združeno.pdf" else "Slike.pdf", "Ustvari", selectBaseName = true, onDismiss = close) {
            if (d.merge) vm.pdfMerge(d.items, it) else vm.imagesToPdf(d.items, it); close()
        }
        is BDialog.Item -> ItemSheet(vm, d.f, readOnly, close, setDialog, onDelete = { requestDelete(listOf(d.f)) })
        is BDialog.Selection -> SelectionSheet(vm, d.items, readOnly, d.location, close, setDialog)
        null -> {}
    }
}

@Composable
internal fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

/** Dejanja za eno datoteko ali mapo. */
@Composable
private fun ItemSheet(vm: MainViewModel, f: VFile, readOnly: Boolean, close: () -> Unit, setDialog: (BDialog?) -> Unit, onDelete: () -> Unit) {
    val local = f.source == LocalSource.ID
    val canWrite = !readOnly || local
    val info = listOfNotNull(if (f.isDirectory) f.childCount.takeIf { it >= 0 }?.let(::countLabel) else formatSize(f.size), formatDate(f.modified).ifEmpty { null })
    ActionSheet(f.name, info.joinToString(" · "), onDismiss = close) {
        if (!f.isDirectory) SheetAction(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z drugo aplikacijo") { close(); vm.openFile(f, true) }
        if (readOnly && f.parent != null) SheetAction(Icons.Filled.FolderOpen, "Pokaži v mapi") { close(); vm.openLocationOf(f) }
        if (!f.isDirectory) SheetAction(Icons.Filled.Share, "Deli") { close(); vm.share(listOf(f)) }
        SheetAction(Icons.Filled.ContentCopy, "Kopiraj") { close(); vm.copyItems(listOf(f), cut = false) }
        if (canWrite) {
            SheetAction(Icons.AutoMirrored.Filled.DriveFileMove, "Premakni") { close(); vm.copyItems(listOf(f), cut = true) }
            SheetAction(Icons.Filled.DriveFileRenameOutline, "Preimenuj") { setDialog(BDialog.Rename(f)) }
        }
        if (local && !f.isDirectory && ArchiveUtil.isSupported(f.name) && f.extension != "apk")
            SheetAction(Icons.Filled.Unarchive, "Odpri arhiv") { close(); vm.pushOverlay(Overlay.Archive(File(f.path))) }
        if (local && !readOnly) SheetAction(Icons.Filled.Archive, "Stisni v arhiv …") { setDialog(BDialog.Compress(listOf(f))) }
        if (local && !readOnly && MimeUtil.kindOf(f) == FileKind.IMAGE) SheetAction(Icons.Filled.PictureAsPdf, "Pretvori v PDF …") { setDialog(BDialog.MakePdf(listOf(f), merge = false)) }
        if (!local) SheetAction(Icons.Filled.Download, "Prenesi v Prenosi") { close(); vm.downloadToLocal(listOf(f)) }
        SheetAction(Icons.Filled.Info, "Lastnosti") { close(); vm.showProperties(f) }
        if (canWrite) SheetAction(Icons.Filled.Delete, "Izbriši", danger = true, onClick = onDelete)
    }
}

/** Dodatna dejanja za izbrane elemente. */
@Composable
private fun SelectionSheet(vm: MainViewModel, items: List<VFile>, readOnly: Boolean, loc: Location?, close: () -> Unit, setDialog: (BDialog?) -> Unit) {
    val ctx = LocalContext.current
    val single = items.singleOrNull()
    val local = items.all { it.source == LocalSource.ID }
    ActionSheet(single?.name ?: "Izbrano: ${countLabel(items.size)}", onDismiss = close) {
        if (!readOnly) {
            if (single != null) SheetAction(Icons.Filled.DriveFileRenameOutline, "Preimenuj") { setDialog(BDialog.Rename(single)) }
            else SheetAction(Icons.Filled.DriveFileRenameOutline, "Preimenuj vse …") { setDialog(BDialog.BulkRename(items)) }
        }
        if (local && loc?.sourceId == LocalSource.ID) SheetAction(Icons.Filled.Archive, "Stisni v arhiv …") { setDialog(BDialog.Compress(items)) }
        if (local && !readOnly) {
            val kinds = items.map { MimeUtil.kindOf(it) }.toSet()
            if (items.size > 1 && kinds == setOf(FileKind.PDF)) SheetAction(Icons.Filled.PictureAsPdf, "Združi v en PDF …") { setDialog(BDialog.MakePdf(items, merge = true)) }
            if (kinds == setOf(FileKind.IMAGE)) SheetAction(Icons.Filled.PictureAsPdf, "Slike v PDF …") { setDialog(BDialog.MakePdf(items, merge = false)) }
        }
        if (!local) SheetAction(Icons.Filled.Download, "Prenesi v Prenosi") { close(); vm.downloadToLocal(items) }
        if (single != null) {
            if (!single.isDirectory) SheetAction(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z drugo aplikacijo") { close(); vm.clearSelection(); vm.openFile(single, true) }
            if (local) SheetAction(Icons.Filled.Link, "Kopiraj pot") { close(); FileOpener.copyText(ctx, "pot", single.path); vm.clearSelection() }
            SheetAction(Icons.Filled.Info, "Lastnosti") { close(); vm.showProperties(single); vm.clearSelection() }
        }
        SheetAction(Icons.Filled.Flip, "Obrni izbiro") { close(); vm.invertSelection() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchBar(query: String, live: Boolean, onQuery: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(query) }
    val focus = remember { FocusRequester() }
    TopAppBar(
        colors = browserBarColors(),
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zapri iskanje") } },
        title = {
            TextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Išči v tej mapi in podmapah") },
                textStyle = MaterialTheme.typography.bodyLarge,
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
            if (text.isNotEmpty()) IconButton(onClick = { text = ""; onQuery("") }) { Icon(Icons.Filled.Close, "Počisti") }
            if (!live) IconButton(onClick = { onQuery(text) }) { Icon(Icons.Filled.Search, "Išči") }
        },
    )
    // V lokalni shrambi iščemo med tipkanjem, na strežnikih šele ob potrditvi.
    if (live) LaunchedEffect(text) {
        if (text != query) { delay(300); onQuery(text) }
    }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
}

@Composable
internal fun Breadcrumbs(crumbs: List<Crumb>, home: () -> Unit, onClick: (String) -> Unit) {
    if (crumbs.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(crumbs) { state.scrollToItem(crumbs.size) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        item { IconButton(onClick = home) { Icon(Icons.Filled.Home, "Domov", Modifier.size(20.dp), tint = muted) } }
        itemsIndexed(crumbs) { i, c ->
            val last = i == crumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = muted)
                TextButton(onClick = { onClick(c.path) }, enabled = !last, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(c.name, maxLines = 1, color = if (last) MaterialTheme.colorScheme.onSurface else muted)
                }
            }
        }
    }
}

@Composable
internal fun FileThumb(f: VFile, settings: AppSettings, size: Int, selected: Boolean, modifier: Modifier = Modifier.size(size.dp)) {
    val kind = MimeUtil.kindOf(f)
    val color = kind.tint()
    val preview: Any? = when {
        !settings.showThumbnails || f.source != LocalSource.ID -> null
        kind == FileKind.IMAGE || kind == FileKind.VIDEO || kind == FileKind.PDF -> File(f.path)
        kind == FileKind.APK -> ApkIcon(f.path, f.modified)
        else -> null
    }
    Box(modifier.clip(RoundedCornerShape((size * 0.28f).coerceAtMost(18f).dp)).background(color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
        // Ikona ostane, dokler predogled ni naložen (ali če ga ni mogoče narediti).
        var loaded by remember(preview) { mutableStateOf(false) }
        if (!loaded && !selected) Icon(kind.icon(), null, Modifier.size((size * 0.52f).dp), tint = color)
        if (preview != null) AsyncImage(model = preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onSuccess = { loaded = true })
        if (kind == FileKind.VIDEO && loaded && size >= 72) Icon(Icons.Filled.PlayCircle, null, Modifier.size(30.dp), tint = Color.White.copy(alpha = 0.92f))
        if (selected) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = if (size >= 72) 0.72f else 1f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, "Izbrano", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileList(
    files: List<VFile>, selection: Set<String>, settings: AppSettings, state: LazyListState, compact: Boolean,
    subtitle: (VFile) -> String?,
    onClick: (VFile) -> Unit, onLong: (VFile) -> Unit, onMore: (VFile) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
        items(files, key = { it.key }) { f ->
            val sel = f.key in selection
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .combinedClickable(onClick = { onClick(f) }, onLongClick = { onLong(f) })
                    .padding(start = 8.dp, top = if (compact) 4.dp else 8.dp, bottom = if (compact) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileThumb(f, settings, if (compact) 34 else 46, sel)
                Spacer(Modifier.width(if (compact) 10.dp else 14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                        color = if (f.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    val info = buildList {
                        if (f.isDirectory) { if (f.childCount >= 0) add(countLabel(f.childCount)) } else add(formatSize(f.size))
                        if (f.modified > 0) add(formatDay(f.modified))
                        subtitle(f)?.let(::add)
                    }.joinToString("  ·  ")
                    Text(info, style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Med izbiranjem vrstica nima svojega menija; dejanja so v spodnji vrstici.
                if (selection.isEmpty()) IconButton(onClick = { onMore(f) }) { Icon(Icons.Filled.MoreVert, "Možnosti za ${f.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                else Spacer(Modifier.width(12.dp).height(48.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileGrid(files: List<VFile>, selection: Set<String>, settings: AppSettings, state: LazyGridState, onClick: (VFile) -> Unit, onLong: (VFile) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp), modifier = Modifier.fillMaxSize(), state = state,
        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(files, key = { it.key }) { f ->
            Column(Modifier.clip(MaterialTheme.shapes.large).combinedClickable(onClick = { onClick(f) }, onLongClick = { onLong(f) }), horizontalAlignment = Alignment.CenterHorizontally) {
                FileThumb(f, settings, 100, f.key in selection, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(f.name, Modifier.padding(horizontal = 4.dp, vertical = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}
