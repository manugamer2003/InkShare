package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class DeckStatsTest {
    private fun card(id: Int, name: String, cost: Int?, inkable: Boolean?, type: String = "Character", colors: Set<String> = setOf("Amber")) =
        DeckCard(LorcanaCard(id, name, id, "1", "$id/204", "", true, true, colors, type), true, true, 4, null, cost = cost, inkable = inkable)

    private val ariel = card(1, "Ariel - On Human Legs", 4, true)
    private val arielReprint = card(2, "Ariel - On Human Legs", 4, true)
    private val song = card(3, "Part of Your World", 3, false, "Action", setOf("Amber"))
    private val dragon = card(4, "Maleficent - Monstrous Dragon", 9, true, colors = setOf("Steel"))
    private val catalog = listOf(ariel, arielReprint, song, dragon)
    private val byId = catalog.associateBy { it.card.id }

    @Test fun summaryCountsCurveInkableTypesAndInks() {
        val deck = SavedDeck("d", "Test", DeckFormat.CORE, mapOf(1 to 3, 2 to 1, 3 to 2, 4 to 2))
        val stats = DeckStats.summary(DeckStats.entries(deck, byId))
        assertEquals(8, stats.total)
        assertEquals(4, stats.curve[4]); assertEquals(2, stats.curve[3]); assertEquals(2, stats.curve[7])
        assertEquals(0, stats.curve[1])
        assertEquals(6, stats.inkable); assertEquals(2, stats.uninkable)
        assertEquals(mapOf("Character" to 6, "Action" to 2), stats.byType)
        assertEquals(mapOf("Amber" to 6, "Steel" to 2), stats.byInk)
    }

    @Test fun groupsByCostInOrder() {
        val deck = SavedDeck("d", "Test", DeckFormat.CORE, mapOf(4 to 1, 1 to 2, 3 to 1))
        val groups = DeckStats.byCost(DeckStats.entries(deck, byId))
        assertEquals(listOf(3, 4, 9), groups.map { it.first })
        assertEquals(listOf(1), groups[1].second.map { it.card.card.id })
    }

    @Test fun unknownCardsAreIgnored() {
        val deck = SavedDeck("d", "Test", DeckFormat.CORE, mapOf(1 to 2, 999 to 4))
        assertEquals(2, DeckStats.summary(DeckStats.entries(deck, byId)).total)
    }

    @Test fun needsCountAnyEditionNormalAndFoil() {
        // El mazo pide 4 Ariel (3 de una edición y 1 de otra) y 2 canciones.
        val deck = SavedDeck("d", "Test", DeckFormat.CORE, mapOf(1 to 3, 2 to 1, 3 to 2))
        val owned = mapOf("1_normal" to 1, "2_foil" to 2, "3_normal" to 5)
        val needs = DeckStats.needs(DeckStats.entries(deck, byId), catalog, owned)
        val arielNeed = needs.single { it.name == "Ariel - On Human Legs" }
        assertEquals(4, arielNeed.needed); assertEquals(3, arielNeed.owned); assertEquals(1, arielNeed.missing)
        assertEquals(listOf(1, 2), arielNeed.cardIds)
        assertEquals(0, needs.single { it.name == "Part of Your World" }.missing)
        assertEquals(1, DeckStats.missing(needs))
    }

    @Test fun nothingOwnedMeansEverythingMissing() {
        val deck = SavedDeck("d", "Test", DeckFormat.CORE, mapOf(4 to 2))
        assertEquals(2, DeckStats.missing(DeckStats.needs(DeckStats.entries(deck, byId), catalog, emptyMap())))
    }
}
