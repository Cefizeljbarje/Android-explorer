package com.androidexplorer.fs

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pravila za množično preimenovanje. Vzorec pozna {ime}, {n} in {datum}; končnica se ohrani. */
data class RenameRule(val pattern: String = "{ime}", val find: String = "", val replace: String = "", val start: Int = 1)

object BatchRename {
    fun names(files: List<VFile>, rule: RenameRule): List<String> {
        val digits = (rule.start + files.size - 1).toString().length
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        return files.mapIndexed { i, f ->
            val dot = if (f.isDirectory) -1 else f.name.lastIndexOf('.')
            val base = if (dot > 0) f.name.substring(0, dot) else f.name
            val ext = if (dot > 0) f.name.substring(dot) else ""
            val stem = if (rule.find.isEmpty()) base else base.replace(rule.find, rule.replace, ignoreCase = true)
            val values = mapOf("{ime}" to stem, "{n}" to (rule.start + i).toString().padStart(digits, '0'), "{datum}" to (if (f.modified > 0) fmt.format(Date(f.modified)) else ""))
            // En prehod, da se oznake v samem imenu datoteke ne razširijo.
            Regex("\\{(ime|n|datum)\\}").replace(rule.pattern) { values.getValue(it.value) }.trim() + ext
        }
    }

    /** Napaka v novih imenih ali null. [siblings] so imena drugih datotek v mapi. */
    fun problem(files: List<VFile>, names: List<String>, siblings: Set<String>): String? = when {
        names.withIndex().any { (i, n) -> n.isBlank() || n == "." || n == ".." || (n.startsWith(".") && !files[i].hidden) } -> "Ime ne sme biti prazno"
        names.any { n -> n.any { it in "/\\:*?\"<>|" } } -> "Ime vsebuje nedovoljene znake"
        names.map { it.lowercase() }.toSet().size != names.size -> "Več datotek bi dobilo enako ime (dodajte {n})"
        names.any { n -> siblings.any { it.equals(n, true) } } -> "Datoteka s tem imenom že obstaja"
        else -> null
    }
}
