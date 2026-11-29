package com.manuelperez.inkshare

object CardRarity {
    private val labels = linkedMapOf("Common" to "Común", "Uncommon" to "Poco común", "Rare" to "Rara",
        "Super Rare" to "Superrara", "Legendary" to "Legendaria", "Epic" to "Épica",
        "Enchanted" to "Encantada", "Iconic" to "Icónica", "Special" to "Especial", "" to "Sin rareza")
    fun options(cards: List<LorcanaCard>): List<Pair<String, String>> = cards.map { it.rarity }.distinct()
        .sortedWith(compareBy<String> { labels.keys.indexOf(it).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }.thenBy { it })
        .map { it to (labels[it] ?: it) }
}
