package com.manuelperez.inkshare

data class DeckImportResult(val counts: Map<Int, Int>, val errors: List<String>)

object DeckTextImport {
    private fun key(text: String) = normalize(text.replace('–', '-').replace('—', '-').replace('’', '\'').replace('“', '"').replace('”', '"'))
        .replace(Regex("\\s*-\\s*"), " - ").replace(Regex("\\s+"), " ").trim()
    fun parse(text: String, deck: SavedDeck, catalog: Map<Int, DeckCard>, today: String,
        commanders: Map<Int, CoconutCommander> = emptyMap()): DeckImportResult {
        if (text.length > 100000) return DeckImportResult(emptyMap(), listOf(Texts.get(R.string.deck_text_import_el_texto_es_demasiado_largo)))
        val names = catalog.values.groupBy { key(it.card.name) }
        val counts = linkedMapOf<Int, Int>()
        val errors = mutableListOf<String>()
        text.lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed
            val match = Regex("^(\\d+)\\s*[xX×]?\\s+(.+)$").matchEntire(line)
            if (match == null) { errors += Texts.get(R.string.deck_text_import_linea_usa_cantidad_y_nombre, index + 1); return@forEachIndexed }
            val quantity = match.groupValues[1].toIntOrNull()
            if (quantity == null || quantity <= 0) { errors += Texts.get(R.string.deck_text_import_linea_cantidad_no_valida, index + 1); return@forEachIndexed }
            val name = match.groupValues[2].trim()
            val candidates = names[key(name)].orEmpty()
            if (candidates.isEmpty()) { errors += Texts.get(R.string.deck_text_import_linea_no_se_reconoce_usa, index + 1, name); return@forEachIndexed }
            if (candidates.map { it.identity }.distinct().size > 1) { errors += Texts.get(R.string.deck_text_import_linea_nombre_ambiguo, index + 1, name); return@forEachIndexed }
            val legal = candidates.filter { it.legal(deck.format, today) }
            if (legal.isEmpty()) { errors += Texts.get(R.string.deck_text_import_linea_no_es_legal_en, index + 1, name, deck.format.label); return@forEachIndexed }
            val card = legal.minBy { it.card.id }
            try { counts[card.card.id] = Math.addExact(counts[card.card.id] ?: 0, quantity) }
            catch (_: ArithmeticException) { errors += Texts.get(R.string.deck_text_import_linea_cantidad_demasiado_grande, index + 1) }
        }
        if (counts.isEmpty() && errors.isEmpty()) errors += Texts.get(R.string.deck_text_import_pega_al_menos_una_carta)
        if (errors.isEmpty()) errors += DeckRules.errors(deck.copy(counts = counts), catalog, today, false, commanders)
        return DeckImportResult(counts, errors)
    }
}
