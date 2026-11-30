package com.manuelperez.inkshare

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object DeckCodec {
    fun encode(uid: String, decks: List<SavedDeck>): String = JSONObject().put("version", 1).put("uid", uid)
        .put("decks", JSONArray().apply { decks.forEach { deck -> put(JSONObject()
            .put("id", deck.id).put("name", deck.name).put("format", deck.format.name)
            .put("commanderId", deck.commanderId ?: JSONObject.NULL)
            .put("cloudRevision", deck.cloudRevision).put("active", deck.active)
            .put("selectedInks", JSONArray(deck.selectedInks.toList()))
            .put("counts", JSONObject(deck.counts.mapKeys { it.key.toString() }))) } }).toString()
    fun decode(uid: String, text: String): List<SavedDeck> {
        val root = JSONObject(text)
        require(root.getInt("version") == 1 && root.getString("uid") == uid) { Texts.get(R.string.deck_storage_archivo_de_mazos_no_valido) }
        val rows = root.getJSONArray("decks")
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val counts = row.getJSONObject("counts")
            SavedDeck(row.getString("id"), row.getString("name"), DeckFormat.valueOf(row.getString("format")),
                counts.keys().asSequence().associate { key -> key.toInt().also { require(it > 0) } to counts.getInt(key).also { require(it > 0) } },
                if (row.has("commanderId") && !row.isNull("commanderId")) row.getInt("commanderId") else null,
                row.optJSONArray("selectedInks")?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() } ?: emptySet(), row.optLong("cloudRevision", 0), row.optBoolean("active", false))
                .also { require(it.id.isNotBlank() && it.name.isNotBlank() && it.name.length <= 80 && it.cloudRevision >= 0) }
        }.also { require(it.map { deck -> deck.id }.distinct().size == it.size) }
    }
}
class DeckStorage(context: Context, private val uid: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "decks-${CollectionDisk.accountKey(uid)}.json"))
    fun read(): List<SavedDeck> = if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) emptyList()
        else DeckCodec.decode(uid, file.openRead().bufferedReader().use { it.readText() })
    fun backupBeforeCloud() {
        val backup = File(file.baseFile.path + ".before-cloud")
        if (!backup.exists() && file.baseFile.exists()) {
            file.openRead().use { input -> backup.outputStream().use { output -> input.copyTo(output) } }
        }
    }
    fun write(decks: List<SavedDeck>) {
        val stream = file.startWrite()
        try { stream.write(DeckCodec.encode(uid, decks).toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
}
