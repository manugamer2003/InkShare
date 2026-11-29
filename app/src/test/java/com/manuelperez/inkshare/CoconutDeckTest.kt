package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CoconutDeckTest {
    private val today = "2026-09-29"
    private val nick = CoconutCommander(8, "Nick", "Nick Wilde - Wily Fox", setOf("Sapphire"), "", "")
    private val commanders = mapOf(8 to nick)
    private fun card(id: Int, name: String = "Card $id", color: String = "Sapphire", limit: Int? = 4) =
        DeckCard(LorcanaCard(id, name, id, "9", "$id", "", true, true, setOf(color)), true, true, limit, null)
    private fun deck(vararg counts: Pair<Int, Int>) = SavedDeck("c", "Coconut", DeckFormat.COCONUT, mapOf(*counts), 8)
    @Test fun singletonAppliesAcrossEditionsAndCommanderHasFourCopies() {
        val cards = listOf(card(1, "Other"), card(2, "Other"), card(3, nick.associatedName), card(4, nick.associatedName)).associateBy { it.card.id }
        assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck(1 to 1), 2, 1, cards, today, commanders) }
        assertTrue(DeckRules.errors(deck(3 to 2, 4 to 2), cards, today, false, commanders).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck(3 to 2, 4 to 2), 4, 1, cards, today, commanders) }
    }
    @Test fun nickAllowsPawpsicleAndCardTextExceptionsRemainAvailable() {
        assertEquals(4, DeckRules.copyLimit(card(1, "Pawpsicle"), deck(), commanders))
        for (limit in listOf(2, 99, null)) assertEquals(limit, DeckRules.copyLimit(card(2, limit = limit), deck(), commanders))
        val ariel = nick.copy(number = 2, associatedName = "Ariel - Spectacular Singer")
        assertEquals(1, DeckRules.copyLimit(card(1, "Pawpsicle"), deck().copy(commanderId = 2), mapOf(2 to ariel)))
    }
    @Test fun commanderInkReservesOneOfThreeSlotsAndIsRequiredForCompletion() {
        val cards = listOf(card(1, color = "Amber"), card(2, color = "Ruby"), card(3, color = "Steel"), card(4)).associateBy { it.card.id }
        assertTrue(DeckRules.errors(deck(1 to 1, 2 to 1, 4 to 1), cards, today, false, commanders).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck(1 to 1, 2 to 1), 3, 1, cards, today, commanders) }
        assertTrue(DeckRules.errors(deck(1 to 1), cards, today, true, commanders).any { it.contains("tintas del comandante") })
        val dual = nick.copy(colors = setOf("Sapphire", "Steel"))
        assertTrue(DeckRules.errors(deck(1 to 1, 2 to 1), cards, today, false, mapOf(8 to dual)).isNotEmpty())
    }
    @Test fun commanderIsRequiredAndDoesNotCountTowardSixty() {
        assertTrue(DeckRules.errors(deck(), emptyMap(), today, false).isNotEmpty())
        val cards = (1..60).associateWith { card(it) }
        val full = deck().copy(counts = (1..60).associateWith { 1 })
        assertTrue(DeckRules.errors(full, cards, today, true, commanders).isEmpty())
        assertTrue(DeckRules.errors(full.copy(counts = full.counts - 60), cards, today, true, commanders).any { it.contains("faltan 1") })
    }
    @Test fun commanderPersistsAndOldDecksStillLoad() {
        val decks = listOf(deck(1 to 1), SavedDeck("old", "Core", DeckFormat.CORE))
        assertEquals(decks, DeckCodec.decode("uid", DeckCodec.encode("uid", decks)))
        val old = """{"version":1,"uid":"uid","decks":[{"id":"old","name":"Core","format":"CORE","counts":{}}]}"""
        assertNull(DeckCodec.decode("uid", old).single().commanderId)
    }
    @Test fun bundledCommanderCatalogParsesAndLinksToMainCatalog() {
        val assetDir = java.io.File("src/main/assets")
        val parsed = CoconutCommander.parse(java.io.File(assetDir, "formatCoconutCards.json").readText())
        val cards = DeckCatalog.parse(java.io.File(assetDir, "allCardsLorcana.json").readText()).cards
        assertEquals(28, parsed.size)
        parsed.values.forEach { commander ->
            assertTrue(commander.name, cards.any { it.identity == commander.identity })
        }
    }
}
