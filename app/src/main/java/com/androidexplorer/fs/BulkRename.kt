package com.androidexplorer.fs

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LetterCase(val label: String) { KEEP("Brez spremembe"), LOWER("male črke"), UPPER("VELIKE ČRKE") }

/**
 * Pravila za množično preimenovanje. Predloga podpira oznake:
 * `{ime}` izvirno ime brez končnice, `{n}` zaporedna številka, `{datum}` datum spremembe.
 */
data class RenameRule(
    val template: String = "{ime}",
    val find: String = "",
    val replace: String = "",
    val start: Int = 1,
    val digits: Int = 2,
    val case: LetterCase = LetterCase.KEEP,
)

data class RenamePreview(val file: VFile, val newName: String, val error: String? = null) {
    val changed get() = newName != file.name
}

object BulkRename {
    private val invalid = Regex("[/\\\\:*?\"<>|\\u0000]")

    /** Izračuna nova imena in označi neveljavna ali podvojena. [siblings] so imena vseh datotek v mapi. */
    fun preview(files: List<VFile>, rule: RenameRule, siblings: Set<String>): List<RenamePreview> {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val names = files.mapIndexed { i, f ->
            val hasExt = !f.isDirectory && f.name.lastIndexOf('.') > 0
            val base = if (hasExt) f.name.substringBeforeLast('.') else f.name
            val ext = if (hasExt) "." + f.name.substringAfterLast('.') else ""
            val source = if (rule.find.isEmpty()) base else base.replace(rule.find, rule.replace)
            // Enkratna zamenjava, da se oznake v izvirnih imenih ne razširijo še enkrat.
            val result = Regex("\\{(ime|n|datum)\\}").replace(rule.template) { m ->
                when (m.groupValues[1]) {
                    "ime" -> source
                    "n" -> (rule.start + i).toString().padStart(rule.digits, '0')
                    else -> if (f.modified > 0) date.format(Date(f.modified)) else ""
                }
            }.trim()
            when (rule.case) {
                LetterCase.KEEP -> result
                LetterCase.LOWER -> result.lowercase()
                LetterCase.UPPER -> result.uppercase()
            } + ext
        }
        val counts = names.groupingBy { it.lowercase() }.eachCount()
        val renamed = files.map { it.name.lowercase() }.toSet()
        val others = siblings.map { it.lowercase() }.toSet() - renamed
        return files.mapIndexed { i, f ->
            val n = names[i]
            val base = if (!f.isDirectory && n.contains('.')) n.substringBeforeLast('.') else n
            RenamePreview(
                f, n,
                when {
                    base.isBlank() || n == "." || n == ".." -> "Prazno ime"
                    invalid.containsMatchIn(n) -> "Nedovoljen znak"
                    counts.getValue(n.lowercase()) > 1 -> "Podvojeno ime"
                    n.lowercase() in others -> "Ime že obstaja"
                    else -> null
                },
            )
        }
    }
}
