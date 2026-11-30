package com.manuelperez.inkshare

object CardRarity {
    // Getter: se recalcula para seguir el idioma elegido en la app.
    private val labels get() = linkedMapOf("Common" to Texts.get(R.string.card_rarity_comun), "Uncommon" to Texts.get(R.string.card_rarity_poco_comun), "Rare" to Texts.get(R.string.card_rarity_rara),
        "Super Rare" to Texts.get(R.string.card_rarity_superrara), "Legendary" to Texts.get(R.string.card_rarity_legendaria), "Epic" to Texts.get(R.string.card_rarity_epica),
        "Enchanted" to Texts.get(R.string.card_rarity_encantada), "Iconic" to Texts.get(R.string.card_rarity_iconica), "Special" to Texts.get(R.string.card_rarity_especial), "" to Texts.get(R.string.card_rarity_sin_rareza))
    fun options(cards: List<LorcanaCard>): List<Pair<String, String>> = cards.map { it.rarity }.distinct()
        .sortedWith(compareBy<String> { order(it) }.thenBy { it })
        .map { it to label(it) }
    fun label(rarity: String): String = labels[rarity] ?: rarity
    /** Orden natural de rarezas (Común primero). */
    private val keys = listOf("Common", "Uncommon", "Rare", "Super Rare", "Legendary", "Epic", "Enchanted", "Iconic", "Special", "")
    fun order(rarity: String): Int = keys.indexOf(rarity).takeIf { it >= 0 } ?: Int.MAX_VALUE
}
