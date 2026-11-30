package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.work.*
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class CollectionSyncStatus(val counts: Map<String, Int> = emptyMap(), val pending: Int = 0,
    val text: String = Texts.get(R.string.collection_sync_leyendo_coleccion_del_movil), val ready: Boolean = false, val conflictId: String? = null)

class CollectionConflict(val operationId: String, message: String) : IllegalArgumentException(message)

class InkShareApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Texts.init(this)
        CollectionSync.initialize(this)
    }
}

/** One coordinator per account, shared by every activity and by WorkManager. */
object CollectionSync {
    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stores = ConcurrentHashMap<String, AccountCollection>()
    private var remote: ListenerRegistration? = null
    private var activeUid: String? = null

    fun initialize(app: Context) {
        context = app.applicationContext
        if (FirebaseApp.getApps(context).isEmpty()) return
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            val uid = auth.currentUser?.uid
            if (activeUid != uid) {
                remote?.remove(); remote = null
                activeUid = uid
                if (uid != null) activate(uid)
            }
        }
    }

    fun account(uid: String): AccountCollection = stores.computeIfAbsent(uid) { AccountCollection(context, uid) }

    fun activate(uid: String) {
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) return
        remote?.remove()
        activeUid = uid
        val store = account(uid)
        scope.launch { store.load() }
        remote = FirebaseFirestore.getInstance().collection("users").document(uid).collection("collection")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (FirebaseAuth.getInstance().currentUser?.uid != uid) return@addSnapshotListener
                if (snapshot != null && !snapshot.metadata.isFromCache) {
                    try { store.offerSnapshot(snapshot); schedule(uid) }
                    catch (e: Exception) { store.report(Texts.get(R.string.collection_sync_no_se_pudo_leer_firebase, e.localizedMessage)) }
                } else if (error != null) store.report(Texts.get(R.string.collection_sync_no_se_ha_podido_comprobar, error.localizedMessage))
            }
        store.invalidate(clearSnapshot = true)
        schedule(uid)
    }

    fun schedule(uid: String) {
        val work = OneTimeWorkRequestBuilder<CollectionSyncWorker>()
            .setInputData(workDataOf("uid" to uid))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build()
        // APPEND prevents losing an edit made just as the previous worker finishes.
        WorkManager.getInstance(context).enqueueUniqueWork("collection-${CollectionDisk.accountKey(uid)}",
            ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }
}

