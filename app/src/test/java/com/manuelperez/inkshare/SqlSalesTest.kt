package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class SqlSalesTest {
    private fun result(columns: List<String>, vararg rows: List<String?>) = SqlResult(columns, rows.toList(), false)

    @Test fun plansSalesCheckingOwnedCopies() {
        val r = result(listOf("nombre", "CARTA_ID", "normales", "foil"),
            listOf("A", "1", "2", "0"),
            listOf("B", "2", "0", "1"),
            listOf("C", "3", "5", "0"),   // solo tiene 4 normales
            listOf("D", "4", "0", "0"),   // nada que vender: se ignora
            listOf("E", "x", "1", "0"),   // carta no válida
            listOf("F", "99", "1", "0"),  // carta desconocida
            listOf("A", "1", "3", null))  // repetida: gana la última; foil NULL = 0
        val owned = mapOf("1_normal" to 3, "2_foil" to 1, "3_normal" to 4)
        val plan = SqlSales.plan(r, owned, setOf(1, 2, 3, 4))!!
        assertEquals(listOf(SqlSales.Sale(1, 3, 0), SqlSales.Sale(2, 0, 1)), plan.sales)
        assertEquals(listOf(3 to "NOT_OWNED", 5 to "INVALID", 6 to "INVALID"), plan.skipped)
        assertEquals(3, plan.normal); assertEquals(1, plan.foil)
    }

    @Test fun needsColumns() {
        val r = result(listOf("carta_id", "normales"), listOf("1", "2"))
        assertNull(SqlSales.plan(r, emptyMap(), setOf(1)))
        assertTrue(SqlSales.hasColumns(r, "carta_id"))
        assertFalse(SqlSales.hasColumns(r, "carta_id", "foil"))
        assertEquals(listOf(1), SqlSales.ids(r))
        assertNull(SqlSales.ids(result(listOf("nombre"), listOf("A"))))
    }
}
