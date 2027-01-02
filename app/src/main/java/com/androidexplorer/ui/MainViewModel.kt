package com.androidexplorer.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidexplorer.ExplorerApp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Bookmark
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.UpdateMode
import com.androidexplorer.doc.PdfTools
import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveItem
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.fs.Category
import com.androidexplorer.fs.ConflictPolicy
import com.androidexplorer.fs.Crumb
import com.androidexplorer.fs.DriveAuth
import com.androidexplorer.fs.DriveSource
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.FileSource
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.StorageInfo
import com.androidexplorer.fs.StorageVolumeInfo
import com.androidexplorer.fs.TaskManager
import com.androidexplorer.fs.TrashEntry
import com.androidexplorer.fs.TypeFilter
import com.androidexplorer.fs.VFile
import com.androidexplorer.fs.copyStream
import com.androidexplorer.fs.totalSize
import com.androidexplorer.util.ApkInfo
import com.androidexplorer.util.TextDocument
import com.androidexplorer.util.UpdateInfo
import com.androidexplorer.util.UpdateManager
import com.androidexplorer.util.readApkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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
    /** Predvajalnik; datoteke so vedno lokalne (oddaljene se prej prenesejo). */
    data class Player(val files: List<File>, val start: Int, val video: Boolean) : Overlay
    /** [local] je datoteka na napravi ([file] je lahko oddaljena). */
    data class Pdf(val file: VFile, val local: File) : Overlay
    data class Document(val file: VFile, val local: File) : Overlay
    data class Archive(val file: File) : Overlay
    data object Cleaner : Overlay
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
    /** Vrste datotek, ki so v mapi, in trenutno izbrani filter. */
    val filters: List<TypeFilter> = emptyList(),
    val filter: TypeFilter? = null,
)

/** Prenos, ki čaka na odločitev, kaj storiti z že obstoječimi imeni. */
data class PendingTransfer(val items: List<VFile>, val dest: Location, val move: Boolean, val conflicts: List<String>)

