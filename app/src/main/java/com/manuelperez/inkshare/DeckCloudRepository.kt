package com.manuelperez.inkshare

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.tasks.await

/** Wire format shared with InkShare PC; clients also validate every card count. */
object CloudDeckCodec {
    fun fields(deck: SavedDeck, revision: Long, deleted: Boolean = false): Map<String, Any?> = mapOf(
        "active" to deck.active, "schemaVersion" to 1, "name" to deck.name, "format" to deck.format.name,
        "commanderId" to deck.commanderId, "selectedInks" to deck.selectedInks.sorted(),
        "counts" to deck.counts.mapKeys { it.key.toString() }, "revision" to revision,
        "deleted" to deleted, "updatedAt" to FieldValue.serverTimestamp())
    fun decode(id: String, data: Map<String, Any?>): SavedDeck {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,150}")))
        fun integer(value: Any?): Long {
            require(value is Number && value.toDouble().isFinite() && value.toDouble() == value.toLong().toDouble())
            return value.toLong()
        }
        require(integer(data["schemaVersion"]) == 1L && data["deleted"] is Boolean)
        val revision = integer(data["revision"]).also { require(it > 0) }
        val name = (data["name"] as String).also { require(it.isNotBlank() && it.length <= 80) }
        val counts = (data["counts"] as Map<*, *>).also { require(it.size <= 500) }.map { (key, value) ->
            val cardId = (key as String).toInt().also { require(it > 0 && it.toString() == key) }
            val count = integer(value).also { require(it in 1..Int.MAX_VALUE.toLong()) }
            cardId to count.toInt()
        }.toMap()
        val inks = (data["selectedInks"] as List<*>).map { it as String }.toSet()
        require(DeckRules.inks.containsAll(inks))
        val commander = data["commanderId"]?.let { integer(it).also { n -> require(n in 1..Int.MAX_VALUE.toLong()) }.toInt() }
        require(data["active"] == null || data["active"] is Boolean)
        return SavedDeck(id, name, DeckFormat.valueOf(data["format"] as String), counts, commander, inks, revision, data["active"] as? Boolean ?: false)
    }
}

class DeckCloudRepository(private val uid: String) {
    private val db = FirebaseFirestore.getInstance()
    private val ref = db.collection("users").document(uid).collection("decks")
    private fun checkAccount() = check(FirebaseAuth.getInstance().currentUser?.uid == uid) { Texts.get(R.string.deck_cloud_repository_la_sesion_ha_cambiado) }
    private fun same(a: SavedDeck, b: SavedDeck) = a.copy(cloudRevision = 0, id = "") == b.copy(cloudRevision = 0, id = "")
    private fun decode(doc: DocumentSnapshot) = CloudDeckCodec.decode(doc.id, requireNotNull(doc.data))
    // Additive and repeatable migration: existing cloud decks are never overwritten.
    suspend fun importLocal(local: List<SavedDeck>) {
        for (deck in local.filter { it.cloudRevision == 0L }) {
            checkAccount()
            db.runTransaction { tx ->
                checkAccount()
                val target = ref.document(deck.id)
                val existing = tx.get(target)
                if (!existing.exists()) tx.set(target, CloudDeckCodec.fields(deck, 1))
                else if (existing.getBoolean("deleted") != true && !same(decode(existing), deck)) {
                    val backupId = "legacy-${deck.id}"
                    val backup = ref.document(backupId)
                    if (!tx.get(backup).exists()) tx.set(backup, CloudDeckCodec.fields(deck.copy(id = backupId), 1))
                }
                // Existing tombstones are authoritative, including after reinstall/migration retry.
            }.await()
        }
    }
    fun listen(onData: (List<SavedDeck>, Boolean, Map<String, Long>) -> Unit, onError: (Exception) -> Unit): ListenerRegistration =
        ref.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (FirebaseAuth.getInstance().currentUser?.uid != uid) return@addSnapshotListener
            if (error != null) onError(error)
            else if (snapshot != null && !snapshot.metadata.hasPendingWrites()) try {
                val decks = snapshot.documents.filter { it.getBoolean("deleted") != true }.map(::decode).sortedBy { it.id }
                onData(decks, snapshot.metadata.isFromCache, snapshot.documents.associate { it.id to requireNotNull(it.getLong("revision")) })
            } catch (e: Exception) { onError(e) }
        }
    suspend fun save(before: List<SavedDeck>, after: List<SavedDeck>): List<SavedDeck> {
        checkAccount()
        val old = before.associateBy { it.id }
        val next = after.associateBy { it.id }
        val changed = (old.keys + next.keys).filter { old[it] != next[it] }
        require(changed.size <= 400) { Texts.get(R.string.deck_cloud_repository_demasiados_cambios_a_la_vez) }
        val revisions = db.runTransaction { tx ->
            checkAccount()
            val remote = changed.associateWith { tx.get(ref.document(it)) }
            val versions = mutableMapOf<String, Long>()
            for (id in changed) {
                val doc = remote.getValue(id)
                val expected = old[id]?.cloudRevision ?: 0
                val revision = if (doc.exists()) requireNotNull(doc.getLong("revision")) else 0L
                check(revision == expected && doc.getBoolean("deleted") != true) { Texts.get(R.string.deck_cloud_repository_el_mazo_cambio_en_otro) }
                val deck = next[id] ?: old.getValue(id)
                tx.set(ref.document(id), CloudDeckCodec.fields(deck, revision + 1, next[id] == null))
                versions[id] = revision + 1
            }
            versions
        }.await()
        checkAccount()
        return after.map { it.copy(cloudRevision = revisions[it.id] ?: it.cloudRevision) }
    }
}
