package com.manuelperez.inkshare

object DeckTextExport {
    fun export(deck: SavedDeck, catalog: Map<Int, DeckCard>, commanders: Map<Int, CoconutCommander>): String {
        val lines = deck.counts.entries.groupBy { (id, _) -> requireNotNull(catalog[id]) { Texts.get(R.string.deck_text_export_carta_ausente_del_catalogo, id) }.identity }
            .values.sortedBy { catalog.getValue(it.first().key).card.name }
            .map { versions -> "${versions.sumOf { it.value.toLong() }} ${catalog.getValue(versions.first().key).card.name}" }
        return buildString {
            appendLine("# ${deck.name.replace('\n', ' ')}")
            appendLine("# " + Texts.get(R.string.deck_export_format, deck.format.label))
            if (deck.selectedInks.isNotEmpty()) appendLine("# " + Texts.get(R.string.deck_export_inks, deck.selectedInks.joinToString()))
            if (deck.format == DeckFormat.COCONUT) appendLine("# " + Texts.get(R.string.deck_builder_commander, requireNotNull(commanders[deck.commanderId]).name))
            append(lines.joinToString("\n"))
        }
    }
}
