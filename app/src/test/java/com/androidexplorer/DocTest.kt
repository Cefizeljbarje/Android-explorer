package com.androidexplorer

import com.androidexplorer.doc.OfficeReader
import com.androidexplorer.doc.PdfTools
import com.androidexplorer.fs.BatchRename
import com.androidexplorer.fs.RenameRule
import com.androidexplorer.fs.VFile
import com.androidexplorer.util.TextCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DocTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg parts: Pair<String, String>) = File(tmp.root, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }
    private val rel = "xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\""
    private val r = "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""

    @Test fun docx() {
        val h = OfficeReader.toHtml(zip("a.docx",
            "word/styles.xml" to """<w:styles xmlns:w="w"><w:style w:styleId="Naslov1"><w:name w:val="heading 1"/></w:style></w:styles>""",
            "word/document.xml" to """<w:document xmlns:w="w"><w:body><w:p><w:pPr><w:pStyle w:val="Naslov1"/></w:pPr><w:r><w:t>Poročilo</w:t></w:r></w:p>
<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>krepko</w:t></w:r><w:r><w:t xml:space="preserve"> &lt;script&gt;</w:t></w:r></w:p>
<w:tbl><w:tr><w:tc><w:p><w:r><w:t>celica</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>"""), false)
        assertTrue(h, h.contains("<h1>Poročilo</h1>"))
        assertTrue(h, h.contains("<p><b>krepko</b> &lt;script&gt;</p>"))
        assertTrue(h, h.contains("<td><p>celica</p></td>"))
        assertFalse(h.contains("<script"))
    }

    @Test fun xlsx() {
        val h = OfficeReader.toHtml(zip("a.xlsx",
            "xl/workbook.xml" to """<workbook $r><sheets><sheet name="Seznam" sheetId="9" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships $rel><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>Ime</t></si><si><r><t>Mo</t></r><r><t>tor</t></r></si></sst>""",
            "xl/styles.xml" to """<styleSheet><numFmts><numFmt numFmtId="164" formatCode="dd/mm/yyyy"/></numFmts><cellStyleXfs><xf numFmtId="0"/></cellStyleXfs><cellXfs><xf numFmtId="0"/><xf numFmtId="164"/><xf numFmtId="9"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
<row r="3"><c r="A3" s="1"><v>45292</v></c><c r="B3" s="2"><v>0.25</v></c><c r="C3"><v>1500</v></c></row></sheetData></worksheet>"""), false)
        assertTrue(h, h.contains("<h2>Seznam</h2>"))
        assertTrue(h, h.contains("<tr><th>1</th><td>Ime</td><td></td><td>Motor</td></tr>"))
        assertTrue(h, h.contains("<tr><th>3</th><td class=n>1. 1. 2024</td><td class=n>25 %</td><td class=n>1500</td></tr>"))
    }

    @Test fun pptxAndOdt() {
        val p = OfficeReader.toHtml(zip("a.pptx",
            "ppt/presentation.xml" to """<p:presentation xmlns:p="p" $r><p:sldIdLst><p:sldId id="256" r:id="rId2"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships $rel><Relationship Id="rId2" Target="slides/slide1.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><p:sp><p:nvPr><p:ph type="title"/></p:nvPr><a:p><a:r><a:t>Naslov</a:t></a:r></a:p></p:sp><p:sp><a:p><a:r><a:t>Točka</a:t></a:r></a:p></p:sp></p:sld>"""), false)
        assertTrue(p, p.contains("<h2>Naslov</h2><p>Točka</p>"))
        val o = OfficeReader.toHtml(zip("a.odt", "content.xml" to
            """<o:document-content xmlns:o="o" xmlns:t="t"><o:body><o:text><t:h t:outline-level="1">Uvod</t:h><t:p>Ena<t:s t:c="2"/>dva</t:p></o:text></o:body></o:document-content>"""), true)
        assertTrue(o, o.contains("<h1>Uvod</h1><p>Ena&nbsp;&nbsp;dva</p>"))
        val s = OfficeReader.toHtml(zip("a.ods", "content.xml" to
            """<o:c xmlns:o="o" xmlns:t="t" xmlns:x="x"><o:body><t:table t:name="List1"><t:table-row><t:table-cell t:number-columns-repeated="2"><x:p>7</x:p></t:table-cell><t:table-cell t:number-columns-repeated="16000"/></t:table-row></t:table></o:body></o:c>"""), false)
        assertTrue(s, s.contains("<h2>List1</h2>") && s.contains("<tr><td><p>7</p></td><td><p>7</p></td></tr>"))
    }

    @Test fun encodingIsPreserved() {
        val cp = charset("windows-1250")
        val d = TextCodec.decode("Čaša žličke".toByteArray(cp))
        assertEquals("Čaša žličke", d.text)
        assertArrayEquals("Š".toByteArray(cp), TextCodec.encode("Š", d.charset, d.bom).first)
        assertEquals(Charsets.UTF_8, TextCodec.encode("日本", d.charset, d.bom).second)
        val u16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "aČ".toByteArray(Charsets.UTF_16LE)
        TextCodec.decode(u16).let { assertEquals("aČ", it.text); assertArrayEquals(u16, TextCodec.encode(it.text, it.charset, it.bom).first) }
        assertEquals(Charsets.UTF_8, TextCodec.decode("č".toByteArray()).charset)
    }

    @Test fun batchRename() {
        val files = (1..10).map { VFile("local", "/x/IMG_$it.jpg", "IMG_$it.jpg", false) }
        assertEquals("Morje 01.jpg", BatchRename.names(files, RenameRule("Morje {n}"))[0])
        assertEquals("slika_3.jpg", BatchRename.names(files, RenameRule(find = "img", replace = "slika"))[2])
        assertNotNull(BatchRename.problem(files, BatchRename.names(files, RenameRule("enako")), emptySet()))
        assertNotNull(BatchRename.problem(files, BatchRename.names(files, RenameRule("a{n}")), setOf("A01.jpg")))
        assertNull(BatchRename.problem(files, BatchRename.names(files, RenameRule("a{n}")), setOf("b.jpg")))
        val odd = listOf(VFile("local", "/x/a\$1{n}.txt", "a\$1{n}.txt", false))
        assertEquals("a\$1{n}-1.txt", BatchRename.names(odd, RenameRule("{ime}-{n}"))[0])
    }

    @Test fun pageRanges() {
        assertEquals(listOf(1, 2, 3, 5, 8, 9, 10), PdfTools.parsePages("1-3, 5, 8-", 10))
        assertEquals(listOf(1, 2), PdfTools.parsePages("-2", 10))
        for (bad in listOf("", "0", "11", "5-3", "a", "-", "1-99", "99999999999")) assertNull(bad, PdfTools.parsePages(bad, 10))
    }
}
