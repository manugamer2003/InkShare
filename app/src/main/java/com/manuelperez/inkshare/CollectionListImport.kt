package com.manuelperez.inkshare

/**
 * Lista de cantidades escrita a mano para un set, una carta por línea. Acepta, por ejemplo:
 *   12                          → 1 copia normal de la carta 12 (12/204)
 *   12 3                        → 3 copias normales (número y cantidad)
 *   12 x2 foil · 12/RPH 1       → foil (foil, f o *) y cartas de otras series del set
 *   3 Fru Fru - VIP Guest       → por nombre en inglés
 *   Fru fru - vip guest x2 x2 foil → 2 normales y 2 foil en la misma línea
 *   Nick Wilde - Inquisitive Harbormaster 9/PD1 x1 → nombre con código de carta
 *   --epic--                    → las líneas siguientes buscan la versión épica (también enchanted, iconic, special, normal)
 * Los nombres admiten pequeñas erratas y el nombre sin la versión si no hay duda; en esos casos, o si hay otras
 * versiones de la carta, se añade un aviso para revisarlo. Las líneas vacías y las que empiezan por # o // se ignoran.
 */
object CollectionListImport {
    data class Result(val quantities: Map<String, Int>, val errors: List<Pair<Int, String>>, val warnings: List<Pair<Int, String>> = emptyList()) {
        val total get() = quantities.values.sum()
    }
    private enum class Section { NORMAL, EPIC, ENCHANTED, ICONIC, SPECIAL }

    private const val B = "(?<![\\p{L}\\p{N}])"
    private const val A = "(?![\\p{L}\\p{N}])"
    /** Una cantidad («x3», «3x», «×3») y, si la sigue, la marca de foil. */
    private val quantityMark = Regex("(?i)$B(?:[x×]\\s*(\\d{1,5})|(\\d{1,5})\\s*[x×])$A(?:\\s*(foil|f|\\*))?(?=\\s|$)")
    private val foilMark = Regex("(?i)$B(foil)$A|\\(foil\\)|\\*|\\s+f$")
    private val codeMark = Regex("$B(\\d{1,3})/([A-Za-z0-9]{1,6})$A")
    private val sectionLine = Regex("^-{2,}\\s*([\\p{L} ]+?)\\s*-*$")
    private val special = setOf("Epic", "Enchanted", "Iconic")

    private fun series(card: LorcanaCard) = card.identifier.substringAfter("/", "").substringBefore(" ").uppercase()
    private fun isMain(card: LorcanaCard) = series(card).all(Char::isDigit) && card.rarity !in special
    private fun short(card: LorcanaCard) = card.identifier.substringBefore(" ")
    private fun describe(card: LorcanaCard) = "${short(card)} ${card.name}" + if (card.rarity in special || !isMain(card)) " (${CardRarity.label(card.rarity)})" else ""

    private fun section(word: String): Section? = when (normalize(word)) {
        "epic", "epica", "epicas", "epics" -> Section.EPIC
        "enchanted", "encantada", "encantadas" -> Section.ENCHANTED
        "iconic", "iconica", "iconicas" -> Section.ICONIC
        "special", "especial", "especiales", "promo", "promos" -> Section.SPECIAL
        "normal", "normales", "base", "comun", "comunes" -> Section.NORMAL
        else -> null
    }
    private fun matches(card: LorcanaCard, section: Section) = when (section) {
        Section.NORMAL -> isMain(card)
        Section.EPIC -> card.rarity == "Epic"
        Section.ENCHANTED -> card.rarity == "Enchanted"
        Section.ICONIC -> card.rarity == "Iconic"
        Section.SPECIAL -> !series(card).all(Char::isDigit) || card.rarity == "Special"
    }

