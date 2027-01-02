package com.androidexplorer.fs

import android.webkit.MimeTypeMap

enum class FileKind { FOLDER, IMAGE, VIDEO, AUDIO, TEXT, CODE, PDF, DOC, SHEET, SLIDES, ARCHIVE, APK, OTHER }

/** Filtri v brskalniku; vsak združuje sorodne vrste datotek. */
enum class TypeFilter(val label: String, vararg val kinds: FileKind) {
    IMAGES("Slike", FileKind.IMAGE), VIDEOS("Videi", FileKind.VIDEO), AUDIO("Zvok", FileKind.AUDIO),
    DOCUMENTS("Dokumenti", FileKind.PDF, FileKind.DOC, FileKind.SHEET, FileKind.SLIDES, FileKind.TEXT, FileKind.CODE),
    ARCHIVES("Arhivi", FileKind.ARCHIVE), APPS("Aplikacije", FileKind.APK),
}

object MimeUtil {
    private val textExt = setOf("txt", "md", "log", "csv", "ini", "conf", "cfg", "properties", "nfo", "srt", "vtt", "tsv", "awl", "st", "diff", "patch", "m3u")
    private val codeExt = setOf(
        "kt", "kts", "java", "xml", "json", "yaml", "yml", "html", "htm", "css", "js", "ts", "py", "c", "h",
        "cpp", "hpp", "cs", "go", "rs", "sh", "bat", "sql", "gradle", "php", "rb", "swift", "toml", "scl", "lua"
    )
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "txz", "jar", "cbz", "cbr")

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in textExt || ext in codeExt) {
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.takeIf { it.startsWith("text") } ?: "text/plain"
        }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun kindOf(f: VFile): FileKind {
        if (f.isDirectory) return FileKind.FOLDER
        val ext = f.extension
        val mime = f.mime ?: mimeOf(f.name)
        return when {
            ext == "apk" -> FileKind.APK
            ext in archiveExt || f.name.endsWith(".7z.001", true) -> FileKind.ARCHIVE
            ext == "pdf" || mime == "application/pdf" -> FileKind.PDF
            mime.startsWith("image/") -> FileKind.IMAGE
            mime.startsWith("video/") -> FileKind.VIDEO
            mime.startsWith("audio/") -> FileKind.AUDIO
            ext in codeExt -> FileKind.CODE
            ext in textExt || mime.startsWith("text/") -> FileKind.TEXT
            ext in setOf("doc", "docx", "odt", "rtf") || mime == "application/vnd.google-apps.document" -> FileKind.DOC
            ext in setOf("xls", "xlsx", "ods") || mime == "application/vnd.google-apps.spreadsheet" -> FileKind.SHEET
            ext in setOf("ppt", "pptx", "odp") || mime == "application/vnd.google-apps.presentation" -> FileKind.SLIDES
            else -> FileKind.OTHER
        }
    }

    /** Dokumenti, ki jih zna prikazati vgrajeni predogled. */
    fun isOfficePreview(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("docx", "xlsx", "xlsm", "pptx", "odt", "ods", "odp")

    fun isEditableText(f: VFile): Boolean {
        val k = kindOf(f)
        return (k == FileKind.TEXT || k == FileKind.CODE) && f.size < 5L * 1024 * 1024
    }
}
