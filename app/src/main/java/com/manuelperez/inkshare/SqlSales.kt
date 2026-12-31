package com.manuelperez.inkshare

/** Acciones sobre tus ventas a partir del resultado de una consulta SQL (solo en tu cuenta). */
object SqlSales {
    data class Sale(val cardId: Int, val normal: Int, val foil: Int)
    data class Plan(val sales: List<Sale>, val skipped: List<Pair<Int, String>>) {
        val normal get() = sales.sumOf { it.normal }
        val foil get() = sales.sumOf { it.foil }
    }
    enum class Problem { COLUMNS, INVALID, NOT_OWNED, TOO_MANY }

    private fun column(result: SqlResult, name: String) = result.columns.indexOfFirst { it.equals(name, ignoreCase = true) }

    /** Comprueba que el resultado tiene las columnas que pide una acción. */
    fun hasColumns(result: SqlResult, vararg names: String) = names.all { column(result, it) >= 0 }

    /**
     * «Poner a la venta»: cada fila con carta_id, normales y foil (copias a vender) se convierte en un anuncio.
     * Se comprueba con la colección real ([owned], claves "123_normal") que no se venden más copias de las que hay.
     * Filas con 0 y 0 se ignoran; si una carta se repite, gana la última fila.
     */
    fun plan(result: SqlResult, owned: Map<String, Int>, knownCards: Set<Int>): Plan? {
        val id = column(result, "carta_id"); val n = column(result, "normales"); val f = column(result, "foil")
        if (id < 0 || n < 0 || f < 0) return null
        val sales = linkedMapOf<Int, Sale>()
        val skipped = mutableListOf<Pair<Int, String>>()
        result.rows.forEachIndexed { index, row ->
            val cardId = row.getOrNull(id)?.toIntOrNull()
            val normal = row.getOrNull(n)?.toIntOrNull() ?: 0
            val foil = row.getOrNull(f)?.toIntOrNull() ?: 0
            val problem = when {
                cardId == null || cardId !in knownCards || normal < 0 || foil < 0 -> Problem.INVALID
                normal == 0 && foil == 0 -> null.also { return@forEachIndexed }
                normal > 9999 || foil > 9999 -> Problem.INVALID
                normal > (owned[CollectionStore.key(cardId, false)] ?: 0) || foil > (owned[CollectionStore.key(cardId, true)] ?: 0) -> Problem.NOT_OWNED
                else -> null
            }
            if (problem != null) skipped += (index + 1) to problem.name
            else sales[cardId!!] = Sale(cardId, normal, foil)
        }
        return Plan(sales.values.toList(), skipped)
    }

    /** «Quitar de la venta»: los carta_id del resultado (sin repetir). */
    fun ids(result: SqlResult): List<Int>? {
        val id = column(result, "carta_id")
        if (id < 0) return null
        return result.rows.mapNotNull { it.getOrNull(id)?.toIntOrNull() }.distinct()
    }
}
