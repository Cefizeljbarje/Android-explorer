package com.androidexplorer.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidexplorer.ExplorerApp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Bookmark
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.SortBy
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.fs.AuthRequiredException
import com.androidexplorer.fs.Crumb
import com.androidexplorer.fs.DriveAuth
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.FileSource
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.StorageInfo
import com.androidexplorer.fs.StorageVolumeInfo
import com.androidexplorer.fs.TrashEntry
import com.androidexplorer.fs.VFile
import com.androidexplorer.fs.copyStream
import com.androidexplorer.fs.totalSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class Location(val sourceId: String, val path: String)

sealed interface Overlay {
    data class Editor(val file: VFile) : Overlay
    data class Images(val files: List<VFile>, val start: Int) : Overlay
    data object Trash : Overlay
    data object Storage : Overlay
    data object Settings : Overlay
}

data class Clipboard(val items: List<VFile>, val cut: Boolean)

data class BrowserState(
    val location: Location? = null,
    val title: String = "",
    val crumbs: List<Crumb> = emptyList(),
    val files: List<VFile> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val authRequired: Boolean = false,
    val selection: Set<String> = emptySet(),
    val searchQuery: String? = null,
    val searching: Boolean = false,
    val readOnly: Boolean = false,
    val isRemote: Boolean = false,
    val bookmarked: Boolean = false,
)

data class PropInfo(
    val file: VFile,
    val size: Long? = null,
    val files: Int? = null,
    val md5: String? = null,
    val sha256: String? = null,
    val computing: Boolean = false,
)

data class DriveState(val connected: Boolean, val email: String?, val quota: StorageInfo? = null)

sealed interface UiEvent {
    data class Toast(val message: String) : UiEvent
    data class OpenFile(val file: File, val mime: String?, val chooser: Boolean = false) : UiEvent
    data class Share(val files: List<File>) : UiEvent
    data class LaunchAuth(val intent: PendingIntent) : UiEvent
    data class AskArchive(val file: VFile) : UiEvent
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ex = app as ExplorerApp
    val registry = ex.registry
    val tasks = ex.tasks
    val settingsStore = ex.settings
    val settings: StateFlow<AppSettings> = ex.settings.state
    val servers: StateFlow<List<ServerConfig>> = ex.connections.servers
    val bookmarks: StateFlow<List<Bookmark>> = ex.bookmarks.items
    private val driveAuth: DriveAuth = registry.driveAuth

    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private val _overlays = MutableStateFlow<List<Overlay>>(emptyList())
    val overlays: StateFlow<List<Overlay>> = _overlays.asStateFlow()

    private val _clipboard = MutableStateFlow<Clipboard?>(null)
    val clipboard: StateFlow<Clipboard?> = _clipboard.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private var busyJob: Job? = null

    private val _props = MutableStateFlow<PropInfo?>(null)
    val props: StateFlow<PropInfo?> = _props.asStateFlow()

    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()

    private val _drive = MutableStateFlow(DriveState(driveAuth.connected, driveAuth.accountEmail))
    val drive: StateFlow<DriveState> = _drive.asStateFlow()

    private val _trash = MutableStateFlow<List<TrashEntry>>(emptyList())
    val trash: StateFlow<List<TrashEntry>> = _trash.asStateFlow()

    private val history = ArrayDeque<Location>()
    private var raw: List<VFile> = emptyList()
    private var searchResults: List<VFile>? = null
    private var loadJob: Job? = null

    init {
        viewModelScope.launch { settings.collect { applyFilter() } }
        viewModelScope.launch {
            tasks.completed.collect { t ->
                if (t.error != null) toast("Napaka: ${t.error}")
                refresh(silent = true)
                refreshHome()
            }
        }
        refreshHome()
    }

    private fun toast(msg: String) { _events.tryEmit(UiEvent.Toast(msg)) }

    // ------------------------------------------------------------------ domov

    fun refreshHome() {
        viewModelScope.launch(Dispatchers.IO) {
            _volumes.value = runCatching { registry.local.volumes() }.getOrDefault(emptyList())
            _trash.value = runCatching { registry.trash.entries() }.getOrDefault(emptyList())
        }
        if (driveAuth.connected) {
            viewModelScope.launch {
                val q = runCatching { registry.drive.storageInfo() }.getOrNull()
                _drive.value = DriveState(driveAuth.connected, driveAuth.accountEmail, q)
            }
        } else {
            _drive.value = DriveState(false, null)
        }
    }

