package com.manuelperez.inkshare

object CardRarity {
    private val labels = linkedMapOf("Common" to Texts.get(R.string.card_rarity_comun), "Uncommon" to Texts.get(R.string.card_rarity_poco_comun), "Rare" to Texts.get(R.string.card_rarity_rara),
        "Super Rare" to Texts.get(R.string.card_rarity_superrara), "Legendary" to Texts.get(R.string.card_rarity_legendaria), "Epic" to Texts.get(R.string.card_rarity_epica),
        "Enchanted" to Texts.get(R.string.card_rarity_encantada), "Iconic" to Texts.get(R.string.card_rarity_iconica), "Special" to Texts.get(R.string.card_rarity_especial), "" to Texts.get(R.string.card_rarity_sin_rareza))
    fun options(cards: List<LorcanaCard>): List<Pair<String, String>> = cards.map { it.rarity }.distinct()
        .sortedWith(compareBy<String> { labels.keys.indexOf(it).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }.thenBy { it })
        .map { it to (labels[it] ?: it) }
}
