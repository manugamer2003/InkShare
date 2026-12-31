package com.manuelperez.inkshare

import org.junit.Assert.assertEquals
import org.junit.Test

class SqlGuardTest {
    private fun ok(sql: String) = SqlGuard.Result.Ok(sql)
    private fun error(reason: SqlGuard.Reason) = SqlGuard.Result.Error(reason)

    @Test fun acceptsSelectAndWith() {
        assertEquals(ok("SELECT * FROM cartas"), SqlGuard.check("  SELECT * FROM cartas;  "))
        assertEquals(ok("select 1"), SqlGuard.check("select 1"))
        assertEquals(ok("WITH t AS (SELECT 1) SELECT * FROM t"), SqlGuard.check("WITH t AS (SELECT 1) SELECT * FROM t"))
        assertEquals(ok("-- comentario\nSELECT 1"), SqlGuard.check("-- comentario\nSELECT 1"))
    }
    @Test fun semicolonsInsideTextAreAllowed() {
        assertEquals(ok("SELECT * FROM cartas WHERE nombre = 'a;b'"), SqlGuard.check("SELECT * FROM cartas WHERE nombre = 'a;b'"))
        assertEquals(ok("SELECT 'it''s; ok'"), SqlGuard.check("SELECT 'it''s; ok'"))
    }
    @Test fun rejectsWritesEmptyAndSeveralStatements() {
        assertEquals(error(SqlGuard.Reason.EMPTY), SqlGuard.check("   "))
        assertEquals(error(SqlGuard.Reason.EMPTY), SqlGuard.check("-- solo comentario"))
        assertEquals(error(SqlGuard.Reason.NOT_SELECT), SqlGuard.check("DELETE FROM ventas"))
        assertEquals(error(SqlGuard.Reason.NOT_SELECT), SqlGuard.check("UPDATE coleccion SET foil = 0"))
        assertEquals(error(SqlGuard.Reason.NOT_SELECT), SqlGuard.check("DROP TABLE cartas"))
        assertEquals(error(SqlGuard.Reason.MULTIPLE), SqlGuard.check("SELECT 1; DELETE FROM ventas"))
    }
}
