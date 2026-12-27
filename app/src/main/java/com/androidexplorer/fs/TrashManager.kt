package com.androidexplorer.fs

import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TrashEntry(val id: String, val name: String, val originalPath: String, val deletedAt: Long, val size: Long, val isDirectory: Boolean)

/** Koš za lokalne datoteke: izbrisane datoteke se premaknejo v skrito mapo in jih je mogoče obnoviti. */
class TrashManager {
    private val dir: File get() = File(Environment.getExternalStorageDirectory(), ".ExplorerTrash").apply { mkdirs() }
    private val indexFile: File get() = File(dir, ".index.json")

    @Synchronized
    private fun load(): MutableList<TrashEntry> {
        if (!indexFile.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                TrashEntry(o.getString("id"), o.getString("name"), o.getString("orig"), o.getLong("at"), o.optLong("size"), o.optBoolean("dir"))
            }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    @Synchronized
    private fun save(list: List<TrashEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("orig", it.originalPath)
                .put("at", it.deletedAt).put("size", it.size).put("dir", it.isDirectory))
        }
        indexFile.writeText(arr.toString())
    }

    fun isInTrash(f: File) = f.absolutePath.startsWith(dir.absolutePath)

    /** Koš deluje samo na notranji shrambi (premik brez kopiranja). */
    fun canTrash(f: File) =
        f.absolutePath.startsWith(Environment.getExternalStorageDirectory().absolutePath + "/") && !isInTrash(f)

    /** Trajno odstrani elemente, starejše od [days] dni. */
    @Synchronized
    fun purge(days: Int, now: Long = System.currentTimeMillis()) {
        if (days <= 0) return
        load().filter { now - it.deletedAt > days * 86_400_000L }.forEach { deleteForever(it) }
    }

    @Synchronized
    fun moveToTrash(f: File): TrashEntry? {
        if (!canTrash(f)) return null
        val id = "${System.currentTimeMillis()}_${(1000..9999).random()}"
        val size = if (f.isDirectory) f.totalSize().first else f.length()
        val dest = File(dir, id)
        if (!f.renameTo(dest)) return null
        val list = load()
        val entry = TrashEntry(id, f.name, f.absolutePath, System.currentTimeMillis(), size, dest.isDirectory)
        list += entry
        save(list)
        return entry
    }

    fun entries(): List<TrashEntry> = load().sortedByDescending { it.deletedAt }

    @Synchronized
    fun restore(e: TrashEntry): Boolean {
        val src = File(dir, e.id)
        var target = File(e.originalPath)
        target.parentFile?.mkdirs()
        var i = 1
        while (target.exists()) {
            val base = e.name.substringBeforeLast('.')
            val ext = e.name.substringAfterLast('.', "")
            target = File(File(e.originalPath).parentFile, if (ext.isEmpty() || base.isEmpty()) "${e.name} ($i)" else "$base ($i).$ext")
            i++
        }
        val ok = src.renameTo(target)
        if (ok) save(load().filterNot { it.id == e.id })
        return ok
    }

    @Synchronized
    fun deleteForever(e: TrashEntry) {
        File(dir, e.id).deleteRecursively()
        save(load().filterNot { it.id == e.id })
    }

    @Synchronized
    fun empty() {
        load().forEach { File(dir, it.id).deleteRecursively() }
        save(emptyList())
    }
}
