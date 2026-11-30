package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class SetProgressTest {
    private fun card(id: Int, set: String, rarity: String, number: Int = id) =
        LorcanaCard(id, "Card $id", number, set, "$number/204", "", true, true, setOf("Amber"), "Character", "Set $set", rarity = rarity)

    @Test fun countsOwnedPlaysetsRaritiesAndMissing() {
        val cards = listOf(card(1, "1", "Common"), card(2, "1", "Common"), card(3, "1", "Rare"), card(4, "1", "Enchanted"),
            card(5, "10", "Common"), card(6, "2", "Common"))
        val counts = mapOf("1_normal" to 3, "1_foil" to 1, "2_foil" to 1, "4_normal" to 0, "6_normal" to 9)
        val result = SetProgressCalculator.compute(cards, counts)
        assertEquals(listOf("1", "2", "10"), result.map { it.set })
        val first = result[0]
        assertEquals(4, first.total); assertEquals(2, first.owned); assertEquals(1, first.playsets); assertEquals(50, first.percent)
        assertEquals(listOf(3, 4), first.missing.map { it.id })
        assertEquals(listOf(RarityProgress("Common", 2, 2), RarityProgress("Rare", 0, 1), RarityProgress("Enchanted", 0, 1)), first.rarities)
        assertEquals(100, result[1].percent); assertEquals(1, result[1].playsets)
        assertEquals(0, result[2].percent)
    }
}
