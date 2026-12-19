package com.androidexplorer.fs

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ArchiveUtil {
    fun zip(files: List<File>, dest: File, progress: (String) -> Unit) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(dest))).use { zos ->
            for (f in files) {
                val base = f.parentFile ?: f
                f.walkTopDown().forEach { item ->
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val rel = item.relativeTo(base).invariantSeparatorsPath
                    if (item.isDirectory) {
                        zos.putNextEntry(ZipEntry("$rel/"))
                        zos.closeEntry()
                    } else {
                        progress(rel)
                        val e = ZipEntry(rel).apply { time = item.lastModified() }
                        zos.putNextEntry(e)
                        BufferedInputStream(FileInputStream(item)).use { it.copyTo(zos, 128 * 1024) }
                        zos.closeEntry()
                    }
                }
            }
        }
    }

    fun unzip(zip: File, destDir: File, progress: (String) -> Unit) {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(FileInputStream(zip))).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val out = File(destDir, e.name)
                // Zaščita pred "zip slip" napadom
                if (!out.canonicalPath.startsWith(canonicalDest) && out.canonicalPath + File.separator != canonicalDest) {
                    throw IOException("Neveljavna pot v arhivu: ${e.name}")
                }
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    progress(e.name)
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { zis.copyTo(it, 128 * 1024) }
                    if (e.time > 0) out.setLastModified(e.time)
                }
                zis.closeEntry()
            }
        }
    }

    /** Seznam vnosov arhiva (za predogled). */
    fun entries(zip: File): List<Pair<String, Long>> = java.util.zip.ZipFile(zip).use { z ->
        z.entries().toList().map { it.name to it.size }
    }
}
