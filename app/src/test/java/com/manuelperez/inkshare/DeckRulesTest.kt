package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class DeckRulesTest {
    private fun card(id: Int, name: String = "Card $id", colors: Set<String> = setOf("Amber"), core: Boolean = true,
        infinity: Boolean = true, limit: Int? = 4, date: String? = null) = DeckCard(
        LorcanaCard(id, name, id, "9", "$id", "", true, true, colors), core, infinity, limit, date)
    private val today = "2026-09-29"
    @Test fun reprintsShareFourCopyLimit() {
        val catalog = listOf(card(1, "Ariel - Singer"), card(2, "Ariel - Singer")).associateBy { it.card.id }
        val deck = SavedDeck("a", "Deck", DeckFormat.CORE, mapOf(1 to 3, 2 to 1))
        assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck, 2, 1, catalog, today) }
        assertTrue(DeckRules.errors(deck, catalog, today, false).isEmpty())
    }
    @Test fun dualInkCardCannotIntroduceThirdInk() {
        val catalog = listOf(card(1), card(2, colors = setOf("Ruby", "Steel"))).associateBy { it.card.id }
        assertThrows(IllegalArgumentException::class.java) {
            DeckRules.change(SavedDeck("a", "Deck", DeckFormat.CORE, mapOf(1 to 1)), 2, 1, catalog, today)
        }
    }
    @Test fun formatBansAndFutureReleaseAreChecked() {
        assertFalse(card(1, core = false).legal(DeckFormat.CORE, today))
        assertTrue(card(1, core = false).legal(DeckFormat.INFINITY, today))
        assertFalse(card(1, infinity = false).legal(DeckFormat.INFINITY, today))
        assertFalse(card(1, date = "2026-10-16").legal(DeckFormat.CORE, today))
        assertTrue(card(1).legal(DeckFormat.COCONUT, today))
        assertFalse(card(1, infinity = false).legal(DeckFormat.COCONUT, today))
    }
    @Test fun incompleteDeckIsSavedAsDraftAndSixtyIsNotAMaximum() {
        val c = card(1, limit = null)
        val deck = SavedDeck("a", "Deck", DeckFormat.INFINITY, mapOf(1 to 59))
        assertEquals(1, DeckRules.errors(deck, mapOf(1 to c), today).size)
        assertTrue(DeckRules.errors(deck.copy(counts = mapOf(1 to 61)), mapOf(1 to c), today).isEmpty())
    }
    @Test fun specialCopyLimitsAreHonored() {
        for (limit in listOf(2, 99)) {
            val c = card(1, limit = limit)
            val deck = SavedDeck("a", "Deck", DeckFormat.INFINITY, mapOf(1 to limit))
            assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck, 1, 1, mapOf(1 to c), today) }
        }
        val c = card(1, limit = null)
        val next = DeckRules.change(SavedDeck("a", "Deck", DeckFormat.INFINITY, mapOf(1 to 100)), 1, 1, mapOf(1 to c), today)
        assertEquals(101, next.counts[1])
    }
    @Test fun invalidatedCardsCanStillBeRemoved() {
        val next = DeckRules.change(SavedDeck("a", "Deck", DeckFormat.CORE, mapOf(1 to 1)), 1, -1, mapOf(1 to card(1, core = false)), today)
        assertTrue(next.counts.isEmpty())
    }
    @Test fun decksSurviveSerializationAndCannotCrossAccounts() {
        val decks = listOf(SavedDeck("a", "Mazo ámbar", DeckFormat.CORE, mapOf(1 to 2)))
        val json = DeckCodec.encode("alice", decks)
        assertEquals(decks, DeckCodec.decode("alice", json))
        assertThrows(IllegalArgumentException::class.java) { DeckCodec.decode("bob", json) }
    }

    @Test fun parserUsesReprintLegalityAndExplicitCopyMetadata() {
        val raw = org.json.JSONObject().put("id", 1).put("fullName", "Reprinted card")
            .put("number", 1).put("setCode", "1").put("fullIdentifier", "1/204")
            .put("color", "Amber").put("images", org.json.JSONObject().put("thumbnail", "https://example.test/card.jpg"))
            .put("allowedInFormats", org.json.JSONObject().put("Core", org.json.JSONObject().put("allowed", true)))
        fun parse() = DeckCatalog.parse(org.json.JSONObject().put("cards", org.json.JSONArray().put(raw)).toString()).cards.single()
        assertTrue(parse().legal(DeckFormat.CORE, today))
        assertFalse(parse().legal(DeckFormat.INFINITY, today))
        assertEquals(4, parse().copyLimit)
        raw.put("maxCopiesInDeck", org.json.JSONObject.NULL)
        assertNull(parse().copyLimit)
        raw.put("maxCopiesInDeck", 2)
        assertEquals(2, parse().copyLimit)
    }
}
