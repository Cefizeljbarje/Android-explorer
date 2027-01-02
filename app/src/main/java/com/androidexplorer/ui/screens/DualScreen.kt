package com.androidexplorer.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.Pane

/**
 * Razdeljen pogled z dvema ploščama (kot Norton / Total Commander).
 * Pokončno sta plošči ena nad drugo, ležeče ena ob drugi.
 * Kopiranje in premikanje gre iz aktivne plošče v drugo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualScreen(vm: MainViewModel, taskPanel: @Composable () -> Unit) {
    val active by vm.activeIndex.collectAsState()
    val settings by vm.settings.collectAsState()
    val clip by vm.clipboard.collectAsState()
    val s0 by vm.panes[0].state.collectAsState()
    val s1 by vm.panes[1].state.collectAsState()
    val cur = if (active == 0) s0 else s1
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var dialog by remember { mutableStateOf<BDialog?>(null) }
    var menu by remember { mutableStateOf(false) }
    val selected = cur.files.filter { it.key in cur.selection }

    fun requestDelete() {
        if (selected.isEmpty()) return
        if (settings.confirmDelete) dialog = BDialog.Delete(selected) else vm.delete(selected)
    }

    Scaffold(
        topBar = {
            if (cur.searchQuery != null) {
                SearchBar(cur.searchQuery!!, onQuery = vm::search, onClose = vm::closeSearch)
            } else TopAppBar(
                title = {
                    Text(if (cur.selection.isNotEmpty()) "${cur.selection.size} izbranih" else "Commander",
                        fontWeight = FontWeight.SemiBold)
                },
                actions = {
                    if (vm.isArchiveLocation(cur.location)) IconButton(onClick = vm::extractOpened) { Icon(Icons.Filled.Unarchive, "Razširi vse") }
                    IconButton(onClick = vm::startSearch, enabled = cur.location != null) { Icon(Icons.Filled.Search, "Iskanje") }
                    IconButton(onClick = vm::toggleBookmark, enabled = cur.location != null) {
                        Icon(if (cur.bookmarked) Icons.Filled.Star else Icons.Filled.StarBorder, "Priljubljeno")
                    }
                    IconButton(onClick = vm::toggleDual) { Icon(Icons.Filled.ViewAgenda, "Enojni pogled") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Več") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            MenuItem("Izberi vse", Icons.Filled.SelectAll) { menu = false; vm.selectAll() }
                            MenuItem("Obrni izbiro", Icons.Filled.SelectAll) { menu = false; vm.invertSelection() }
                            SelectionTools(vm, cur, selected, close = { menu = false }) { dialog = it }
                            MenuItem("Razvrsti in prikaz", Icons.Filled.Sort) { menu = false; dialog = BDialog.Sort }
                            MenuItem("Osveži obe plošči", Icons.Filled.Refresh) { menu = false; vm.panes.forEach { it.refresh() } }
                            MenuItem("Izbira vira v plošči", Icons.Filled.Home) { menu = false; vm.goHome() }
                            HorizontalDivider()
                            MenuItem("Koš", Icons.Filled.Delete) { menu = false; vm.pushOverlay(Overlay.Trash) }
                            MenuItem("Analiza shrambe", Icons.Filled.PieChart) { menu = false; vm.pushOverlay(Overlay.Storage) }
                            MenuItem("Nastavitve", Icons.Filled.Settings) { menu = false; vm.pushOverlay(Overlay.Settings) }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                CommanderBar(
                    vm = vm, landscape = landscape, active = active,
                    hasSelection = cur.selection.isNotEmpty(), single = selected.singleOrNull() != null,
                    readOnly = cur.readOnly, hasLocation = cur.location != null, clipCount = clip?.items?.size ?: 0,
                    onDelete = ::requestDelete,
                    onRename = { selected.singleOrNull()?.let { dialog = BDialog.Rename(it) } },
                    onNewFolder = { dialog = BDialog.NewFolder },
                    onInfo = { selected.singleOrNull()?.let { vm.showProperties(it); vm.clearSelection() } },
                )
                taskPanel()
            }
        },
    ) { pad ->
        val content: @Composable (Modifier) -> Unit = { m ->
            PaneView(vm, vm.panes[0], active == 0, m)
            if (landscape) VerticalDivider() else HorizontalDivider()
            PaneView(vm, vm.panes[1], active == 1, m)
        }
        if (landscape) Row(Modifier.padding(pad).fillMaxSize()) { content(Modifier.weight(1f).fillMaxSize()) }
        else Column(Modifier.padding(pad).fillMaxSize()) { content(Modifier.weight(1f).fillMaxWidth()) }
    }

    BrowserDialogs(vm, settings, dialog) { dialog = it }
}

@Composable
private fun PaneView(vm: MainViewModel, pane: Pane, isActive: Boolean, modifier: Modifier) {
    val s by pane.state.collectAsState()
    val settings by vm.settings.collectAsState()
    val border = if (isActive) MaterialTheme.colorScheme.primary else Color.Transparent
    var paneDialog by remember { mutableStateOf<BDialog?>(null) }
    Column(
        modifier
            .padding(2.dp)
            .border(BorderStroke(2.dp, border), RoundedCornerShape(6.dp))
            .clip(RoundedCornerShape(6.dp))
            // Vsak dotik plošče jo naredi aktivno (dogodka ne porabi).
            .pointerInput(pane.index) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        vm.activate(pane.index)
                    }
                }
            },
    ) {
        Surface(color = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { pane.back(); if (pane.location == null) vm.refreshHome() }, modifier = Modifier.size(36.dp), enabled = s.location != null) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj", Modifier.size(18.dp))
                }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(), reverseScrolling = true), verticalAlignment = Alignment.CenterVertically) {
                    if (s.location == null) {
                        Text("Izberi lokacijo", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Text(vm.sourceName(s.location!!.sourceId) + ":", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        s.crumbs.drop(1).forEach { c ->
                            Text(" / ", style = MaterialTheme.typography.labelSmall)
                            Text(c.name, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                modifier = Modifier.clickable { s.location?.let { pane.open(it.copy(path = c.path)) } })
                        }
                    }
                }
                IconButton(onClick = { pane.goUp() }, modifier = Modifier.size(36.dp), enabled = s.location != null) {
                    Icon(Icons.Filled.ArrowUpward, "Mapa višje", Modifier.size(18.dp))
                }
                IconButton(onClick = { pane.goHome(); vm.refreshHome() }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Home, "Izbira vira", Modifier.size(18.dp))
                }
            }
        }
        if (s.loading || s.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                s.location == null -> PanePicker(vm, pane)
                s.error != null && s.files.isEmpty() -> ErrorState(s.error!!, s.authRequired, onRetry = { pane.refresh() }, onAuth = vm::connectDrive)
                !s.loading && !s.searching && s.files.isEmpty() -> EmptyState(if (s.searchQuery != null) "Ni zadetkov" else "Prazno")
                else -> FileList(
                    s.files, s.selection, settings, compact = true,
                    showParent = s.searchQuery != null || s.location?.sourceId == "category",
                    onClick = { vm.onClick(it, pane) }, onLong = { vm.onLongClick(it, pane) },
                    menu = { f, close ->
                        ItemMenu(f, s.readOnly, close, vm,
                            onRename = { paneDialog = BDialog.Rename(f) },
                            onDelete = { if (settings.confirmDelete) paneDialog = BDialog.Delete(listOf(f)) else vm.delete(listOf(f)) },
                            onCompress = { paneDialog = BDialog.Compress(listOf(f)) })
                    },
                )
            }
        }
    }
    BrowserDialogs(vm, settings, paneDialog) { paneDialog = it }
}

/** Izbira vira za ploščo: priljubljeno, shrambe, oblak, strežniki. */
@Composable
private fun PanePicker(vm: MainViewModel, pane: Pane) {
    val volumes by vm.volumes.collectAsState()
    val bookmarks by vm.bookmarks.collectAsState()
    val drive by vm.drive.collectAsState()
    val servers by vm.servers.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        if (bookmarks.isNotEmpty()) {
            item { PickerHeader("Priljubljeno") }
            items(bookmarks) { b -> PickerRow(Icons.Filled.Star, b.name, b.path) { pane.openSource(b.sourceId, b.path) } }
        }
        item { PickerHeader("Shramba") }
        items(volumes) { v ->
            PickerRow(if (v.removable) Icons.Filled.SdCard else Icons.Filled.PhoneAndroid, v.name, v.path) { pane.openSource(LocalSource.ID, v.path) }
        }
        item { PickerRow(Icons.Filled.Storage, "Korenska mapa", "/") { pane.openSource(LocalSource.ID, "/") } }
        item { PickerHeader("Oblak in strežniki") }
        if (drive.connected) item { PickerRow(Icons.Filled.Cloud, "Google Drive", drive.email ?: "") { pane.openSource(DriveSource.ID, DriveSource.ROOT) } }
        items(servers) { sv ->
            PickerRow(Icons.Filled.Dns, sv.title, "${sv.type.label} · ${sv.host}") { pane.openSource(sv.sourceId) }
        }
        if (!drive.connected && servers.isEmpty()) {
            item { Text("Drive in strežnike dodate v enojnem pogledu na domačem zaslonu.", style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun PickerHeader(t: String) =
    Text(t, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp))

@Composable
private fun PickerRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Spodnja vrstica ukazov v slogu Commanderja. */
@Composable
private fun CommanderBar(
    vm: MainViewModel, landscape: Boolean, active: Int,
    hasSelection: Boolean, single: Boolean, readOnly: Boolean, hasLocation: Boolean, clipCount: Int,
    onDelete: () -> Unit, onRename: () -> Unit, onNewFolder: () -> Unit, onInfo: () -> Unit,
) {
    val arrow = when {
        landscape && active == 0 -> Icons.AutoMirrored.Filled.ArrowForward
        landscape -> Icons.AutoMirrored.Filled.ArrowBack
        active == 0 -> Icons.Filled.ArrowDownward
        else -> Icons.Filled.ArrowUpward
    }
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (hasSelection) {
                CmdButton(Icons.Filled.ContentCopy, "Kopiraj", arrow) { vm.transferToOther(move = false) }
                if (!readOnly) CmdButton(Icons.Filled.ContentCut, "Premakni", arrow) { vm.transferToOther(move = true) }
                if (!readOnly) CmdButton(Icons.Filled.Delete, "Izbriši", null, onDelete)
                if (single && !readOnly) CmdButton(Icons.Filled.DriveFileRenameOutline, "Preimenuj", null, onRename)
                if (single) CmdButton(Icons.Filled.Info, "Lastnosti", null, onInfo)
                CmdButton(Icons.Filled.ContentPaste, "V odložišče", null) { vm.copySelection(false) }
            } else {
                if (hasLocation && !readOnly) CmdButton(Icons.Filled.CreateNewFolder, "Nova mapa", null, onNewFolder)
                if (clipCount > 0 && hasLocation) CmdButton(Icons.Filled.ContentPaste, "Prilepi ($clipCount)", null) { vm.paste() }
                CmdButton(Icons.Filled.SyncAlt, "Enako", null) { vm.syncOther() }
                CmdButton(if (landscape) Icons.Filled.SwapHoriz else Icons.Filled.SwapVert, "Zamenjaj", null) { vm.swapPanes() }
                CmdButton(Icons.Filled.Refresh, "Osveži", null) { vm.panes.forEach { it.refresh() } }
            }
        }
    }
}

@Composable
private fun CmdButton(icon: ImageVector, label: String, trailing: ImageVector?, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp))
                if (trailing != null) Icon(trailing, null, Modifier.size(16.dp))
            }
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
