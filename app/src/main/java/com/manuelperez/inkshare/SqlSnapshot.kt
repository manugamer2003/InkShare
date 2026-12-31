package com.manuelperez.inkshare

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

/** Resumen de una descarga: filas por tabla, amigos que no se pudieron leer y lecturas de Firebase. */
data class SqlSnapshotInfo(val rows: Map<String, Int>, val friends: Int, val unavailable: Int, val reads: Int, val updatedAt: Long)

/**
 * Copia local en SQLite de los datos que la cuenta puede leer: los propios y los de sus amigos mutuos.
 * Solo se lee de Firebase (nunca se escribe) y solo al pulsar «Actualizar datos».
 * Las tablas imitan la herramienta SQL del PC para poder reutilizar las mismas consultas.
 */
class SqlSnapshot(private val context: Context, private val uid: String) {
    val file: File get() = File(context.filesDir, "consultas-${CollectionDisk.accountKey(uid)}.db")

    companion object {
        val schema = listOf(
            "CREATE TABLE usuarios (uid TEXT PRIMARY KEY, usuario TEXT, yo INTEGER)",
            "CREATE TABLE cartas (id INTEGER PRIMARY KEY, nombre TEXT, set_codigo TEXT, set_nombre TEXT, numero INTEGER, identificador TEXT, tinta TEXT, tipo TEXT, rareza TEXT, coste INTEGER, tintable INTEGER)",
            "CREATE TABLE coleccion (uid TEXT, carta_id INTEGER, normales INTEGER, foil INTEGER, PRIMARY KEY (uid, carta_id))",
            "CREATE TABLE amigos (uid TEXT, amigo_uid TEXT, amigo TEXT)",
            "CREATE TABLE ventas (uid TEXT, carta_id INTEGER, normales INTEGER, foil INTEGER)",
            "CREATE TABLE wishlist (uid TEXT, carta_id INTEGER)",
            "CREATE TABLE mazos (mazo_id TEXT PRIMARY KEY, uid TEXT, nombre TEXT, formato TEXT, activo INTEGER)",
            "CREATE TABLE mazo_cartas (mazo_id TEXT, carta_id INTEGER, cantidad INTEGER)",
            "CREATE TABLE prestadas (carta_id INTEGER, foil INTEGER, cantidad INTEGER)",
            "CREATE INDEX coleccion_carta ON coleccion (carta_id)",
            "CREATE INDEX ventas_uid ON ventas (uid, carta_id)",
            "CREATE INDEX wishlist_uid ON wishlist (uid, carta_id)",
        )
        val tables = listOf("usuarios", "cartas", "coleccion", "amigos", "ventas", "wishlist", "mazos", "mazo_cartas", "prestadas")
    }

    private fun cardId(doc: DocumentSnapshot): Int? =
        doc.getLong("cardId")?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()

    /** Copias por carta (normal, foil) a partir de las claves "123_normal" / "123_foil". */
    private fun byCard(counts: Map<String, Int>): Map<Int, Pair<Int, Int>> {
        val result = mutableMapOf<Int, Pair<Int, Int>>()
        counts.forEach { (key, quantity) ->
            val parts = key.split("_")
            val id = parts.firstOrNull()?.toIntOrNull() ?: return@forEach
            val old = result[id] ?: (0 to 0)
            result[id] = if (parts.getOrNull(1) == "foil") old.first to old.second + quantity else old.first + quantity to old.second
        }
        return result.filterValues { it.first + it.second > 0 }
    }

