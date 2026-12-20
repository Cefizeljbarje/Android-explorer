package com.androidexplorer.data

import org.json.JSONObject
import java.util.UUID

enum class ServerType(val label: String, val defaultPort: Int) {
    FTP("FTP", 21), FTPS("FTPS (eksplicitni TLS)", 21), FTPS_IMPLICIT("FTPS (implicitni TLS)", 990), SFTP("SFTP (SSH)", 22)
}

data class ServerConfig(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String = "",
    val type: ServerType = ServerType.FTP,
    val host: String = "",
    val port: Int = 21,
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
    val initialPath: String = "/",
    val passive: Boolean = true,
    val encoding: String = "UTF-8",
    val privateKey: String = "",
    val hostKeyFingerprint: String = "",
) {
    val sourceId get() = "srv:$id"
    val title get() = name.ifBlank { host }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type.name).put("host", host).put("port", port)
        .put("user", username).put("pass", password).put("anon", anonymous).put("path", initialPath)
        .put("passive", passive).put("enc", encoding).put("key", privateKey).put("hk", hostKeyFingerprint)

    companion object {
        fun fromJson(o: JSONObject) = ServerConfig(
            id = o.getString("id"),
            name = o.optString("name"),
            type = runCatching { ServerType.valueOf(o.optString("type")) }.getOrDefault(ServerType.FTP),
            host = o.optString("host"),
            port = o.optInt("port", 21),
            username = o.optString("user"),
            password = o.optString("pass"),
            anonymous = o.optBoolean("anon"),
            initialPath = o.optString("path", "/").ifBlank { "/" },
            passive = o.optBoolean("passive", true),
            encoding = o.optString("enc", "UTF-8"),
            privateKey = o.optString("key"),
            hostKeyFingerprint = o.optString("hk"),
        )
    }
}
