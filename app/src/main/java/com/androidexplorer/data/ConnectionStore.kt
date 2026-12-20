package com.androidexplorer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Shramba strežniških povezav (gesla so šifrirana z Android Keystore). */
class ConnectionStore(context: Context) {
    private val prefs: SharedPreferences = runCatching {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "connections_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { context.getSharedPreferences("connections", Context.MODE_PRIVATE) }

    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<ServerConfig>> = _servers.asStateFlow()

    private fun load(): List<ServerConfig> = runCatching {
        val arr = JSONArray(prefs.getString("servers", "[]"))
        (0 until arr.length()).map { ServerConfig.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun persist(list: List<ServerConfig>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString("servers", arr.toString()).apply()
        _servers.value = list
    }

    fun get(id: String) = _servers.value.firstOrNull { it.id == id }

    fun save(cfg: ServerConfig) {
        val list = _servers.value.toMutableList()
        val i = list.indexOfFirst { it.id == cfg.id }
        if (i >= 0) list[i] = cfg else list += cfg
        persist(list)
    }

    fun remove(id: String) = persist(_servers.value.filterNot { it.id == id })
}

data class Bookmark(val sourceId: String, val path: String, val name: String)

class BookmarkStore(context: Context) {
    private val prefs = context.getSharedPreferences("bookmarks", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Bookmark>> = _items.asStateFlow()

    private fun load(): List<Bookmark> = runCatching {
        val arr = JSONArray(prefs.getString("items", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Bookmark(o.getString("s"), o.getString("p"), o.getString("n")) } }
    }.getOrDefault(emptyList())

    private fun persist(list: List<Bookmark>) {
        prefs.edit().putString("items", JSONArray().apply { list.forEach { put(JSONObject().put("s", it.sourceId).put("p", it.path).put("n", it.name)) } }.toString()).apply()
        _items.value = list
    }

    fun contains(sourceId: String, path: String) = _items.value.any { it.sourceId == sourceId && it.path == path }
    fun add(b: Bookmark) { if (!contains(b.sourceId, b.path)) persist(_items.value + b) }
    fun remove(sourceId: String, path: String) = persist(_items.value.filterNot { it.sourceId == sourceId && it.path == path })

    fun rename(b: Bookmark, name: String) =
        persist(_items.value.map { if (it.sourceId == b.sourceId && it.path == b.path) it.copy(name = name) else it })

    fun move(b: Bookmark, delta: Int) {
        val list = _items.value.toMutableList()
        val i = list.indexOfFirst { it.sourceId == b.sourceId && it.path == b.path }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        persist(list)
    }
}
