package com.androidexplorer.ui

import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.BookmarkStore
import com.androidexplorer.data.SortBy
import com.androidexplorer.fs.AuthRequiredException
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.TypeFilter
import com.androidexplorer.fs.SourceRegistry
import com.androidexplorer.fs.VFile
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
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
) {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()
    val location: Location? get() = _state.value.location

    private val history = ArrayDeque<Location>()
    private var raw: List<VFile> = emptyList()
    private var searchResults: List<VFile>? = null
    private var loadJob: Job? = null
    /** Nazadnje izbrani element; dolg pritisk na drugega izbere vse vmes. */
    private var anchor: String? = null

    /** Položaj drsenja za vsako obiskano mapo, da se ob vrnitvi seznam ne začne na vrhu. */
    private val listStates = HashMap<Location, LazyListState>()
    private val gridStates = HashMap<Location, LazyGridState>()
    fun listState(loc: Location): LazyListState = listStates.getOrPut(loc) { LazyListState() }
    fun gridState(loc: Location): LazyGridState = gridStates.getOrPut(loc) { LazyGridState() }

    // ---------------------------------------------------------------- navigacija

    fun open(loc: Location, pushHistory: Boolean = true) {
        val cur = _state.value.location
        if (pushHistory && cur != null && cur != loc) history.addLast(cur)
        if (cur == null) history.clear()
        searchResults = null
        _state.update { it.copy(location = loc, selection = emptySet(), searchQuery = null, error = null, authRequired = false,
            files = emptyList(), filter = null, filters = emptyList(), loading = true) }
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
        listStates.clear(); gridStates.clear()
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
            val parent = runCatching { registry.get(loc.sourceId).parentOf(loc.path) }.getOrNull()
            if (parent != null && loc.sourceId != "category") open(Location(loc.sourceId, parent), false) else goHome()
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
        val kinds = visible.mapTo(HashSet()) { MimeUtil.kindOf(it) }
        val filters = TypeFilter.entries.filter { t -> t.kinds.any { it in kinds } }
        val filter = _state.value.filter?.takeIf { it in filters }
        val shown = if (filter == null) visible else visible.filter { MimeUtil.kindOf(it) in filter.kinds }
        val cmp: Comparator<VFile> = when (s.sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy<VFile> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.DATE -> compareBy<VFile> { it.modified }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.TYPE -> compareBy<VFile> { it.extension }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        var sorted = shown.sortedWith(if (s.ascending) cmp else cmp.reversed())
        if (s.foldersFirst) sorted = sorted.sortedBy { !it.isDirectory }
        val keys = sorted.mapTo(HashSet()) { it.key }
        _state.update { st -> st.copy(files = sorted, filter = filter, filters = filters, selection = st.selection.filterTo(HashSet()) { it in keys }) }
    }

    fun setFilter(f: TypeFilter?) {
        _state.update { it.copy(filter = f) }
        applyFilter()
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

    fun toggleSelect(f: VFile) {
        anchor = f.key
        _state.update { it.copy(selection = if (f.key in it.selection) it.selection - f.key else it.selection + f.key) }
    }

    /** Izbere vse od nazadnje izbranega elementa do [f]; brez obstoječe izbire izbere samo [f]. */
    fun selectRange(f: VFile) {
        val s = _state.value
        val from = s.files.indexOfFirst { it.key == anchor }
        val to = s.files.indexOfFirst { it.key == f.key }
        if (s.selection.isEmpty() || from < 0 || to < 0) { if (f.key !in s.selection) toggleSelect(f); return }
        val range = s.files.subList(minOf(from, to), maxOf(from, to) + 1).map { it.key }
        anchor = f.key
        _state.update { it.copy(selection = it.selection + range) }
    }
    fun selectAll() = _state.update { it.copy(selection = it.files.map { f -> f.key }.toSet()) }
    fun invertSelection() = _state.update { it.copy(selection = it.files.map { f -> f.key }.toSet() - it.selection) }
    fun clearSelection() = _state.update { it.copy(selection = emptySet()) }
    fun selectedFiles(): List<VFile> = _state.value.let { s -> s.files.filter { it.key in s.selection } }
}