    suspend fun build(includeFriends: Boolean, progress: (String) -> Unit): SqlSnapshotInfo {
        val db = FirebaseFirestore.getInstance()
        val me = db.collection("users").document(uid)
        var reads = 0
        progress(Texts.get(R.string.sql_progress_catalog))
        val catalog = withContext(Dispatchers.IO) { DeckCatalog.parse(CatalogUpdates.read(context, CatalogPackage.CARDS)) }
        // Colección propia: la copia del móvil, sin gastar lecturas.
        val store = CollectionSync.account(uid)
        store.load()
        val ownCounts = byCard(store.updates.value.counts)
        val decks = withContext(Dispatchers.IO) { DeckStorage(context, uid).read() }

        progress(Texts.get(R.string.sql_progress_own))
        val ownWishlist = me.collection("wishlist").get().await().documents.also { reads += maxOf(1, it.size) }.mapNotNull { cardId(it) }
        val ownSales = me.collection("sales").get().await().documents.also { reads += maxOf(1, it.size) }
        val loans = db.collection("loans").whereArrayContains("participants", uid).get().await().documents.also { reads += maxOf(1, it.size) }
        val lent = LoanCounts.fromDocs(uid, loans)
        val friends = me.collection("friends").get().await().documents.also { reads += maxOf(1, it.size) }
            .mapNotNull { doc -> doc.getString("username")?.let { Friend(doc.id, it) } }

        data class FriendData(val friend: Friend, val collection: Map<Int, Pair<Int, Int>>, val wishlist: List<Int>, val sales: List<DocumentSnapshot>)
        val friendData = mutableListOf<FriendData>()
        var unavailable = 0
        if (includeFriends) friends.forEachIndexed { index, friend ->
            progress(Texts.get(R.string.sql_progress_friend, index + 1, friends.size, friend.username))
            try {
                val base = db.collection("users").document(friend.uid)
                val collection = base.collection("collection").get().await().documents.also { reads += maxOf(1, it.size) }
                val counts = collection.mapNotNull { doc ->
                    val id = cardId(doc) ?: return@mapNotNull null
                    val quantity = doc.getLong("quantity")?.toInt() ?: return@mapNotNull null
                    "${id}_${if (doc.getBoolean("foil") == true) "foil" else "normal"}" to quantity
                }.toMap()
                val wishlist = base.collection("wishlist").get().await().documents.also { reads += maxOf(1, it.size) }.mapNotNull { cardId(it) }
                val sales = base.collection("sales").get().await().documents.also { reads += maxOf(1, it.size) }
                friendData += FriendData(friend, byCard(counts), wishlist, sales)
            } catch (e: CancellationException) { throw e }
            // Amistad no mutua o sin conexión: se omite ese amigo y se avisa.
            catch (_: Exception) { unavailable++ }
        }

        progress(Texts.get(R.string.sql_progress_writing))
        val rows = withContext(Dispatchers.IO) {
            val target = file
            val temp = File(target.path + ".tmp").apply { delete() }
            val counts = mutableMapOf<String, Int>()
            SQLiteDatabase.openOrCreateDatabase(temp, null).use { sql ->
                sql.beginTransaction()
                try {
                    schema.forEach { sql.execSQL(it) }
                    fun insert(table: String, values: ContentValues) { sql.insertOrThrow(table, null, values); counts[table] = (counts[table] ?: 0) + 1 }
                    fun sale(owner: String, doc: DocumentSnapshot) {
                        val id = cardId(doc) ?: return
                        insert("ventas", ContentValues().apply {
                            put("uid", owner); put("carta_id", id)
                            doc.getLong("normal")?.let { put("normales", it) } ?: putNull("normales")
                            doc.getLong("foil")?.let { put("foil", it) } ?: putNull("foil")
                        })
                    }
                    insert("usuarios", ContentValues().apply { put("uid", uid); put("usuario", Session.username.orEmpty()); put("yo", 1) })
                    friends.forEach { friend ->
                        insert("usuarios", ContentValues().apply { put("uid", friend.uid); put("usuario", friend.username); put("yo", 0) })
                        insert("amigos", ContentValues().apply { put("uid", uid); put("amigo_uid", friend.uid); put("amigo", friend.username) })
                    }
                    catalog.cards.forEach { deckCard ->
                        val card = deckCard.card
                        insert("cartas", ContentValues().apply {
                            put("id", card.id); put("nombre", card.name); put("set_codigo", card.set); put("set_nombre", card.setName)
                            card.number?.let { put("numero", it) } ?: putNull("numero")
                            put("identificador", card.identifier); put("tinta", card.colors.sorted().joinToString("-"))
                            put("tipo", card.type); put("rareza", card.rarity)
                            deckCard.cost?.let { put("coste", it) } ?: putNull("coste")
                            deckCard.inkable?.let { put("tintable", if (it) 1 else 0) } ?: putNull("tintable")
                        })
                    }
                    fun collection(owner: String, values: Map<Int, Pair<Int, Int>>) = values.forEach { (id, copies) ->
                        insert("coleccion", ContentValues().apply { put("uid", owner); put("carta_id", id); put("normales", copies.first); put("foil", copies.second) })
                    }
                    collection(uid, ownCounts)
                    ownWishlist.forEach { id -> insert("wishlist", ContentValues().apply { put("uid", uid); put("carta_id", id) }) }
                    ownSales.forEach { sale(uid, it) }
                    friendData.forEach { data ->
                        collection(data.friend.uid, data.collection)
                        data.wishlist.forEach { id -> insert("wishlist", ContentValues().apply { put("uid", data.friend.uid); put("carta_id", id) }) }
                        data.sales.forEach { sale(data.friend.uid, it) }
                    }
                    lent.forEach { (key, quantity) ->
                        val entry = CollectionEntry.fromKey(key, quantity)
                        insert("prestadas", ContentValues().apply { put("carta_id", entry.cardId); put("foil", if (entry.foil) 1 else 0); put("cantidad", quantity) })
                    }
                    decks.forEach { deck ->
                        insert("mazos", ContentValues().apply { put("mazo_id", deck.id); put("uid", uid); put("nombre", deck.name); put("formato", deck.format.name); put("activo", if (deck.active) 1 else 0) })
                        deck.counts.forEach { (id, quantity) -> insert("mazo_cartas", ContentValues().apply { put("mazo_id", deck.id); put("carta_id", id); put("cantidad", quantity) }) }
                    }
                    sql.setTransactionSuccessful()
                } finally { sql.endTransaction() }
            }
            // Se sustituye la copia anterior solo cuando la nueva está completa.
            check(temp.renameTo(target)) { Texts.get(R.string.sql_error_save) }
            File(target.path + "-journal").delete()
            counts
        }
        return SqlSnapshotInfo(tables.associateWith { rows[it] ?: 0 }, if (includeFriends) friends.size else 0, unavailable, reads, System.currentTimeMillis())
    }
}
