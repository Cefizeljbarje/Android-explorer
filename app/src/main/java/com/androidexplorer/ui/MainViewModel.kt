package com.androidexplorer.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidexplorer.ExplorerApp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Bookmark
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.SortBy
import com.androidexplorer.doc.PdfTools
import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.fs.ArchiveSource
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
import com.androidexplorer.util.DecodedText
import com.androidexplorer.util.TextCodec
import com.androidexplorer.util.UpdateInfo
import com.androidexplorer.util.UpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.security.MessageDigest

data class Location(val sourceId: String, val path: String)

sealed interface Overlay {
    data class Editor(val file: VFile) : Overlay
    data class Images(val files: List<VFile>, val start: Int) : Overlay
    data class Pdf(val file: VFile, val local: File) : Overlay
    data class Document(val file: VFile, val local: File) : Overlay
    data class Player(val files: List<VFile>, val local: List<File>, val start: Int) : Overlay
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

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

sealed interface UiEvent {
    data class Toast(val message: String) : UiEvent
    data class OpenFile(val file: File, val mime: String?, val chooser: Boolean = false) : UiEvent
    data class Share(val files: List<File>) : UiEvent
    data class LaunchAuth(val intent: PendingIntent) : UiEvent
    /** Vprašaj za geslo arhiva; po potrditvi ga odpri ali razširi v [extractTo]. */
    data class AskPassword(val file: VFile, val wrong: Boolean, val extractTo: String? = null) : UiEvent
    data class StartIntent(val intent: Intent) : UiEvent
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

    val panes: List<Pane> = List(2) { i -> Pane(i, viewModelScope, registry, settings, ex.bookmarks, ::toast) { arc, e -> send(UiEvent.AskPassword(archiveFile(arc), e.wrong)) } }
    private val _active = MutableStateFlow(0)
    val activeIndex: StateFlow<Int> = _active.asStateFlow()
    /** Aktivna plošča (v enojnem pogledu vedno prva). */
    val pane: Pane get() = panes[if (settings.value.dualPane) _active.value else 0]
    val otherPane: Pane get() = panes[1 - pane.index]
    val state: StateFlow<BrowserState> get() = pane.state

    private val _overlays = MutableStateFlow<List<Overlay>>(emptyList())
    val overlays: StateFlow<List<Overlay>> = _overlays.asStateFlow()

    private val _clipboard = MutableStateFlow<Clipboard?>(null)
    val clipboard: StateFlow<Clipboard?> = _clipboard.asStateFlow()

    // Kanal (ne SharedFlow), da se dogodki ne izgubijo, ko zaslon ni viden.
    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()
    private fun send(e: UiEvent) { _events.trySend(e) }

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private var busyJob: Job? = null

    private val _props = MutableStateFlow<PropInfo?>(null)
    val props: StateFlow<PropInfo?> = _props.asStateFlow()

    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()

    private val _drive = MutableStateFlow(DriveState(driveAuth.connected, driveAuth.accountEmail))
    val drive: StateFlow<DriveState> = _drive.asStateFlow()

    val updater = UpdateManager(app)
    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()
    /** Ali naj se pokaže pogovorno okno za posodobitev. */
    private val _updateDialog = MutableStateFlow(false)
    val updateDialog: StateFlow<Boolean> = _updateDialog.asStateFlow()
    private var updateJob: Job? = null

    private val _trash = MutableStateFlow<List<TrashEntry>>(emptyList())
    val trash: StateFlow<List<TrashEntry>> = _trash.asStateFlow()


    init {
        viewModelScope.launch { settings.collect { panes.forEach { it.applyFilter() } } }
        viewModelScope.launch {
            tasks.completed.collect { t ->
                if (t.error != null) toast("Napaka: ${t.error}")
                panes.forEach { it.refresh(silent = true) }
                refreshHome()
            }
        }
        refreshHome()
        if (settings.value.autoUpdate && updater.shouldAutoCheck()) checkUpdates(manual = false)
    }

    private fun toast(msg: String) { send(UiEvent.Toast(msg)) }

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

    val atHome: Boolean get() = pane.location == null

    fun activate(index: Int) { if (_active.value != index) _active.value = index }

    fun open(loc: Location, pushHistory: Boolean = true) = pane.open(loc, pushHistory)

    fun openSource(sourceId: String, path: String? = null) = pane.openSource(sourceId, path)

    fun goHome() { pane.goHome(); refreshHome() }

