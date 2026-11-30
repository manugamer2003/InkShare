package com.manuelperez.inkshare

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import coil.load
import kotlinx.coroutines.launch

class DeckBuilder : AppCompatActivity() {
    private val model: DeckBuilderViewModel by viewModels()
    private lateinit var adapter: DeckCardsAdapter
    private var filterInks = emptySet<String>()
    private var filterSets = emptySet<String>()
    private var filterRarities = emptySet<String>()
    private var owned = emptyMap<String, Int>()
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { if (model.busy.value != true) model.select(null) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_deck_builder); applyInsets()
        onBackPressedDispatcher.addCallback(this, back)
        filterInks = savedInstanceState?.getStringArrayList("deckFilterInks")?.toSet().orEmpty()
        filterSets = savedInstanceState?.getStringArrayList("deckFilterSets")?.toSet().orEmpty()
        filterRarities = savedInstanceState?.getStringArrayList("deckFilterRarities")?.toSet().orEmpty()
        adapter = DeckCardsAdapter()
        findViewById<ListView>(R.id.deckCards).apply {
            adapter = this@DeckBuilder.adapter
            setOnItemClickListener { _, _, position, _ -> quantities(this@DeckBuilder.adapter.rows[position]) }
            setOnItemLongClickListener { _, _, position, _ -> preview(this@DeckBuilder.adapter.rows[position]); true }
        }
        findViewById<Button>(R.id.createCore).setOnClickListener { chooseInks(DeckFormat.CORE) }
        findViewById<Button>(R.id.createInfinity).setOnClickListener { chooseInks(DeckFormat.INFINITY) }
        findViewById<Button>(R.id.createCoconut).setOnClickListener { chooseCommander() }
        findViewById<Button>(R.id.createCustom).setOnClickListener { chooseInks(DeckFormat.CUSTOM) }
        findViewById<Button>(R.id.savedDecks).setOnClickListener {
            val decks = model.decks.value.orEmpty()
            AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_backtoformats))
                .setItems(decks.map { getString(R.string.deck_builder_cartas, it.name, it.format.label, it.counts.values.sumOf { count -> count.toLong() }) }.toTypedArray()) { _, index -> model.select(decks[index]) }
                .setNegativeButton(getString(R.string.common_cerrar), null).show()
        }
        findViewById<Button>(R.id.manageDeck).setOnClickListener {
            AlertDialog.Builder(this).setTitle(model.selected.value?.name)
                .setItems(arrayOf(getString(R.string.deck_builder_cambiar_nombre), getString(R.string.deck_builder_eliminar_mazo), getString(R.string.deck_builder_importar_desde_texto), getString(R.string.deck_builder_exportar_a_texto))) { _, index ->
                    if (index == 3) exportTextDialog()
                    else if (index == 2) importTextDialog()
                    else if (index == 0) nameDialog(getString(R.string.deck_builder_nombre_del_mazo), model.selected.value?.name.orEmpty(), model::rename)
                    else AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_eliminar_mazo))
                        .setMessage(getString(R.string.deck_builder_se_eliminara_este_mazo_del))
                        .setPositiveButton(getString(R.string.common_eliminar)) { _, _ -> model.delete() }.setNegativeButton(getString(R.string.common_cancelar), null).show()
                }.show()
        }
        findViewById<Button>(R.id.backToFormats).setOnClickListener { model.select(null) }
        findViewById<Button>(R.id.exitDeckBuilder).setOnClickListener { if (model.busy.value != true) finish() }
        findViewById<EditText>(R.id.deckSearch).doAfterTextChanged { refresh() }
        findViewById<CheckBox>(R.id.deckOnly).setOnCheckedChangeListener { _, _ -> refresh() }
        findViewById<Button>(R.id.deckFilters).setOnClickListener { showCardFilters() }
        model.selected.observe(this) { refresh() }
        model.catalog.observe(this) { refresh() }
        model.busy.observe(this) { refresh() }
        model.message.observe(this) { findViewById<TextView>(R.id.deckMessage).text = it }
        lifecycleScope.launch {
            val store = CollectionSync.account(Session.uid())
            store.load()
            store.updates.collect { owned = it.counts; adapter.notifyDataSetChanged() }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("deckFilterInks", ArrayList(filterInks))
        outState.putStringArrayList("deckFilterSets", ArrayList(filterSets))
        outState.putStringArrayList("deckFilterRarities", ArrayList(filterRarities))
        super.onSaveInstanceState(outState)
    }
    private fun availableFilterInks(deck: SavedDeck): Set<String> = deck.selectedInks.ifEmpty {
        deck.counts.keys.flatMap { model.byId[it]?.card?.colors.orEmpty() }.toSet().ifEmpty { DeckRules.inks }
    }
    private fun showCardFilters() {
        val deck = model.selected.value ?: return
        val allowedInks = availableFilterInks(deck)
        val allowedSets = model.catalog.value?.legalSets(deck.format, model.today).orEmpty()
        val selectedColors = filterInks.toMutableSet()
        val selectedSets = filterSets.toMutableSet()
        val selectedRarities = filterRarities.toMutableSet()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        fun group(title: String, options: List<Pair<String, String>>, selected: MutableSet<String>) {
            box.addView(TextView(this).apply { text = title; textSize = 18f; setPadding(0, 20, 0, 8) })
            options.forEach { (key, label) -> box.addView(CheckBox(this).apply {
                text = label; isChecked = key in selected
                setOnCheckedChangeListener { _, checked -> if (checked) selected.add(key) else selected.remove(key) }
            }) }
        }
        group(getString(R.string.deck_builder_tintas_sin_marcar_todas), listOf("Amber" to getString(R.string.common_ambar), "Amethyst" to getString(R.string.common_amatista), "Emerald" to getString(R.string.common_esmeralda), "Ruby" to getString(R.string.common_rubi), "Sapphire" to getString(R.string.common_zafiro), "Steel" to getString(R.string.common_acero)).filter { it.first in allowedInks }, selectedColors)
        val sets = model.catalog.value?.cards.orEmpty().map { it.card }.filter { it.set in allowedSets }.distinctBy { it.set }
            .sortedWith(compareBy<LorcanaCard> { it.set.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.set })
        group(getString(R.string.deck_builder_colecciones_sin_marcar_todas), sets.map { it.set to getString(R.string.deck_builder_texto, it.set, it.setName) }, selectedSets)
        group(getString(R.string.deck_builder_rarezas_sin_marcar_todas), CardRarity.options(model.catalog.value?.cards.orEmpty().filter { it.legal(deck.format, model.today) }.map { it.card }), selectedRarities)
        AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_filtros_de_cartas))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(getString(R.string.common_aplicar)) { _, _ -> filterInks = selectedColors.toSet(); filterSets = selectedSets.toSet(); filterRarities = selectedRarities.toSet(); refresh() }
            .setNeutralButton(getString(R.string.deck_builder_limpiar)) { _, _ -> filterInks = emptySet(); filterSets = emptySet(); filterRarities = emptySet(); refresh() }
            .setNegativeButton(getString(R.string.common_cancelar), null).show()
    }
    private fun chooseInks(format: DeckFormat, commanderId: Int? = null) {
        if (format == DeckFormat.CUSTOM) {
            nameDialog(getString(R.string.deck_builder_nuevo_mazo_personalizado)) { model.create(format, it, selectedInks = DeckRules.inks) }
            return
        }
        val keys = DeckRules.inks.toList()
        val labels = arrayOf(getString(R.string.common_ambar), getString(R.string.common_amatista), getString(R.string.common_esmeralda), getString(R.string.common_rubi), getString(R.string.common_zafiro), getString(R.string.common_acero))
        val required = if (format == DeckFormat.COCONUT) model.commanders[commanderId]?.colors.orEmpty() else emptySet()
        val selected = required.toMutableSet()
        val maximum = if (format == DeckFormat.COCONUT) 3 else 2
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_elige_de_1_a_tintas, maximum))
            .setMultiChoiceItems(labels, keys.map { it in selected }.toBooleanArray()) { d, index, checked ->
                if (!checked && keys[index] in required) {
                    (d as AlertDialog).listView.setItemChecked(index, true)
                    Toast.makeText(this, getString(R.string.deck_builder_esta_tinta_pertenece_al_comandante), Toast.LENGTH_SHORT).show()
                } else if (checked && selected.size >= maximum) {
                    (d as AlertDialog).listView.setItemChecked(index, false)
                    Toast.makeText(this, getString(R.string.deck_builder_maximo_tintas, maximum), Toast.LENGTH_SHORT).show()
                } else if (checked) selected.add(keys[index]) else selected.remove(keys[index])
            }.setPositiveButton(getString(R.string.common_continuar), null).setNegativeButton(getString(R.string.common_cancelar), null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (selected.isEmpty()) Toast.makeText(this, getString(R.string.deck_builder_elige_al_menos_una_tinta), Toast.LENGTH_SHORT).show()
            else { dialog.dismiss(); nameDialog(getString(R.string.deck_builder_nuevo_mazo, format.label)) { model.create(format, it, commanderId, selected.toSet()) } }
        } }
        dialog.show()
    }
    private fun exportTextDialog() {
        val deck = model.selected.value ?: return
        val text = try { DeckTextExport.export(deck, model.byId, model.commanders) }
            catch (_: Exception) { Toast.makeText(this, getString(R.string.deck_builder_no_se_puede_exportar_faltan), Toast.LENGTH_LONG).show(); return }
        val content = TextView(this).apply { this.text = text; setTextIsSelectable(true); setPadding(24, 16, 24, 16) }
        AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_exportar_mazo))
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(getString(R.string.deck_builder_copiar)) { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText(deck.name, text))
                Toast.makeText(this, getString(R.string.deck_builder_mazo_copiado), Toast.LENGTH_SHORT).show()
            }.setNeutralButton(getString(R.string.deck_builder_compartir)) { _, _ ->
                startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, text)
                }, getString(R.string.deck_builder_compartir_mazo)))
            }.setNegativeButton(getString(R.string.common_cerrar), null).show()
    }
    private fun importTextDialog() {
        val deck = model.selected.value ?: return
        val field = EditText(this).apply {
            hint = getString(R.string.deck_builder_4_ariel_spectacular_singer_4x)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 5; maxLines = 10
            filters = arrayOf(android.text.InputFilter.LengthFilter(100000))
        }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_importar_desde_texto))
            .setMessage(getString(R.string.deck_builder_pega_una_carta_por_linea))
            .setView(field).setPositiveButton(getString(R.string.deck_builder_revisar), null).setNegativeButton(getString(R.string.common_cancelar), null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = field.text.toString()
            val result = DeckTextImport.parse(text, deck, model.byId, model.today, model.commanders)
            if (result.errors.isNotEmpty()) {
                AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_revisa_el_texto))
                    .setMessage(result.errors.take(20).joinToString("\n") + if (result.errors.size > 20) getString(R.string.deck_builder_y_errores_mas, result.errors.size - 20) else "")
                    .setPositiveButton(getString(R.string.deck_builder_corregir), null).show()
            } else {
                val summary = result.counts.entries.joinToString("\n") { (id, count) -> "$count × ${model.byId[id]?.card?.name}" }
                val total = result.counts.values.sumOf { it.toLong() }
                AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_import_total, total))
                    .setMessage(getString(R.string.deck_builder_se_sustituiran_las_cartas_de, deck.name) +
                        (if (total < 60) getString(R.string.deck_builder_se_guardara_como_borrador_faltan, 60 - total) else "") + "\n\n" + summary)
                    .setNegativeButton(getString(R.string.common_volver), null).setPositiveButton(getString(R.string.deck_builder_sustituir_e_importar)) { _, _ ->
                        model.importText(deck.id, text); dialog.dismiss()
                    }.show()
            }
        } }
        dialog.show()
    }
    private fun chooseCommander() {
        val choices = model.commanders.values.toList()
        AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_elige_tu_comandante_coconut))
            .setItems(choices.map { getString(R.string.deck_builder_commander_choice, it.name, it.colors.joinToString(" / ")) }.toTypedArray()) { _, index -> commanderDetails(choices[index], true) }
            .setNegativeButton(getString(R.string.common_cancelar), null).show()
    }
    private fun commanderDetails(commander: CoconutCommander, select: Boolean) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        val image = ImageView(this).apply { adjustViewBounds = true; contentDescription = commander.name }
        box.addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (260 * resources.displayMetrics.density).toInt()))
        box.addView(TextView(this).apply { text = commander.text; textSize = 16f })
        val scroll = ScrollView(this).apply { addView(box) }
        val builder = AlertDialog.Builder(this).setTitle(commander.name).setView(scroll).setNegativeButton(getString(R.string.common_cerrar), null)
        if (select) builder.setPositiveButton(getString(R.string.deck_builder_elegir_comandante)) { _, _ ->
            chooseInks(DeckFormat.COCONUT, commander.number)
        }
        val dialog = builder.create()
        val request = image.load(commander.image) { error(R.drawable.home_collection) }
        dialog.setOnDismissListener { request.dispose() }
        dialog.show()
    }
    private fun nameDialog(title: String, initial: String = "", action: (String) -> Unit) {
        val field = EditText(this).apply { setText(initial); hint = getString(R.string.deck_builder_nombre_del_mazo); maxLines = 1; filters = arrayOf(android.text.InputFilter.LengthFilter(80)) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(field)
            .setPositiveButton(getString(R.string.common_guardar), null).setNegativeButton(getString(R.string.common_cancelar), null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (field.text.toString().isBlank()) field.error = getString(R.string.deck_builder_escribe_un_nombre)
            else { action(field.text.toString()); dialog.dismiss() }
        } }
        dialog.show()
    }
    private fun refresh() {
        if (!::adapter.isInitialized) return
        val deck = model.selected.value
        val busy = model.busy.value == true
        back.isEnabled = deck != null || busy
        findViewById<View>(R.id.deckBuilderHeading).visibility = if (deck == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.deckFormats).visibility = if (deck == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.deckEditor).visibility = if (deck == null) View.GONE else View.VISIBLE
        for (id in listOf(R.id.createCore, R.id.createInfinity, R.id.createCoconut, R.id.manageDeck, R.id.backToFormats, R.id.exitDeckBuilder))
            findViewById<View>(id).isEnabled = model.ready && !busy
        findViewById<Button>(R.id.savedDecks).apply { isEnabled = model.ready && !busy && !model.decks.value.isNullOrEmpty(); text = getString(R.string.deck_builder_mis_mazos, model.decks.value.orEmpty().size) }
        findViewById<TextView>(R.id.deckDataDate).text = getString(R.string.deck_builder_legality_date, model.catalog.value?.generatedOn ?: "…")
        if (deck == null) return
        filterInks = filterInks.intersect(availableFilterInks(deck))
        filterSets = filterSets.intersect(model.catalog.value?.legalSets(deck.format, model.today).orEmpty())
        val catalog = model.byId
        findViewById<TextView>(R.id.deckTitle).text = getString(R.string.deck_builder_texto, deck.name, deck.format.label)
        val errors = DeckRules.errors(deck, catalog, model.today, commanders = model.commanders)
        val inks = deck.counts.keys.flatMap { catalog[it]?.card?.colors.orEmpty() }.toSet()
        findViewById<TextView>(R.id.deckSummary).text = (if (deck.format == DeckFormat.CUSTOM) getString(R.string.deck_builder_summary_free, deck.counts.values.sumOf { it.toLong() }, inks.size)
            else getString(R.string.deck_builder_summary, deck.counts.values.sumOf { it.toLong() }, inks.size, if (deck.format == DeckFormat.COCONUT) 3 else 2)) + "\n" +
            if (errors.isEmpty()) getString(R.string.deck_builder_cumple_las_restricciones_del_catalogo) else errors.joinToString("\n")
        findViewById<Button>(R.id.deckCommander).apply {
            visibility = if (deck.format == DeckFormat.COCONUT) View.VISIBLE else View.GONE
            text = getString(R.string.deck_builder_commander, model.commanders[deck.commanderId]?.name ?: getString(R.string.deck_builder_unknown))
            setOnClickListener { model.commanders[deck.commanderId]?.let { commanderDetails(it, false) } }
        }
        val query = normalize(findViewById<EditText>(R.id.deckSearch).text.toString())
        val only = findViewById<CheckBox>(R.id.deckOnly).isChecked
        findViewById<Button>(R.id.deckFilters).text = if (filterInks.isEmpty() && filterSets.isEmpty() && filterRarities.isEmpty()) getString(R.string.common_filtros) else getString(R.string.common_filters_count, filterInks.size + filterSets.size + filterRarities.size)
        adapter.rows = model.catalog.value?.cards.orEmpty().filter {
            val included = (deck.counts[it.card.id] ?: 0) > 0
            (included || (it.legal(deck.format, model.today) && (deck.selectedInks.isEmpty() || deck.selectedInks.containsAll(it.card.colors)))) && (!only || included) &&
                query.split(" ").all { part -> part in it.card.search } && (filterInks.isEmpty() || it.card.colors.any { color -> color in filterInks }) &&
                (filterSets.isEmpty() || it.card.set in filterSets) && (filterRarities.isEmpty() || it.card.rarity in filterRarities)
        }
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.deckEmpty).apply {
            visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
            text = getString(R.string.deck_builder_no_hay_cartas_con_estos)
        }
    }
    private fun quantities(card: DeckCard) {
        if (model.busy.value == true) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        val count = TextView(this).apply { textSize = 20f }
        val minus = Button(this).apply { text = getString(R.string.deck_builder_quitar_una); setOnClickListener { model.change(card.card.id, -1) } }
        val plus = Button(this).apply { text = getString(R.string.deck_builder_anadir_una); setOnClickListener { model.change(card.card.id, 1) } }
        val message = TextView(this)
        listOf(count, minus, plus, message).forEach { box.addView(it) }
        fun render() {
            val quantity = model.selected.value?.counts?.get(card.card.id) ?: 0
            count.text = getString(R.string.deck_builder_in_deck_limit, quantity, model.selected.value?.let { DeckRules.copyLimit(card, it, model.commanders) }?.toString() ?: getString(R.string.deck_builder_no_limit))
            minus.isEnabled = model.busy.value != true && quantity > 0
            plus.isEnabled = model.busy.value != true
            message.text = model.message.value
        }
        val selectedObserver = Observer<SavedDeck?> { render() }
        val busyObserver = Observer<Boolean> { render() }
        val messageObserver = Observer<String> { render() }
        model.selected.observe(this, selectedObserver); model.busy.observe(this, busyObserver); model.message.observe(this, messageObserver)
        AlertDialog.Builder(this).setTitle(card.card.name).setView(box).setPositiveButton(getString(R.string.deck_builder_hecho), null).create().apply {
            setOnDismissListener { model.selected.removeObserver(selectedObserver); model.busy.removeObserver(busyObserver); model.message.removeObserver(messageObserver) }
            show()
        }
    }
    private fun preview(card: DeckCard) {
        val content = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        val image = content.findViewById<ImageView>(R.id.largeCardImage)
        content.findViewById<TextView>(R.id.largeCardDetails).text = getString(R.string.deck_builder_pellizca_para_ampliar, card.card.identifier)
        val loading = content.findViewById<TextView>(R.id.largeCardStatus)
        val dialog = AlertDialog.Builder(this).setTitle(card.card.name).setView(content).setPositiveButton(getString(R.string.common_cerrar), null).create()
        dialog.show()
        val root = findViewById<View>(R.id.main)
        dialog.window?.setLayout((root.width * .95).toInt(), (root.height * .90).toInt())
        val request = image.load(card.card.fullImage) { size(coil.size.Size.ORIGINAL); listener(onSuccess = { _, _ -> loading.visibility = View.GONE }, onError = { _, _ -> loading.text = getString(R.string.deck_builder_no_se_pudo_cargar_la) }) }
        dialog.setOnDismissListener { request.dispose() }
    }
    private inner class DeckCardsAdapter : BaseAdapter() {
        var rows = emptyList<DeckCard>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].card.id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView ?: LayoutInflater.from(this@DeckBuilder).inflate(R.layout.row_card, parent, false)
            val card = rows[position].card
            row.findViewById<TextView>(R.id.cardName).text = card.name
            row.findViewById<TextView>(R.id.cardIdentifier).text = card.identifier
            row.findViewById<TextView>(R.id.cardCounts).text = getString(R.string.deck_builder_in_deck_owned, model.selected.value?.counts?.get(card.id) ?: 0, (owned["${card.id}_normal"] ?: 0) + (owned["${card.id}_foil"] ?: 0))
            row.findViewById<TextView>(R.id.cardRowHint).text = getString(R.string.deck_builder_toca_para_anadir_quitar_manten)
            row.findViewById<ImageView>(R.id.cardImage).load(card.image) { placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return row
        }
    }
}
