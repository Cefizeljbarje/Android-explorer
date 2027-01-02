package com.androidexplorer.util

import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble() / 1024
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return String.format(Locale.getDefault(), if (v < 10) "%.2f %s" else "%.1f %s", v, units[i])
}

/** Število s pravilno slovensko obliko, npr. "1 element", "2 elementa", "5 elementov". */
fun plural(n: Int, one: String, two: String, few: String, many: String): String = "$n " + when (n % 100) {
    1 -> one
    2 -> two
    3, 4 -> few
    else -> many
}

fun countLabel(n: Int) = plural(n, "element", "elementa", "elementi", "elementov")

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Kratek datum za sezname: ura za današnje datoteke, sicer dan. */
fun formatDay(ms: Long): String {
    if (ms <= 0) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val today = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) && now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    return if (today) "danes " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms)) else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
}

fun formatDate(ms: Long): String =
    if (ms <= 0) "" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
