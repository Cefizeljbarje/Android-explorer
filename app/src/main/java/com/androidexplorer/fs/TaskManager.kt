package com.androidexplorer.fs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TaskState(
    val id: Int,
    val title: String,
    val current: String = "",
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val skipped: Int = 0,
    /** Povprečna hitrost v bajtih na sekundo. */
    val speed: Long = 0,
    val finished: Boolean = false,
    val cancelled: Boolean = false,
    val error: String? = null,
    /** Elementi, premaknjeni v koš (za razveljavitev). */
    val trashed: List<TrashEntry> = emptyList(),
) {
    val fraction: Float?
        get() = when {
            bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            filesTotal > 0 -> (filesDone.toFloat() / filesTotal).coerceIn(0f, 1f)
            else -> null
        }

    /** Ocena preostalega časa v sekundah. */
    val etaSeconds: Long? get() = if (speed > 0 && bytesTotal > bytesDone) (bytesTotal - bytesDone) / speed else null
}

/** Kaj storiti, če v ciljni mapi že obstaja element z istim imenom. Mape se pri SKIP in REPLACE združijo. */
enum class ConflictPolicy { KEEP_BOTH, REPLACE, SKIP }

/** Upravlja dolgotrajna opravila (kopiranje, premikanje, prenos, stiskanje) v ozadju. */
class TaskManager(private val registry: SourceRegistry, private val onStart: () -> Unit = {}) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicInteger(1)
    private val jobs = ConcurrentHashMap<Int, Job>()
    private val _tasks = MutableStateFlow<List<TaskState>>(emptyList())
    val tasks: StateFlow<List<TaskState>> = _tasks.asStateFlow()
    private val _completed = MutableSharedFlow<TaskState>(extraBufferCapacity = 8)
    /** Sproži se ob koncu vsakega opravila (za osvežitev seznama). */
    val completed: SharedFlow<TaskState> = _completed

    val busy: Boolean get() = _tasks.value.any { !it.finished }

    private fun set(id: Int, f: (TaskState) -> TaskState) =
        _tasks.update { list -> list.map { if (it.id == id) f(it) else it } }

    fun cancel(id: Int) { jobs[id]?.cancel() }

    fun cancelAll() = jobs.values.forEach { it.cancel() }

    fun dismiss(id: Int) = _tasks.update { l -> l.filterNot { it.id == id } }

    fun run(title: String, block: suspend TaskScope.() -> Unit): Int {
        val id = ids.getAndIncrement()
        _tasks.update { it + TaskState(id, title) }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val ts = TaskScope(id, coroutineContext[Job]!!)
            try {
                ts.block()
                ts.flush()
                set(id) { it.copy(finished = true, current = if (it.skipped > 0) "Končano, preskočenih: ${it.skipped}" else "Končano") }
            } catch (e: CancellationException) {
                set(id) { it.copy(finished = true, cancelled = true, current = "Preklicano") }
            } catch (e: Throwable) {
                set(id) { it.copy(finished = true, error = e.message ?: e.javaClass.simpleName) }
            } finally {
                jobs.remove(id)
                _tasks.value.firstOrNull { it.id == id }?.let { _completed.tryEmit(it) }
            }
            withContext(NonCancellable) {
                if (_tasks.value.firstOrNull { it.id == id }?.error == null) {
                    delay(2500)
                    dismiss(id)
                }
            }
        }
        jobs[id] = job
        // Preklic, še preden se opravilo sploh začne, telesa ne izvede.
        job.invokeOnCompletion {
            jobs.remove(id)
            val t = _tasks.value.firstOrNull { it.id == id }
            if (t != null && !t.finished) { dismiss(id); _completed.tryEmit(t.copy(finished = true, cancelled = true)) }
        }
        job.start()
        onStart()
        return id
    }

    inner class TaskScope(val id: Int, private val job: Job) {
        private val started = System.nanoTime()
        private var lastFlush = 0L
        private var pending = 0L

        /** Vrže izjemo, če je uporabnik opravilo preklical (tudi sredi blokirajočega branja). */
        fun check() = job.ensureActive()

        fun status(text: String) { check(); set(id) { it.copy(current = text) } }

        fun addBytes(n: Long) {
            check()
            pending += n
            // Stanje osvežimo največ desetkrat na sekundo, da hitro kopiranje ne obremenjuje vmesnika.
            if (System.nanoTime() - lastFlush > 100_000_000L) flush()
        }

        fun flush() {
            val now = System.nanoTime()
            val n = pending
            pending = 0; lastFlush = now
            val seconds = (now - started) / 1e9
            set(id) {
                val done = it.bytesDone + n
                it.copy(bytesDone = done, speed = if (seconds > 0.5) (done / seconds).toLong() else 0)
            }
        }

        fun totals(bytes: Long, files: Int) = set(id) { it.copy(bytesTotal = bytes, filesTotal = files) }
        fun fileDone() { flush(); set(id) { it.copy(filesDone = it.filesDone + 1) } }
        fun skipped() = set(id) { it.copy(skipped = it.skipped + 1) }
        fun trashed(e: TrashEntry) = set(id) { it.copy(trashed = it.trashed + e) }
    }

    // ---------------------------------------------------------------- kopiranje

    private suspend fun TaskScope.measure(src: FileSource, f: VFile, acc: LongArray) {
        check()
        if (f.isDirectory) {
            for (c in src.list(f.path)) measure(src, c, acc)
        } else {
            acc[0] += f.size; acc[1]++
        }
    }

    /** Vsebina ciljne mape po imenih. Lokalna shramba ne loči velikih in malih črk. */
    private class Names(private val ignoreCase: Boolean, files: List<VFile>) {
        private val map = HashMap<String, VFile>()
        init { files.forEach { map[key(it.name)] = it } }
        private fun key(n: String) = if (ignoreCase) n.lowercase() else n
        operator fun get(n: String): VFile? = map[key(n)]
        fun add(f: VFile) { map[key(f.name)] = f }
        fun unique(name: String, isDirectory: Boolean): String = uniqueName(name, isDirectory) { get(it) != null }
    }

    private suspend fun names(dst: FileSource, path: String) = Names(dst.id == LocalSource.ID, dst.list(path))

    private fun nameOf(src: FileSource, f: VFile) = if (src is DriveSource) src.localName(f) else f.name

    private fun sameFolder(item: VFile, destSourceId: String, destPath: String) =
        item.source == destSourceId && item.parent?.trimEnd('/') == destPath.trimEnd('/')

    /** Elementi, katerih ime v ciljni mapi že obstaja (za vprašanje uporabniku pred kopiranjem). */
    suspend fun conflicts(items: List<VFile>, destSourceId: String, destPath: String): List<String> = withContext(Dispatchers.IO) {
        val candidates = items.filterNot { sameFolder(it, destSourceId, destPath) }
        if (candidates.isEmpty()) return@withContext emptyList()
        val existing = names(registry.get(destSourceId), destPath)
        candidates.map { nameOf(registry.get(it.source), it) }.filter { existing[it] != null }
    }

    /** Kopira ali premakne datoteke med poljubnima viroma (npr. lokalno → FTP, Drive → lokalno). */
    fun transfer(items: List<VFile>, destSourceId: String, destPath: String, move: Boolean, policy: ConflictPolicy = ConflictPolicy.KEEP_BOTH): Int {
        val verb = if (move) "Premikanje" else "Kopiranje"
        val title = if (items.size == 1) "$verb: ${items[0].name}" else "$verb: ${items.size} elementov"
        return run(title) {
            val dst = registry.get(destSourceId)
            for (item in items) {
                if (item.source == destSourceId && item.isDirectory &&
                    (destPath == item.path || destPath.startsWith(item.path.trimEnd('/') + "/"))) {
                    throw IllegalArgumentException("Mape »${item.name}« ni mogoče prenesti same vase")
                }
            }
            status("Pripravljam …")
            val acc = LongArray(2)
            for (it in items) measure(registry.get(it.source), it, acc)
            totals(acc[0], acc[1].toInt())
            val existing = names(dst, destPath)
            for (item in items) {
                val same = sameFolder(item, destSourceId, destPath)
                if (same && move) { skipped(); continue }
                copyOne(item, dst, destPath, existing, move, if (same) ConflictPolicy.KEEP_BOTH else policy)
            }
        }
    }

    /** Vrne true, če je bil element v celoti prenesen (nič preskočeno). */
    private suspend fun TaskScope.copyOne(item: VFile, dst: FileSource, destParent: String, existing: Names, move: Boolean, policy: ConflictPolicy): Boolean {
        check()
        val src = registry.get(item.source)
        var name = nameOf(src, item)
        status(name)
        val clash = existing[name]
        // Datoteke nikoli ne zamenjamo z mapo ali obratno.
        val mergeable = clash != null && clash.isDirectory == item.isDirectory && policy != ConflictPolicy.KEEP_BOTH
        if (clash != null && !mergeable) name = existing.unique(name, item.isDirectory)

        if (move && src.id == dst.id && !mergeable && name == item.name) {
            val moved = attempt { src.move(item, destParent) }
            if (moved != null) {
                existing.add(moved)
                if (item.isDirectory) { val acc = LongArray(2); measure(src, moved, acc); addBytes(acc[0]); repeat(acc[1].toInt()) { fileDone() } }
                else { addBytes(item.size); fileDone() }
                return true
            }
        }

        if (item.isDirectory) {
            val target = if (mergeable) clash!! else dst.mkdir(destParent, name).also(existing::add)
            val inner = if (mergeable) names(dst, target.path) else Names(dst.id == LocalSource.ID, emptyList())
            var complete = true
            for (child in src.list(item.path)) complete = copyOne(child, dst, target.path, inner, move, policy) && complete
            // Izvorne mape ne odstranimo, če je v njej ostalo kaj preskočenega.
            if (move && complete) removeSource(src, item)
            return complete
        }

        if (mergeable && policy == ConflictPolicy.SKIP) {
            skipped(); addBytes(item.size); fileDone()
            return false
        }
        val replaced = if (mergeable) clash else null
        val written = copyFile(item, src, dst, destParent, name, replaced)
        existing.add(written)
        fileDone()
        if (move) removeSource(src, item)
        return true
    }

    private suspend fun TaskScope.copyFile(item: VFile, src: FileSource, dst: FileSource, destParent: String, name: String, replaced: VFile?): VFile {
        if (src.id == dst.id && replaced == null) {
            attempt { src.copyWithin(item, destParent, name) }?.let { addBytes(item.size); return it }
        }
        try {
            val out = src.openInput(item).use { input ->
                if (replaced != null) dst.overwrite(replaced, input, item.size) { addBytes(it) }
                else dst.upload(destParent, name, input, item.size) { addBytes(it) }
            }
            if (dst.id == LocalSource.ID && item.modified > 0) File(out.path).setLastModified(item.modified)
            return out
        } catch (e: Throwable) {
            // Na strežniku ne pustimo napol prenesene nove datoteke (lokalno za to skrbi začasna datoteka).
            if (dst is FtpSource || dst is SftpSource) if (replaced == null) withContext(NonCancellable) {
                runCatching { dst.delete(VFile(dst.id, dst.childPath(destParent, name), name, false, parent = destParent)) }
            }
            throw e
        }
    }

    /** Hitra pot, ki sme spodleteti; preklic se vedno posreduje naprej. */
    private suspend fun <T> attempt(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Po premiku izvirnik izbrišemo trajno (ne v koš). */
    private suspend fun removeSource(src: FileSource, item: VFile) {
        when {
            src !is LocalSource -> src.delete(item)
            // Mapo odstranimo le, če je res prazna; medtem je lahko vanjo prišlo kaj novega.
            item.isDirectory -> File(item.path).delete()
            else -> src.deletePermanently(item)
        }
    }

    // ------------------------------------------------------------------ arhivi

    fun compress(
        files: List<VFile>, destDir: String, fileName: String, password: String? = null,
        format: ArchiveFormat = ArchiveFormat.ZIP, level: ArchiveLevel = ArchiveLevel.NORMAL,
    ) = run("Stiskanje: $fileName") {
        val list = files.map { File(it.path) }
        totals(list.sumOf { if (it.isDirectory) it.totalSize().first else it.length() }, 0)
        // Končnica je lahko dvojna (.tar.gz), zato številko dodamo pred njo.
        val name = uniqueName(fileName.removeSuffix(format.ext), true) { File(destDir, it + format.ext).exists() } + format.ext
        ArchiveUtil.create(list, File(destDir, name), format, password, level, { status(it) }) { addBytes(it) }
    }

    /** Opravilo, ki v mapi ustvari novo datoteko; ob enakem imenu obstoječe ne prepiše. */
    fun produce(title: String, destDir: String, name: String, block: TaskScope.(File) -> Unit) = run(title) {
        block(File(destDir, uniqueName(name, false) { File(destDir, it).exists() }))
    }

    /** Razširi arhiv v novo podmapo. Ob napaki ali preklicu delno razširjeno mapo odstrani. */
    fun extract(archive: File, destDir: String, password: String? = null, only: Set<String>? = null, strip: String = "") =
        run("Razširjanje: ${archive.name}") {
            status("Pripravljam …")
            val items = ArchiveUtil.entries(archive, password).filter { e -> !e.isDirectory && (only == null || only.any { e.path == it || e.path.startsWith("$it/") }) }
            totals(items.sumOf { it.size.coerceAtLeast(0) }, 0)
            val target = File(destDir, uniqueName(ArchiveUtil.baseName(archive.name), true) { File(destDir, it).exists() })
            try {
                ArchiveUtil.extract(archive, target, password, only, strip, { status(it) }) { addBytes(it) }
            } catch (e: Throwable) {
                target.deleteRecursively()
                throw e
            }
        }

    // ------------------------------------------------------- brisanje, imena

    fun delete(items: List<VFile>) = run(if (items.size == 1) "Brisanje: ${items[0].name}" else "Brisanje: ${items.size} elementov") {
        totals(0, items.size)
        for (it in items) {
            status(it.name)
            val src = registry.get(it.source)
            if (src is LocalSource) src.deleteOrTrash(it)?.let(::trashed) else src.delete(it)
            fileDone()
        }
    }

    /** Množično preimenovanje. Kadar se nova in stara imena prekrivajo, gre najprej prek začasnih imen. */
    fun rename(changes: List<Pair<VFile, String>>) = run("Preimenovanje: ${changes.size} elementov") {
        val list = changes.filter { (f, n) -> f.name != n }
        totals(0, list.size)
        val old = list.map { it.first.name.lowercase() }.toSet()
        val overlap = list.any { (f, n) -> n.lowercase() in old && !n.equals(f.name, ignoreCase = true) }
        val prepared = if (!overlap) list else {
            val done = ArrayList<Pair<VFile, String>>()
            try {
                list.mapIndexed { i, (f, n) ->
                    val t = registry.get(f.source).rename(f, ".preimenovanje-$id-$i")
                    done += t to f.name
                    t to n
                }
            } catch (e: Throwable) {
                withContext(NonCancellable) { done.forEach { (t, original) -> runCatching { registry.get(t.source).rename(t, original) } } }
                throw e
            }
        }
        val failed = ArrayList<String>()
        for ((i, change) in prepared.withIndex()) {
            val (f, n) = change
            val src = registry.get(f.source)
            // Po začasnem preimenovanju ne prekinjamo, da nobena datoteka ne ostane z začasnim imenom.
            if (!overlap) status(n)
            val ok = withContext(NonCancellable) {
                runCatching { src.rename(f, n) }.isSuccess.also { if (!it && overlap) runCatching { src.rename(f, list[i].first.name) } }
            }
            if (!ok) failed += list[i].first.name
            fileDone()
        }
        if (failed.isNotEmpty()) throw IOException("Ni bilo mogoče preimenovati: ${failed.take(3).joinToString()}${if (failed.size > 3) " …" else ""}")
    }

    companion object {
        /** Prvo prosto ime oblike "ime (1).txt". */
        fun uniqueName(name: String, isDirectory: Boolean, exists: (String) -> Boolean): String {
            if (!exists(name)) return name
            val dot = if (isDirectory) -1 else name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 1
            while (exists("$base ($i)$ext")) i++
            return "$base ($i)$ext"
        }
    }
}