    // ---------------------------------------------------------------- navigacija

    val atHome: Boolean get() = _state.value.location == null

    fun open(loc: Location, pushHistory: Boolean = true) {
        val cur = _state.value.location
        if (pushHistory && cur != null && cur != loc) history.addLast(cur)
        if (cur == null) history.clear()
        searchResults = null
        _state.update { it.copy(location = loc, selection = emptySet(), searchQuery = null, error = null, authRequired = false, files = emptyList()) }
        load()
    }

    fun openSource(sourceId: String, path: String? = null) {
        val src = runCatching { registry.get(sourceId) }.getOrElse { toast(it.message ?: "Napaka"); return }
        _state.update { it.copy(location = null) }
        open(Location(sourceId, path ?: src.rootPath))
    }

    fun goHome() {
        loadJob?.cancel()
        history.clear()
        searchResults = null
        _state.value = BrowserState()
        refreshHome()
    }

    /** Vrne false, če ni več kam nazaj (zapre aplikacijo). */
    fun back(): Boolean {
        if (_overlays.value.isNotEmpty()) { closeOverlay(); return true }
        val s = _state.value
        if (s.selection.isNotEmpty()) { clearSelection(); return true }
        if (s.searchQuery != null) { closeSearch(); return true }
        if (s.location == null) return false
        val prev = history.removeLastOrNull()
        if (prev != null) {
            open(prev, pushHistory = false)
        } else {
            val src = registry.get(s.location.sourceId)
            val parent = src.parentOf(s.location.path)
            if (parent != null && s.location.sourceId != "category") open(Location(s.location.sourceId, parent), false) else goHome()
        }
        return true
    }

    fun goUp() {
        val loc = _state.value.location ?: return
        val parent = registry.get(loc.sourceId).parentOf(loc.path) ?: return goHome()
        open(Location(loc.sourceId, parent))
    }

    fun refresh(silent: Boolean = false) {
        if (_state.value.location != null) load(silent)
    }

