package com.manuelperez.inkshare

/** Copias que un amigo vende. null en la oferta = anuncio antiguo sin cantidad. */
data class SaleOffer(val normal: Int, val foil: Int)
data class FriendOffer(val friend: Friend, val offer: SaleOffer?)
/** Carta de mi wishlist que venden uno o varios amigos. */
data class WantedMatch(val cardId: Int, val sellers: List<FriendOffer>)
/** Carta que yo vendo y que está en la wishlist de uno o varios amigos. */
data class OfferedMatch(val cardId: Int, val buyers: List<Friend>)

object TradeMatches {
    /** Firestore admite como máximo 30 valores en una consulta whereIn. */
    const val QUERY_LIMIT = 30
    fun chunks(ids: Collection<Int>): List<List<Int>> = ids.filter { it > 0 }.distinct().sorted().chunked(QUERY_LIMIT)

    fun wanted(myWishlist: Set<Int>, friendSales: Map<Friend, Map<Int, SaleOffer?>>): List<WantedMatch> {
        val byCard = sortedMapOf<Int, MutableList<FriendOffer>>()
        friendSales.forEach { (friend, sales) ->
            sales.forEach { (id, offer) -> if (id in myWishlist) byCard.getOrPut(id) { mutableListOf() }.add(FriendOffer(friend, offer)) }
        }
        return byCard.map { (id, sellers) -> WantedMatch(id, sellers.sortedBy { it.friend.username }) }
    }

    fun offered(mySales: Set<Int>, friendWishlists: Map<Friend, Set<Int>>): List<OfferedMatch> {
        val byCard = sortedMapOf<Int, MutableList<Friend>>()
        friendWishlists.forEach { (friend, wishes) ->
            wishes.forEach { id -> if (id in mySales) byCard.getOrPut(id) { mutableListOf() }.add(friend) }
        }
        return byCard.map { (id, buyers) -> OfferedMatch(id, buyers.sortedBy { it.username }) }
    }

    fun offerLabel(offer: SaleOffer?): String {
        if (offer == null || offer.normal + offer.foil <= 0) return Texts.get(R.string.trade_matches_cantidad_sin_especificar)
        val normal = Texts.plural(R.plurals.trade_matches_normal, offer.normal, offer.normal)
        val foil = Texts.plural(R.plurals.trade_matches_foil, offer.foil, offer.foil)
        return when {
            offer.foil == 0 -> normal
            offer.normal == 0 -> foil
            else -> Texts.get(R.string.trade_matches_normal_and_foil, normal, foil)
        }
    }

    fun sellersLabel(match: WantedMatch): String =
        match.sellers.joinToString("\n") { Texts.get(R.string.trade_matches_sells, it.friend.username, offerLabel(it.offer)) }

    fun buyersLabel(match: OfferedMatch): String =
        Texts.plural(R.plurals.trade_matches_wanted_by, match.buyers.size, match.buyers.joinToString(", ") { "@${it.username}" })
}
