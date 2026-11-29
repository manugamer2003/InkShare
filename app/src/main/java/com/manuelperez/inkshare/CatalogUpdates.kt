package com.manuelperez.inkshare

import android.content.Context
import android.util.AtomicFile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.File
import java.util.UUID

object CatalogUpdates {
    const val ADMIN_UID = "YK1LvzUJprfmEVsk900U4DjEg2u1"
    private val mutex = Mutex()
    private var checked = 0L
    private var loaded: JSONObject? = null
    private var localVersion: String? = null
    private val db get() = FirebaseFirestore.getInstance()
    private val pointer get() = db.document("catalogConfig/current")
    fun isAdmin() = FirebaseAuth.getInstance().currentUser?.uid == ADMIN_UID
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "downloaded-catalog.json"))
    private fun load(context: Context): JSONObject {
        loaded?.let { return it }
        val cached = runCatching {
            JSONObject(file(context).openRead().bufferedReader().use { it.readText() }).also {
                CatalogPackage.validate(it.getString(CatalogPackage.CARDS), it.getString(CatalogPackage.COCONUT))
                localVersion = it.getString("version")
            }
        }.getOrNull()
        return (cached ?: JSONObject().put(CatalogPackage.CARDS, context.assets.open(CatalogPackage.CARDS).bufferedReader().use { it.readText() })
            .put(CatalogPackage.COCONUT, context.assets.open(CatalogPackage.COCONUT).bufferedReader().use { it.readText() })).also { loaded = it }
    }
    suspend fun snapshot(context: Context): JSONObject {
        refresh(context)
        return withContext(Dispatchers.IO) { mutex.withLock { load(context) } }
    }
    suspend fun read(context: Context, name: String) = snapshot(context).getString(name)
    suspend fun refresh(context: Context, force: Boolean = false): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            load(context)
            if (FirebaseAuth.getInstance().currentUser == null) return@withLock "Catálogo local disponible"
            val now = android.os.SystemClock.elapsedRealtime()
            if (!force && checked != 0L && now - checked < 60_000) return@withLock "Catálogo comprobado"
            checked = now
            try {
                withTimeout(15_000) {
                    val current = pointer.get(Source.SERVER).await()
                    val version = current.getString("version") ?: return@withTimeout "Todavía no hay un catálogo publicado"
                    if (version == localVersion) return@withTimeout "Catálogo actualizado"
                    val bundle = download(version)
                    bundle.put("version", version)
                    val atomic = file(context)
                    val output = atomic.startWrite()
                    try { output.write(bundle.toString().toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
                    catch (e: Exception) { atomic.failWrite(output); throw e }
                    loaded = bundle; localVersion = version
                    "Catálogo actualizado. Vuelve a abrir la colección o el constructor para verlo."
                }
            } catch (e: TimeoutCancellationException) { "Sin respuesta del servidor. Se conserva el catálogo local." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { "Se conserva el catálogo local. No se pudo actualizar: ${e.localizedMessage}" }
        }
    }
    private suspend fun download(version: String): JSONObject {
        require(version.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        val ref = db.collection("catalogVersions").document(version)
        val meta = ref.get(Source.SERVER).await()
        require(meta.getLong("schema") == 1L)
        val count = requireNotNull(meta.getLong("chunks")).toInt()
        require(count in 1..20)
        val output = java.io.ByteArrayOutputStream()
        for (i in 0 until count) {
            val chunk = ref.collection("chunks").document(i.toString()).get(Source.SERVER).await().getBlob("data")
            val bytes = requireNotNull(chunk).toBytes()
            require(bytes.size in 1..CatalogPackage.CHUNK)
            output.write(bytes)
        }
        val bytes = output.toByteArray()
        require(bytes.size.toLong() == meta.getLong("bytes") && CatalogPackage.hash(bytes) == meta.getString("sha256")) { "Descarga incompleta o dañada" }
        return CatalogPackage.decode(bytes)
    }
    suspend fun preview(context: Context, cards: String?, coconut: String?): JSONObject = withContext(Dispatchers.IO) {
        check(isAdmin())
        val version = pointer.get(Source.SERVER).await().getString("version")
        val previous = if (version == null) snapshot(context) else download(version)
        CatalogPackage.replace(previous, cards, coconut)
    }
    suspend fun publish(context: Context, cards: String?, coconut: String?) = withContext(Dispatchers.IO) {
        check(isAdmin()) { "Solo el administrador puede publicar" }
        val base = pointer.get(Source.SERVER).await().getString("version")
        val previous = if (base == null) snapshot(context) else download(base)
        val next = CatalogPackage.replace(previous, cards, coconut)
        val bytes = CatalogPackage.encode(next.getString(CatalogPackage.CARDS), next.getString(CatalogPackage.COCONUT))
        require(bytes.size <= 8_000_000) { "Catálogo comprimido demasiado grande" }
        val version = UUID.randomUUID().toString()
        val ref = db.collection("catalogVersions").document(version)
        val chunks = (bytes.size + CatalogPackage.CHUNK - 1) / CatalogPackage.CHUNK
        // Immutable staged data. The current pointer changes only after every chunk is committed.
        val batch = db.batch()
        batch.set(ref, mapOf("schema" to 1, "chunks" to chunks, "bytes" to bytes.size, "sha256" to CatalogPackage.hash(bytes), "createdAt" to FieldValue.serverTimestamp()))
        for (i in 0 until chunks) batch.set(ref.collection("chunks").document(i.toString()), mapOf("data" to Blob.fromBytes(bytes.copyOfRange(i * CatalogPackage.CHUNK, minOf(bytes.size, (i + 1) * CatalogPackage.CHUNK)))))
        batch.commit().await()
        db.runTransaction { tx ->
            val current = tx.get(pointer)
            check(current.getString("version") == base) { "Se publicó otra versión. Revisa el catálogo y vuelve a intentarlo." }
            tx.set(pointer, mapOf("version" to version, "previous" to base, "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
        refresh(context, true)
    }
    suspend fun rollback(context: Context) = withContext(Dispatchers.IO) {
        check(isAdmin())
        val current = pointer.get(Source.SERVER).await()
        val target = current.getString("previous") ?: error("No hay una versión anterior")
        download(target) // Validate before making the previous version visible again.
        db.runTransaction { tx ->
            val latest = tx.get(pointer)
            check(latest.getString("version") == current.getString("version")) { "La versión publicada ha cambiado" }
            tx.set(pointer, mapOf("version" to target, "previous" to current.getString("version"), "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
        refresh(context, true)
    }
}
