package com.manuelperez.inkshare

/** Cartas de una rareza dentro de un set: cuántas tienes y cuántas hay. */
data class RarityProgress(val rarity: String, val owned: Int, val total: Int)

/** Progreso de un set (colección) según tu colección: cartas distintas, playsets y lo que falta. */
data class SetProgress(val set: String, val setName: String, val total: Int, val owned: Int, val playsets: Int,
    val rarities: List<RarityProgress>, val missing: List<LorcanaCard>) {
    val percent: Int get() = if (total == 0) 0 else owned * 100 / total
}

object SetProgressCalculator {
    /**
     * [counts] usa las claves de la colección ("123_normal", "123_foil").
     * Una carta cuenta como tenida con al menos una copia (normal o foil); playset = 4 copias entre ambas.
     */
    fun compute(cards: List<LorcanaCard>, counts: Map<String, Int>): List<SetProgress> =
        cards.groupBy { it.set }.map { (set, list) ->
            fun copies(card: LorcanaCard) = (counts["${card.id}_normal"] ?: 0) + (counts["${card.id}_foil"] ?: 0)
            val rarities = list.groupBy { it.rarity }.map { (rarity, group) -> RarityProgress(rarity, group.count { copies(it) > 0 }, group.size) }
                .sortedWith(compareBy<RarityProgress> { CardRarity.order(it.rarity) }.thenBy { it.rarity })
            SetProgress(set, list.first().setName, list.size, list.count { copies(it) > 0 }, list.count { copies(it) >= 4 }, rarities,
                list.filter { copies(it) == 0 }.sortedWith(compareBy<LorcanaCard> { it.number ?: Int.MAX_VALUE }.thenBy { it.name }))
        }.sortedWith(compareBy<SetProgress> { it.set.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.set })
}
