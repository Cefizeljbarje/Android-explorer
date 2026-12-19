package com.androidexplorer.fs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

data class TaskState(
    val id: Int,
    val title: String,
    val current: String = "",
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val finished: Boolean = false,
    val error: String? = null,
) {
    val fraction: Float? get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else null
}

/** Upravlja dolgotrajna opravila (kopiranje, premikanje, prenos, stiskanje) v ozadju. */
class TaskManager(private val registry: SourceRegistry) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicInteger(1)
    private val jobs = HashMap<Int, Job>()
    private val _tasks = MutableStateFlow<List<TaskState>>(emptyList())
    val tasks: StateFlow<List<TaskState>> = _tasks.asStateFlow()
    private val _completed = MutableSharedFlow<TaskState>(extraBufferCapacity = 8)
    /** Sproži se ob koncu vsakega opravila (za osvežitev seznama). */
    val completed: SharedFlow<TaskState> = _completed

    private fun set(id: Int, f: (TaskState) -> TaskState) =
        _tasks.update { list -> list.map { if (it.id == id) f(it) else it } }

    fun cancel(id: Int) {
        jobs.remove(id)?.cancel()
        _tasks.update { l -> l.filterNot { it.id == id } }
    }

    fun dismiss(id: Int) = _tasks.update { l -> l.filterNot { it.id == id } }

    fun run(title: String, block: suspend TaskScope.() -> Unit): Int {
        val id = ids.getAndIncrement()
        _tasks.update { it + TaskState(id, title) }
        val job = scope.launch {
            val ts = TaskScope(id)
            try {
                ts.block()
                set(id) { it.copy(finished = true, current = "Končano") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                set(id) { it.copy(finished = true, error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _tasks.value.firstOrNull { it.id == id }?.let { _completed.tryEmit(it) }
                jobs.remove(id)
            }
            val final = _tasks.value.firstOrNull { it.id == id }
            if (final != null && final.error == null) {
                delay(2500)
                dismiss(id)
            }
        }
        jobs[id] = job
        return id
    }

    inner class TaskScope(val id: Int) {
        fun status(text: String) = set(id) { it.copy(current = text) }
        fun addBytes(n: Long) = set(id) { it.copy(bytesDone = it.bytesDone + n) }
        fun totals(bytes: Long, files: Int) = set(id) { it.copy(bytesTotal = bytes, filesTotal = files) }
        fun fileDone() = set(id) { it.copy(filesDone = it.filesDone + 1) }
    }

    // ---------------------------------------------------------------- kopiranje

    private suspend fun measure(src: FileSource, f: VFile, acc: LongArray) {
        coroutineContext.ensureActive()
        if (f.isDirectory) {
            for (c in src.list(f.path)) measure(src, c, acc)
        } else {
            acc[0] += f.size; acc[1]++
        }
    }

    private fun uniqueName(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while ("$base ($i)$ext" in existing) i++
        return "$base ($i)$ext"
    }

    /** Kopira ali premakne datoteke med poljubnima viroma (npr. lokalno → FTP, Drive → lokalno). */
    fun transfer(items: List<VFile>, destSourceId: String, destPath: String, move: Boolean): Int {
        val verb = if (move) "Premikanje" else "Kopiranje"
        val title = if (items.size == 1) "$verb: ${items[0].name}" else "$verb ${items.size} elementov"
        return run(title) {
            val dst = registry.get(destSourceId)
            status("Pripravljam …")
            val acc = LongArray(2)
            for (it in items) measure(registry.get(it.source), it, acc)
            totals(acc[0], acc[1].toInt())
            for (item in items) {
                if (item.source == destSourceId && item.isDirectory &&
                    (destPath == item.path || destPath.startsWith(item.path.trimEnd('/') + "/"))) {
                    throw IllegalArgumentException("Mape ni mogoče kopirati same vase")
                }
                copyOne(item, dst, destPath, move)
            }
        }
    }

    private suspend fun TaskScope.copyOne(item: VFile, dst: FileSource, destParent: String, move: Boolean) {
        coroutineContext.ensureActive()
        val src = registry.get(item.source)
        val existing = runCatching { dst.list(destParent).map { it.name }.toSet() }.getOrDefault(emptySet())
        val name = uniqueName(if (src is DriveSource) src.localName(item) else item.name, existing)

        // Hiter premik znotraj istega vira
        if (move && src.id == dst.id && name == item.name) {
            val moved = runCatching { src.move(item, destParent) }.getOrNull()
            if (moved != null) {
                status(item.name)
                if (!item.isDirectory) { addBytes(item.size); fileDone() }
                return
            }
        }
        if (item.isDirectory) {
            status(item.name)
            val newDir = dst.mkdir(destParent, name)
            for (child in src.list(item.path)) copyOne(child, dst, newDir.path, move)
            if (move) removeSource(src, item)
        } else {
            status(item.name)
            val fast = if (src.id == dst.id) runCatching { src.copyWithin(item, destParent, name) }.getOrNull() else null
            if (fast != null) {
                addBytes(item.size)
            } else {
                src.openInput(item).use { input ->
                    dst.upload(destParent, name, input, item.size) { n -> addBytes(n) }
                }
            }
            fileDone()
            if (move) removeSource(src, item)
        }
    }

    /** Po premiku izvirnik izbrišemo trajno (ne v koš). */
    private suspend fun removeSource(src: FileSource, item: VFile) {
        if (src is LocalSource) src.deletePermanently(item) else src.delete(item)
    }

    // ------------------------------------------------------------- ZIP opravila

    fun compress(files: List<VFile>, destDir: String, zipName: String) = run("Stiskanje: $zipName") {
        val list = files.map { File(it.path) }
        var total = 0L
        list.forEach { total += if (it.isDirectory) it.totalSize().first else it.length() }
        totals(total, 0)
        ArchiveUtil.zip(list, File(destDir, zipName)) { status(it) }
    }

    fun extract(zip: VFile, destDir: String) = run("Razširjanje: ${zip.name}") {
        val folder = File(destDir, zip.name.substringBeforeLast('.'))
        var target = folder
        var i = 1
        while (target.exists()) target = File(destDir, "${folder.name} (${i++})")
        ArchiveUtil.unzip(File(zip.path), target) { status(it) }
    }

    fun delete(items: List<VFile>) = run(if (items.size == 1) "Brisanje: ${items[0].name}" else "Brisanje ${items.size} elementov") {
        totals(0, items.size)
        for (it in items) {
            coroutineContext.ensureActive()
            status(it.name)
            registry.get(it.source).delete(it)
            fileDone()
        }
    }
}
