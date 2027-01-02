package com.androidexplorer.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SortBy(val label: String) { NAME("Ime"), SIZE("Velikost"), DATE("Datum"), TYPE("Vrsta") }
enum class ThemeMode(val label: String) { SYSTEM("Sistemska"), LIGHT("Svetla"), DARK("Temna") }

data class AppSettings(
    val sortBy: SortBy = SortBy.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
    val showHidden: Boolean = false,
    val grid: Boolean = false,
    val useTrash: Boolean = true,
    val confirmDelete: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val showThumbnails: Boolean = true,
    val dualPane: Boolean = false,
    val autoUpdate: Boolean = true,
    /** PDF, dokumente, video in glasbo odpri v aplikaciji. */
    val internalViewers: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current get() = _state.value

    private fun load() = AppSettings(
        sortBy = runCatching { SortBy.valueOf(prefs.getString("sortBy", "NAME")!!) }.getOrDefault(SortBy.NAME),
        ascending = prefs.getBoolean("asc", true),
        foldersFirst = prefs.getBoolean("foldersFirst", true),
        showHidden = prefs.getBoolean("hidden", false),
        grid = prefs.getBoolean("grid", false),
        useTrash = prefs.getBoolean("trash", true),
        confirmDelete = prefs.getBoolean("confirmDelete", true),
        theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean("dynamic", true),
        showThumbnails = prefs.getBoolean("thumbs", true),
        dualPane = prefs.getBoolean("dual", false),
        autoUpdate = prefs.getBoolean("autoUpdate", true),
        internalViewers = prefs.getBoolean("internalViewers", true),
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val s = f(_state.value)
        _state.value = s
        prefs.edit()
            .putString("sortBy", s.sortBy.name).putBoolean("asc", s.ascending).putBoolean("foldersFirst", s.foldersFirst)
            .putBoolean("hidden", s.showHidden).putBoolean("grid", s.grid).putBoolean("trash", s.useTrash)
            .putBoolean("confirmDelete", s.confirmDelete).putString("theme", s.theme.name)
            .putBoolean("dynamic", s.dynamicColor).putBoolean("thumbs", s.showThumbnails).putBoolean("dual", s.dualPane).putBoolean("autoUpdate", s.autoUpdate)
            .putBoolean("internalViewers", s.internalViewers)
            .apply()
    }
}
