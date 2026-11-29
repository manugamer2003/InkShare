package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class DeckTextImportTest {
    private fun card(id: Int, name: String, legal: Boolean = true) = DeckCard(
        LorcanaCard(id, name, id, "9", "$id", "", true, true, setOf("Amber")), legal, legal, 4, null)
    private val cards = listOf(card(1, "Ariel - Singer", false), card(2, "Ariel - Singer"), card(3, "Stitch - Rock Star")).associateBy { it.card.id }
    private val deck = SavedDeck("a", "Test", DeckFormat.CORE)
    private fun parse(text: String) = DeckTextImport.parse(text, deck, cards, "2026-09-29")
    @Test fun supportedSyntaxCombinesLinesAndChoosesLegalReprint() {
        val result = parse("# My deck\n2x Ariel – Singer\n2 Ariel - Singer\n1 × Stitch - Rock Star\n")
        assertTrue(result.errors.toString(), result.errors.isEmpty())
        assertEquals(mapOf(2 to 4, 3 to 1), result.counts)
    }
    @Test fun unknownNamesAndBadQuantitiesAreReported() {
        for (text in listOf("0 Ariel - Singer", "-1 Ariel - Singer", "999999999999 Ariel - Singer", "1 Unknown", "Ariel - Singer", ""))
            assertTrue(text, parse(text).errors.isNotEmpty())
    }
    @Test fun duplicateLinesCannotBypassLimit() {
        assertTrue(parse("3 Ariel - Singer\n2 Ariel - Singer").errors.any { it.contains("máximo 4") })
    }
    @Test fun coconutLimitsAndCommanderAreRespected() {
        val commander = CoconutCommander(1, "Ariel", "Ariel - Singer", setOf("Amber"), "", "")
        val coconut = deck.copy(format = DeckFormat.COCONUT, commanderId = 1)
        val accepted = DeckTextImport.parse("4 Ariel - Singer\n1 Stitch - Rock Star", coconut, cards, "2026-09-29", mapOf(1 to commander))
        assertTrue(accepted.errors.toString(), accepted.errors.isEmpty())
        val rejected = DeckTextImport.parse("2 Stitch - Rock Star", coconut, cards, "2026-09-29", mapOf(1 to commander))
        assertTrue(rejected.errors.any { it.contains("máximo 1") })
    }
}