class AccountCollection(context: Context, private val uid: String) {
    private val disk = CollectionDisk(context, uid)
    private val mutex = Mutex()
    private val syncMutex = Mutex()
    private var state: OfflineCollectionState? = null
    private val status = MutableStateFlow(CollectionSyncStatus())
    val updates = status.asStateFlow()
    private val dirty = AtomicLong(1)
    private var refreshed = 0L
    private val latestServer = AtomicReference<Map<String, Int>?>(null)
    // Retained across retries until a full snapshot includes our acknowledged writes.
    private val expectedServer = mutableMapOf<String, Int>()
    private fun checkAccount() = check(FirebaseAuth.getInstance().currentUser?.uid == uid) { Texts.get(R.string.collection_sync_la_sesion_ha_cambiado) }
    fun invalidate(clearSnapshot: Boolean = false) {
        if (clearSnapshot) latestServer.set(null)
        dirty.incrementAndGet()
    }
    fun offerSnapshot(snapshot: QuerySnapshot) {
        latestServer.set(snapshot.documents.associate { it.id to decode(it) })
        invalidate()
    }
    fun report(text: String, conflictId: String? = null) { status.update { it.copy(text = text, conflictId = conflictId) } }
    private fun publish(text: String? = null) {
        val value = checkNotNull(state)
        status.value = CollectionSyncStatus(value.counts(), value.pending.size, text ?: when {
            value.pending.isNotEmpty() -> Texts.get(R.string.collection_sync_guardado_en_el_movil_cambios, value.pending.size)
            value.initialized -> Texts.get(R.string.collection_sync_coleccion_guardada_en_el_movil)
            else -> Texts.get(R.string.collection_sync_coleccion_local_pendiente_de_descargar)
        }, true)
    }
    private fun read() { if (state == null) { state = disk.read(); publish() } }
    private fun persist(next: OfflineCollectionState) { disk.write(next); state = next; publish() }

    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            try { read() } catch (e: Exception) { report(Texts.get(R.string.collection_sync_no_se_puede_leer_el, e.localizedMessage)) }
        }
    }

    suspend fun enqueue(id: String, deltas: Map<String, Int>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            checkAccount(); read()
            persist(checkNotNull(state).enqueue(CollectionMutation(id, deltas)))
        }
        // The disk is already committed. A scheduling failure must not invite a duplicate edit.
        try { CollectionSync.schedule(uid) }
        catch (_: Exception) { report(Texts.get(R.string.collection_sync_guardado_en_el_movil_vuelve)) }
    }

    suspend fun hasPending(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { read(); checkNotNull(state).pending.isNotEmpty() }
    }

    suspend fun synchronize(discardConflictId: String? = null) = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            checkAccount()
            mutex.withLock {
                read()
                if (discardConflictId != null) check(checkNotNull(state).pending.firstOrNull()?.id == discardConflictId) {
                    Texts.get(R.string.collection_sync_el_cambio_ya_se_resolvio)
                }
            }
            val db = FirebaseFirestore.getInstance()
            val collection = db.collection("users").document(uid).collection("collection")
            while (true) {
                checkAccount()
                val head = mutex.withLock { checkNotNull(state).pending.firstOrNull() } ?: break
                report(Texts.get(R.string.collection_sync_enviando_cambios_a_firebase))
                val receipt = db.document("users/$uid/scanBatches/${head.id}")
                val confirmed = db.runTransaction { tx ->
                    checkAccount()
                    val applied = tx.get(receipt).exists()
                    val current = head.deltas.keys.associateWith { key -> decode(tx.get(collection.document(key))) }
                    val discard = head.id == discardConflictId
                    val next = if (applied || discard) current else current.mapValues { (key, quantity) ->
                        (quantity + head.deltas.getValue(key)).also {
                            if (it !in 0..9999) throw CollectionConflict(head.id, Texts.get(R.string.collection_sync_conflicto_en_firebase_tiene_copias, key, quantity, head.deltas[key]))
                        }
                    }
                    if (!applied) {
                        if (!discard) next.forEach { (key, quantity) ->
                            val ref = collection.document(key)
                            if (quantity == 0) tx.delete(ref) else {
                                val entry = CollectionEntry.fromKey(key, quantity)
                                tx.set(ref, mapOf("cardId" to entry.cardId, "foil" to entry.foil,
                                    "quantity" to quantity, "updatedAt" to FieldValue.serverTimestamp()))
                            }
                        }
                        tx.set(receipt, mapOf("createdAt" to FieldValue.serverTimestamp()))
                    }
                    next
                }.await()
                // If the process dies here, the same immutable receipt prevents a second addition.
                mutex.withLock { persist(checkNotNull(state).acknowledge(head.id, confirmed)) }
                expectedServer.putAll(confirmed)
                invalidate()
            }
            checkAccount()
            val revision = dirty.get()
            if (refreshed != revision || mutex.withLock { !checkNotNull(state).initialized }) {
                // Reuse the live server snapshot when it contains our writes. Most updates
                // therefore consume only Firestore's incremental listener reads, not the whole collection.
                val candidate = latestServer.get()
                val server = if (candidate != null && expectedServer.all { (key, count) -> (candidate[key] ?: 0) == count }) candidate
                    else collection.get(Source.SERVER).await().documents.associate { it.id to decode(it) }
                checkAccount()
                mutex.withLock {
                    // Never merge a snapshot which might already contain an unacknowledged mutation.
                    if (checkNotNull(state).pending.isEmpty()) {
                        persist(checkNotNull(state).refresh(server))
                        expectedServer.clear()
                        refreshed = revision
                        publish(Texts.get(R.string.collection_sync_coleccion_sincronizada_con_firebase_y))
                    }
                }
            }
        }
    }

    private fun decode(doc: DocumentSnapshot): Int {
        if (!doc.exists()) return 0
        val quantity = requireNotNull(doc.getLong("quantity"))
        require(quantity in 0L..9999L)
        val entry = CollectionEntry.fromKey(doc.id, quantity.toInt())
        require(doc.getLong("cardId") == entry.cardId.toLong() && doc.getBoolean("foil") == entry.foil)
        return quantity.toInt()
    }
}

class CollectionSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString("uid") ?: return Result.failure()
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) return Result.success()
        val store = CollectionSync.account(uid)
        return try { store.synchronize(); Result.success() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (FirebaseAuth.getInstance().currentUser?.uid != uid) return Result.success()
            val conflict = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<CollectionConflict>().firstOrNull()
            store.report(Texts.get(R.string.collection_sync_cambios_conservados_en_el_movil, conflict?.message ?: e.localizedMessage), conflict?.operationId)
            if (conflict != null) Result.success() else Result.retry()
        }
    }
}
