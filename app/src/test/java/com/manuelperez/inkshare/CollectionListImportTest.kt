package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CollectionListImportTest {
    private fun card(id: Int, name: String, number: Int, series: String = "204", normal: Boolean = true, foil: Boolean = true, rarity: String = "Common") =
        LorcanaCard(id, name, number, "14", "$number/$series • EN • 14", "", normal, foil, setOf("Amber"), "Character", "Hyperia City", rarity = rarity)

    private val cards = listOf(
        card(1, "Fru Fru - VIP Guest", 1),
        card(2, "Abuelita - Loving Grandmother", 2),
        card(3, "Everyone Knows Juanita", 1, series = "RPH", normal = false, rarity = "Special"),
        card(4, "Elsa - Spirit of Winter", 12),
        card(5, "Elsa - Spirit of Winter", 230),
        card(6, "Nick Wilde - Inquisitive Harbormaster", 11, rarity = "Rare"),
        card(7, "Nick Wilde - Inquisitive Harbormaster", 9, series = "PD1", normal = false, rarity = "Special"),
        card(8, "Judy Hopps - Always Vigilant", 24, rarity = "Rare"),
        card(9, "Judy Hopps - Always Vigilant", 206, normal = false, rarity = "Epic"),
        card(10, "Port Authority - Center Hub", 34),
        card(11, "P.J. Pete - Devoted Fan", 13),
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

    @Test fun userFormatWithSeveralQuantitiesTyposAndSections() {
        val result = CollectionListImport.parse("""
            Fru fru - vip guest X2 X2 foil
            Abuelita - lovin grandmother x2 X2 foil
            Nick Wilde -inquisitive harbormaster x3
            Nick Wilde - inquisitive harbormaster 9/PDI x1
            Pj pete - devoted fan x3 x1 foil
            Judy hopps - always vigilant X2 x1 foil
            Port authority X2 X2 foil
            --epic--
            Judy hopps - always vigilant x1
        """.trimIndent(), cards)
        assertTrue(result.errors.toString(), result.errors.isEmpty())
        assertEquals(mapOf("1_normal" to 2, "1_foil" to 2, "2_normal" to 2, "2_foil" to 2, "6_normal" to 3, "7_foil" to 1,
            "11_normal" to 3, "11_foil" to 1, "8_normal" to 2, "8_foil" to 1, "10_normal" to 2, "10_foil" to 2, "9_foil" to 1), result.quantities)
        // Avisos: errata en «lovin», otra versión del Nick (9/PD1), código 9/PDI→9/PD1, «Pj», otra versión de Judy (épica),
        // nombre corto «Port authority» y épica solo en foil.
        val warned = result.warnings.map { it.first }.toSet()
        assertTrue(result.warnings.toString(), warned.containsAll(listOf(2, 3, 4, 5, 6, 7, 9)))
        assertFalse(1 in warned)
    }

    @Test fun errorsAreReportedPerLine() {
        val result = CollectionListImport.parse("99\n3 Elsa - Spirit of Winter\n3 Mickey Mouse\n--epic--\nFru Fru - VIP Guest\n2 0\n1 2 3", cards)
        assertEquals(listOf(1, 2, 3, 5, 6, 7), result.errors.map { it.first })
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
