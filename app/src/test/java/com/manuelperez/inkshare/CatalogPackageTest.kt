package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File

class CatalogPackageTest {
    private val cards get() = File("src/main/assets/allCardsLorcana.json").readText()
    private val coconut get() = File("src/main/assets/formatCoconutCards.json").readText()
    @Test fun independentlyUpdatingEitherCatalogPreservesTheOtherExactly() {
        val c = cards; val k = coconut
        val previous = JSONObject().put(CatalogPackage.CARDS, c).put(CatalogPackage.COCONUT, k)
        val updatedCards = JSONObject(c).put("updateNote", "new cards version").toString()
        val first = CatalogPackage.replace(previous, updatedCards, null)
        assertEquals(updatedCards, first.getString(CatalogPackage.CARDS))
        assertEquals(k, first.getString(CatalogPackage.COCONUT))
        val updatedCoconut = JSONObject(k).put("updateNote", "new coconut version").toString()
        val second = CatalogPackage.replace(first, null, updatedCoconut)
        assertEquals(updatedCards, second.getString(CatalogPackage.CARDS))
        assertEquals(updatedCoconut, second.getString(CatalogPackage.COCONUT))
        assertThrows(IllegalArgumentException::class.java) { CatalogPackage.replace(previous, null, null) }
    }
    @Test fun bundledCatalogRoundTripsInCompressedChunks() {
        val c = cards; val k = coconut
        CatalogPackage.validate(c, k, c)
        val bytes = CatalogPackage.encode(c, k)
        val chunks = bytes.toList().chunked(CatalogPackage.CHUNK).map { it.toByteArray() }
        assertTrue(chunks.size <= 20)
        val combined = chunks.fold(ByteArray(0)) { all, chunk -> all + chunk }
        assertEquals(CatalogPackage.hash(bytes), CatalogPackage.hash(combined))
        val result = CatalogPackage.decode(combined)
        assertEquals(c, result.getString(CatalogPackage.CARDS))
        assertEquals(k, result.getString(CatalogPackage.COCONUT))
    }
    @Test fun removedOrReassignedIdsCannotBePublished() {
        val c = cards; val k = coconut
        val root = JSONObject(c)
        root.getJSONArray("cards").remove(0)
        assertThrows(IllegalArgumentException::class.java) { CatalogPackage.validate(root.toString(), k, c) }
        val changed = JSONObject(c)
        changed.getJSONArray("cards").getJSONObject(0).put("fullName", "Different card")
        assertThrows(IllegalArgumentException::class.java) { CatalogPackage.validate(changed.toString(), k, c) }
    }
    @Test fun duplicateIdsAndTruncatedDownloadsAreRejected() {
        val c = cards; val k = coconut
        val root = JSONObject(c)
        root.getJSONArray("cards").put(root.getJSONArray("cards").getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { CatalogPackage.validate(root.toString(), k) }
        val bytes = CatalogPackage.encode(c, k)
        assertThrows(Exception::class.java) { CatalogPackage.decode(bytes.copyOf(bytes.size / 2)) }
    }
    @Test fun mismatchedCommanderCatalogIsRejected() {
        val root = JSONObject(coconut)
        root.getJSONArray("cards").getJSONObject(0).put("associatedCardName", "Missing associated card")
        assertThrows(IllegalArgumentException::class.java) { CatalogPackage.validate(cards, root.toString()) }
    }
}
