package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class SalesFiltersTest {
    private val card = LorcanaCard(1, "Carta", 1, "14", "1/204", "", true, true, setOf("Amber"), "Character", rarity = "Rare")
    @Test fun quantitiesAllowSeveralSelectionsAndFourIncludesLargerTotals() {
        val filters = SalesFilters(quantities = setOf(1, 4))
        assertTrue(filters.matches(card, 1))
        assertFalse(filters.matches(card, 2))
        assertFalse(filters.matches(card, 3))
        assertTrue(filters.matches(card, 4))
        assertTrue(filters.matches(card, 9))
        assertFalse(filters.matches(card, 0))
        assertFalse(filters.matches(card, null))
        assertTrue(SalesFilters().matches(card, 0))
        assertTrue(SalesFilters().matches(card, null))
    }
    @Test fun quantityIsCombinedWithAllOtherGroups() {
        val filters = SalesFilters(CardFilters(setOf("Amber", "Ruby"), setOf("13", "14"), setOf("Character"), setOf("Rare", "Legendary")), setOf(2, 3))
        assertTrue(filters.matches(card, 2))
        assertTrue(filters.matches(card.copy(colors = setOf("Ruby"), rarity = "Legendary"), 3))
        assertFalse(filters.matches(card, 4))
        assertFalse(filters.matches(card.copy(rarity = "Common"), 2))
        assertFalse(filters.matches(card.copy(set = "1"), 2))
        assertFalse(filters.matches(card.copy(type = "Item"), 2))
        assertFalse(filters.matches(card.copy(colors = setOf("Steel")), 2))
        assertTrue(SalesFilters().matches(card, 4))
    }
}