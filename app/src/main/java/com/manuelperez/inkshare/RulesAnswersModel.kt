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

class RulesAnswersModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    private val collection = FirebaseFirestore.getInstance().collection("rulesAnswers")
    val entries = MutableLiveData<List<RulesAnswer>>(emptyList())
    val status = MutableLiveData(str(R.string.rules_answers_vm_busca_una_carta_o_una))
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
            status.value = str(R.string.rules_answers_vm_selecciona_un_formato_concreto_y)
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
            status.value = str(R.string.rules_answers_vm_consultando_las_reglas_oficiales_con)
            try {
                val id = RulesAiClient.ask(pair.first, pair.second, requestId)
                val doc = collection.document(id).get(Source.SERVER).await()
                check(Session.uid() == uid) { str(R.string.rules_answers_vm_la_sesion_ha_cambiado) }
                check(doc.exists()) { str(R.string.rules_answers_vm_la_respuesta_todavia_no_esta) }
                val answer = decode(doc)
                selected = answer
                entries.value = listOf(answer) + entries.value.orEmpty().filter { it.id != id }
                status.value = str(R.string.rules_answers_vm_respuesta_de_ia_pendiente_de)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = e.localizedMessage ?: str(R.string.rules_answers_vm_no_se_pudo_consultar_la) }
            finally { busy.value = false }
        }
    }

    fun importKnowledge(context: android.content.Context, uri: android.net.Uri) {
        if (busy.value == true || !CatalogUpdates.isAdmin()) return
        busy.value = true
        viewModelScope.launch {
            try {
                RulesKnowledge.publish(context, uri)
                status.value = str(R.string.rules_answers_vm_base_de_reglas_oficiales_actualizada)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.rules_answers_vm_no_se_pudo_importar, e.localizedMessage) }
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
            status.value = str(R.string.rules_answers_vm_buscando_respuestas_guardadas)
            try {
                val snapshot = try {
                    withTimeout(12_000) { query.get(Source.SERVER).await() }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    query.get(Source.CACHE).await()
                } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                    if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) throw e
                    query.get(Source.CACHE).await()
                }
                check(Session.uid() == uid) { str(R.string.rules_answers_vm_la_sesion_ha_cambiado) }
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
                    str(R.string.rules_answers_vm_copia_del_movil_respuestas_pueden, count)
                else if (count == 0) str(R.string.rules_answers_vm_sin_coincidencias_en_esta_pagina)
                else str(R.string.rules_answers_vm_respuestas_comprueba_que_la_pregunta, count)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.rules_answers_vm_no_se_pudo_buscar, e.localizedMessage); more.value = false }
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
        suspend fun publish(context: android.content.Context, item: RulesAnswer) {
            check(CatalogUpdates.isAdmin()) { context.str(R.string.rules_answers_vm_solo_el_administrador_puede_publicar) }
            item.validate()
            val db = FirebaseFirestore.getInstance()
            val ref = db.collection("rulesAnswers").document(item.id)
            db.runTransaction { tx ->
                val old = tx.get(ref)
                check((old.getLong("revision") ?: 0) == item.revision) { context.str(R.string.rules_answers_vm_esta_respuesta_ha_cambiado_abrela) }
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