    /** Vrne false, če ni več kam nazaj (zapre aplikacijo). */
    fun back(): Boolean {
        if (_overlays.value.isNotEmpty()) { closeOverlay(); return true }
        val handled = pane.back()
        if (pane.location == null) refreshHome()
        return handled
    }

    fun goUp() = pane.goUp()

    fun refresh(silent: Boolean = false) = pane.refresh(silent)

    fun startSearch() = pane.startSearch()
    fun search(query: String) = pane.search(query)
    fun closeSearch() = pane.closeSearch()

    fun toggleSelect(f: VFile) = pane.toggleSelect(f)
    fun selectAll() = pane.selectAll()
    fun invertSelection() = pane.invertSelection()
    fun clearSelection() = pane.clearSelection()
    fun selectedFiles(): List<VFile> = pane.selectedFiles()

    // --------------------------------------------------------- razdeljen pogled

    fun toggleDual() {
        val on = !settings.value.dualPane
        settingsStore.update { it.copy(dualPane = on) }
        if (on) {
            _active.value = 0
            val first = panes[0].location
            if (panes[1].location == null) {
                if (first != null) panes[1].open(first) else panes[1].openSource("local")
            }
        }
    }

    /** Kopiraj / premakni izbrane datoteke iz aktivne v drugo ploščo (F5 / F6). */
    fun transferToOther(move: Boolean) {
        val items = pane.selectedFiles()
        if (items.isEmpty()) { toast("Najprej izberite datoteke"); return }
        val dest = otherPane.location ?: run { toast("V drugi plošči izberite ciljno mapo"); return }
        if (otherPane.state.value.readOnly) { toast("V ciljno mapo ni mogoče pisati"); return }
        tasks.transfer(items, dest.sourceId, dest.path, move)
        pane.clearSelection()
    }

    /** Druga plošča odpre isto mapo kot aktivna. */
    fun syncOther() {
        val loc = pane.location ?: return
        otherPane.open(loc)
    }

    fun swapPanes() {
        val a = panes[0].location
        val b = panes[1].location
        if (b != null) panes[0].open(b) else panes[0].goHome()
        if (a != null) panes[1].open(a) else panes[1].goHome()
    }

    // ------------------------------------------------------------- odpiranje

    fun onClick(f: VFile, p: Pane = pane) {
        activate(p.index)
        if (p.state.value.selection.isNotEmpty()) { p.toggleSelect(f); return }
        if (f.isDirectory) { p.open(Location(f.source, f.path)); return }
        openFile(f, p = p)
    }

    fun onLongClick(f: VFile, p: Pane = pane) {
        activate(p.index)
        p.toggleSelect(f)
    }

    fun openFile(f: VFile, forceExternal: Boolean = false, p: Pane = pane) {
        val kind = MimeUtil.kindOf(f)
        if (!forceExternal) {
            when {
                kind == FileKind.IMAGE -> {
                    val imgs = p.state.value.files.filter { MimeUtil.kindOf(it) == FileKind.IMAGE }
                    val list = if (imgs.any { it.key == f.key }) imgs else listOf(f)
                    pushOverlay(Overlay.Images(list, list.indexOfFirst { it.key == f.key }.coerceAtLeast(0)))
                    return
                }
                MimeUtil.isEditableText(f) -> { pushOverlay(Overlay.Editor(f)); return }
                kind == FileKind.ARCHIVE -> { openArchive(f, p = p); return }
                settings.value.internalViewers && f.source == LocalSource.ID && (kind == FileKind.VIDEO || kind == FileKind.AUDIO) -> {
                    // Predvajalni seznam so vse istovrstne datoteke v mapi.
                    val list = p.state.value.files.filter { it.source == LocalSource.ID && MimeUtil.kindOf(it) == kind }.takeIf { l -> l.any { it.key == f.key } } ?: listOf(f)
                    pushOverlay(Overlay.Player(list, list.map { File(it.path) }, list.indexOfFirst { it.key == f.key }))
                    return
                }
            }
        }
        withLocalCopy(f) { file, mime ->
            val internal = !forceExternal && settings.value.internalViewers
            when {
                internal && kind == FileKind.PDF -> pushOverlay(Overlay.Pdf(f, file))
                internal && MimeUtil.isOfficePreview(file.name) -> pushOverlay(Overlay.Document(f, file))
                internal && (kind == FileKind.VIDEO || kind == FileKind.AUDIO) -> pushOverlay(Overlay.Player(listOf(f), listOf(file), 0))
                else -> send(UiEvent.OpenFile(file, mime, forceExternal))
            }
        }
    }

