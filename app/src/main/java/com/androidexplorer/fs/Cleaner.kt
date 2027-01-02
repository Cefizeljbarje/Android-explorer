package com.androidexplorer.fs

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class DuplicateGroup(val size: Long, val files: List<File>) {
    /** Prostor, ki se sprosti, če ostane en sam izvod. */
    val wasted get() = size * (files.size - 1)
}

/** Iskanje dvojnikov in praznih map. [check] se kliče pogosto in sme vreči izjemo za preklic. */
object Cleaner {
    private const val HEAD = 64 * 1024

    /** Skritih map in sistemske mape Android ne pregledujemo. */
    private fun walk(root: File) = root.walkTopDown().onEnter {
        it == root || (!it.name.startsWith(".") && !(it.name == "Android" && it.parentFile == root))
    }

    private fun hash(f: File, limit: Long, check: () -> Unit): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { input ->
            val buf = ByteArray(HEAD)
            var left = limit
            while (left > 0) {
                check()
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                md.update(buf, 0, n); left -= n
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrElse { if (it is java.io.IOException) null else throw it }

    fun duplicates(root: File, minSize: Long = 10 * 1024, check: () -> Unit = {}, progress: (String) -> Unit = {}): List<DuplicateGroup> {
        val bySize = HashMap<Long, MutableList<File>>()
        walk(root).forEach { f ->
            check()
            if (f.isFile && f.length() >= minSize) bySize.getOrPut(f.length()) { ArrayList(1) } += f
        }
        val out = ArrayList<DuplicateGroup>()
        for ((size, same) in bySize) {
            if (same.size < 2) continue
            // Najprej primerjamo začetek, celotno vsebino pa samo pri ujemanju.
            for (heads in same.groupBy { hash(it, HEAD.toLong(), check) }.filterKeys { it != null }.values) {
                if (heads.size < 2) continue
                val groups = if (size <= HEAD) listOf(heads) else heads.groupBy { progress(it.name); hash(it, Long.MAX_VALUE, check) }.filterKeys { it != null }.values.toList()
                groups.filter { it.size > 1 }.forEach { g -> out += DuplicateGroup(size, g.sortedBy { it.lastModified() }) }
            }
        }
        return out.sortedByDescending { it.wasted }
    }

    /** Mape brez vsebine; vrne samo najvišjo prazno mapo v vsaki veji. Map na vrhu shrambe ne ponudi. */
    fun emptyFolders(root: File, check: () -> Unit = {}): List<File> {
        val out = ArrayList<File>()
        fun visit(dir: File, depth: Int): Boolean {
            check()
            val children = dir.listFiles() ?: return false
            val emptyChildren = ArrayList<File>()
            var empty = true
            for (c in children) {
                val e = c.isDirectory && !c.name.startsWith(".") && !(depth == 0 && c.name == "Android") && visit(c, depth + 1)
                if (e) emptyChildren += c else empty = false
            }
            if (!empty || depth < 2) out += emptyChildren.filter { depth >= 1 }
            return empty
        }
        visit(root, 0)
        return out.distinct().sortedBy { it.path }
    }
}
