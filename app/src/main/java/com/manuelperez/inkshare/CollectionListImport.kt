package com.manuelperez.inkshare

/**
 * Lista de cantidades escrita a mano para un set, una carta por línea. Formatos aceptados:
 *   12          → 1 copia normal de la carta 12 (12/204)
 *   12 3        → 3 copias normales (número y cantidad)
 *   12 x3 foil  → 3 foil («x3», «3x» o «×3»; foil, f o * marcan foil)
 *   12/RPH 2    → carta de otra serie del set (especiales, promos…)
 *   3 Elsa - Spirit of Winter   → por nombre en inglés (si el nombre se repite en el set, usa el número)
 * Las líneas vacías y las que empiezan por # o // se ignoran. Las líneas repetidas se suman.
 */
object CollectionListImport {
    data class Line(val number: Int, val text: String)
    data class Result(val quantities: Map<String, Int>, val errors: List<Pair<Int, String>>) {
        val total get() = quantities.values.sum()
    }

    private val foilWord = Regex("(?i)(?:^|\\s)(foil|f|\\*)(?=\\s|$)|\\(foil\\)|\\*")
    private val quantityMark = Regex("(?i)(?:^|\\s)(?:x|×)\\s*(\\d+)(?=\\s|$)|(?:^|\\s)(\\d+)\\s*(?:x|×)(?=\\s|$)")

    /** [cards] son las cartas del set elegido. Devuelve claves de colección ("123_normal") con su cantidad. */
    fun parse(text: String, cards: List<LorcanaCard>): Result {
        val quantities = linkedMapOf<String, Int>()
        val errors = mutableListOf<Pair<Int, String>>()
        val byName = cards.groupBy { normalize(it.name) }
        text.lines().forEachIndexed { index, raw ->
            val lineNumber = index + 1
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed
            val foil = foilWord.containsMatchIn(line)
            line = foilWord.replace(line, " ").trim()
            var quantity: Int? = null
            quantityMark.find(line)?.let { match ->
                quantity = (match.groupValues[1].ifEmpty { match.groupValues[2] }).toIntOrNull()
                line = line.removeRange(match.range).trim()
            }
            val card: LorcanaCard?
            val hasLetters = line.replace(Regex("^\\d+(/[A-Za-z0-9]+)?"), "").any { it.isLetter() }
            if (!hasLetters) {
                // Solo números: el primero es la carta (12 o 12/RPH), el segundo, si hay, la cantidad.
                val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
                val id = parts.getOrNull(0)
                if (id == null) { errors += lineNumber to Texts.get(R.string.list_import_error_format, raw.trim()); return@forEachIndexed }
                if (parts.size > 2) { errors += lineNumber to Texts.get(R.string.list_import_error_format, raw.trim()); return@forEachIndexed }
                if (parts.size == 2) {
                    if (quantity != null) { errors += lineNumber to Texts.get(R.string.list_import_error_format, raw.trim()); return@forEachIndexed }
                    quantity = parts[1].toIntOrNull()
                }
                card = byNumber(cards, id)
                if (card == null) { errors += lineNumber to Texts.get(R.string.list_import_error_number, id); return@forEachIndexed }
            } else {
                // Cantidad al principio y nombre completo en inglés.
                Regex("^(\\d+)\\s+(.+)$").find(line)?.let { match ->
                    if (quantity == null) { quantity = match.groupValues[1].toInt(); line = match.groupValues[2] }
                }
                val matches = byName[normalize(line)].orEmpty()
                card = when (matches.size) {
                    1 -> matches[0]
                    0 -> { errors += lineNumber to Texts.get(R.string.list_import_error_name, line); return@forEachIndexed }
                    else -> { errors += lineNumber to Texts.get(R.string.list_import_error_ambiguous, line, matches.joinToString { it.identifier.substringBefore(" ") }); return@forEachIndexed }
                }
            }
            val amount = quantity ?: 1
            if (amount !in 1..9999) { errors += lineNumber to Texts.get(R.string.list_import_error_quantity, raw.trim()); return@forEachIndexed }
            if (if (foil) !card.hasFoil else !card.hasNormal) {
                errors += lineNumber to Texts.get(if (foil) R.string.list_import_error_no_foil else R.string.list_import_error_no_normal, card.name)
                return@forEachIndexed
            }
            val key = CollectionStore.key(card.id, foil)
            val total = (quantities[key] ?: 0) + amount
            if (total > 9999) { errors += lineNumber to Texts.get(R.string.list_import_error_quantity, raw.trim()); return@forEachIndexed }
            quantities[key] = total
        }
        return Result(quantities, errors)
    }

    /** «12» busca 12/204 (la serie principal, con total numérico); «12/RPH» busca esa serie exacta. */
    fun byNumber(cards: List<LorcanaCard>, id: String): LorcanaCard? {
        val number = id.substringBefore("/").toIntOrNull() ?: return null
        val series = id.substringAfter("/", "").uppercase()
        val candidates = cards.filter { it.number == number }
        val chosen = if (series.isNotEmpty()) candidates.filter { it.identifier.substringAfter("/").substringBefore(" ").uppercase() == series }
            else candidates.filter { it.identifier.substringAfter("/").substringBefore(" ").all(Char::isDigit) }.ifEmpty { candidates }
        return chosen.singleOrNull()
    }

    /** Cambios a aplicar: en modo sumar, las cantidades tal cual; en modo fijar, la diferencia con lo que ya hay. */
    fun deltas(quantities: Map<String, Int>, current: Map<String, Int>, replace: Boolean): Map<String, Int> =
        quantities.mapValues { (key, value) -> if (replace) value - (current[key] ?: 0) else value }.filterValues { it != 0 }
}
