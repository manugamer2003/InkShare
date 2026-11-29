package com.manuelperez.inkshare

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class RulesAnswersModel : ViewModel() {
    private val collection = FirebaseFirestore.getInstance().collection("rulesAnswers")
    val entries = MutableLiveData<List<RulesAnswer>>(emptyList())
    val status = MutableLiveData("Busca una carta o una regla en las respuestas de la comunidad.")
    val busy = MutableLiveData(false)
    val more = MutableLiveData(false)
    var text = ""
    var format = "GENERAL"
    var selected: RulesAnswer? = null
    private var cursor: DocumentSnapshot? = null
    private var job: Job? = null
    private var owner = Session.uid()
    private var loaded = false
    private var reviewing = false
    private var searched: Pair<String, String>? = null
    private var pendingId: String? = null
    private var pendingQuestion: Pair<String, String>? = null

    fun canAsk(question: String, selectedFormat: String) = Session.ready() &&
        busy.value != true && question.trim().isNotEmpty() && selectedFormat in RulesAnswer.formats &&
        searched == (question.trim() to selectedFormat)

    fun askAi(question: String, selectedFormat: String) {
        if (!canAsk(question, selectedFormat)) {
            status.value = "Selecciona un formato concreto y busca primero esta pregunta en el historial."
            return
        }
        val pair = question.trim() to selectedFormat
        if (pendingQuestion != pair || pendingId == null) {
            pendingQuestion = pair; pendingId = java.util.UUID.randomUUID().toString()
        }
        val requestId = pendingId!!
        val uid = Session.uid()
        busy.value = true
        viewModelScope.launch {
            status.value = "Consultando las reglas oficiales con IA… Puedes volver a los puntos mientras esperas."
            try {
                val id = RulesAiClient.ask(pair.first, pair.second, requestId)
                val doc = collection.document(id).get(Source.SERVER).await()
                check(Session.uid() == uid) { "La sesión ha cambiado." }
                check(doc.exists()) { "La respuesta todavía no está disponible." }
                val answer = decode(doc)
                selected = answer
                entries.value = listOf(answer) + entries.value.orEmpty().filter { it.id != id }
                status.value = "Respuesta de IA pendiente de revisión. Comprueba sus fuentes."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = e.localizedMessage ?: "No se pudo consultar la IA." }
            finally { busy.value = false }
        }
    }

    fun importKnowledge(context: android.content.Context, uri: android.net.Uri) {
        if (busy.value == true || !CatalogUpdates.isAdmin()) return
        busy.value = true
        viewModelScope.launch {
            try {
                RulesKnowledge.publish(context, uri)
                status.value = "Base de reglas oficiales actualizada. Las próximas consultas usarán esta versión."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = "No se pudo importar: ${e.localizedMessage}" }
            finally { busy.value = false }
        }
    }

    fun initial() { if (!loaded) search() }
    fun search(next: Boolean = false, reviewQueue: Boolean = false) {
        if (busy.value == true) return
        job?.cancel()
        if (!next) { searched = null; pendingId = null; pendingQuestion = null }
        if (!next) reviewing = reviewQueue && CatalogUpdates.isAdmin()
        val searchedText = text.trim()
        val uid = Session.uid()
        if (uid != owner) { owner = uid; entries.value = emptyList(); selected = null }
        if (!next) { cursor = null; entries.value = emptyList(); selected = null }
        val words = if (reviewing) emptyList() else RulesAnswer.tokens(text).take(10)
        val chosenFormat = if (reviewing) "ALL" else format
        var query: Query = collection.whereEqualTo("active", !reviewing)
        if (words.isNotEmpty()) query = query.whereArrayContainsAny("tokens", words)
        // Explicit single-field ordering gives stable cursors for pages.
        query = query.orderBy(com.google.firebase.firestore.FieldPath.documentId()).limit(20)
        if (next) cursor?.let { query = query.startAfter(it) }
        job = viewModelScope.launch {
            busy.value = true
            status.value = "Buscando respuestas guardadas…"
            try {
                val snapshot = try {
                    withTimeout(12_000) { query.get(Source.SERVER).await() }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    query.get(Source.CACHE).await()
                } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                    if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) throw e
                    query.get(Source.CACHE).await()
                }
                check(Session.uid() == uid) { "La sesión ha cambiado." }
                val rows = snapshot.documents.map(::decode).filter { it.format == "GENERAL" || chosenFormat == "ALL" || it.format == chosenFormat }
                val merged = (if (next) entries.value.orEmpty() else emptyList()) + rows
                entries.value = merged.distinctBy { it.id }.sortedByDescending { item ->
                    RulesAnswer.tokens(item.question + " " + item.keywords).count { it in words }
                }
                cursor = snapshot.documents.lastOrNull()
                more.value = snapshot.size() == 20
                loaded = true
                if (!snapshot.metadata.isFromCache && !reviewing) searched = searchedText to chosenFormat
                val count = entries.value.orEmpty().size
                status.value = if (snapshot.metadata.isFromCache)
                    "Copia del móvil: $count respuestas. Pueden haber cambiado; vuelve a buscar con conexión."
                else if (count == 0) "Sin coincidencias en esta página. Prueba otras palabras o carga más resultados."
                else "$count respuestas. Comprueba que la pregunta y el formato coinciden con tu jugada."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = "No se pudo buscar: ${e.localizedMessage}"; more.value = false }
            finally { busy.value = false }
        }
    }

    companion object {
        fun decode(doc: DocumentSnapshot) = RulesAnswer(doc.id, doc.getString("question").orEmpty(),
            doc.getString("answer").orEmpty(), doc.getString("keywords").orEmpty(),
            doc.getString("format").orEmpty(), doc.getString("sourceTitle").orEmpty(),
            doc.getString("sourceUrl").orEmpty(), doc.getString("sourceVersion").orEmpty(),
            doc.getLong("revision") ?: 1, doc.getBoolean("active") == true,
            doc.getString("reviewStatus") ?: if (doc.getString("origin") == "ai") "pending" else "reviewed",
            (doc.get("sources") as? List<*>)?.mapNotNull { value ->
                val source = value as? Map<*, *> ?: return@mapNotNull null
                val title = source["title"] as? String ?: return@mapNotNull null
                val url = source["url"] as? String ?: return@mapNotNull null
                if (RulesAnswer.validSource(url)) title to url else null
            }.orEmpty())
        suspend fun publish(item: RulesAnswer) {
            check(CatalogUpdates.isAdmin()) { "Solo el administrador puede publicar." }
            item.validate()
            val db = FirebaseFirestore.getInstance()
            val ref = db.collection("rulesAnswers").document(item.id)
            db.runTransaction { tx ->
                val old = tx.get(ref)
                check((old.getLong("revision") ?: 0) == item.revision) { "Esta respuesta ha cambiado. Ábrela de nuevo." }
                tx.set(ref, mapOf("question" to item.question, "answer" to item.answer,
                    "keywords" to item.keywords, "tokens" to RulesAnswer.tokens(item.question + " " + item.keywords),
                    "format" to item.format, "sourceTitle" to item.sourceTitle, "sourceUrl" to item.sourceUrl,
                    "sourceVersion" to item.sourceVersion, "revision" to item.revision + 1,
                    "active" to item.active, "updatedAt" to FieldValue.serverTimestamp(),
                    "origin" to (old.getString("origin") ?: "admin"), "reviewStatus" to "reviewed",
                    "sources" to listOf(mapOf("title" to item.sourceTitle, "url" to item.sourceUrl,
                        "version" to item.sourceVersion))))
            }.await()
        }
    }
}
