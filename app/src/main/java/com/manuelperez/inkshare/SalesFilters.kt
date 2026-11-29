package com.manuelperez.inkshare

data class SalesFilters(val cards: CardFilters = CardFilters(), val quantities: Set<Int> = emptySet()) {
    val count get() = cards.count + quantities.size
    fun matches(card: LorcanaCard, total: Long?): Boolean = cards.matches(card) &&
        (quantities.isEmpty() || (total != null && total > 0 && total.coerceAtMost(4).toInt() in quantities))
}
