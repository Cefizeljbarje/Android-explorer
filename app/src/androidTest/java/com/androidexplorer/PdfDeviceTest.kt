package com.androidexplorer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidexplorer.doc.PdfDoc
import com.androidexplorer.doc.PdfHit
import com.androidexplorer.doc.PdfPasswordException
import com.androidexplorer.doc.PdfTools
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/** PdfRenderer obstaja samo na napravi, zato ti testi potrebujejo telefon ali emulator. */
@RunWith(AndroidJUnit4::class)
class PdfDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(ctx.cacheDir, "pdftest")

    @Before fun setUp() { dir.deleteRecursively(); dir.mkdirs() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun pdf(name: String, pages: Int, text: (Int) -> String = { "Motor Čop stran $it" }) = File(dir, name).also { f ->
        val d = PdfDocument()
        for (i in 1..pages) {
            val p = d.startPage(PdfDocument.PageInfo.Builder(595, 842, i).create())
            p.canvas.drawText(text(i), 100f, 200f, Paint().apply { textSize = 20f })
            d.finishPage(p)
        }
        f.outputStream().use { d.writeTo(it) }
        d.close()
    }

    private fun Bitmap.hasInk(l: Int = 0, t: Int = 0, r: Int = width, b: Int = height): Boolean {
        for (y in t until b) for (x in l until r) if (Color.red(getPixel(x, y)) < 128) return true
        return false
    }

    @Test fun rendersAndSearches() = runBlocking {
        val d = PdfDoc.open(ctx, pdf("a.pdf", 3))
        try {
            assertEquals(3, d.pages.size)
            val hits = ArrayList<PdfHit>()
            d.search("čop") { _, h -> hits += h }
            assertEquals(listOf(0, 1, 2), hits.map { it.page })
            // Označeni pravokotnik mora ležati na besedi.
            val r = hits[0].rects[0]
            val page = d.render(0, 595f, w = 595, h = 842)!!
            assertTrue(r.toList().toString(), r[0] > 100 && r[1] in 175f..200f && r[3] in 200f..212f)
            assertTrue(page.hasInk(r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt()))
            assertFalse(page.hasInk(0, 0, 595, 150))
            // Izrez povečane strani pokaže isto besedo.
            val z = 4f
            val cut = d.render(0, 595 * z, r[0] * z, r[1] * z, ((r[2] - r[0]) * z).toInt(), ((r[3] - r[1]) * z).toInt())!!
            assertTrue(cut.hasInk())
            assertTrue(d.pageText(1).contains("Čop stran 2"))
        } finally { d.close() }
    }

    @Test fun passwordProtected() = runBlocking {
        val src = pdf("b.pdf", 1)
        val locked = File(dir, "zaklenjen.pdf")
        PdfDoc.loadBox(ctx, src, null).use { it.protect(StandardProtectionPolicy("lastnik", "geslo", AccessPermission())); it.save(locked) }
        for ((pw, wrong) in listOf(null to false, "x" to true)) try {
            PdfDoc.open(ctx, locked, pw); fail()
        } catch (e: PdfPasswordException) { assertEquals(wrong, e.wrong) }
        PdfDoc.open(ctx, locked, "geslo").run {
            // Odklenjene kopije ni na disku niti med branjem, če bi sistem aplikacijo ustavil.
            assertEquals(emptyList<String>(), File(ctx.cacheDir, "pdf").list().orEmpty().toList())
            assertTrue(render(0, 300f, w = 300, h = 424)!!.hasInk())
            assertTrue(pageText(0).contains("Čop stran 1"))
            close()
        }
        assertEquals(emptyList<String>(), File(ctx.cacheDir, "pdf").list().orEmpty().toList())
    }

    @Test fun damagedAndFake() = runBlocking {
        val b = pdf("c.pdf", 2).readBytes()
        val cut = File(dir, "odrezan.pdf").apply { writeBytes(b.copyOf(String(b, Charsets.ISO_8859_1).lastIndexOf("xref\n0"))) }
        PdfDoc.open(ctx, cut).run { assertEquals(2, pages.size); close() }
        for (content in listOf("", "<html>404</html>")) try {
            PdfDoc.open(ctx, File(dir, "x.pdf").apply { writeText(content) }); fail()
        } catch (e: IOException) { assertTrue(e.message!!.startsWith("Datoteka")) }
    }

    @Test fun mergeExtractAndImages() = runBlocking {
        val m = File(dir, "m.pdf")
        PdfTools.merge(ctx, listOf(pdf("1.pdf", 2) { "A$it" }, pdf("2.pdf", 3) { "B$it" }), m) {}
        val x = File(dir, "x.pdf")
        PdfTools.extractPages(ctx, m, listOf(5, 1), x) {}
        PdfDoc.open(ctx, x).run { assertEquals(listOf("B3", "A1"), listOf(pageText(0), pageText(1))); assertTrue(render(0, 595f, w = 595, h = 842)!!.hasInk()); close() }
        val imgs = listOf("a.jpg" to Bitmap.CompressFormat.JPEG, "b.png" to Bitmap.CompressFormat.PNG).map { (n, fmt) ->
            File(dir, n).also { f -> val b = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }; f.outputStream().use { b.compress(fmt, 90, it) } }
        }
        val out = File(dir, "slike.pdf")
        PdfTools.fromImages(ctx, imgs, out) {}
        PdfDoc.open(ctx, out).run {
            assertEquals(2, pages.size)
            for (i in 0..1) { val c = render(i, 200f, w = 200, h = 100)!!.getPixel(100, 50); assertTrue(Color.blue(c) > 200 && Color.red(c) < 50) }
            close()
        }
    }
}
