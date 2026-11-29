package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RarityFilterTest {
    @Test fun catalogRarityIsParsedAndCombinesWithOtherFilters() {
        val cards = CardCatalog.parse(File("src/main/assets/allCardsLorcana.json").readText())
        val rare = cards.first { it.rarity == "Rare" }
        val common = rare.copy(rarity = "Common")
        val filters = CardFilters(sets = setOf(rare.set), rarities = setOf("Rare", "Legendary"))
        assertTrue(filters.matches(rare))
        assertFalse(filters.matches(common))
        assertFalse(filters.matches(rare.copy(set = "not-selected")))
        assertTrue(CardFilters().matches(common))
        assertEquals(3, filters.count)
        assertEquals(listOf("Common" to "Común", "Rare" to "Rara"), CardRarity.options(listOf(rare, common, rare)))
    }
}