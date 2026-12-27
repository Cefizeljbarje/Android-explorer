package com.androidexplorer.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SortBy(val label: String) { NAME("Ime"), SIZE("Velikost"), DATE("Datum"), TYPE("Vrsta") }
enum class ThemeMode(val label: String) { SYSTEM("Sistemska"), LIGHT("Svetla"), DARK("Temna") }
enum class Accent(val label: String) {
    BLUE("Modra"), TEAL("Turkizna"), GREEN("Zelena"), VIOLET("Vijolična"), ORANGE("Oranžna"), GRAPHITE("Grafitna"), DYNAMIC("Iz ozadja")
}
enum class Density(val label: String) { COMFORTABLE("Udobno"), COMPACT("Strnjeno") }

/** Kako aplikacija ravna z novimi različicami. */
enum class UpdateMode(val label: String, val description: String) {
    AUTO("Samodejno", "Prenese in namesti v ozadju, ko aplikacije ne uporabljate"),
    NOTIFY("Samo obvesti", "Pokaže obvestilo, prenos in namestitev potrdite sami"),
    OFF("Izklopljeno", "Preverjanje samo ročno"),
}

data class AppSettings(
    val sortBy: SortBy = SortBy.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
    val showHidden: Boolean = false,
    val grid: Boolean = false,
    val density: Density = Density.COMFORTABLE,
    val useTrash: Boolean = true,
    /** Po koliko dneh se koš samodejno počisti (0 = nikoli). */
    val trashDays: Int = 0,
    val confirmDelete: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.BLUE,
    val amoled: Boolean = false,
    val showThumbnails: Boolean = true,
    val internalViewers: Boolean = true,
    val dualPane: Boolean = false,
    val updateMode: UpdateMode = UpdateMode.AUTO,
    val updateWifiOnly: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current get() = _state.value

    private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, default: T): T =
        runCatching { enumValueOf<T>(getString(key, null) ?: default.name) }.getOrDefault(default)

    private fun load() = AppSettings(
        sortBy = prefs.enum("sortBy", SortBy.NAME),
        ascending = prefs.getBoolean("asc", true),
        foldersFirst = prefs.getBoolean("foldersFirst", true),
        showHidden = prefs.getBoolean("hidden", false),
        grid = prefs.getBoolean("grid", false),
        density = prefs.enum("density", Density.COMFORTABLE),
        useTrash = prefs.getBoolean("trash", true),
        trashDays = prefs.getInt("trashDays", 0),
        confirmDelete = prefs.getBoolean("confirmDelete", true),
        theme = prefs.enum("theme", ThemeMode.SYSTEM),
        accent = prefs.enum("accent", Accent.BLUE),
        amoled = prefs.getBoolean("amoled", false),
        showThumbnails = prefs.getBoolean("thumbs", true),
        internalViewers = prefs.getBoolean("viewers", true),
        dualPane = prefs.getBoolean("dual", false),
        // V različici 1.0 je bilo samo stikalo; kdor ga je izklopil, ostane brez samodejnih posodobitev.
        updateMode = prefs.enum("updateMode", if (prefs.getBoolean("autoUpdate", true)) UpdateMode.AUTO else UpdateMode.OFF),
        updateWifiOnly = prefs.getBoolean("updateWifi", true),
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val s = f(_state.value)
        _state.value = s
        prefs.edit()
            .putString("sortBy", s.sortBy.name).putBoolean("asc", s.ascending).putBoolean("foldersFirst", s.foldersFirst)
            .putBoolean("hidden", s.showHidden).putBoolean("grid", s.grid).putString("density", s.density.name)
            .putBoolean("trash", s.useTrash).putInt("trashDays", s.trashDays).putBoolean("confirmDelete", s.confirmDelete)
            .putString("theme", s.theme.name).putString("accent", s.accent.name).putBoolean("amoled", s.amoled)
            .putBoolean("thumbs", s.showThumbnails).putBoolean("viewers", s.internalViewers).putBoolean("dual", s.dualPane)
            .putString("updateMode", s.updateMode.name).putBoolean("updateWifi", s.updateWifiOnly)
            .apply()
    }
}
