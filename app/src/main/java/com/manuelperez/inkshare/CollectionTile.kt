package com.manuelperez.inkshare

/** Textos cortos de cada carta en la cuadrícula de la colección. */
object CollectionTile {
    fun quantities(normal: Int, foil: Int, hasNormal: Boolean, hasFoil: Boolean): String {
        val parts = buildList {
            if (hasNormal || normal > 0) add(Texts.get(R.string.collection_tile_normal, normal))
            if (hasFoil || foil > 0) add(Texts.get(R.string.collection_tile_foil, foil))
        }
        return parts.joinToString(Texts.get(R.string.collection_tile_texto)).ifEmpty { Texts.get(R.string.collection_tile_sin_copias) }
    }

    /** Solo lo que importa: copias prestadas y copias en mazos activos. Vacío si no hay nada. */
    fun extras(lent: Int, inDecks: Long): String = buildList {
        if (lent > 0) add(Texts.get(R.string.collection_tile_prestadas, lent))
        if (inDecks > 0) add(Texts.get(R.string.collection_tile_en_mazos, inDecks))
    }.joinToString(Texts.get(R.string.collection_tile_texto))
}
