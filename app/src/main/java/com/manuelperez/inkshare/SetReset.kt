package com.manuelperez.inkshare

/** Lo que hará «Vaciar este set»: restas por clave de colección ("123_normal") y lo que se conserva por préstamos. */
data class SetResetPlan(val deltas: Map<String, Int>, val removed: Int, val keptLent: Int, val salesToRemove: List<Int>) {
    val isEmpty get() = deltas.isEmpty() && salesToRemove.isEmpty()
}

object SetReset {
    /** La sincronización acepta como máximo 100 cambios por operación. */
    const val CHUNK = 100

    /**
     * Cada carta del set queda con las copias que tienes prestadas (no puedes escanearlas) y el resto se resta.
     * [counts] y [lent] usan las claves de la colección; [sales] son los ids de carta que tienes en venta.
     */
    fun plan(cards: List<LorcanaCard>, counts: Map<String, Int>, lent: Map<String, Int>, sales: Set<Int>): SetResetPlan {
        val deltas = mutableMapOf<String, Int>()
        var removed = 0; var kept = 0
        for (card in cards) for (foil in listOf(false, true)) {
            val key = CollectionStore.key(card.id, foil)
            val current = counts[key] ?: 0
            if (current <= 0) continue
            val keep = (lent[key] ?: 0).coerceIn(0, current)
            kept += keep
            if (current - keep > 0) { deltas[key] = -(current - keep); removed += current - keep }
        }
        val ids = cards.map { it.id }.toSet()
        return SetResetPlan(deltas, removed, kept, sales.filter { it in ids }.sorted())
    }

    /** Divide las restas en operaciones de como mucho [CHUNK] cambios. */
    fun chunks(deltas: Map<String, Int>): List<Map<String, Int>> = deltas.entries.sortedBy { it.key }.chunked(CHUNK).map { part -> part.associate { it.key to it.value } }
}
