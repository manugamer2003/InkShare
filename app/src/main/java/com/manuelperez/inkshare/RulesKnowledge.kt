package com.manuelperez.inkshare

import android.content.Context
import android.net.Uri
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

object RulesKnowledge {
    fun validate(raw: String): Pair<String, String> {
        val bundle = JSONObject(raw)
        val payload = bundle.getString("payload")
        require(payload.toByteArray(Charsets.UTF_8).size <= 850000) { Texts.get(R.string.rules_knowledge_la_base_de_reglas_es) }
        val hash = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        require(bundle.getString("version") == hash) { Texts.get(R.string.rules_knowledge_el_contenido_no_coincide_con) }
        val data = JSONObject(payload)
        require(data.getInt("schema") == 1)
        val chunks = data.getJSONArray("chunks")
        require(chunks.length() in 1..1000) { Texts.get(R.string.rules_knowledge_faltan_los_fragmentos_de_reglas) }
        val ids = mutableSetOf<String>()
        for (i in 0 until chunks.length()) {
            val c = chunks.getJSONObject(i)
            require(ids.add(c.getString("id"))) { Texts.get(R.string.rules_knowledge_hay_identificadores_repetidos) }
            require(c.getString("text").length in 1..5000)
            require(c.getString("title").length in 1..200)
            require(c.getString("version").length in 1..100)
            require(c.getString("format") in RulesAnswer.formats)
            val url = java.net.URI(c.getString("url"))
            require(url.scheme == "https" && url.host == "files.disneylorcana.com" && url.userInfo == null && url.port == -1) {
                Texts.get(R.string.rules_knowledge_las_fuentes_deben_ser_documentos)
            }
        }
        return hash to payload
    }
    suspend fun publish(context: Context, uri: Uri) {
        check(CatalogUpdates.isAdmin())
        val (version, payload) = withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(out.size() + count <= 1200000) { Texts.get(R.string.rules_knowledge_archivo_demasiado_grande) }
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            } ?: error(Texts.get(R.string.rules_knowledge_no_se_pudo_abrir_el))
            validate(bytes.toString(Charsets.UTF_8))
        }
        val db = FirebaseFirestore.getInstance()
        val ref = db.collection("rulesKnowledgeVersions").document(version)
        db.runTransaction { tx ->
            val existing = tx.get(ref)
            if (!existing.exists()) tx.set(ref, mapOf("payload" to payload))
            tx.set(db.collection("rulesKnowledge").document("current"), mapOf("version" to version, "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
    }
}
