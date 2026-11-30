package com.manuelperez.inkshare

import org.json.JSONObject

enum class DeckFormat(@androidx.annotation.StringRes private val labelRes: Int) {
    CORE(R.string.format_core), INFINITY(R.string.format_infinity), COCONUT(R.string.format_coconut), CUSTOM(R.string.format_custom);
    val label: String get() = Texts.get(labelRes)
}
data class DeckCard(val card: LorcanaCard, val core: Boolean, val infinity: Boolean,
    val copyLimit: Int?, val playableFrom: String?, val explicitCopyLimit: Boolean = copyLimit != 4,
    /** Coste de tinta y si se puede poner en el tintero (null si el catálogo no lo indica). */
    val cost: Int? = null, val inkable: Boolean? = null) {
    val identity = normalize(card.name)
    fun legal(format: DeckFormat, today: String): Boolean =
        (format == DeckFormat.CUSTOM || playableFrom == null || playableFrom <= today) && when (format) {
            DeckFormat.CORE -> core
            DeckFormat.INFINITY -> infinity
            DeckFormat.COCONUT -> infinity
            DeckFormat.CUSTOM -> true
        } && card.colors.isNotEmpty() && card.colors.all { it in DeckRules.inks }
}
data class SavedDeck(val id: String, val name: String, val format: DeckFormat, val counts: Map<Int, Int> = emptyMap(), val commanderId: Int? = null, val selectedInks: Set<String> = emptySet(), val cloudRevision: Long = 0, val active: Boolean = false)
data class DeckCatalog(val cards: List<DeckCard>, val generatedOn: String, val formatSets: Map<DeckFormat, Set<String>> = emptyMap()) {
    fun legalSets(format: DeckFormat, today: String): Set<String> =
        formatSets[format].orEmpty().filterTo(mutableSetOf()) { code ->
            cards.any { it.card.set == code && it.legal(format, today) }
        }