    /** Zažene opravilo z oknom "počakajte", ki ga je mogoče preklicati. */
    private fun busy(message: String, failure: String, block: suspend () -> Unit) {
        busyJob?.cancel()
        busyJob = viewModelScope.launch {
            _busy.value = message
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("$failure: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (busyJob == coroutineContext[Job]) _busy.value = null
            }
        }
    }

    /** Za oddaljene datoteke in datoteke v arhivih najprej pripravi kopijo v predpomnilniku. */
    private fun withLocalCopy(f: VFile, block: (File, String?) -> Unit) {
        if (f.source == LocalSource.ID) { block(File(f.path), f.mime); return }
        busy("Pripravljam ${f.name} …", "Datoteke ni mogoče odpreti") {
            try {
                val file = cacheFile(f)
                block(file, MimeUtil.mimeOf(file.name))
            } catch (e: ArchivePasswordException) {
                send(UiEvent.AskPassword(archiveFile(registry.get(f.source) as ArchiveSource), e.wrong))
            }
        }
    }

    // ---------------------------------------------------------------- arhivi

    private fun archiveFile(a: ArchiveSource): VFile = a.origin ?: registry.local.toVFile(a.file)

    /** Odpre arhiv kot mapo. Če je zaščiten, najprej vpraša za geslo. */
    fun openArchive(f: VFile, password: String? = null, p: Pane = pane) = busy("Odpiram ${f.name} …", "Arhiva ni mogoče odpreti") {
        try {
            val file = cacheFile(f)
            val src = registry.openArchive(file, f, unlock(file, password))
            p.open(Location(src.id, src.rootPath))
        } catch (e: ArchivePasswordException) {
            send(UiEvent.AskPassword(f, e.wrong))
        }
    }

    /** Vrne preverjeno geslo (ali null za nezaščiten arhiv). */
    private suspend fun unlock(file: File, password: String?): String? = withContext(Dispatchers.IO) {
        val pw = password ?: registry.archivePassword(file)
        ArchiveUtil.checkPassword(file, pw)
        pw
    }

    /** Razširi arhiv v novo mapo; privzeto poleg arhiva. */
    fun extract(f: VFile, dest: String? = null, password: String? = null) {
        val target = dest ?: besideOrDownloads(f)
        busy("Preverjam ${f.name} …", "Arhiva ni mogoče razširiti") {
            try {
                val file = cacheFile(f)
                val pw = unlock(file, password)
                tasks.extract(registry.local.toVFile(file).copy(name = f.name), target, pw)
                if (target != f.parent) toast("Razširjam v ${File(target).name}")
            } catch (e: ArchivePasswordException) {
                send(UiEvent.AskPassword(f, e.wrong, target))
            }
        }
    }

    fun extractAll(items: List<VFile>) {
        clearSelection()
        val (arcs, rest) = items.partition { isArchive(it) }
        if (rest.isNotEmpty()) toast("Izbrane so tudi datoteke, ki niso arhivi")
        if (arcs.size == 1) { extract(arcs[0]); return }
        viewModelScope.launch {
            for (f in arcs) try {
                val pw = unlock(File(f.path), null)
                tasks.extract(f, besideOrDownloads(f), pw)
            } catch (e: ArchivePasswordException) {
                toast("${f.name}: zaščiten z geslom, razširite ga posebej")
            } catch (e: java.io.IOException) {
                toast("${f.name}: ${e.message}")
            }
        }
    }

    /** Razširi arhiv, ki je trenutno odprt v plošči. */
    fun extractOpened() {
        val arc = pane.location?.let { registry.get(it.sourceId) } as? ArchiveSource ?: return
        val other = otherPane.location?.takeIf { settings.value.dualPane && it.sourceId == LocalSource.ID }?.path
        extract(archiveFile(arc), other, arc.password)
    }

    fun isArchive(f: VFile) = MimeUtil.kindOf(f) == FileKind.ARCHIVE
    fun isArchiveLocation(loc: Location?) = loc != null && ArchiveSource.isArchiveId(loc.sourceId)
    fun isReadOnly(f: VFile) = runCatching { registry.get(f.source).readOnly }.getOrDefault(false)

