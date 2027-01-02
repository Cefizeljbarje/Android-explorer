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
import java.util.concurrent.ConcurrentHashMap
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
    private val jobs = ConcurrentHashMap<Int, Job>()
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
            val ts = TaskScope(id, coroutineContext[Job]!!)
            try {
                ts.block()
                ts.flushBytes()
                set(id) { it.copy(finished = true, current = "Končano") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                set(id) { it.copy(finished = true, error = e.message ?: e.javaClass.simpleName) }
            } finally {
                // Tudi po preklicu je treba osvežiti seznam.
                _completed.tryEmit(_tasks.value.firstOrNull { it.id == id } ?: TaskState(id, title, finished = true))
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

    inner class TaskScope(val id: Int, private val job: Job) {
        private var pending = 0L
        private var lastReport = 0L

        /** Kopiranje teče v blokirajočih zankah, zato preklic preverimo ob vsakem sporočilu o napredku. */
        private fun checkCancelled() { if (!job.isActive) throw CancellationException("Preklicano") }

        fun status(text: String) { checkCancelled(); set(id) { it.copy(current = text) } }
        fun addBytes(n: Long) {
            checkCancelled()
            pending += n
            val now = System.nanoTime()
            if (now - lastReport < 80_000_000L) return
            lastReport = now
            flushBytes()
        }
        fun flushBytes() { val p = pending; pending = 0; if (p != 0L) set(id) { it.copy(bytesDone = it.bytesDone + p) } }
        fun totals(bytes: Long, files: Int) = set(id) { it.copy(bytesTotal = bytes, filesTotal = files) }
        fun fileDone() { flushBytes(); set(id) { it.copy(filesDone = it.filesDone + 1) } }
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

    fun uniqueName(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val dot = name.lastIndexOf(".tar.", ignoreCase = true).takeIf { it > 0 } ?: name.lastIndexOf('.')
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
            // Iz arhiva razširimo vse naenkrat: pri strnjenih arhivih bi bilo branje po datotekah zelo počasno.
            val arc = items.map { it.source }.distinct().singleOrNull()?.let { registry.get(it) } as? ArchiveSource
            if (arc != null && dst is LocalSource) {
                val taken = dst.list(destPath).map { it.name }.toMutableSet()
                val names = items.associate { it.path to uniqueName(it.name, taken).also { n -> taken += n } }
                arc.extractMany(names, File(destPath), onFile = { status(it); fileDone() }, onBytes = ::addBytes)
                return@run
            }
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
                    val done = dst.upload(destParent, name, input, item.size) { n -> addBytes(n) }
                    if (dst is LocalSource && item.modified > 0) File(done.path).setLastModified(item.modified)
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

    // ---------------------------------------------------------------- arhivi in PDF

    fun compress(files: List<VFile>, destDir: String, name: String, format: ArchiveFormat, password: String?, level: ArchiveLevel) =
        run("Stiskanje: $name") {
            val list = files.map { File(it.path) }
            totals(list.sumOf { if (it.isDirectory) it.totalSize().first else it.length() }, 0)
            ArchiveUtil.create(list, freeFile(destDir, name), format, password, level, { status(it) }, ::addBytes)
        }

    /** Razširi arhiv v novo mapo z imenom arhiva. */
    fun extract(file: VFile, destDir: String, password: String?) = run("Razširjanje: ${file.name}") {
        status("Berem arhiv …")
        val arc = File(file.path)
        val entries = ArchiveUtil.list(arc, password)
        val files = entries.filter { !it.isDirectory }
        // Posamezno stisnjena datoteka (npr. dnevnik.gz) nima znane velikosti.
        totals(files.sumOf { it.size }, files.size)
        val target = freeFile(destDir, archiveBaseName(file.name))
        var ok = false
        try {
            ArchiveUtil.extract(arc, target, password, onFile = { status(it); fileDone() }, onBytes = ::addBytes)
            ok = true
        } finally {
            // Po napaki ne pusti prazne mape; že razširjene datoteke ostanejo.
            if (!ok) target.walkBottomUp().forEach { if (it.isDirectory) it.delete() }
        }
    }

    /** Opravilo, ki ustvari eno lokalno datoteko. */
    fun produce(title: String, destDir: String, name: String, block: TaskScope.(File) -> Unit) = run(title) {
        block(freeFile(destDir, name))
    }

    private fun freeFile(dir: String, name: String): File {
        val existing = File(dir).list()?.toSet().orEmpty()
        return File(dir, uniqueName(name, existing))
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

/** Ime brez arhivske končnice: "a.tar.gz" → "a", "b.part1.rar" → "b", "c.7z.001" → "c". */
internal fun archiveBaseName(name: String): String =
    name.replace(Regex("(\\.tar\\.[^.]+|\\.part\\d+\\.rar|\\.(7z|zip)\\.\\d{3}|\\.[^.]+)$", RegexOption.IGNORE_CASE), "").ifEmpty { name + "_razširjeno" }
