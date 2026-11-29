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
        val labels = listOf("Reglas generales", "Estándar", "Pack Rush", "Coconut")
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
        require(question.isNotBlank() && question.length <= 500) { "Escribe una pregunta de hasta 500 caracteres." }
        require(answer.isNotBlank() && answer.length <= 6000) { "Escribe una respuesta de hasta 6000 caracteres." }
        require(keywords.length <= 600 && tokens(question + " " + keywords).size <= 100) { "Reduce las palabras clave." }
        require(format in formats)
        require(sourceTitle.isNotBlank() && sourceTitle.length <= 200) { "Indica el documento y la sección." }
        require(sourceVersion.isNotBlank() && sourceVersion.length <= 100) { "Indica la versión o fecha de la fuente." }
        require(sourceUrl.length <= 1000 && validSource(sourceUrl)) { "Introduce una URL HTTPS válida." }
    }
}