data class PropInfo(
    val file: VFile,
    val size: Long? = null,
    val files: Int? = null,
    val md5: String? = null,
    val sha256: String? = null,
    val computing: Boolean = false,
    val apk: ApkInfo? = null,
    /** Mere slike v slikovnih pikah. */
    val dimensions: String? = null,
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
    /** Obvestilo z možnostjo razveljavitve brisanja. */
    data class Trashed(val entries: List<TrashEntry>) : UiEvent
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

    val panes: List<Pane> = List(2) { i -> Pane(i, viewModelScope, registry, settings, ex.bookmarks, ::toast) }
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

    val updater: UpdateManager = ex.updater
    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()
    /** Ali naj se pokaže pogovorno okno za posodobitev. */
    private val _updateDialog = MutableStateFlow(false)
    val updateDialog: StateFlow<Boolean> = _updateDialog.asStateFlow()
    private var updateJob: Job? = null

    private val _trash = MutableStateFlow<List<TrashEntry>>(emptyList())
    val trash: StateFlow<List<TrashEntry>> = _trash.asStateFlow()

    private val _recent = MutableStateFlow<List<VFile>>(emptyList())
    val recent: StateFlow<List<VFile>> = _recent.asStateFlow()

    /** Zasedenost notranje shrambe po vrstah datotek. */
    private val _usage = MutableStateFlow<Map<String, Long>>(emptyMap())
    val usage: StateFlow<Map<String, Long>> = _usage.asStateFlow()

    private val _pending = MutableStateFlow<PendingTransfer?>(null)
    val pendingTransfer: StateFlow<PendingTransfer?> = _pending.asStateFlow()

    init {
        viewModelScope.launch { settings.collect { panes.forEach { it.applyFilter() } } }
        viewModelScope.launch {
            tasks.completed.collect { t ->
                when {
                    // Napaka ostane vidna na kartici opravila, dokler je uporabnik ne zapre.
                    t.error != null -> {}
                    t.trashed.isNotEmpty() -> _events.tryEmit(UiEvent.Trashed(t.trashed))
                    t.cancelled -> toast("Preklicano: ${t.title}")
                    else -> toast(if (t.skipped > 0) "${t.title}: preskočenih ${t.skipped}" else "Končano: ${t.title}")
                }
                if (t.error == null) tasks.dismiss(t.id)
                panes.forEach { it.refresh(silent = true) }
                refreshHome()
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { registry.trash.purge(settings.value.trashDays) }
            refreshHome()
        }
        if (settings.value.updateMode != UpdateMode.OFF && updater.shouldAutoCheck()) checkUpdates(manual = false)
    }

    /** Odpre datoteko z domačega zaslona; slike se listajo med nedavnimi. */
    fun openRecent(f: VFile) {
        if (MimeUtil.kindOf(f) == FileKind.IMAGE) {
            val images = _recent.value.filter { MimeUtil.kindOf(it) == FileKind.IMAGE }
            pushOverlay(Overlay.Images(images, images.indexOfFirst { it.key == f.key }.coerceAtLeast(0)))
        } else openFile(f)
    }

    /** Berljiva pot: "Notranja shramba/Projekti" namesto "/storage/emulated/0/Projekti". */
    fun locationLabel(sourceId: String, path: String): String = when (sourceId) {
        LocalSource.ID -> {
            val v = _volumes.value.firstOrNull { path == it.path || path.startsWith(it.path + "/") }
            if (v == null) path else v.name + path.removePrefix(v.path)
        }
        DriveSource.ID -> sourceName(sourceId)
        else -> sourceName(sourceId) + path
    }

    fun notify(msg: String) = toast(msg)

    private fun toast(msg: String) { _events.tryEmit(UiEvent.Toast(msg)) }

    // ------------------------------------------------------------------ domov

    fun refreshHome() {
        viewModelScope.launch(Dispatchers.IO) {
            _volumes.value = runCatching { registry.local.volumes() }.getOrDefault(emptyList())
            _trash.value = runCatching { registry.trash.entries() }.getOrDefault(emptyList())
            _recent.value = runCatching { registry.categories.list(Category.RECENT.key).filterNot { it.hidden }.take(12) }.getOrDefault(emptyList())
            _usage.value = runCatching { registry.categories.sizeByMediaType() }.getOrDefault(emptyMap())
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
        startTransfer(items, dest, move)
        pane.clearSelection()
    }

    /** Pred prenosom preveri podvojena imena in po potrebi vpraša uporabnika. */
    private fun startTransfer(items: List<VFile>, dest: Location, move: Boolean) {
        viewModelScope.launch {
            val conflicts = try {
                tasks.conflicts(items, dest.sourceId, dest.path)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("Ciljne mape ni mogoče prebrati: ${e.message}"); return@launch
            }
            if (conflicts.isEmpty()) tasks.transfer(items, dest.sourceId, dest.path, move)
            else _pending.value = PendingTransfer(items, dest, move, conflicts)
        }
    }

    /** Odgovor na vprašanje o podvojenih imenih; null prekliče prenos. */
    fun resolveTransfer(policy: ConflictPolicy?) {
        val p = _pending.value ?: return
        _pending.value = null
        if (policy != null) tasks.transfer(p.items, p.dest.sourceId, p.dest.path, p.move, policy)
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
        p.selectRange(f)
    }

    fun openFile(f: VFile, forceExternal: Boolean = false, p: Pane = pane, internal: Boolean = settings.value.internalViewers) {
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
                kind == FileKind.ARCHIVE && ArchiveUtil.isSupported(f.name) -> {
                    withLocalCopy(f) { file, _ -> pushOverlay(Overlay.Archive(file)) }; return
                }
                !internal -> {}
                kind == FileKind.PDF -> { withLocalCopy(f) { file, _ -> pushOverlay(Overlay.Pdf(f, file)) }; return }
                MimeUtil.isOfficePreview(f.name) -> { withLocalCopy(f) { file, _ -> pushOverlay(Overlay.Document(f, file)) }; return }
                kind == FileKind.VIDEO || kind == FileKind.AUDIO -> {
                    val siblings = if (f.source != LocalSource.ID) emptyList()
                        else p.state.value.files.filter { it.source == LocalSource.ID && MimeUtil.kindOf(it) == kind }.map { File(it.path) }
                    withLocalCopy(f) { file, _ ->
                        val list = siblings.takeIf { file in it } ?: listOf(file)
                        pushOverlay(Overlay.Player(list, list.indexOf(file), kind == FileKind.VIDEO))
                    }
                    return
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

    /** Odpre datoteko, ki jo je posredovala druga aplikacija ("Odpri z Raziskovalcem"). */
    fun openExternal(uri: Uri, type: String?) {
        uri.path?.takeIf { uri.scheme == "file" }?.let { p ->
            val f = File(p)
            if (f.canRead()) { openFile(registry.local.toVFile(f), internal = true); return }
        }
        busyJob?.cancel()
        busyJob = viewModelScope.launch {
            _busy.value = "Odpiram datoteko …"
            try {
                val file = withContext(Dispatchers.IO) { receive(uri, type) }
                openFile(registry.local.toVFile(file), internal = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("Datoteke ni mogoče odpreti: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

    /** Vsebino druge aplikacije prepiše v predpomnilnik; kopije po enem dnevu pobriše. */
    private suspend fun receive(uri: Uri, type: String?): File {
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
        val job = kotlin.coroutines.coroutineContext[Job]
        return File(dir, name).also { f ->
            (cr.openInputStream(uri) ?: throw java.io.IOException("Vsebina ni dosegljiva")).use { i ->
                FileOutputStream(f).use { o -> copyStream(i, o) { job?.ensureActive() } }
            }
        }
    }

    /** Ali je datoteka v pravi mapi uporabnika (ne v predpomnilniku aplikacije). */
    fun isUserFile(f: VFile) = f.source == LocalSource.ID && !f.path.startsWith(getApplication<Application>().cacheDir.path + "/")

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
        copyItems(items, cut)
        clearSelection()
    }

    fun copyItems(items: List<VFile>, cut: Boolean) { _clipboard.value = Clipboard(items, cut) }

    fun clearClipboard() { _clipboard.value = null }

    fun paste() {
        val clip = _clipboard.value ?: return
        val loc = pane.location ?: return
        if (pane.state.value.readOnly) { toast("Tu ni mogoče prilepiti"); return }
        startTransfer(clip.items, loc, clip.cut)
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

    /** Imena vseh elementov v trenutni mapi (tudi skritih), za preverjanje podvojenih imen. */
    suspend fun siblingNames(f: VFile): Set<String> = withContext(Dispatchers.IO) {
        val src = registry.get(f.source)
        val parent = f.parent ?: return@withContext emptySet()
        runCatching { src.list(parent).map { it.name }.toSet() }.getOrDefault(emptySet())
    }

    fun bulkRename(changes: List<Pair<VFile, String>>) {
        tasks.rename(changes)
        clearSelection()
    }

    fun compress(
        items: List<VFile>, name: String, password: String? = null,
        format: ArchiveFormat = ArchiveFormat.ZIP, level: ArchiveLevel = ArchiveLevel.NORMAL,
    ) {
        val loc = pane.location ?: return
        if (items.any { it.source != LocalSource.ID } || loc.sourceId != LocalSource.ID) {
            toast("Stiskanje je na voljo za lokalne datoteke"); return
        }
        tasks.compress(items, loc.path, if (name.endsWith(format.ext, true)) name.dropLast(format.ext.length) + format.ext else name + format.ext,
            password?.takeIf { it.isNotEmpty() }, format, level)
        clearSelection()
    }

    // ------------------------------------------------------------------- PDF

    private fun newPdf(items: List<VFile>, title: String, name: String, make: (List<File>, File, (String) -> Unit) -> Unit) {
        val dir = items.firstOrNull()?.parent ?: return
        tasks.produce(title, pane.location?.takeIf { it.sourceId == LocalSource.ID }?.path ?: dir, if (name.endsWith(".pdf", true)) name else "$name.pdf") { out ->
            make(items.map { File(it.path) }, out) { status(it) }
        }
        clearSelection()
    }

    fun pdfMerge(items: List<VFile>, name: String) = newPdf(items, "Združevanje PDF", name) { f, out, status -> PdfTools.merge(getApplication(), f, out, status) }

    fun imagesToPdf(items: List<VFile>, name: String) = newPdf(items, "Ustvarjanje PDF", name) { f, out, status -> PdfTools.fromImages(getApplication(), f, out, status) }

    fun pdfExtract(f: VFile, pages: List<Int>) {
        val name = f.name.substringBeforeLast('.') + " – strani.pdf"
        tasks.produce("Izvleček strani: ${f.name}", f.parent ?: return, name) { out -> PdfTools.extractPages(getApplication(), File(f.path), pages, out) { status(it) } }
        toast("Ustvarjam »$name«")
    }

    suspend fun archiveEntries(f: File, password: String?): List<ArchiveItem> = withContext(Dispatchers.IO) { ArchiveUtil.entries(f, password) }

    /** Preveri geslo na vsebini arhiva; sproži ArchivePasswordException, če manjka ali ni pravilno. */
    suspend fun checkArchivePassword(f: File, password: String?) = withContext(Dispatchers.IO) { ArchiveUtil.checkPassword(f, password) }

    /** Razširi arhiv poleg izvirnika; arhiv iz predpomnilnika (z oddaljenega vira) pa v Prenose. */
    fun extractArchive(archive: File, password: String?, only: Set<String>? = null, strip: String = "") {
        val cache = getApplication<Application>().cacheDir.path
        val dest = if (archive.path.startsWith(cache)) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else archive.parentFile
        tasks.extract(archive, (dest ?: return).path, password, only, strip)
        toast("Razširjam v ${dest.name}")
    }

    /** Razširi en vnos arhiva v predpomnilnik in ga odpre. */
    fun openArchiveItem(archive: File, item: ArchiveItem, password: String?) {
        busyJob?.cancel()
        busyJob = viewModelScope.launch {
            _busy.value = "Odpiram ${item.path.substringAfterLast('/')} …"
            try {
                val file = withContext(Dispatchers.IO) {
                    val job = coroutineContext[Job]!!
                    val dir = File(getApplication<Application>().cacheDir, "archive").apply { deleteRecursively(); mkdirs() }
                    ArchiveUtil.extract(archive, dir, password, setOf(item.path), progress = { job.ensureActive() })
                    File(dir, item.path)
                }
                openFile(registry.local.toVFile(file))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("Datoteke ni mogoče odpreti: ${e.message}")
            } finally {
                _busy.value = null
            }
        }
    }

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
        startTransfer(items, Location(LocalSource.ID, dir.absolutePath), move = false)
        clearSelection()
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
            val taken = dst.list(loc.path).mapTo(HashSet()) { it.name.lowercase() }
            uris.forEachIndexed { i, u ->
                val name = TaskManager.uniqueName(meta[i].first, false) { it.lowercase() in taken }
                taken += name.lowercase()
                status(name)
                val stream = cr.openInputStream(u) ?: throw java.io.IOException("Datoteke $name ni mogoče prebrati")
                stream.use { input -> dst.upload(loc.path, name, input, meta[i].second) { addBytes(it) } }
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
        if (!f.isDirectory && f.source == LocalSource.ID) viewModelScope.launch(Dispatchers.IO) {
            val apk = if (f.extension == "apk") readApkInfo(getApplication(), f.path) else null
            val dim = if (MimeUtil.kindOf(f) == FileKind.IMAGE) BitmapFactory.Options().apply { inJustDecodeBounds = true }.let { o ->
                BitmapFactory.decodeFile(f.path, o)
                if (o.outWidth > 0) "${o.outWidth} × ${o.outHeight}" else null
            } else null
            _props.update { if (it?.file?.key == f.key) it.copy(apk = apk, dimensions = dim) else it }
        }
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

    suspend fun loadText(f: VFile): TextDocument = withContext(Dispatchers.IO) {
        TextDocument.decode(registry.get(f.source).openInput(f).use { it.readBytes() })
    }

    fun setUnsaved(v: Boolean) { ex.unsavedChanges = v }

    suspend fun saveText(f: VFile, text: String, doc: TextDocument): Boolean = withContext(Dispatchers.IO) {
        try {
            val bytes = doc.encode(text)
            registry.get(f.source).overwrite(f, bytes.inputStream(), bytes.size.toLong())
            withContext(Dispatchers.Main) { toast("Shranjeno"); panes.forEach { it.refresh(silent = true) } }
            true
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) { toast("Shranjevanje ni uspelo: ${e.message}") }
            false
        }
    }

    // ------------------------------------------------------------------- koš

    fun restore(entries: List<TrashEntry>) = viewModelScope.launch(Dispatchers.IO) {
        val failed = entries.count { !registry.trash.restore(it) }
        toast(if (failed > 0) "Obnova ni uspela: $failed" else if (entries.size == 1) "Obnovljeno: ${entries[0].name}" else "Obnovljenih: ${entries.size}")
        _trash.value = registry.trash.entries()
        panes.forEach { it.refresh(silent = true) }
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
                    is DriveAuth.Result.NeedsResolution -> _events.tryEmit(UiEvent.LaunchAuth(r.intent))
                }
            } catch (e: Throwable) {
                toast(driveError(e))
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
            toast(driveError(e))
        }
    }

    /** Koda 10 (DEVELOPER_ERROR) pomeni, da aplikacija še ni prijavljena v Google Cloud. */
    private fun driveError(e: Throwable): String =
        if ((e as? com.google.android.gms.common.api.ApiException)?.statusCode == 10)
            "Google te aplikacije še ne pozna. V Google Cloud je treba enkrat ustvariti odjemalca OAuth (navodila so v README)."
        else "Povezava z Google Drive ni uspela: ${e.message}"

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
                    // V samodejnem načinu novo različico prenesemo brez vprašanja in ponudimo namestitev.
                    !manual && settings.value.updateMode == UpdateMode.AUTO && info.versionCode != updater.skippedVersion && canDownloadQuietly() -> {
                        val file = updater.download(info) { p -> _update.value = UpdateState.Downloading(info, p) }
                        UpdateState.Ready(info, file)
                    }
                    else -> {
                        if (manual || info.versionCode != updater.skippedVersion) _updateDialog.value = true
                        UpdateState.Available(info)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _update.value = UpdateState.Idle
                throw e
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
            _events.tryEmit(UiEvent.StartIntent(updater.installPermissionIntent()))
            return
        }
        if (tasks.busy) { toast("Počakajte, da se opravila končajo; namestitev zapre aplikacijo"); return }
        if (ex.unsavedChanges) { toast("Najprej shranite spremembe v urejevalniku"); return }
        viewModelScope.launch {
            runCatching { updater.install(u.file) }.onFailure { toast("Namestitve ni mogoče začeti: ${it.message}") }
        }
    }

    /** Ali samodejni namestitvi manjka dovoljenje sistema. */
    fun needsInstallPermission(): Boolean = !updater.canInstall()

    fun requestInstallPermission() { _events.tryEmit(UiEvent.StartIntent(updater.installPermissionIntent())) }

    private fun canDownloadQuietly(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        return !settings.value.updateWifiOnly || !cm.isActiveNetworkMetered
    }

    fun showUpdateDialog() { _updateDialog.value = true }

    /** Klic iz obvestila: pokaže pripravljeno posodobitev ali jo najprej poišče. */
    fun openUpdateFromNotification() {
        when (_update.value) {
            is UpdateState.Available, is UpdateState.Ready, is UpdateState.Downloading -> showUpdateDialog()
            else -> checkUpdates(manual = true)
        }
    }

    fun dismissUpdate(skip: Boolean) {
        if (_update.value is UpdateState.Downloading) { updateJob?.cancel() }
        if (skip) {
            when (val u = _update.value) {
                is UpdateState.Available -> updater.skippedVersion = u.info.versionCode
                is UpdateState.Ready -> updater.skippedVersion = u.info.versionCode
                else -> {}
            }
            _update.value = UpdateState.Idle
        }
        _updateDialog.value = false
    }

    fun sourceName(id: String): String = runCatching { registry.get(id).displayName }.getOrDefault(id)
}
