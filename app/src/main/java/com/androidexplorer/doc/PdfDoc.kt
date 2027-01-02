package com.androidexplorer.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

class PdfPasswordException(val wrong: Boolean) : IOException(if (wrong) "Napačno geslo" else "Dokument je zaščiten z geslom")

/** Velikost strani v točkah (1/72 palca), z upoštevanim zasukom. */
data class PdfPageSize(val width: Int, val height: Int)

/** Zadetek iskanja: stran in pravokotniki v točkah strani (levo, zgoraj, desno, spodaj). */
data class PdfHit(val page: Int, val rects: List<FloatArray>)

/**
 * Odprt dokument PDF. Strani izriše sistemski [PdfRenderer], besedilo in gesla pa PDFBox.
 * PdfRenderer ni varen za hkratno uporabo, zato gredo vsi klici skozi [mutex].
 */
class PdfDoc private constructor(
    private val context: Context,
    private val file: File,
    private val password: String?,
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val pages: List<PdfPageSize>,
) {
    /** Sistemsko tiskanje zaklenjenih dokumentov ne podpira. */
    val locked get() = password != null

    private val mutex = Mutex()
    private val textMutex = Mutex()
    private var closed = false
    private var box: PDDocument? = null

    /**
     * Izriše del strani v sliko velikosti [w] x [h]. Celotna stran bi bila široka [pageWidth] pik,
     * izrez se začne v točki ([left], [top]).
     */
    suspend fun render(page: Int, pageWidth: Float, left: Float = 0f, top: Float = 0f, w: Int, h: Int): Bitmap? = withContext(Dispatchers.Default) {
        mutex.withLock {
            coroutineContext.ensureActive()
            if (closed) return@withLock null
            val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            renderer.openPage(page).use { p ->
                val s = pageWidth / p.width
                val m = Matrix().apply { setScale(s, s); postTranslate(-left, -top) }
                p.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
            bmp
        }
    }

    private suspend fun <T> withText(block: suspend (PDDocument) -> T): T = withContext(Dispatchers.IO) {
        textMutex.withLock {
            if (closed) throw IOException("Dokument je zaprt")
            val d = box ?: loadBox(context, file, password).also { box = it }
            block(d)
        }
    }

    suspend fun pageText(page: Int): String = withText { d ->
        PDFTextStripper().apply { startPage = page + 1; endPage = page + 1; sortByPosition = true }.getText(d).trim()
    }

    /** Poišče besedilo (brez razlikovanja velikih in malih črk) in zadetke sproti poroča po straneh. */
    suspend fun search(query: String, onPage: suspend (page: Int, hits: List<PdfHit>) -> Unit) = withText { d ->
        val q = query.trim().lowercase()
        if (q.isEmpty()) return@withText
        for (i in 0 until d.numberOfPages) {
            coroutineContext.ensureActive()
            val hits = runCatching { Finder(i, q).run(d) }.getOrDefault(emptyList())
            onPage(i, hits)
        }
    }

    private class Finder(private val page: Int, private val q: String) : PDFTextStripper() {
        private val hits = ArrayList<PdfHit>()
        private val text = StringBuilder()
        private val pos = ArrayList<TextPosition?>()

        fun run(d: PDDocument): List<PdfHit> {
            startPage = page + 1; endPage = page + 1; sortByPosition = true
            getText(d)
            flushLine()
            return hits
        }

        override fun writeString(s: String, positions: MutableList<TextPosition>) {
            for (p in positions) for (c in p.unicode.orEmpty()) { text.append(c.lowercaseChar()); pos += p }
        }
        override fun writeWordSeparator() { text.append(' '); pos += null }
        override fun writeLineSeparator() = flushLine()

        private fun flushLine() {
            var i = text.indexOf(q)
            while (i >= 0) {
                val ps = pos.subList(i, i + q.length).filterNotNull()
                if (ps.isNotEmpty()) hits += PdfHit(page, listOf(floatArrayOf(
                    ps.minOf { it.x }, ps.minOf { it.y - it.height * 1.25f }, ps.maxOf { it.x + it.width }, ps.maxOf { it.y + it.height * 0.35f },
                )))
                i = text.indexOf(q, i + q.length)
            }
            text.setLength(0); pos.clear()
        }
    }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            if (closed) return@withLock
            closed = true
            runCatching { renderer.close() }
            runCatching { fd.close() }
        }
        textMutex.withLock { runCatching { box?.close() }; box = null }
    }

    companion object {
        @Volatile private var ready = false

        fun init(context: Context) {
            if (!ready) { PDFBoxResourceLoader.init(context.applicationContext); ready = true }
        }

        /** Začasne datoteke; ob zagonu aplikacije se mapa pobriše. */
        fun tempDir(context: Context) = File(context.cacheDir, "pdf").apply { mkdirs() }

        fun memory(context: Context): MemoryUsageSetting =
            MemoryUsageSetting.setupMixed(16L * 1024 * 1024).setTempDir(tempDir(context))

        internal fun loadBox(context: Context, file: File, password: String?): PDDocument {
            init(context)
            return PDDocument.load(file, password.orEmpty(), memory(context))
        }

        suspend fun open(context: Context, file: File, password: String? = null): PdfDoc = withContext(Dispatchers.IO) {
            if (!file.exists()) throw IOException("Datoteka ne obstaja")
            if (file.length() == 0L) throw IOException("Datoteka je prazna (0 B) – prenos verjetno ni uspel")
            if (password == null) {
                try {
                    return@withContext create(context, file, file, null)
                } catch (e: SecurityException) {
                    // Sistemski izrisovalnik ne zna odkleniti dokumenta.
                } catch (e: IOException) {
                    // Poškodovan dokument: poskusimo ga popraviti spodaj.
                }
            }
            val tmp = File.createTempFile("pdf", ".pdf", tempDir(context))
            try {
                loadBox(context, file, password).use { d ->
                    d.isAllSecurityToBeRemoved = true
                    d.save(tmp)
                }
                create(context, tmp, file, password)
            } catch (e: InvalidPasswordException) {
                throw PdfPasswordException(password != null)
            } catch (e: SecurityException) {
                throw IOException("Zaščita dokumenta ni podprta", e)
            } catch (e: IOException) {
                throw IOException(if (looksLikePdf(file)) "Dokument PDF je poškodovan ali nepopoln" else "Datoteka ni pravi dokument PDF", e)
            } finally {
                // Odklenjena kopija ne sme ostati na disku. PdfRenderer jo bere naprej prek odprtega deskriptorja.
                tmp.delete()
            }
        }

        private fun looksLikePdf(f: File) = f.inputStream().use { s ->
            val b = ByteArray(1024); val n = s.read(b)
            n > 0 && String(b, 0, n, Charsets.ISO_8859_1).contains("%PDF-")
        }

        /** [readable] bere PdfRenderer: izvirnik ali začasna odklenjena kopija. */
        private fun create(context: Context, readable: File, file: File, password: String?): PdfDoc {
            val fd = ParcelFileDescriptor.open(readable, ParcelFileDescriptor.MODE_READ_ONLY)
            var renderer: PdfRenderer? = null
            try {
                renderer = PdfRenderer(fd)
                if (renderer.pageCount == 0) throw IOException("Dokument nima strani")
                val pages = (0 until renderer.pageCount).map { i ->
                    renderer.openPage(i).use { PdfPageSize(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) }
                }
                return PdfDoc(context.applicationContext, file, password, fd, renderer, pages)
            } catch (e: Throwable) {
                runCatching { renderer?.close() }
                runCatching { fd.close() }
                throw e
            }
        }
    }
}
