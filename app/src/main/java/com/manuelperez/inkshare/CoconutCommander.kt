package com.manuelperez.inkshare

import org.json.JSONObject

data class CoconutCommander(val number: Int, val name: String, val associatedName: String,
    val colors: Set<String>, val text: String, val image: String) {
    val identity = normalize(associatedName)
    fun bonusLimit(card: DeckCard): Int? = when {
        card.identity == identity -> 4
        identity == normalize("Nick Wilde - Wily Fox") && card.identity == normalize("Pawpsicle") -> 4
        else -> null
    }
    companion object {
        fun parse(text: String): Map<Int, CoconutCommander> {
            val rows = JSONObject(text).getJSONArray("cards")
            return (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                CoconutCommander(row.getInt("number"), row.getString("fullName"), row.getString("associatedCardName"),
                    row.getString("color").split("-").toSet(), row.getString("fullText"), row.getJSONObject("images").getString("full"))
            }.also { cards ->
                require(cards.map { it.number }.distinct().size == cards.size)
                require(cards.all { it.colors.isNotEmpty() && it.colors.all(DeckRules.inks::contains) })
            }.associateBy { it.number }
        }
    }
}