    /** Distancia de edición entre dos textos, para aceptar pequeñas erratas. */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1); current[0] = i
            for (j in 1..b.length) current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            previous = current
        }
        return previous[b.length]
    }
    private fun similarity(a: String, b: String) = 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length, 1)

    private class Resolution(val card: LorcanaCard? = null, val warning: String? = null, val error: String? = null)

    /** Busca por nombre: exacto, luego nombre sin versión si es único, luego con erratas; y elige la versión según la sección. */
    private fun byName(text: String, cards: List<LorcanaCard>, section: Section?): Resolution {
        val wanted = normalize(text)
        val byName = cards.groupBy { normalize(it.name) }
        var note: String? = null
        var candidates = byName[wanted].orEmpty()
        if (candidates.isEmpty()) {
            // «Port authority» → «Port Authority - Center Hub» si solo hay una carta que empiece así.
            val prefixed = byName.keys.filter { it.startsWith("$wanted ") }
            val best = byName.keys.maxByOrNull { similarity(it, wanted) }
            val bestScore = best?.let { similarity(it, wanted) } ?: 0.0
            val chosen = when {
                prefixed.size == 1 -> prefixed[0]
                bestScore >= 0.85 && byName.keys.count { similarity(it, wanted) >= bestScore - 0.02 } == 1 -> best
                else -> null
            }
            if (chosen == null) return Resolution(error = if (best != null && bestScore >= 0.6) Texts.get(R.string.list_import_error_name_suggest, text, byName.getValue(best).first().name)
                else Texts.get(R.string.list_import_error_name, text))
            candidates = byName.getValue(chosen)
            note = Texts.get(R.string.list_import_warning_name, text, candidates.first().name)
        }
        val pool = if (section != null) candidates.filter { matches(it, section) } else candidates.filter(::isMain).ifEmpty { candidates }
        if (pool.isEmpty()) return Resolution(error = Texts.get(R.string.list_import_error_no_version, candidates.first().name,
            candidates.joinToString { describe(it) }))
        if (pool.size > 1) return Resolution(error = Texts.get(R.string.list_import_error_ambiguous, candidates.first().name, pool.joinToString { short(it) }))
        val card = pool[0]
        val others = candidates - card
        // Sin sección y con otras versiones del mismo nombre: se usa la normal y se avisa por si era otra.
        val variants = if (section == null && others.isNotEmpty()) Texts.get(R.string.list_import_warning_variants, describe(card), others.joinToString { describe(it) }) else null
        return Resolution(card, listOfNotNull(note, variants).joinToString(" ").ifEmpty { null })
    }

    /** «12» busca 12/204 (la serie principal); «12/RPH», esa serie exacta. */
    fun byNumber(cards: List<LorcanaCard>, id: String): LorcanaCard? {
        val number = id.substringBefore("/").toIntOrNull() ?: return null
        val wanted = id.substringAfter("/", "").uppercase()
        val candidates = cards.filter { it.number == number }
        val chosen = if (wanted.isNotEmpty()) candidates.filter { series(it) == wanted }
            else candidates.filter { series(it).all(Char::isDigit) }.ifEmpty { candidates }
        return chosen.singleOrNull()
    }

    /** Como [byNumber], pero si el código no existe prueba confusiones típicas (I↔1, O↔0) y avisa. */
    private fun byCode(code: String, cards: List<LorcanaCard>): Resolution {
        byNumber(cards, code)?.let { return Resolution(it) }
        fun fix(s: String) = s.uppercase().replace('I', '1').replace('L', '1').replace('O', '0')
        val number = code.substringBefore("/").toIntOrNull()
        val guess = cards.filter { it.number == number && fix(series(it)) == fix(code.substringAfter("/")) }.singleOrNull()
            ?: return Resolution(error = Texts.get(R.string.list_import_error_number, code))
        return Resolution(guess, Texts.get(R.string.list_import_warning_code, code, describe(guess)))
    }

    /** [cards] son las cartas del set elegido. Devuelve claves de colección ("123_normal") con su cantidad. */
    fun parse(text: String, cards: List<LorcanaCard>): Result {
        val quantities = linkedMapOf<String, Int>()
        val errors = mutableListOf<Pair<Int, String>>()
        val warnings = mutableListOf<Pair<Int, String>>()
        var section: Section? = null
        text.lines().forEachIndexed { index, raw ->
            val lineNumber = index + 1
            val original = raw.trim()
            if (original.isEmpty() || original.startsWith("#") || original.startsWith("//")) return@forEachIndexed
            sectionLine.matchEntire(original)?.let { match ->
                section = section(match.groupValues[1])
                if (section == null) warnings += lineNumber to Texts.get(R.string.list_import_warning_section, original)
                return@forEachIndexed
            }
            fun fail(message: String) { errors += lineNumber to message }
            // 1) Cantidades (con su foil) en cualquier parte de la línea.
            val amounts = mutableListOf<Pair<Int, Boolean>>()
            var line = original
            quantityMark.findAll(line).toList().forEach { match ->
                amounts += (match.groupValues[1].ifEmpty { match.groupValues[2] }).toInt() to match.groupValues[3].isNotEmpty()
            }
            line = quantityMark.replace(line, " ")
            val looseFoil = foilMark.containsMatchIn(line)
            line = foilMark.replace(line, " ").trim()
            // 2) Código de carta («9/PD1», «12/RPH») dentro de la línea.
            val code = codeMark.find(line)?.value
            if (code != null) line = line.replace(code, " ").trim()
            line = line.trim(' ', '-', '–', ',', ';')
            val numbersOnly = line.isNotEmpty() && line.all { it.isDigit() || it.isWhitespace() }
            // 3) Qué carta es.
            val resolution: Resolution = when {
                code != null -> {
                    val found = byCode(code, cards)
                    // Si además hay nombre y no coincide con la carta del código, se avisa.
                    val nameText = line.replace(Regex("^\\d+\\s+"), "")
                    if (found.card != null && nameText.any { it.isLetter() } && similarity(normalize(nameText), normalize(found.card.name)) < 0.75)
                        Resolution(found.card, listOfNotNull(found.warning, Texts.get(R.string.list_import_warning_code_name, code, describe(found.card), nameText)).joinToString(" "))
                    else found
                }
                line.isEmpty() -> Resolution(error = Texts.get(R.string.list_import_error_format, original))
                numbersOnly -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size > 2 || (parts.size == 2 && amounts.isNotEmpty())) Resolution(error = Texts.get(R.string.list_import_error_format, original))
                    else {
                        if (parts.size == 2) amounts += parts[1].toInt() to false
                        byNumber(cards, parts[0])?.let { Resolution(it) } ?: Resolution(error = Texts.get(R.string.list_import_error_number, parts[0]))
                    }
                }
                else -> {
                    // «3 Nombre»: cantidad al principio si no se ha escrito con «x».
                    Regex("^(\\d{1,5})\\s+(.+)$").find(line)?.let { match ->
                        if (amounts.isEmpty()) { amounts += match.groupValues[1].toInt() to false; line = match.groupValues[2] }
                    }
                    byName(line, cards, section)
                }
            }
            val card = resolution.card ?: return@forEachIndexed fail(resolution.error ?: Texts.get(R.string.list_import_error_format, original))
            resolution.warning?.let { warnings += lineNumber to it }
            // 4) Cantidades: sin cantidad = 1; un «foil» suelto marca la última cantidad (o la única).
            if (amounts.isEmpty()) amounts += 1 to looseFoil
            else if (looseFoil && amounts.none { it.second }) amounts[amounts.lastIndex] = amounts.last().first to true
            if (code != null && amounts.size == 1 && !amounts[0].second && !card.hasNormal) amounts[0] = amounts[0].first to true
            for ((amount, wantsFoil) in amounts) {
                var foil = wantsFoil
                if (amount !in 1..9999) return@forEachIndexed fail(Texts.get(R.string.list_import_error_quantity, original))
                if (foil && !card.hasFoil) return@forEachIndexed fail(Texts.get(R.string.list_import_error_no_foil, card.name))
                if (!foil && !card.hasNormal) {
                    // Épicas, encantadas, promos satinadas…: solo existen en foil; se cuentan como foil y se avisa.
                    if (!card.hasFoil) return@forEachIndexed fail(Texts.get(R.string.list_import_error_no_normal, card.name))
                    foil = true
                    warnings += lineNumber to Texts.get(R.string.list_import_warning_only_foil, describe(card))
                }
                val key = CollectionStore.key(card.id, foil)
                val total = (quantities[key] ?: 0) + amount
                if (total > 9999) return@forEachIndexed fail(Texts.get(R.string.list_import_error_quantity, original))
                quantities[key] = total
            }
        }
        return Result(quantities, errors, warnings)
    }

    /** Cambios a aplicar: en modo sumar, las cantidades tal cual; en modo fijar, la diferencia con lo que ya hay. */
    fun deltas(quantities: Map<String, Int>, current: Map<String, Int>, replace: Boolean): Map<String, Int> =
        quantities.mapValues { (key, value) -> if (replace) value - (current[key] ?: 0) else value }.filterValues { it != 0 }
}
