package com.manuelperez.inkshare

data class DeckImportResult(val counts: Map<Int, Int>, val errors: List<String>)

object DeckTextImport {
    private fun key(text: String) = normalize(text.replace('–', '-').replace('—', '-').replace('’', '\'').replace('“', '"').replace('”', '"'))
        .replace(Regex("\\s*-\\s*"), " - ").replace(Regex("\\s+"), " ").trim()
    fun parse(text: String, deck: SavedDeck, catalog: Map<Int, DeckCard>, today: String,
        commanders: Map<Int, CoconutCommander> = emptyMap()): DeckImportResult {
        if (text.length > 100000) return DeckImportResult(emptyMap(), listOf("El texto es demasiado largo (máximo 100.000 caracteres)."))
        val names = catalog.values.groupBy { key(it.card.name) }
        val counts = linkedMapOf<Int, Int>()
        val errors = mutableListOf<String>()
        text.lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed
            val match = Regex("^(\\d+)\\s*[xX×]?\\s+(.+)$").matchEntire(line)
            if (match == null) { errors += "Línea ${index + 1}: usa cantidad y nombre completo (4 Ariel - Spectacular Singer)."; return@forEachIndexed }
            val quantity = match.groupValues[1].toIntOrNull()
            if (quantity == null || quantity <= 0) { errors += "Línea ${index + 1}: cantidad no válida."; return@forEachIndexed }
            val name = match.groupValues[2].trim()
            val candidates = names[key(name)].orEmpty()
            if (candidates.isEmpty()) { errors += "Línea ${index + 1}: no se reconoce «$name». Usa el nombre completo en inglés del catálogo."; return@forEachIndexed }
            if (candidates.map { it.identity }.distinct().size > 1) { errors += "Línea ${index + 1}: nombre ambiguo «$name»."; return@forEachIndexed }
            val legal = candidates.filter { it.legal(deck.format, today) }
            if (legal.isEmpty()) { errors += "Línea ${index + 1}: «$name» no es legal en ${deck.format.label}."; return@forEachIndexed }
            val card = legal.minBy { it.card.id }
            try { counts[card.card.id] = Math.addExact(counts[card.card.id] ?: 0, quantity) }
            catch (_: ArithmeticException) { errors += "Línea ${index + 1}: cantidad demasiado grande." }
        }
        if (counts.isEmpty() && errors.isEmpty()) errors += "Pega al menos una carta."
        if (errors.isEmpty()) errors += DeckRules.errors(deck.copy(counts = counts), catalog, today, false, commanders)
        return DeckImportResult(counts, errors)
    }
}
