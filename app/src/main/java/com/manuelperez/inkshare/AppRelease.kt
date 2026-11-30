package com.manuelperez.inkshare

import org.json.JSONObject
import java.net.URI

data class AppRelease(val code: Long, val name: String, val url: String, val size: Long, val sha256: String, val notes: String) {
    companion object {
        const val MANIFEST = "https://github.com/manugamer2003/InkShare/releases/latest/download/inkshare-update.json"
        fun parse(text: String): AppRelease {
            val json = JSONObject(text)
            require(json.getInt("schemaVersion") == 1)
            require(json.getString("applicationId") == "com.manuelperez.inkshare")
            val code = json.getLong("versionCode"); require(code in 1..2100000000L)
            val name = json.getString("versionName"); require(name.isNotBlank() && name.length <= 80)
            val url = json.getString("apkUrl")
            val uri = URI(url)
            require(uri.scheme == "https" && uri.host == "github.com" && uri.userInfo == null && uri.port == -1 && uri.fragment == null && uri.query == null)
            require(uri.rawPath.matches(Regex("/manugamer2003/InkShare/releases/download/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk"))) { Texts.get(R.string.app_release_el_enlace_no_pertenece_a) }
            val size = json.getLong("size"); require(size in 1..300_000_000)
            val digest = json.getString("sha256").lowercase(); require(digest.matches(Regex("[a-f0-9]{64}")))
            return AppRelease(code, name, url, size, digest, json.optString("notes").take(8000))
        }
        fun trustedDownload(url: String): Boolean = runCatching {
            val uri = URI(url)
            uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && uri.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
        }.getOrDefault(false)
    }
}
