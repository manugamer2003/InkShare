package com.manuelperez.inkshare

import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionTileTest {
    @Test fun quantitiesShowOnlyExistingVersions() {
        assertEquals("Normal 2 · Foil 1", CollectionTile.quantities(2, 1, true, true))
        assertEquals("Normal 0", CollectionTile.quantities(0, 0, true, false))
        assertEquals("Foil 3", CollectionTile.quantities(0, 3, false, true))
        // Copias guardadas aunque el catálogo no marque esa versión.
        assertEquals("Normal 1 · Foil 2", CollectionTile.quantities(1, 2, false, true))
        assertEquals("Sin copias", CollectionTile.quantities(0, 0, false, false))
    }
    @Test fun extrasHideZeroValues() {
        assertEquals("", CollectionTile.extras(0, 0))
        assertEquals("Prestadas 1", CollectionTile.extras(1, 0))
        assertEquals("En mazos 4", CollectionTile.extras(0, 4))
        assertEquals("Prestadas 2 · En mazos 3", CollectionTile.extras(2, 3))
    }
    @Test fun saleLabels() {
        assertEquals("No está en venta", CollectionTile.sale(false, 2, 0))
        assertEquals("En venta: Normal 2", CollectionTile.sale(true, 2, 0))
        assertEquals("En venta: Normal 1 · Foil 3", CollectionTile.sale(true, 1, 3))
        assertEquals("En venta (sin cantidad)", CollectionTile.sale(true, null, null))
        assertEquals("En venta (sin cantidad)", CollectionTile.sale(true, 0, 0))
    }
}
