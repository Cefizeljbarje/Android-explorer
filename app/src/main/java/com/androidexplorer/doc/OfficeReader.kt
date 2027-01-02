package com.androidexplorer.doc

import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile

/**
 * Pretvori DOCX, XLSX, PPTX, ODT, ODS in ODP v preprost HTML za predogled.
 * Namen je branje vsebine, ne zvesta postavitev.
 */
object OfficeReader {
    private const val MAX_ROWS = 3000
    private const val MAX_COLS = 100
    private const val MAX_IMAGE = 4L * 1024 * 1024
    private const val MAX_IMAGES_TOTAL = 24L * 1024 * 1024

    fun toHtml(file: File, dark: Boolean): String {
        val zip = try { ZipFile(file) } catch (e: IOException) {
            throw IOException("Dokument je poškodovan, zaščiten z geslom ali v stari obliki", e)
        }
        val body = zip.use { z ->
            when (file.extension.lowercase()) {
                "docx" -> Docx(z).html()
                "xlsx", "xlsm" -> Xlsx(z).html()
                "pptx" -> Pptx(z).html()
                "odt", "ods", "odp" -> odf(z)
                else -> throw IOException("Nepodprta vrsta dokumenta")
            }
        }
        val (fg, bg, line, head) = if (dark) listOf("#e6e6e6", "#121212", "#444", "#242424") else listOf("#1a1a1a", "#ffffff", "#c8c8c8", "#f0f0f0")
        return """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
<style>body{font-family:sans-serif;color:$fg;background:$bg;margin:16px;line-height:1.45;overflow-wrap:break-word}
table{border-collapse:collapse;margin:8px 0}td,th{border:1px solid $line;padding:4px 8px;vertical-align:top}
th{background:$head;font-weight:600}td.n{text-align:right;white-space:nowrap}.sheet td{white-space:pre-wrap;max-width:60vw}
img{max-width:100%;height:auto}p{margin:.45em 0;white-space:pre-wrap}.slide{border:1px solid $line;border-radius:8px;padding:12px;margin:14px 0}
.note{opacity:.7;font-size:.85em}h1,h2,h3{line-height:1.25}.scroll{overflow-x:auto}</style></head><body>$body</body></html>"""
    }

    // ------------------------------------------------------------------ pomožno

