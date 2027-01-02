package com.androidexplorer.doc

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.io.IOException

/** Orodja za PDF: združevanje, izvleček strani, PDF iz slik. */
object PdfTools {
    private inline fun writing(out: File, block: () -> Unit) {
        var ok = false
        try { block(); ok = true } finally { if (!ok) out.delete() }
    }

    private fun load(context: Context, f: File) = try { PdfDoc.loadBox(context, f, null) } catch (e: InvalidPasswordException) {
        throw IOException("${f.name}: dokument je zaščiten z geslom", e)
    }

    fun merge(context: Context, files: List<File>, out: File, onFile: (String) -> Unit) = writing(out) {
        val sources = ArrayList<PDDocument>()
        try {
            PDDocument(PdfDoc.memory(context)).use { dest ->
                PdfDoc.init(context)
                val m = PDFMergerUtility()
                for (f in files) {
                    onFile(f.name)
                    val d = load(context, f).also { sources += it }
                    m.appendDocument(dest, d)
                }
                dest.save(out)
            }
        } finally {
            // Viri morajo ostati odprti do shranjevanja.
            sources.forEach { runCatching { it.close() } }
        }
    }

    fun extractPages(context: Context, file: File, pages: List<Int>, out: File, onFile: (String) -> Unit) = writing(out) {
        load(context, file).use { src ->
            PDDocument(PdfDoc.memory(context)).use { dest ->
                for (p in pages) {
                    onFile("Stran $p")
                    dest.importPage(src.getPage(p - 1)).resources = src.getPage(p - 1).resources
                }
                dest.save(out)
            }
        }
    }

    fun fromImages(context: Context, images: List<File>, out: File, onFile: (String) -> Unit) = writing(out) {
        PdfDoc.init(context)
        PDDocument(PdfDoc.memory(context)).use { doc ->
            for (f in images) {
                onFile(f.name)
                val jpeg = f.inputStream().use { it.read() == 0xFF && it.read() == 0xD8 }
                val img = if (jpeg) f.inputStream().use { JPEGFactory.createFromStream(doc, it) } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3000) sample *= 2
                    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: throw IOException("Slike ni mogoče prebrati: ${f.name}")
                    LosslessFactory.createFromImage(doc, bmp).also { bmp.recycle() }
                }
                // Stran formata A4 po daljši stranici, v razmerju slike.
                val s = PDRectangle.A4.height / maxOf(img.width, img.height)
                val page = PDPage(PDRectangle(img.width * s, img.height * s))
                page.rotation = when (runCatching { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
                doc.addPage(page)
                PDPageContentStream(doc, page).use { it.drawImage(img, 0f, 0f, img.width * s, img.height * s) }
            }
            doc.save(out)
        }
    }

    /** "1-3, 5, 8-" → seznam strani (od 1). Vrne null, če zapis ni veljaven. */
    fun parsePages(text: String, count: Int): List<Int>? {
        val out = ArrayList<Int>()
        for (part in text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
            val m = Regex("^(\\d+)?\\s*(-)?\\s*(\\d+)?$").find(part) ?: return null
            val (a, dash, b) = m.destructured
            val from = if (a.isEmpty()) 1 else a.toIntOrNull() ?: return null
            val to = when { dash.isEmpty() -> from; b.isEmpty() -> count; else -> b.toIntOrNull() ?: return null }
            if ((a.isEmpty() && b.isEmpty()) || from < 1 || to > count || from > to) return null
            out += from..to
        }
        return out.takeIf { it.isNotEmpty() }
    }
}
