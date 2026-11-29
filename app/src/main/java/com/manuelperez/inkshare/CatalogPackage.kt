package com.manuelperez.inkshare

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object CatalogPackage {
    const val CARDS = "allCardsLorcana.json"
    const val COCONUT = "formatCoconutCards.json"
    const val MAX_BYTES = 40 * 1024 * 1024
    const val CHUNK = 400_000
    fun validate(cards: String, coconut: String, previous: String? = null) {
        require(cards.toByteArray().size + coconut.toByteArray().size <= MAX_BYTES) { "Catálogo demasiado grande" }
        val parsed = DeckCatalog.parse(cards).cards
        require(parsed.isNotEmpty() && parsed.map { it.card.id }.toSet().size == parsed.size) { "Cartas vacías o IDs duplicados" }
        require(parsed.all { it.card.id > 0 && it.card.name.isNotBlank() }) { "Cartas sin ID o nombre válido" }
        val commanders = CoconutCommander.parse(coconut)
        require(commanders.isNotEmpty()) { "No hay comandantes" }
        require(commanders.values.all { c -> parsed.any { it.identity == c.identity } }) { "Hay comandantes cuya carta asociada no existe en el catálogo" }
        if (previous != null) {
            val byId = parsed.associateBy { it.card.id }
            require(DeckCatalog.parse(previous).cards.all { byId[it.card.id]?.identity == it.identity }) {
                "El archivo elimina cartas existentes o cambia sus IDs. Se ha cancelado para proteger las colecciones."
            }
        }
    }
    fun replace(previous: JSONObject, cards: String?, coconut: String?): JSONObject {
        require(cards != null || coconut != null) { "Selecciona al menos un archivo" }
        val nextCards = cards ?: previous.getString(CARDS)
        val nextCoconut = coconut ?: previous.getString(COCONUT)
        validate(nextCards, nextCoconut, previous.getString(CARDS))
        return JSONObject().put(CARDS, nextCards).put(COCONUT, nextCoconut)
    }
    fun encode(cards: String, coconut: String): ByteArray {
        val raw = JSONObject().put(CARDS, cards).put(COCONUT, coconut).toString().toByteArray(Charsets.UTF_8)
        require(raw.size <= MAX_BYTES)
        return ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(raw) } }.toByteArray()
    }
    fun decode(bytes: ByteArray): JSONObject {
        val raw = GZIPInputStream(bytes.inputStream()).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                require(out.size() + n <= MAX_BYTES) { "Catálogo descomprimido demasiado grande" }
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8")
        }
        return JSONObject(raw).also { validate(it.getString(CARDS), it.getString(COCONUT)) }
    }
    fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
