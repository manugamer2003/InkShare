package com.manuelperez.inkshare

/** Una carta del mazo con sus copias. */
data class DeckEntry(val card: DeckCard, val quantity: Int)

/** Copias de un mismo nombre de carta: las que pide el mazo y las que tienes (todas las ediciones, normal + foil). */
data class DeckNeed(val name: String, val cardIds: List<Int>, val needed: Int, val owned: Int) {
    val missing get() = (needed - owned).coerceAtLeast(0)
}

data class DeckSummary(
    val total: Int,
    /** Coste -> copias. Los costes de 7 o más se agrupan en 7. */
    val curve: Map<Int, Int>,
    val inkable: Int,
    val uninkable: Int,
    val byType: Map<String, Int>,
    val byInk: Map<String, Int>,
)

/** Cálculos del constructor de mazos que no dependen de la pantalla (se prueban en DeckStatsTest). */
object DeckStats {
    const val CURVE_MAX = 7

    fun entries(deck: SavedDeck, catalog: Map<Int, DeckCard>): List<DeckEntry> =
        deck.counts.mapNotNull { (id, quantity) -> catalog[id]?.takeIf { quantity > 0 }?.let { DeckEntry(it, quantity) } }

    /** Cartas agrupadas por coste (las de coste desconocido al final) y ordenadas por nombre dentro de cada grupo. */
    fun byCost(entries: List<DeckEntry>): List<Pair<Int?, List<DeckEntry>>> =
        entries.groupBy { it.card.cost }
            .toSortedMap(compareBy<Int?> { it == null }.thenBy { it ?: 0 })
            .map { (cost, list) -> cost to list.sortedWith(compareBy({ it.card.card.name }, { it.card.card.id })) }

    fun summary(entries: List<DeckEntry>): DeckSummary {
        val curve = (0..CURVE_MAX).associateWith { 0 }.toMutableMap()
        var inkable = 0; var uninkable = 0
        val types = mutableMapOf<String, Int>(); val inks = mutableMapOf<String, Int>()
        for ((card, quantity) in entries) {
            card.cost?.let { cost -> val key = cost.coerceIn(0, CURVE_MAX); curve[key] = curve.getValue(key) + quantity }
            when (card.inkable) { true -> inkable += quantity; false -> uninkable += quantity; null -> {} }
            types[card.card.type] = (types[card.card.type] ?: 0) + quantity
            card.card.colors.forEach { inks[it] = (inks[it] ?: 0) + quantity }
        }
        return DeckSummary(entries.sumOf { it.quantity }, curve, inkable, uninkable, types, inks)
    }

    /**
     * Compara el mazo con la colección. Las reimpresiones y versiones con el mismo nombre completo
     * cuentan juntas: si el mazo lleva 4 «Ariel - On Human Legs», vale cualquier edición, normal o foil.
     * [owned] usa las claves de la colección ("123_normal", "123_foil").
     */
    fun needs(entries: List<DeckEntry>, catalog: Collection<DeckCard>, owned: Map<String, Int>): List<DeckNeed> {
        val editions = catalog.groupBy { it.identity }
        return entries.groupBy { it.card.identity }.map { (identity, versions) ->
            val have = editions[identity].orEmpty().sumOf { (owned["${it.card.id}_normal"] ?: 0) + (owned["${it.card.id}_foil"] ?: 0) }
            DeckNeed(versions.first().card.card.name, versions.map { it.card.card.id }.sorted(), versions.sumOf { it.quantity }, have)
        }.sortedBy { it.name }
    }

    fun missing(needs: List<DeckNeed>): Int = needs.sumOf { it.missing }
}
