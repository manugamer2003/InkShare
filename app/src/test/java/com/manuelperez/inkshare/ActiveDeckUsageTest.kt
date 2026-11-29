package com.manuelperez.inkshare
import org.junit.Assert.*
import org.junit.Test

class ActiveDeckUsageTest {
    @Test fun onlyActiveDecksCountAndEditionsStaySeparate() {
        val decks = listOf(
            SavedDeck("one", "Mismo nombre", DeckFormat.CORE, mapOf(1 to 4, 2 to 1), active = true),
            SavedDeck("two", "Mismo nombre", DeckFormat.INFINITY, mapOf(1 to 2), active = true),
            SavedDeck("off", "Borrador", DeckFormat.CORE, mapOf(1 to 99)))
        val index = ActiveDeckUsage.index(decks)
        assertEquals(6L, index.getValue(1).sumOf { it.quantity.toLong() })
        assertEquals(2, index.getValue(1).size)
        assertEquals(1, index.getValue(2).single().quantity)
        assertFalse(index.containsKey(3))
        assertFalse(ActiveDeckUsage.index(decks.map { it.copy(active = false) }).containsKey(1))
    }
    @Test fun activeFlagSurvivesBothCodecsAndLegacyDecksDefaultToInactive() {
        val deck = SavedDeck("active", "Activo", DeckFormat.CORE, mapOf(1 to 4), cloudRevision = 2, active = true)
        assertEquals(deck, DeckCodec.decode("uid", DeckCodec.encode("uid", listOf(deck))).single())
        val data = mapOf<String,Any?>("schemaVersion" to 1L,"name" to deck.name,"format" to "CORE",
            "counts" to mapOf("1" to 4L),"selectedInks" to emptyList<String>(),"commanderId" to null,
            "revision" to 2L,"deleted" to false,"active" to true)
        assertEquals(deck, CloudDeckCodec.decode(deck.id, data))
        assertFalse(CloudDeckCodec.decode(deck.id, data - "active").active)
        assertThrows(IllegalArgumentException::class.java) { CloudDeckCodec.decode(deck.id, data + ("active" to "true")) }
    }
}