    private fun load(silent: Boolean = false) {
        val loc = _state.value.location ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val src = registry.get(loc.sourceId)
            _state.update {
                it.copy(loading = !silent, error = null, readOnly = src.readOnly, isRemote = src.isRemote,
                    bookmarked = ex.bookmarks.contains(loc.sourceId, loc.path))
            }
            try {
                raw = withContext(Dispatchers.IO) { src.list(loc.path) }
                val crumbs = src.crumbs(loc.path)
                _state.update { it.copy(loading = false, crumbs = crumbs, title = crumbs.lastOrNull()?.name ?: src.displayName) }
                applyFilter()
            } catch (e: AuthRequiredException) {
                _state.update { it.copy(loading = false, error = e.message, authRequired = true) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (src.isRemote) registry.invalidate(loc.sourceId)
                _state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName, crumbs = runCatching { src.crumbs(loc.path) }.getOrDefault(emptyList())) }
            }
        }
    }

    private fun applyFilter() {
        val s = settings.value
        val base = searchResults ?: raw
        val visible = if (s.showHidden) base else base.filterNot { it.hidden }
        val cmp: Comparator<VFile> = when (s.sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy<VFile> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.DATE -> compareBy<VFile> { it.modified }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.TYPE -> compareBy<VFile> { it.extension }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        var sorted = visible.sortedWith(if (s.ascending) cmp else cmp.reversed())
        if (s.foldersFirst) sorted = sorted.sortedBy { !it.isDirectory }
        _state.update { st -> st.copy(files = sorted, selection = st.selection.filter { k -> sorted.any { it.key == k } }.toSet()) }
    }

    // ------------------------------------------------------------------- iskanje

    fun startSearch() = _state.update { it.copy(searchQuery = "") }

    fun search(query: String) {
        val loc = _state.value.location ?: return
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) { searchResults = null; applyFilter(); return }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            val src = registry.get(loc.sourceId)
            searchResults = if (src.id == "category") {
                raw.filter { it.name.contains(query, ignoreCase = true) }
            } else runCatching { withContext(Dispatchers.IO) { src.search(loc.path, query) } }
                .getOrElse { toast(it.message ?: "Napaka pri iskanju"); emptyList() }
            _state.update { it.copy(searching = false) }
            applyFilter()
        }
    }

    fun closeSearch() {
        searchResults = null
        _state.update { it.copy(searchQuery = null, searching = false) }
        applyFilter()
    }

    // -------------------------------------------------------------------- izbira

    fun toggleSelect(f: VFile) = _state.update {
        it.copy(selection = if (f.key in it.selection) it.selection - f.key else it.selection + f.key)
    }
    fun selectAll() = _state.update { it.copy(selection = it.files.map { f -> f.key }.toSet()) }
    fun invertSelection() = _state.update { it.copy(selection = it.files.map { f -> f.key }.toSet() - it.selection) }
    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }
    fun selectedFiles(): List<VFile> = _state.value.let { s -> s.files.filter { it.key in s.selection } }

    // ------------------------------------------------------------- odpiranje

    fun onClick(f: VFile) {
        if (_state.value.selection.isNotEmpty()) { toggleSelect(f); return }
        if (f.isDirectory) { open(Location(f.source, f.path)); return }
        openFile(f)
    }

    fun openFile(f: VFile, forceExternal: Boolean = false) {
        val kind = MimeUtil.kindOf(f)
        if (!forceExternal) {
            when {
                kind == FileKind.IMAGE -> {
                    val imgs = _state.value.files.filter { MimeUtil.kindOf(it) == FileKind.IMAGE }
                    val list = if (imgs.any { it.key == f.key }) imgs else listOf(f)
                    pushOverlay(Overlay.Images(list, list.indexOfFirst { it.key == f.key }.coerceAtLeast(0)))
                    return
                }
                MimeUtil.isEditableText(f) -> { pushOverlay(Overlay.Editor(f)); return }
                kind == FileKind.ARCHIVE && f.extension == "zip" && f.source == LocalSource.ID -> {
                    _events.tryEmit(UiEvent.AskArchive(f)); return
                }
            }
        }
        withLocalCopy(f) { file, mime -> _events.tryEmit(UiEvent.OpenFile(file, mime, forceExternal)) }
    }

    /** Za oddaljene datoteke najprej prenese kopijo v predpomnilnik. */
    private fun withLocalCopy(f: VFile, block: (File, String?) -> Unit) {
        if (f.source == LocalSource.ID) { block(File(f.path), f.mime); return }
        busyJob?.cancel()
        busyJob = viewModelScope.launch {
            _busy.value = "Prenašam ${f.name} …"
            try {
                val file = cacheFile(f)
                block(file, MimeUtil.mimeOf(file.name))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("Prenos ni uspel: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

    fun cancelBusy() { busyJob?.cancel(); _busy.value = null }

    suspend fun cacheFile(f: VFile): File = withContext(Dispatchers.IO) {
        if (f.source == LocalSource.ID) return@withContext File(f.path)
        val src = registry.get(f.source)
        val name = if (src is DriveSource) src.localName(f) else f.name
        val dir = File(getApplication<Application>().cacheDir, "remote/" + Integer.toHexString(f.key.hashCode()))
        dir.mkdirs()
        val out = File(dir, name)
        val fresh = out.exists() && out.length() == f.size && out.lastModified() >= f.modified && f.size > 0
        if (!fresh) {
            val tmp = File(dir, "$name.part")
            src.openInput(f).use { input -> FileOutputStream(tmp).use { copyStream(input, it) {} } }
            out.delete(); tmp.renameTo(out)
        }
        out
    }

    fun pushOverlay(o: Overlay) = _overlays.update { it + o }
    fun closeOverlay() = _overlays.update { it.dropLast(1) }

    // ------------------------------------------------------------- operacije

    fun copySelection(cut: Boolean) {
        val items = selectedFiles()
        if (items.isEmpty()) return
        _clipboard.value = Clipboard(items, cut)
        clearSelection()
        toast(if (cut) "Izrezano: ${items.size}" else "Kopirano: ${items.size}")
    }

    fun clearClipboard() { _clipboard.value = null }

    fun paste() {
        val clip = _clipboard.value ?: return
        val loc = _state.value.location ?: return
        if (_state.value.readOnly) { toast("Tu ni mogoče prilepiti"); return }
        tasks.transfer(clip.items, loc.sourceId, loc.path, clip.cut)
        if (clip.cut) _clipboard.value = null
    }

    fun delete(items: List<VFile>) {
        if (items.isEmpty()) return
        tasks.delete(items)
        clearSelection()
    }

    fun rename(f: VFile, newName: String) = op("Preimenovano") { registry.get(f.source).rename(f, newName) }

    fun mkdir(name: String) {
        val loc = _state.value.location ?: return
        op("Mapa ustvarjena") { registry.get(loc.sourceId).mkdir(loc.path, name) }
    }

    fun newFile(name: String) {
        val loc = _state.value.location ?: return
        op("Datoteka ustvarjena") { registry.get(loc.sourceId).createFile(loc.path, name) }
    }

    private fun op(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                toast(success)
                clearSelection()
                refresh(silent = true)
            } catch (e: Throwable) {
                toast("Napaka: ${e.message}")
            }
        }
    }

    fun compress(items: List<VFile>, zipName: String) {
        val loc = _state.value.location ?: return
        if (items.any { it.source != LocalSource.ID } || loc.sourceId != LocalSource.ID) {
            toast("Stiskanje je na voljo za lokalne datoteke"); return
        }
        tasks.compress(items, loc.path, if (zipName.endsWith(".zip")) zipName else "$zipName.zip")
        clearSelection()
    }

    fun extract(f: VFile, here: Boolean = true) {
        val dest = if (here) File(f.path).parent ?: return else return
        tasks.extract(f, dest)
    }

    fun archiveEntries(f: VFile): List<Pair<String, Long>> = runCatching { ArchiveUtil.entries(File(f.path)) }.getOrDefault(emptyList())

    fun share(items: List<VFile>) {
        if (items.isEmpty() || items.any { it.isDirectory }) { toast("Deliti je mogoče samo datoteke"); return }
        if (items.all { it.source == LocalSource.ID }) {
            _events.tryEmit(UiEvent.Share(items.map { File(it.path) }))
        } else {
            busyJob = viewModelScope.launch {
                _busy.value = "Pripravljam datoteke …"
                try { _events.tryEmit(UiEvent.Share(items.map { cacheFile(it) })) }
                catch (e: Throwable) { toast("Napaka: ${e.message}") }
                finally { _busy.value = null }
            }
        }
        clearSelection()
    }

    /** Prenos izbranih (oddaljenih) datotek v mapo Prenosi. */
    fun downloadToLocal(items: List<VFile>) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        tasks.transfer(items, LocalSource.ID, dir.absolutePath, move = false)
        clearSelection()
        toast("Prenos v ${dir.name} se je začel")
    }

    /** Nalaganje datotek, izbranih v sistemskem izbirniku, v trenutno mapo. */
    fun uploadUris(uris: List<Uri>) {
        val loc = _state.value.location ?: return
        if (uris.isEmpty()) return
        val cr = getApplication<Application>().contentResolver
        tasks.run("Nalaganje ${uris.size} datotek") {
            val dst = registry.get(loc.sourceId)
            val meta = uris.map { u ->
                cr.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) (c.getString(0) ?: "datoteka") to c.getLong(1) else null
                } ?: ("datoteka" to 0L)
            }
            totals(meta.sumOf { it.second }, uris.size)
            uris.forEachIndexed { i, u ->
                status(meta[i].first)
                cr.openInputStream(u)?.use { input -> dst.upload(loc.path, meta[i].first, input, meta[i].second) { addBytes(it) } }
                fileDone()
            }
        }
    }

    fun toggleBookmark() {
        val s = _state.value
        val loc = s.location ?: return
        if (ex.bookmarks.contains(loc.sourceId, loc.path)) ex.bookmarks.remove(loc.sourceId, loc.path)
        else ex.bookmarks.add(Bookmark(loc.sourceId, loc.path, s.title))
        _state.update { it.copy(bookmarked = ex.bookmarks.contains(loc.sourceId, loc.path)) }
    }

    fun removeBookmark(b: Bookmark) = ex.bookmarks.remove(b.sourceId, b.path)

    fun openLocationOf(f: VFile) {
        val parent = f.parent ?: return
        _state.update { it.copy(location = null) }
        open(Location(f.source, parent))
    }

    // ------------------------------------------------------------- lastnosti

    fun showProperties(f: VFile) {
        _props.value = PropInfo(f, size = if (f.isDirectory) null else f.size)
        if (f.isDirectory && f.source == LocalSource.ID) {
            viewModelScope.launch(Dispatchers.IO) {
                _props.update { it?.copy(computing = true) }
                val (size, count) = File(f.path).totalSize()
                _props.update { if (it?.file?.key == f.key) it.copy(size = size, files = count, computing = false) else it }
            }
        }
    }

    fun computeChecksums() {
        val p = _props.value ?: return
        if (p.file.isDirectory) return
        viewModelScope.launch(Dispatchers.IO) {
            _props.update { it?.copy(computing = true) }
            try {
                val md5 = MessageDigest.getInstance("MD5")
                val sha = MessageDigest.getInstance("SHA-256")
                registry.get(p.file.source).openInput(p.file).use { input ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        md5.update(buf, 0, n); sha.update(buf, 0, n)
                    }
                }
                fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
                _props.update { it?.copy(md5 = md5.digest().hex(), sha256 = sha.digest().hex(), computing = false) }
            } catch (e: Throwable) {
                _props.update { it?.copy(computing = false) }
                toast("Napaka: ${e.message}")
            }
        }
    }

    fun closeProperties() { _props.value = null }

    // --------------------------------------------------------------- urejevalnik

    suspend fun loadText(f: VFile): String = withContext(Dispatchers.IO) {
        registry.get(f.source).openInput(f).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    suspend fun saveText(f: VFile, text: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val bytes = text.toByteArray(Charsets.UTF_8)
            registry.get(f.source).overwrite(f, bytes.inputStream(), bytes.size.toLong())
            withContext(Dispatchers.Main) { toast("Shranjeno"); refresh(silent = true) }
            true
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) { toast("Shranjevanje ni uspelo: ${e.message}") }
            false
        }
    }

    // ------------------------------------------------------------------- koš

    fun restore(e: TrashEntry) = viewModelScope.launch(Dispatchers.IO) {
        if (!registry.trash.restore(e)) toast("Obnova ni uspela")
        _trash.value = registry.trash.entries()
    }

    fun deleteForever(e: TrashEntry) = viewModelScope.launch(Dispatchers.IO) {
        registry.trash.deleteForever(e); _trash.value = registry.trash.entries()
    }

    fun emptyTrash() = viewModelScope.launch(Dispatchers.IO) {
        registry.trash.empty(); _trash.value = registry.trash.entries()
    }

    // ------------------------------------------------------------- strežniki

    fun saveServer(cfg: ServerConfig) {
        ex.connections.save(cfg)
        registry.invalidate(cfg.sourceId)
    }

    fun deleteServer(cfg: ServerConfig) {
        ex.connections.remove(cfg.id)
        registry.invalidate(cfg.sourceId)
        ex.bookmarks.items.value.filter { it.sourceId == cfg.sourceId }.forEach { ex.bookmarks.remove(it.sourceId, it.path) }
    }

    /** Preizkus povezave pred shranjevanjem. */
    suspend fun testServer(cfg: ServerConfig): String = withContext(Dispatchers.IO) {
        val tmp: FileSource = if (cfg.type == com.androidexplorer.data.ServerType.SFTP)
            com.androidexplorer.fs.SftpSource(cfg) {} else com.androidexplorer.fs.FtpSource(cfg)
        try {
            val n = tmp.list(tmp.rootPath).size
            "Povezava uspešna ($n elementov)"
        } catch (e: Throwable) {
            "Napaka: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            tmp.close()
        }
    }

    // --------------------------------------------------------------- Google Drive

    fun connectDrive() {
        viewModelScope.launch {
            try {
                when (val r = driveAuth.authorize()) {
                    is DriveAuth.Result.Ok -> { toast("Google Drive povezan"); refreshHome(); if (_state.value.authRequired) refresh() }
                    is DriveAuth.Result.NeedsResolution -> _events.tryEmit(UiEvent.LaunchAuth(r.intent))
                }
            } catch (e: Throwable) {
                toast("Povezava z Google Drive ni uspela: ${e.message}")
            }
        }
    }

    fun onDriveAuthResult(data: Intent?) {
        try {
            driveAuth.handleResultIntent(data)
            toast("Google Drive povezan")
            refreshHome()
            if (_state.value.authRequired) refresh()
        } catch (e: Throwable) {
            toast("Prijava preklicana ali neuspešna: ${e.message}")
        }
    }

    fun disconnectDrive() {
        driveAuth.disconnect()
        refreshHome()
    }

    fun sourceName(id: String): String = runCatching { registry.get(id).displayName }.getOrDefault(id)
}
