package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CollectionListImportTest {
    private fun card(id: Int, name: String, number: Int, series: String = "204", normal: Boolean = true, foil: Boolean = true) =
        LorcanaCard(id, name, number, "14", "$number/$series • EN • 14", "", normal, foil, setOf("Amber"), "Character", "Hyperia City")

    private val cards = listOf(
        card(1, "Fru Fru - VIP Guest", 1),
        card(2, "Abuelita - Loving Grandmother", 2),
        card(3, "Everyone Knows Juanita", 1, series = "RPH", normal = false),
        card(4, "Elsa - Spirit of Winter", 12),
        card(5, "Elsa - Spirit of Winter", 230),
    )

    @Test fun numbersQuantitiesAndFoil() {
        val result = CollectionListImport.parse("""
            # Hyperia City
            1
            2 3
            2 x2
            1 x4 foil
            2 2x f
            1/RPH *
        """.trimIndent(), cards)
        assertTrue(result.errors.toString(), result.errors.isEmpty())
        assertEquals(mapOf("1_normal" to 1, "2_normal" to 5, "1_foil" to 4, "2_foil" to 2, "3_foil" to 1), result.quantities)
        assertEquals(13, result.total)
    }

    @Test fun namesWorkWhenUnique() {
        val result = CollectionListImport.parse("3 Fru Fru - VIP Guest\n2x Abuelita - Loving Grandmother foil", cards)
        assertTrue(result.errors.isEmpty())
        assertEquals(mapOf("1_normal" to 3, "2_foil" to 2), result.quantities)
    }

    @Test fun errorsAreReportedPerLine() {
        val result = CollectionListImport.parse("99\n3 Elsa - Spirit of Winter\n3 Mickey Mouse\n1/RPH\n2 0\n1 2 3", cards)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), result.errors.map { it.first })
        assertTrue(result.quantities.isEmpty())
    }

    @Test fun mainSeriesWinsForPlainNumbers() {
        assertEquals(1, CollectionListImport.byNumber(cards, "1")?.id)
        assertEquals(3, CollectionListImport.byNumber(cards, "1/rph")?.id)
        assertNull(CollectionListImport.byNumber(cards, "7"))
    }

    @Test fun replaceModeUsesDifference() {
        val wanted = mapOf("1_normal" to 4, "2_normal" to 1, "3_foil" to 2)
        val current = mapOf("1_normal" to 1, "2_normal" to 1)
        assertEquals(mapOf("1_normal" to 4, "2_normal" to 1, "3_foil" to 2), CollectionListImport.deltas(wanted, current, replace = false))
        assertEquals(mapOf("1_normal" to 3, "3_foil" to 2), CollectionListImport.deltas(wanted, current, replace = true))
    }
}
