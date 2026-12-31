package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class SetResetTest {
    private fun card(id: Int) = LorcanaCard(id, "Card $id", id, "14", "$id/204", "", true, true, setOf("Amber"), "Character", "Hyperia City")

    @Test fun removesEverythingButLentCopies() {
        val cards = listOf(card(1), card(2), card(3))
        val counts = mapOf("1_normal" to 5, "1_foil" to 1, "2_normal" to 2, "9_normal" to 7)
        val lent = mapOf("1_normal" to 2, "2_normal" to 4)
        val plan = SetReset.plan(cards, counts, lent, sales = setOf(1, 3, 9))
        // 1_normal: 5 - 2 prestadas = 3 · 1_foil: 1 · 2_normal: prestadas (4) > tiene (2) -> se conservan las 2.
        assertEquals(mapOf("1_normal" to -3, "1_foil" to -1), plan.deltas)
        assertEquals(4, plan.removed)
        assertEquals(4, plan.keptLent)
        assertEquals(listOf(1, 3), plan.salesToRemove)
        assertFalse(plan.isEmpty)
    }

    @Test fun nothingToDoWhenSetIsEmpty() {
        val plan = SetReset.plan(listOf(card(1)), emptyMap(), emptyMap(), emptySet())
        assertTrue(plan.isEmpty)
    }

    @Test fun chunksRespectSyncLimit() {
        val deltas = (1..250).associate { "${it}_normal" to -1 }
        val chunks = SetReset.chunks(deltas)
        assertEquals(listOf(100, 100, 50), chunks.map { it.size })
        assertEquals(deltas, chunks.reduce { a, b -> a + b })
    }
}
