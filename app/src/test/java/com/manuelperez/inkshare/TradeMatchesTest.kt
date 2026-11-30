package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class TradeMatchesTest {
    private val ana = Friend("a", "ana")
    private val bea = Friend("b", "bea")

    @Test fun chunksRespectFirestoreLimitAndIgnoreInvalidIds() {
        val chunks = TradeMatches.chunks((1..65).toList() + listOf(3, 0, -4))
        assertEquals(listOf(30, 30, 5), chunks.map { it.size })
        assertEquals((1..65).toList(), chunks.flatten())
        assertTrue(TradeMatches.chunks(emptySet()).isEmpty())
    }

    @Test fun wantedOnlyKeepsCardsInMyWishlistGroupedBySeller() {
        val result = TradeMatches.wanted(setOf(1, 2), mapOf(
            bea to mapOf(1 to SaleOffer(2, 1), 9 to SaleOffer(1, 0)),
            ana to mapOf(1 to null, 2 to SaleOffer(0, 3))))
        assertEquals(listOf(1, 2), result.map { it.cardId })
        assertEquals(listOf("ana", "bea"), result[0].sellers.map { it.friend.username })
        assertEquals("@ana vende cantidad sin especificar\n@bea vende 2 normales y 1 foil", TradeMatches.sellersLabel(result[0]))
        assertEquals("@ana vende 3 foil", TradeMatches.sellersLabel(result[1]))
    }

    @Test fun offeredOnlyKeepsCardsISell() {
        val result = TradeMatches.offered(setOf(5, 6), mapOf(bea to setOf(5, 7), ana to setOf(5)))
        assertEquals(listOf(5), result.map { it.cardId })
        assertEquals("La quieren @ana, @bea", TradeMatches.buyersLabel(result[0]))
        assertEquals("La quiere @bea", TradeMatches.buyersLabel(OfferedMatch(5, listOf(bea))))
    }

    @Test fun offerLabels() {
        assertEquals("cantidad sin especificar", TradeMatches.offerLabel(null))
        assertEquals("cantidad sin especificar", TradeMatches.offerLabel(SaleOffer(0, 0)))
        assertEquals("1 normal", TradeMatches.offerLabel(SaleOffer(1, 0)))
        assertEquals("1 foil", TradeMatches.offerLabel(SaleOffer(0, 1)))
        assertEquals("1 normal y 2 foil", TradeMatches.offerLabel(SaleOffer(1, 2)))
    }
}