    private fun esc(s: String) = buildString(s.length + 8) {
        for (c in s) when (c) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); else -> append(c) }
    }

    private fun <T> ZipFile.xml(name: String, block: (XmlPullParser) -> T): T? {
        val e = getEntry(name) ?: return null
        return getInputStream(e).use { s ->
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            p.setInput(s as InputStream, null)
            block(p)
        }
    }

    private inline fun XmlPullParser.each(f: (event: Int) -> Unit) {
        var ev = eventType
        while (ev != XmlPullParser.END_DOCUMENT) { f(ev); ev = next() }
    }

    /** Atribut po lokalnem imenu, ne glede na imenski prostor. */
    private fun XmlPullParser.attr(name: String): String? {
        for (i in 0 until attributeCount) if (getAttributeName(i) == name) return getAttributeValue(i)
        return null
    }

    private fun ZipFile.rels(part: String): Map<String, String> {
        val dir = part.substringBeforeLast('/', "")
        val map = HashMap<String, String>()
        xml("$dir/_rels/${part.substringAfterLast('/')}.rels") { p ->
            p.each { ev ->
                if (ev == XmlPullParser.START_TAG && p.name == "Relationship" && p.attr("TargetMode") != "External") {
                    val t = p.attr("Target").orEmpty()
                    map[p.attr("Id").orEmpty()] = if (t.startsWith("/")) t.drop(1) else resolve(dir, t)
                }
            }
        }
        return map
    }

    private fun resolve(dir: String, target: String): String {
        val parts = ArrayList(dir.split('/').filter { it.isNotEmpty() })
        for (p in target.split('/')) when (p) { ".." -> parts.removeLastOrNull(); ".", "" -> {}; else -> parts += p }
        return parts.joinToString("/")
    }

    private class Images(private val z: ZipFile) {
        private var total = 0L
        fun tag(path: String?): String {
            val e = path?.let { z.getEntry(it) } ?: return ""
            val mime = when (path.substringAfterLast('.').lowercase()) {
                "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "bmp" -> "image/bmp"
                else -> return ""
            }
            if (e.size > MAX_IMAGE || total + e.size > MAX_IMAGES_TOTAL) return "<span class=note>[velika slika]</span>"
            total += e.size
            return "<img src=\"data:$mime;base64," + Base64.encodeToString(z.getInputStream(e).use { it.readBytes() }, Base64.NO_WRAP) + "\">"
        }
    }

    // --------------------------------------------------------------------- DOCX

    private class Docx(private val z: ZipFile) {
        private val rels = z.rels("word/document.xml")
        private val images = Images(z)
        private val headings = HashMap<String, Int>()

        fun html(): String {
            var style = ""
            z.xml("word/styles.xml") { p ->
                p.each { ev ->
                    if (ev == XmlPullParser.START_TAG) when (p.name) {
                        "style" -> style = p.attr("styleId").orEmpty()
                        "name" -> Regex("^(?:heading|title) ?(\\d)?$", RegexOption.IGNORE_CASE).find(p.attr("val").orEmpty())
                            ?.let { headings[style] = it.groupValues[1].toIntOrNull()?.coerceIn(1, 6) ?: 1 }
                    }
                }
            }
            return z.xml("word/document.xml", ::document) ?: throw IOException("Dokument nima vsebine")
        }

        private fun document(p: XmlPullParser): String {
            val out = StringBuilder()
            val para = StringBuilder()
            val outer = ArrayDeque<Triple<StringBuilder, Int, Boolean>>()
            var head = 0; var list = false
            var b = false; var i = false; var u = false; var s = false
            var inText = false; var inRunProps = false; var skip = 0
            fun on() = p.attr("val").let { it == null || it !in setOf("0", "false", "none", "off") }
            p.each { ev ->
                when (ev) {
                    XmlPullParser.START_TAG -> {
                        // Starejša kopija risbe (VML) podvaja vsebino.
                        if (skip > 0 || p.name == "Fallback" || p.name == "del") { skip++; return@each }
                        when (p.name) {
                            "tbl" -> out.append("<div class=scroll><table>")
                            "tr" -> out.append("<tr>")
                            "tc" -> out.append("<td>")
                            "p" -> { outer.addLast(Triple(StringBuilder(para), head, list)); para.setLength(0); head = 0; list = false }
                            "pStyle" -> head = headings[p.attr("val").orEmpty()] ?: 0
                            "numPr" -> list = true
                            "r" -> { b = false; i = false; u = false; s = false }
                            "rPr" -> inRunProps = true
                            "b" -> if (inRunProps) b = on()
                            "i" -> if (inRunProps) i = on()
                            "u" -> if (inRunProps) u = on()
                            "strike" -> if (inRunProps) s = on()
                            "t" -> inText = true
                            "tab" -> if (!inRunProps && p.depth > 0 && p.attr("pos") == null) para.append("&emsp;")
                            "br", "cr" -> para.append("<br>")
                            "blip" -> para.append(images.tag(rels[p.attr("embed").orEmpty()]))
                            "imagedata" -> para.append(images.tag(rels[p.attr("id").orEmpty()]))
                        }
                    }
                    XmlPullParser.TEXT -> if (inText && skip == 0) {
                        if (b) para.append("<b>"); if (i) para.append("<i>"); if (u) para.append("<u>"); if (s) para.append("<s>")
                        para.append(esc(p.text))
                        if (s) para.append("</s>"); if (u) para.append("</u>"); if (i) para.append("</i>"); if (b) para.append("</b>")
                    }
                    XmlPullParser.END_TAG -> {
                        if (skip > 0) { skip--; return@each }
                        when (p.name) {
                            "tbl" -> out.append("</table></div>")
                            "tr" -> out.append("</tr>")
                            "tc" -> out.append("</td>")
                            "rPr" -> inRunProps = false
                            "t" -> inText = false
                            "p" -> {
                                val tag = if (head > 0) "h$head" else "p"
                                if (para.isNotEmpty()) out.append("<$tag>").append(if (list && head == 0) "&bull; " else "").append(para).append("</$tag>")
                                val (prev, h, l) = outer.removeLast()
                                para.setLength(0); para.append(prev); head = h; list = l
                            }
                        }
                    }
                }
            }
            return out.toString()
        }
    }

    // --------------------------------------------------------------------- XLSX

    private class Xlsx(private val z: ZipFile) {
        private val strings = ArrayList<String>()
        private val formats = ArrayList<Char>()
        private var date1904 = false

        fun html(): String {
            z.xml("xl/sharedStrings.xml") { p ->
                val sb = StringBuilder(); var t = false; var phonetic = false
                p.each { ev ->
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) { "si" -> sb.setLength(0); "t" -> t = !phonetic; "rPh" -> phonetic = true }
                        XmlPullParser.TEXT -> if (t) sb.append(p.text)
                        XmlPullParser.END_TAG -> when (p.name) { "si" -> strings += sb.toString(); "t" -> t = false; "rPh" -> phonetic = false }
                    }
                }
            }
            readStyles()
            val sheets = ArrayList<Pair<String, String>>()
            z.xml("xl/workbook.xml") { p ->
                p.each { ev ->
                    if (ev == XmlPullParser.START_TAG) when (p.name) {
                        "workbookPr" -> date1904 = p.attr("date1904") in setOf("1", "true")
                        "sheet" -> if (p.attr("state") == null || p.attr("state") == "visible") {
                            // Atribut r:id mora imeti imenski prostor, da ga ne zamenjamo s sheetId.
                            sheets += p.attr("name").orEmpty() to p.attr("id").orEmpty()
                        }
                    }
                }
            }
            val rels = z.rels("xl/workbook.xml")
            val sb = StringBuilder()
            for ((name, id) in sheets) {
                val part = rels[id] ?: continue
                sb.append("<h2>").append(esc(name)).append("</h2>").append(z.xml(part, ::sheet) ?: "")
            }
            return sb.toString()
        }

        /** Za vsak slog celice: 'd' datum, 't' čas, 'b' oboje, '%' odstotek, 'g' ostalo. */
        private fun readStyles() {
            val custom = HashMap<Int, String>()
            var xfs = false
            z.xml("xl/styles.xml") { p ->
                p.each { ev ->
                    if (ev == XmlPullParser.START_TAG) when (p.name) {
                        "numFmt" -> custom[p.attr("numFmtId")?.toIntOrNull() ?: -1] = p.attr("formatCode").orEmpty()
                        "cellXfs" -> xfs = true
                        "xf" -> if (xfs) formats += kind(p.attr("numFmtId")?.toIntOrNull() ?: 0, custom)
                    } else if (ev == XmlPullParser.END_TAG && p.name == "cellXfs") xfs = false
                }
            }
        }

        private fun kind(id: Int, custom: Map<Int, String>): Char = when (id) {
            in 14..17 -> 'd'; in 18..21, in 45..47 -> 't'; 22 -> 'b'; 9, 10 -> '%'
            else -> {
                val f = custom[id].orEmpty().substringBefore(';').replace(Regex("\"[^\"]*\"|\\[(?!h|m|s)[^\\]]*\\]|\\\\.", RegexOption.IGNORE_CASE), "").lowercase()
                val d = f.contains('y') || f.contains('d')
                val t = f.contains('h') || f.contains('s')
                when { f.isEmpty() || f == "general" -> 'g'; d && t -> 'b'; d -> 'd'; t -> 't'; f.contains('%') -> '%'; else -> 'g' }
            }
        }

        private fun sheet(p: XmlPullParser): String {
            val out = StringBuilder("<div class=\"scroll sheet\"><table>")
            val cells = java.util.TreeMap<Int, Pair<String, Boolean>>()
            var row = 0; var col = -1; var type = ""; var style = 0
            val v = StringBuilder(); var grab = false
            var rows = 0; var truncated = false; var maxCol = 0
            val lines = ArrayList<Pair<Int, java.util.TreeMap<Int, Pair<String, Boolean>>>>()
            p.each { ev ->
                when (ev) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "row" -> { row = p.attr("r")?.toIntOrNull() ?: (row + 1); cells.clear(); col = -1 }
                        "c" -> {
                            col = p.attr("r")?.takeWhile { it.isLetter() }?.takeIf { it.isNotEmpty() }?.fold(0) { a, c -> a * 26 + (c.uppercaseChar() - 'A' + 1) }?.minus(1) ?: (col + 1)
                            type = p.attr("t").orEmpty(); style = p.attr("s")?.toIntOrNull() ?: 0; v.setLength(0)
                        }
                        "v", "t" -> grab = true
                    }
                    XmlPullParser.TEXT -> if (grab) v.append(p.text)
                    XmlPullParser.END_TAG -> when (p.name) {
                        "v", "t" -> grab = false
                        "c" -> if (v.isNotEmpty()) {
                            if (col < MAX_COLS) { cells[col] = value(v.toString(), type, style); maxCol = maxOf(maxCol, col) } else truncated = true
                        }
                        "row" -> if (cells.isNotEmpty()) {
                            if (rows < MAX_ROWS) { lines += row to java.util.TreeMap(cells); rows++ } else truncated = true
                        }
                    }
                }
            }
            if (lines.isEmpty()) return "<p class=note>Prazen list</p>"
            out.append("<tr><th></th>")
            for (c in 0..maxCol) out.append("<th>").append(colName(c)).append("</th>")
            out.append("</tr>")
            for ((n, line) in lines) {
                out.append("<tr><th>").append(n).append("</th>")
                for (c in 0..maxCol) {
                    val cell = line[c]
                    out.append(if (cell?.second == true) "<td class=n>" else "<td>").append(cell?.let { esc(it.first) } ?: "").append("</td>")
                }
                out.append("</tr>")
            }
            out.append("</table></div>")
            if (truncated) out.append("<p class=note>Prikazanih je prvih $MAX_ROWS vrstic in $MAX_COLS stolpcev.</p>")
            return out.toString()
        }

        private fun colName(c: Int): String { var n = c + 1; var s = ""; while (n > 0) { s = ('A' + (n - 1) % 26) + s; n = (n - 1) / 26 }; return s }

        private fun value(raw: String, type: String, style: Int): Pair<String, Boolean> = when (type) {
            "s" -> (strings.getOrNull(raw.trim().toIntOrNull() ?: -1) ?: "") to false
            "b" -> (if (raw == "1") "DA" else "NE") to false
            "str", "inlineStr", "e", "d" -> raw to false
            else -> {
                val d = raw.toDoubleOrNull()
                when {
                    d == null -> raw to false
                    formats.getOrNull(style) in setOf('d', 't', 'b') && d >= 0 && d < 2958466 -> date(d, formats[style]) to true
                    formats.getOrNull(style) == '%' -> (number(d * 100) + " %") to true
                    else -> number(d) to true
                }
            }
        }

        private fun number(d: Double): String {
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return d.toLong().toString()
            // 15 mest, kot jih prikaže Excel (brez 0,30000000000000004).
            return java.math.BigDecimal(d).round(java.math.MathContext(15)).stripTrailingZeros().toPlainString().replace('.', java.text.DecimalFormatSymbols.getInstance().decimalSeparator)
        }

        private fun date(d: Double, kind: Char): String {
            val cal = GregorianCalendar(TimeZone.getTimeZone("UTC"))
            cal.clear()
            if (date1904) cal.set(1904, Calendar.JANUARY, 1) else cal.set(1899, Calendar.DECEMBER, if (d < 60) 31 else 30)
            cal.add(Calendar.DATE, d.toInt())
            cal.add(Calendar.SECOND, Math.round((d - Math.floor(d)) * 86400).toInt())
            val pattern = when (kind) { 'd' -> "d. M. yyyy"; 't' -> "HH:mm:ss"; else -> "d. M. yyyy HH:mm" }
            return SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(cal.time)
        }
    }

    // --------------------------------------------------------------------- PPTX

    private class Pptx(private val z: ZipFile) {
        private val images = Images(z)
        fun html(): String {
            val rels = z.rels("ppt/presentation.xml")
            val slides = ArrayList<String>()
            z.xml("ppt/presentation.xml") { p ->
                p.each { ev ->
                    // sldId ima dva atributa "id"; pravi je tisti z imenskim prostorom (r:id).
                    if (ev == XmlPullParser.START_TAG && p.name == "sldId") for (i in 0 until p.attributeCount)
                        if (p.getAttributeName(i) == "id" && !p.getAttributeNamespace(i).isNullOrEmpty()) rels[p.getAttributeValue(i)]?.let { slides += it }
                }
            }
            val sb = StringBuilder()
            slides.forEachIndexed { n, s -> sb.append("<div class=slide><div class=note>Prosojnica ${n + 1}</div>").append(slide(s)).append("</div>") }
            return sb.toString()
        }

        private fun slide(part: String): String {
            val rels = z.rels(part)
            val out = StringBuilder(); val para = StringBuilder()
            var title = false; var t = false
            z.xml(part) { p ->
                p.each { ev ->
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "sp" -> title = false
                            "ph" -> title = p.attr("type") in setOf("title", "ctrTitle")
                            "tbl" -> out.append("<div class=scroll><table>"); "tr" -> out.append("<tr>"); "tc" -> out.append("<td>")
                            "t" -> t = true
                            "br" -> para.append("<br>")
                            "blip" -> out.append(images.tag(rels[p.attr("embed").orEmpty()]))
                        }
                        XmlPullParser.TEXT -> if (t) para.append(esc(p.text))
                        XmlPullParser.END_TAG -> when (p.name) {
                            "t" -> t = false
                            "p" -> { if (para.isNotEmpty()) out.append(if (title) "<h2>" else "<p>").append(para).append(if (title) "</h2>" else "</p>"); para.setLength(0) }
                            "tc" -> out.append("</td>"); "tr" -> out.append("</tr>"); "tbl" -> out.append("</table></div>")
                        }
                    }
                }
            }
            return out.toString()
        }
    }

    // ---------------------------------------------------------------- OpenDocument

    private fun odf(z: ZipFile): String {
        val images = Images(z)
        return z.xml("content.xml") { p ->
            val out = StringBuilder()
            val table = "table"
            var body = 0; var depthText = 0; var cellRepeat = 1; var cellText = StringBuilder(); var inCell = false; var rows = 0; var cols = 0
            var skip = 0; var level = 2
            fun sink() = if (inCell) cellText else out
            p.each { ev ->
                when (ev) {
                    XmlPullParser.START_TAG -> {
                        if (skip > 0 || p.name == "annotation" || p.name == "tracked-changes") { skip++; return@each }
                        if (p.name == "body") body++
                        if (body > 0) when (p.name) {
                            "h" -> { depthText++; level = p.attr("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 2; sink().append("<h$level>") }
                            "p" -> { depthText++; sink().append("<p>") }
                            "s" -> repeat((p.attr("c")?.toIntOrNull() ?: 1).coerceAtMost(200)) { sink().append("&nbsp;") }
                            "tab" -> sink().append("&emsp;")
                            "line-break" -> sink().append("<br>")
                            "list-item" -> sink().append("&bull; ")
                            "image" -> sink().append(images.tag(p.attr("href")))
                            "page" -> out.append("<div class=slide><div class=note>").append(esc(p.attr("name").orEmpty())).append("</div>")
                            table -> { rows = 0; p.attr("name")?.let { out.append("<h2>").append(esc(it)).append("</h2>") }; out.append("<div class=\"scroll sheet\"><table>") }
                            "table-row" -> { cols = 0; rows++; if (rows <= MAX_ROWS) out.append("<tr>") }
                            "table-cell", "covered-table-cell" -> { inCell = true; cellText = StringBuilder(); cellRepeat = p.attr("number-columns-repeated")?.toIntOrNull() ?: 1 }
                        }
                    }
                    XmlPullParser.TEXT -> if (depthText > 0 && skip == 0) sink().append(esc(p.text))
                    XmlPullParser.END_TAG -> {
                        if (skip > 0) { skip--; return@each }
                        if (body > 0) when (p.name) {
                            "h" -> { depthText--; sink().append("</h$level>") }
                            "p" -> { depthText--; sink().append("</p>") }
                            "page" -> out.append("</div>")
                            "table-cell", "covered-table-cell" -> {
                                inCell = false
                                // Prazne celice do konca lista so zapisane kot ena velika ponovitev.
                                val n = if (cellText.isEmpty() && cellRepeat > 50) 0 else cellRepeat.coerceAtMost(MAX_COLS - cols)
                                if (rows <= MAX_ROWS) repeat(n.coerceAtLeast(0)) { out.append("<td>").append(cellText).append("</td>") }
                                cols += n.coerceAtLeast(0)
                            }
                            "table-row" -> if (rows <= MAX_ROWS) out.append("</tr>")
                            table -> { out.append("</table></div>"); if (rows > MAX_ROWS) out.append("<p class=note>Prikazanih je prvih $MAX_ROWS vrstic.</p>") }
                            "body" -> body--
                        }
                    }
                }
            }
            out.toString()
        } ?: throw IOException("Dokument nima vsebine")
    }
}
