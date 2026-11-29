package com.manuelperez.inkshare

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** Only profiles previously checked against the server may reopen offline. */
object OfflineProfile {
    private fun file(context: Context, uid: String) = AtomicFile(File(context.noBackupFilesDir,
        "profile-${CollectionDisk.accountKey(uid)}.json"))
    fun read(context: Context, uid: String): UserProfile? = try {
        val json = JSONObject(file(context, uid).openRead().bufferedReader().use { it.readText() })
        val name = json.getString("username")
        if (json.getString("uid") == uid && Username.valid(name)) UserProfile(uid, name) else null
    } catch (_: Exception) { null }
    fun save(context: Context, profile: UserProfile) {
        val file = file(context, profile.uid)
        val stream = file.startWrite()
        try {
            stream.write(JSONObject().put("uid", profile.uid).put("username", profile.username).toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (e: Exception) { file.failWrite(stream); throw e }
    }
    fun remove(context: Context, uid: String) { file(context, uid).delete() }
    fun connected(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