    /** Ali je datoteka v pravi mapi uporabnika (ne v predpomnilniku aplikacije). */
    fun isUserFile(f: VFile) = f.source == LocalSource.ID && !registry.isCached(f.path)

    private fun besideOrDownloads(f: VFile): String =
        f.parent?.takeIf { isUserFile(f) && File(it).canWrite() }
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }.absolutePath

    // ------------------------------------------------- datoteke iz drugih aplikacij

    /** Odpre datoteko, ki jo je posredovala druga aplikacija ("Odpri z Raziskovalcem"). */
    fun openExternal(uri: Uri, type: String?) {
        uri.path?.takeIf { uri.scheme == "file" }?.let { p ->
            val f = File(p)
            if (f.canRead()) { openFile(registry.local.toVFile(f)); return }
        }
        busy("Odpiram datoteko …", "Datoteke ni mogoče odpreti") {
            val out = withContext(Dispatchers.IO) {
                val cr = getApplication<Application>().contentResolver
                var name = runCatching {
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment ?: "datoteka"
                name = name.substringAfterLast('/').replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trim('.', ' ').ifEmpty { "datoteka" }
                val mime = type ?: cr.getType(uri)
                if (MimeUtil.mimeOf(name) == "application/octet-stream" && mime != null)
                    MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { if (!name.endsWith(".$it", true)) name += ".$it" }
                val root = File(getApplication<Application>().cacheDir, "incoming")
                root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.deleteRecursively() }
                val dir = File(root, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
                File(dir, name).also { f ->
                    (cr.openInputStream(uri) ?: throw java.io.IOException("Vsebina ni dosegljiva")).use { i -> FileOutputStream(f).use { o -> copyStream(i, o) { ensureActive() } } }
                }
            }
            openFile(registry.local.toVFile(out))
        }
    }

    fun cancelBusy() { busyJob?.cancel(); _busy.value = null }

    suspend fun cacheFile(f: VFile): File = withContext(Dispatchers.IO) {
        if (f.source == LocalSource.ID) return@withContext File(f.path)
        val src = registry.get(f.source)
        val name = if (src is DriveSource) src.localName(f) else f.name
        // Ob spremembi arhiva stare kopije njegovih datotek ne veljajo več.
        val version = (src as? ArchiveSource)?.let { "|${it.file.lastModified()}|${it.file.length()}" }.orEmpty()
        val dir = File(getApplication<Application>().cacheDir, "remote/" + Integer.toHexString((f.key + version).hashCode()))
        dir.mkdirs()
        val out = File(dir, name)
        val fresh = out.exists() && out.length() == f.size && out.lastModified() >= f.modified && f.size > 0
        if (!fresh) {
            val tmp = File(dir, "$name.part")
            try {
                if (src is ArchiveSource) src.extractTo(f, tmp)
                else src.openInput(f).use { input -> FileOutputStream(tmp).use { copyStream(input, it) { ensureActive() } } }
            } catch (e: Throwable) { tmp.delete(); throw e }
            out.delete(); tmp.renameTo(out)
        }
        out
    }

    fun pushOverlay(o: Overlay) = _overlays.update { it + o }
    fun closeOverlay() = _overlays.update { it.dropLast(1) }

    // ------------------------------------------------------------- operacije

    fun copySelection(cut: Boolean) = copyItems(selectedFiles(), cut)

    fun copyItems(items: List<VFile>, cut: Boolean) {
        if (items.isEmpty()) return
        _clipboard.value = Clipboard(items, cut)
        clearSelection()
        toast(if (cut) "Izrezano: ${items.size}" else "Kopirano: ${items.size}")
    }

    fun clearClipboard() { _clipboard.value = null }

    fun paste() {
        val clip = _clipboard.value ?: return
        val loc = pane.location ?: return
        if (pane.state.value.readOnly) { toast("Tu ni mogoče prilepiti"); return }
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
        val loc = pane.location ?: return
        op("Mapa ustvarjena") { registry.get(loc.sourceId).mkdir(loc.path, name) }
    }

    fun newFile(name: String) {
        val loc = pane.location ?: return
        op("Datoteka ustvarjena") { registry.get(loc.sourceId).createFile(loc.path, name) }
    }

    private fun op(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                toast(success)
                clearSelection()
                panes.forEach { it.refresh(silent = true) }
            } catch (e: Throwable) {
                toast("Napaka: ${e.message}")
            }
        }
    }

    fun compress(items: List<VFile>, name: String, format: ArchiveFormat, password: String?, level: ArchiveLevel) {
        val dir = localTarget(items) ?: return
        tasks.compress(items, dir, if (name.endsWith(format.ext, true)) name else name + format.ext, format, password, level)
        clearSelection()
    }

    /** Mapa za novo datoteko iz izbranih lokalnih datotek. */
    private fun localTarget(items: List<VFile>): String? {
        if (items.isEmpty() || items.any { it.source != LocalSource.ID }) { toast("Na voljo je samo za lokalne datoteke"); return null }
        return pane.location?.takeIf { it.sourceId == LocalSource.ID }?.path ?: besideOrDownloads(items[0])
    }

    fun pdfMerge(items: List<VFile>, name: String) {
        val dir = localTarget(items) ?: return
        tasks.produce("Združevanje PDF", dir, pdfName(name)) { out -> PdfTools.merge(getApplication(), items.map { File(it.path) }, out) { status(it) } }
        clearSelection()
    }

    fun imagesToPdf(items: List<VFile>, name: String) {
        val dir = localTarget(items) ?: return
        tasks.produce("Ustvarjanje PDF", dir, pdfName(name)) { out -> PdfTools.fromImages(getApplication(), items.map { File(it.path) }, out) { status(it) } }
        clearSelection()
    }

    fun pdfExtract(f: VFile, pages: List<Int>) {
        val name = f.name.substringBeforeLast('.') + " – strani.pdf"
        tasks.produce("Izvleček strani: ${f.name}", besideOrDownloads(f), name) { out -> PdfTools.extractPages(getApplication(), File(f.path), pages, out) { status(it) } }
        toast("Ustvarjam »$name«")
    }

    private fun pdfName(n: String) = if (n.endsWith(".pdf", true)) n else "$n.pdf"

    /** Preimenuje več datotek; začasna imena preprečijo trke (npr. 1→2, 2→3). */
    fun batchRename(items: List<VFile>, names: List<String>) = op("Preimenovano: ${items.size}") {
        val old = items.map { it.name.lowercase() }.toSet()
        val todo = items.zip(names).filter { (f, n) -> f.name != n }.map { (f, n) ->
            val src = registry.get(f.source)
            val clash = n.lowercase() in old && !n.equals(f.name, true)
            (if (clash) src.rename(f, "." + java.util.UUID.randomUUID() + ".tmp") else f) to n
        }
        for ((f, n) in todo) registry.get(f.source).rename(f, n)
    }

    fun share(items: List<VFile>) {
        if (items.isEmpty() || items.any { it.isDirectory }) { toast("Deliti je mogoče samo datoteke"); return }
        if (items.all { it.source == LocalSource.ID }) {
            send(UiEvent.Share(items.map { File(it.path) }))
        } else {
            busyJob = viewModelScope.launch {
                _busy.value = "Pripravljam datoteke …"
                try { send(UiEvent.Share(items.map { cacheFile(it) })) }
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
        val loc = pane.location ?: return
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
            val taken = dst.list(loc.path).map { it.name }.toMutableSet()
            uris.forEachIndexed { i, u ->
                status(meta[i].first)
                // Obstoječih datotek z istim imenom ne prepišemo.
                val name = tasks.uniqueName(meta[i].first, taken).also { taken += it }
                cr.openInputStream(u)?.use { input -> dst.upload(loc.path, name, input, meta[i].second) { addBytes(it) } }
                fileDone()
            }
        }
    }

    fun toggleBookmark() {
        val p = pane
        val loc = p.location ?: return
        if (ex.bookmarks.contains(loc.sourceId, loc.path)) ex.bookmarks.remove(loc.sourceId, loc.path)
        else ex.bookmarks.add(Bookmark(loc.sourceId, loc.path, p.state.value.title))
        panes.forEach { it.updateBookmarked() }
    }

    /** Doda priljubljeno lokalno pot (vpisano ročno). Vrne napako ali null. */
    fun addFavoritePath(name: String, path: String): String? {
        val f = File(path.trim())
        if (!f.isDirectory) return "Mapa ne obstaja"
        ex.bookmarks.add(Bookmark(LocalSource.ID, f.absolutePath, name.ifBlank { f.name.ifEmpty { f.absolutePath } }))
        panes.forEach { it.updateBookmarked() }
        return null
    }

    fun renameBookmark(b: Bookmark, name: String) = ex.bookmarks.rename(b, name)

    fun moveBookmark(b: Bookmark, delta: Int) = ex.bookmarks.move(b, delta)

    fun removeBookmark(b: Bookmark) { ex.bookmarks.remove(b.sourceId, b.path); panes.forEach { it.updateBookmarked() } }

    fun openLocationOf(f: VFile) {
        val parent = f.parent ?: return
        pane.open(Location(f.source, parent))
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

    suspend fun loadText(f: VFile): DecodedText = withContext(Dispatchers.IO) {
        TextCodec.decode(registry.get(f.source).openInput(f).use { it.readBytes() })
    }

    /** Shrani v izvirnem kodiranju; vrne uporabljeno kodiranje ali null ob napaki. */
    suspend fun saveText(f: VFile, text: String, original: DecodedText): Charset? = withContext(Dispatchers.IO) {
        try {
            val (bytes, cs) = TextCodec.encode(text, original.charset, original.bom)
            registry.get(f.source).overwrite(f, bytes.inputStream(), bytes.size.toLong())
            withContext(Dispatchers.Main) {
                toast(if (cs == original.charset) "Shranjeno" else "Shranjeno v UTF-8 (izvirno kodiranje ne pozna vseh znakov)")
                panes.forEach { it.refresh(silent = true) }
            }
            cs
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) { toast("Shranjevanje ni uspelo: ${e.message}") }
            null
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
                    is DriveAuth.Result.Ok -> { toast("Google Drive povezan"); refreshHome(); panes.forEach { if (it.state.value.authRequired) it.refresh() } }
                    is DriveAuth.Result.NeedsResolution -> send(UiEvent.LaunchAuth(r.intent))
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
            panes.forEach { if (it.state.value.authRequired) it.refresh() }
        } catch (e: Throwable) {
            toast("Prijava preklicana ali neuspešna: ${e.message}")
        }
    }

    fun disconnectDrive() {
        driveAuth.disconnect()
        refreshHome()
    }

    // ------------------------------------------------------------- posodobitve

    fun checkUpdates(manual: Boolean = true) {
        if (_update.value is UpdateState.Checking || _update.value is UpdateState.Downloading) return
        updateJob = viewModelScope.launch {
            _update.value = UpdateState.Checking
            _update.value = try {
                val info = updater.check()
                when {
                    info == null -> UpdateState.UpToDate
                    else -> {
                        if (manual || info.versionCode != updater.skippedVersion) _updateDialog.value = true
                        UpdateState.Available(info)
                    }
                }
            } catch (e: Throwable) {
                UpdateState.Error(e.message ?: "Napaka pri preverjanju")
            }
            if (manual && _update.value is UpdateState.UpToDate) toast("Nameščena je zadnja različica")
            if (manual && _update.value is UpdateState.Error) toast("Preverjanje ni uspelo: ${(_update.value as UpdateState.Error).message}")
        }
    }

    fun downloadUpdate() {
        val info = when (val u = _update.value) {
            is UpdateState.Available -> u.info
            is UpdateState.Error -> return
            else -> return
        }
        updateJob = viewModelScope.launch {
            try {
                _update.value = UpdateState.Downloading(info, 0f)
                val file = updater.download(info) { p -> _update.value = UpdateState.Downloading(info, p) }
                _update.value = UpdateState.Ready(info, file)
                installUpdate()
            } catch (e: kotlinx.coroutines.CancellationException) {
                _update.value = UpdateState.Available(info)
                throw e
            } catch (e: Throwable) {
                _update.value = UpdateState.Available(info)
                toast("Prenos posodobitve ni uspel: ${e.message}")
            }
        }
    }

    fun installUpdate() {
        val u = _update.value as? UpdateState.Ready ?: return
        if (!updater.canInstall()) {
            toast("Dovolite nameščanje aplikacij za Raziskovalec in se vrnite")
            send(UiEvent.StartIntent(updater.installPermissionIntent()))
            return
        }
        runCatching { updater.install(u.file) }.onFailure { toast("Namestitve ni mogoče začeti: ${it.message}") }
    }

    fun showUpdateDialog() { _updateDialog.value = true }

    fun dismissUpdate(skip: Boolean) {
        if (_update.value is UpdateState.Downloading) { updateJob?.cancel() }
        if (skip) (_update.value as? UpdateState.Available)?.let { updater.skippedVersion = it.info.versionCode }
        _updateDialog.value = false
    }

    fun sourceName(id: String): String = runCatching { registry.get(id).displayName }.getOrDefault(id)
}
