package com.manuelperez.inkshare

data class CollectionEntry(val cardId: Int, val foil: Boolean, val quantity: Int) {
    val key: String get() = "${cardId}_${if (foil) "foil" else "normal"}"
    init { require(cardId > 0 && quantity in 0..9999) { Texts.get(R.string.collection_entry_cantidad_o_carta_no_valida) } }
    companion object {
        fun fromKey(key: String, quantity: Int): CollectionEntry {
            val match = Regex("([1-9][0-9]*)_(normal|foil)").matchEntire(key) ?: error(Texts.get(R.string.collection_entry_identificador_de_carta_no_valido))
            return CollectionEntry(match.groupValues[1].toInt(), match.groupValues[2] == "foil", quantity)
        }
        fun changed(current: Int, delta: Int): Int {
            require(current in 0..9999 && delta in listOf(-1, 1))
            val result = current + delta
            require(result in 0..9999) { if (result < 0) Texts.get(R.string.collection_entry_no_quedan_copias_para_quitar) else Texts.get(R.string.collection_entry_maximo_de_9999_copias) }
            return result
        }
    }
}
