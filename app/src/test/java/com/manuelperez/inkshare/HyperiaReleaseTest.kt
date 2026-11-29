package com.manuelperez.inkshare

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HyperiaReleaseTest {
    @Test fun hyperiaBecomesPlayableOnOctober16() {
        val catalog = DeckCatalog.parse(File("src/main/assets/allCardsLorcana.json").readText())
        val hyperia = catalog.cards.filter { it.card.set == "14" }
        assertEquals(257, hyperia.size)
        for (format in listOf(DeckFormat.CORE, DeckFormat.INFINITY, DeckFormat.COCONUT)) {
            assertTrue(hyperia.none { it.legal(format, "2026-10-15") })
            assertTrue(hyperia.all { it.legal(format, "2026-10-16") })
            assertTrue(hyperia.all { it.legal(format, "2026-10-17") })
            assertFalse("14" in catalog.legalSets(format, "2026-10-15"))
            assertTrue("14" in catalog.legalSets(format, "2026-10-16"))
        }
    }
}
