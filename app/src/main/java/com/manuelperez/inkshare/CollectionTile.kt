package com.manuelperez.inkshare

/** Textos cortos de cada carta en la cuadrícula de la colección. */
object CollectionTile {
    fun quantities(normal: Int, foil: Int, hasNormal: Boolean, hasFoil: Boolean): String {
        val parts = buildList {
            if (hasNormal || normal > 0) add("Normal $normal")
            if (hasFoil || foil > 0) add("Foil $foil")
        }
        return parts.joinToString(" · ").ifEmpty { "Sin copias" }
    }

    /** Solo lo que importa: copias prestadas y copias en mazos activos. Vacío si no hay nada. */
    fun extras(lent: Int, inDecks: Long): String = buildList {
        if (lent > 0) add("Prestadas $lent")
        if (inDecks > 0) add("En mazos $inDecks")
    }.joinToString(" · ")
}