    companion object {
        fun parse(text: String): DeckCatalog {
            val root = JSONObject(text)
            val basic = CardCatalog.parse(text).associateBy { it.id }
            val array = root.getJSONArray("cards")
            return DeckCatalog(List(array.length()) { index ->
                val raw = array.getJSONObject(index)
                val formats = raw.optJSONObject("allowedInFormats")
                val colors = raw.optJSONArray("colors")
                val card = basic.getValue(raw.getInt("id"))
                DeckCard(if (colors == null) card else card.copy(colors = (0 until colors.length()).map { colors.getString(it) }.toSet()),
                    formats?.optJSONObject("Core")?.optBoolean("allowed", false) == true,
                    formats?.optJSONObject("Infinity")?.optBoolean("allowed", false) == true,
                    if (raw.has("maxCopiesInDeck") && raw.isNull("maxCopiesInDeck")) null else raw.optInt("maxCopiesInDeck", 4).also { require(it > 0) },
                    raw.optString("allowedInTournamentsFromDate").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }, raw.has("maxCopiesInDeck"),
                    if (raw.has("cost") && !raw.isNull("cost")) raw.optInt("cost") else null,
                    if (raw.has("inkwell") && !raw.isNull("inkwell")) raw.optBoolean("inkwell") else null)
            }, root.optJSONObject("metadata")?.optString("generatedOn")?.take(10) ?: Texts.get(R.string.deck_rules_fecha_desconocida), DeckFormat.entries.associateWith { format ->
                val sets = root.optJSONObject("sets") ?: JSONObject()
                val key = if (format == DeckFormat.CORE) "Core" else "Infinity"
                sets.keys().asSequence().filter { code ->
                    format == DeckFormat.CUSTOM || sets.getJSONObject(code).optJSONObject("allowedInFormats")?.optJSONObject(key)?.optBoolean("allowed", false) == true
                }.toSet()
            })
        }
    }
}
object DeckRules {
    val inks = setOf("Amber", "Amethyst", "Emerald", "Ruby", "Sapphire", "Steel")
    fun copyLimit(card: DeckCard, deck: SavedDeck, commanders: Map<Int, CoconutCommander>): Int? {
        if (deck.format == DeckFormat.CUSTOM) return null
        if (deck.format != DeckFormat.COCONUT) return card.copyLimit
        val bonus = commanders[deck.commanderId]?.bonusLimit(card)
        if (card.explicitCopyLimit) return card.copyLimit?.let { maxOf(it, bonus ?: 1) }
        return bonus ?: 1
    }
    fun errors(deck: SavedDeck, catalog: Map<Int, DeckCard>, today: String, requireMinimum: Boolean = true, commanders: Map<Int, CoconutCommander> = emptyMap()): List<String> {
        val errors = mutableListOf<String>()
        val coconut = deck.format == DeckFormat.COCONUT
        val commander = commanders[deck.commanderId]
        if (coconut && commander == null) errors += Texts.get(R.string.deck_rules_elige_un_comandante_coconut_valido)
        val total = deck.counts.values.sumOf { it.toLong() }
        if (deck.format != DeckFormat.CUSTOM && requireMinimum && total < 60) errors += Texts.get(R.string.deck_rules_borrador_faltan_cartas_para_llegar, 60 - total)
        if (deck.counts.any { it.value <= 0 }) errors += Texts.get(R.string.deck_rules_hay_cantidades_no_validas)
        val entries = deck.counts.mapNotNull { (id, quantity) ->
            val card = catalog[id]
            if (card == null) errors += Texts.get(R.string.deck_rules_carta_desconocida_en_el_catalogo, id)
            else if (!card.legal(deck.format, today)) errors += Texts.get(R.string.deck_rules_no_legal_en_segun_este, card.card.name, deck.format.label)
            card?.let { it to quantity }
        }
        val colors = entries.flatMap { it.first.card.colors }.toSet()
        val allowed = if (deck.format == DeckFormat.CUSTOM) 6 else if (coconut) 3 else 2
        if (deck.format != DeckFormat.CUSTOM && deck.selectedInks.isNotEmpty()) {
            if (deck.selectedInks.size > allowed || !inks.containsAll(deck.selectedInks)) errors += Texts.get(R.string.deck_rules_seleccion_de_tintas_no_valida)
            if (!deck.selectedInks.containsAll(colors)) errors += Texts.get(R.string.deck_rules_hay_cartas_fuera_de_las)
            if (coconut && !deck.selectedInks.containsAll(commander?.colors.orEmpty())) errors += Texts.get(R.string.deck_rules_incluye_las_tintas_del_comandante)
        }
        val reserved = if (coconut) commander?.colors.orEmpty() else emptySet()
        if ((colors + reserved).size > allowed) errors += Texts.get(R.string.deck_rules_el_mazo_no_puede_tener, allowed)
        if (coconut && requireMinimum && !colors.containsAll(reserved)) errors += Texts.get(R.string.deck_rules_incluye_cartas_de_las_tintas, reserved.joinToString())
        entries.groupBy { it.first.identity }.values.forEach { versions ->
            // Reprints and alternate arts share the full-name limit, including card-specific exceptions.
            val limit = versions.mapNotNull { copyLimit(it.first, deck, commanders) }.minOrNull()
            if (limit != null && versions.sumOf { it.second.toLong() } > limit)
                errors += Texts.get(R.string.deck_rules_maximo_copias_entre_todas_sus, versions.first().first.card.name, limit)
        }
        return errors
    }
    fun change(deck: SavedDeck, cardId: Int, delta: Int, catalog: Map<Int, DeckCard>, today: String, commanders: Map<Int, CoconutCommander> = emptyMap()): SavedDeck {
        require(delta == 1 || delta == -1)
        val next = Math.addExact(deck.counts[cardId] ?: 0, delta)
        require(next >= 0)
        val values = deck.counts.toMutableMap().apply { if (next == 0) remove(cardId) else put(cardId, next) }
        val updated = deck.copy(counts = values)
        if (delta > 0) require(errors(updated, catalog, today, false, commanders).isEmpty()) {
            errors(updated, catalog, today, false, commanders).first()
        }
        return updated
    }
}
