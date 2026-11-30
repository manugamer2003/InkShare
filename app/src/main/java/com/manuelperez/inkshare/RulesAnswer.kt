package com.manuelperez.inkshare

import java.text.Normalizer
import java.net.URI
import java.util.Locale

data class RulesAnswer(
    val id: String, val question: String, val answer: String, val keywords: String,
    val format: String, val sourceTitle: String, val sourceUrl: String,
    val sourceVersion: String, val revision: Long, val active: Boolean,
    val reviewStatus: String = "reviewed", val sources: List<Pair<String, String>> = emptyList()
) {
    companion object {
        val formats = listOf("GENERAL", "STANDARD", "PACK_RUSH", "COCONUT")
        val labels: List<String> get() = listOf(Texts.get(R.string.rules_general), Texts.get(R.string.mode_standard), Texts.get(R.string.mode_pack_rush), Texts.get(R.string.format_coconut))
        private val stopWords = setOf("a", "al", "con", "de", "del", "el", "en", "es", "la", "las",
            "lo", "los", "o", "para", "por", "que", "se", "si", "su", "un", "una", "y", "puedo", "puede", "como")
        fun tokens(text: String): List<String> = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").split(Regex("[^a-z0-9]+"))
            .filter { it.length in 2..40 && it !in stopWords }.distinct()
        fun validSource(value: String): Boolean = runCatching {
            val uri = URI(value)
            uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.port == -1
        }.getOrDefault(false)
    }
    fun validate() {
        require(question.isNotBlank() && question.length <= 500) { Texts.get(R.string.rules_answer_escribe_una_pregunta_de_hasta) }
        require(answer.isNotBlank() && answer.length <= 6000) { Texts.get(R.string.rules_answer_escribe_una_respuesta_de_hasta) }
        require(keywords.length <= 600 && tokens(question + " " + keywords).size <= 100) { Texts.get(R.string.rules_answer_reduce_las_palabras_clave) }
        require(format in formats)
        require(sourceTitle.isNotBlank() && sourceTitle.length <= 200) { Texts.get(R.string.rules_answer_indica_el_documento_y_la) }
        require(sourceVersion.isNotBlank() && sourceVersion.length <= 100) { Texts.get(R.string.rules_answer_indica_la_version_o_fecha) }
        require(sourceUrl.length <= 1000 && validSource(sourceUrl)) { Texts.get(R.string.rules_answer_introduce_una_url_https_valida) }
    }
}
