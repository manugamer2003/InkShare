package com.manuelperez.inkshare

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

class CollectionDisk(context: Context, private val uid: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "collections/${accountKey(uid)}.json"))

    fun read(): OfflineCollectionState {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return OfflineCollectionState()
        // A corrupt file is never silently replaced with an empty collection.
        return CollectionSnapshotCodec.decode(uid, file.openRead().bufferedReader().use { it.readText() })
    }

    fun write(state: OfflineCollectionState) {
        check(file.baseFile.parentFile!!.let { it.isDirectory || it.mkdirs() })
        val json = CollectionSnapshotCodec.encode(uid, state)
        val stream = file.startWrite()
        try { stream.write(json.toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }

    companion object {
        fun accountKey(uid: String): String = MessageDigest.getInstance("SHA-256")
            .digest(uid.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
