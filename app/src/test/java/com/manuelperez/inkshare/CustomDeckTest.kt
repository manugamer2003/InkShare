package com.manuelperez.inkshare

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CustomDeckTest {
    @Test fun customHasNoMinimumCopyOrInkLimits() {
        val catalog = DeckCatalog.parse(File("src/main/assets/allCardsLorcana.json").readText())
        val cards = DeckRules.inks.map { ink -> catalog.cards.first { it.card.colors == setOf(ink) } }
        val deck = SavedDeck("custom", "Libre", DeckFormat.CUSTOM, cards.associate { it.card.id to 100 })
        assertTrue(DeckRules.errors(deck, catalog.cards.associateBy { it.card.id }, "2026-10-11").isEmpty())
        assertTrue(DeckRules.errors(deck.copy(counts = emptyMap()), emptyMap(), "2026-10-11").isEmpty())
    }
    @Test fun customAllowsFutureAndBannedCardsButRejectsUncoloredCards() {
        val catalog = DeckCatalog.parse(File("src/main/assets/allCardsLorcana.json").readText())
        val date = "2026-10-11"
        val hyperia = catalog.cards.filter { it.card.set == "14" }
        assertEquals(257, hyperia.size)
        assertTrue(hyperia.all { it.legal(DeckFormat.CUSTOM, date) })
        assertTrue("14" in catalog.legalSets(DeckFormat.CUSTOM, date))
        val uncolored = catalog.cards.filter { it.card.colors.isEmpty() }
        assertTrue(uncolored.isNotEmpty())
        assertTrue(uncolored.none { it.legal(DeckFormat.CUSTOM, date) })
        val banned = hyperia.first().copy(core = false, infinity = false)
        assertTrue(banned.legal(DeckFormat.CUSTOM, date))
        val deck = SavedDeck("custom", "Mi mazo", DeckFormat.CUSTOM)
        assertTrue(DeckRules.errors(deck.copy(counts = mapOf(banned.card.id to 1)), mapOf(banned.card.id to banned), date, false).isEmpty())
        val forbidden = uncolored.first()
        assertThrows(IllegalArgumentException::class.java) {
            DeckRules.change(deck, forbidden.card.id, 1, mapOf(forbidden.card.id to forbidden), date)
        }
        assertEquals(listOf(deck), DeckCodec.decode("uid", DeckCodec.encode("uid", listOf(deck))))
    }
}
