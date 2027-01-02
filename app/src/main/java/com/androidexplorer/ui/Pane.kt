package com.androidexplorer.ui

import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.BookmarkStore
import com.androidexplorer.data.SortBy
import com.androidexplorer.fs.ArchivePasswordException
import com.androidexplorer.fs.ArchiveSource
import com.androidexplorer.fs.AuthRequiredException
import com.androidexplorer.fs.LocalSource
import com.androidexplorer.fs.SourceRegistry
import com.androidexplorer.fs.VFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ena plošča brskalnika z lastno lokacijo, zgodovino, izbiro in iskanjem. */
class Pane(
    val index: Int,
    private val scope: CoroutineScope,
    private val registry: SourceRegistry,
    private val settings: StateFlow<AppSettings>,
    private val bookmarks: BookmarkStore,
    private val toast: (String) -> Unit,
    private val onPassword: (ArchiveSource, ArchivePasswordException) -> Unit,
) {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()
    val location: Location? get() = _state.value.location

    private val history = ArrayDeque<Location>()
    private var raw: List<VFile> = emptyList()
    private var searchResults: List<VFile>? = null
    private var loadJob: Job? = null

    // ---------------------------------------------------------------- navigacija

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

    /** Plošča se vrne na izbiro vira (domači zaslon). */
    fun goHome() {
        loadJob?.cancel()
        history.clear()
        searchResults = null
        raw = emptyList()
        _state.value = BrowserState()
    }

    /** Vrne false, če ni več kam nazaj. */
    fun back(): Boolean {
        val s = _state.value
        if (s.selection.isNotEmpty()) { clearSelection(); return true }
        if (s.searchQuery != null) { closeSearch(); return true }
        val loc = s.location ?: return false
        val prev = history.removeLastOrNull()
        if (prev != null) {
            open(prev, pushHistory = false)
        } else {
            val outside = aboveArchive(loc)
            if (outside != null) { open(outside, false); return true }
            val parent = runCatching { registry.get(loc.sourceId).parentOf(loc.path) }.getOrNull()
            if (parent != null && loc.sourceId != "category") open(Location(loc.sourceId, parent), false) else goHome()
        }
        return true
    }

    fun goUp() {
        val loc = _state.value.location ?: return
        aboveArchive(loc)?.let { open(it); return }
        val parent = registry.get(loc.sourceId).parentOf(loc.path) ?: return goHome()
        open(Location(loc.sourceId, parent))
    }

    /** Iz korena arhiva gremo v mapo, v kateri arhiv je. */
    private fun aboveArchive(loc: Location): Location? {
        if (loc.path != "/") return null
        val arc = runCatching { registry.get(loc.sourceId) }.getOrNull() as? ArchiveSource ?: return null
        val origin = arc.origin ?: registry.local.toVFile(arc.file)
        if (origin.source == LocalSource.ID && registry.isCached(origin.path)) return null
        return origin.parent?.let { Location(origin.source, it) }
    }

    fun refresh(silent: Boolean = false) {
        if (_state.value.location != null) load(silent)
    }

    fun updateBookmarked() {
        val loc = _state.value.location ?: return
        _state.update { it.copy(bookmarked = bookmarks.contains(loc.sourceId, loc.path)) }
    }

    private fun load(silent: Boolean = false) {
        val loc = _state.value.location ?: return
        loadJob?.cancel()
        loadJob = scope.launch {
            val src = registry.get(loc.sourceId)
            _state.update {
                it.copy(loading = !silent, error = null, readOnly = src.readOnly, isRemote = src.isRemote,
                    bookmarked = bookmarks.contains(loc.sourceId, loc.path))
            }
            try {
                raw = withContext(Dispatchers.IO) { src.list(loc.path) }
                val crumbs = src.crumbs(loc.path)
                _state.update { it.copy(loading = false, crumbs = crumbs, title = crumbs.lastOrNull()?.name ?: src.displayName) }
                applyFilter()
            } catch (e: AuthRequiredException) {
                _state.update { it.copy(loading = false, error = e.message, authRequired = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchivePasswordException) {
                _state.update { it.copy(loading = false, error = e.message) }
                (src as? ArchiveSource)?.let { onPassword(it, e) }
            } catch (e: Throwable) {
                if (src.isRemote) registry.invalidate(loc.sourceId)
                _state.update {
                    it.copy(loading = false, error = e.message ?: e.javaClass.simpleName,
                        crumbs = runCatching { src.crumbs(loc.path) }.getOrDefault(emptyList()))
                }
            }
        }
    }

    fun applyFilter() {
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
        loadJob = scope.launch {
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
}
