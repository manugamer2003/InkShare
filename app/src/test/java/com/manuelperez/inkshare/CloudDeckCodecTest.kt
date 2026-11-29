package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CloudDeckCodecTest {
    private fun data() = mapOf<String, Any?>("schemaVersion" to 1L, "name" to "Compartido", "format" to "COCONUT",
        "commanderId" to 8L, "selectedInks" to listOf("Sapphire", "Ruby"), "counts" to mapOf("1" to 2L, "40" to 1L),
        "revision" to 7L, "deleted" to false)
    @Test fun webDocumentDecodesAndRevisionSurvivesLocalStorage() {
        val deck = CloudDeckCodec.decode("pc-uuid", data())
        assertEquals(7L, deck.cloudRevision)
        assertEquals(8, deck.commanderId)
        assertEquals(2, deck.counts[1])
        assertEquals(deck, DeckCodec.decode("alice", DeckCodec.encode("alice", listOf(deck))).single())
    }
    @Test fun coconutDraftWithoutCommanderCanBeReadAndFixed() {
        val deck = CloudDeckCodec.decode("draft", data() + ("commanderId" to null))
        assertNull(deck.commanderId)
        assertEquals(deck, DeckCodec.decode("alice", DeckCodec.encode("alice", listOf(deck))).single())
    }
    @Test fun malformedNumbersAreRejected() {
        for (counts in listOf(mapOf("1" to 0L), mapOf("1" to 1.5), mapOf("-1" to 2L), mapOf("01" to 2L))) {
            assertThrows(IllegalArgumentException::class.java) { CloudDeckCodec.decode("deck", data() + ("counts" to counts)) }
        }
        assertThrows(IllegalArgumentException::class.java) { CloudDeckCodec.decode("deck", data() + ("revision" to 0L)) }
    }
    @Test fun legacyDecksRemainEligibleForMigration() {
        val legacy = """{"version":1,"uid":"alice","decks":[{"id":"old","name":"Old","format":"CORE","counts":{}}]}"""
        assertEquals(0L, DeckCodec.decode("alice", legacy).single().cloudRevision)
    }
}
