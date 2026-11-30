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
    private lateinit var deckList: DeckListAdapter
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
        deckList = DeckListAdapter()
        // Con botones dentro de cada carta, el toque en la imagen se gestiona en el adaptador.
        findViewById<GridView>(R.id.deckCards).adapter = adapter
        findViewById<ListView>(R.id.deckList).apply {
            adapter = deckList
            setOnItemClickListener { _, _, position, _ -> model.select(deckList.rows[position]) }
        }
        findViewById<Button>(R.id.newDeck).setOnClickListener { newDeckDialog() }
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
        val tabs = findViewById<com.google.android.material.tabs.TabLayout>(R.id.deckTabs)
        tabs.addTab(tabs.newTab().setText(getString(R.string.deck_builder_tab_add)))
        tabs.addTab(tabs.newTab().setText(getString(R.string.deck_builder_tab_deck)))
        tabs.getTabAt(model.editorTab)?.select()
        tabs.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) { model.editorTab = tab.position; refresh() }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
        })
        findViewById<Button>(R.id.backToFormats).setOnClickListener { model.select(null) }
        findViewById<Button>(R.id.exitDeckBuilder).setOnClickListener { if (model.busy.value != true) finish() }
        findViewById<EditText>(R.id.deckSearch).doAfterTextChanged { refresh() }
        findViewById<Button>(R.id.deckFilters).setOnClickListener { showCardFilters() }
        model.selected.observe(this) { refresh() }
        model.decks.observe(this) { refresh() }
        model.catalog.observe(this) { refresh() }
        model.busy.observe(this) { refresh() }
        model.message.observe(this) { findViewById<TextView>(R.id.deckMessage).text = it }
        lifecycleScope.launch {
            val store = CollectionSync.account(Session.uid())
            store.load()
            store.updates.collect { owned = it.counts; refresh() }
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
    /** Un único diálogo para elegir formato, con una línea corta por formato. */
    private fun newDeckDialog() {
        if (!model.ready || model.busy.value == true) return
        val formats = listOf(DeckFormat.CORE to R.string.deck_builder_format_core_hint, DeckFormat.INFINITY to R.string.deck_builder_format_infinity_hint,
            DeckFormat.COCONUT to R.string.deck_builder_format_coconut_hint, DeckFormat.CUSTOM to R.string.deck_builder_format_custom_hint)
        val labels = formats.map { (format, hint) ->
            android.text.SpannableStringBuilder(format.label).apply {
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, 0)
                append("\n").append(getString(hint))
            }
        }
        AlertDialog.Builder(this).setTitle(getString(R.string.deck_builder_elige_el_formato))
            .setItems(labels.toTypedArray<CharSequence>()) { _, index ->
                when (val format = formats[index].first) { DeckFormat.COCONUT -> chooseCommander(); else -> chooseInks(format) }
            }.setNegativeButton(getString(R.string.common_cancelar), null).show()
    }
    private fun inkLabel(ink: String) = getString(when (ink) {
        "Amber" -> R.string.common_ambar; "Amethyst" -> R.string.common_amatista; "Emerald" -> R.string.common_esmeralda
        "Ruby" -> R.string.common_rubi; "Sapphire" -> R.string.common_zafiro; else -> R.string.common_acero
    })
    private fun typeLabel(type: String) = when (type) {
        "Character" -> getString(R.string.common_personaje); "Action" -> getString(R.string.common_accion)
        "Item" -> getString(R.string.common_objeto); "Location" -> getString(R.string.common_lugar)
        "" -> getString(R.string.common_sin_tipo); else -> type
    }
    private fun ownedCount(id: Int) = (owned["${id}_normal"] ?: 0) + (owned["${id}_foil"] ?: 0)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun refresh() {
        if (!::adapter.isInitialized) return
        val deck = model.selected.value
        val busy = model.busy.value == true
        back.isEnabled = deck != null || busy
        findViewById<View>(R.id.deckHome).visibility = if (deck == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.exitDeckBuilder).visibility = if (deck == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.deckEditor).visibility = if (deck == null) View.GONE else View.VISIBLE
        for (id in listOf(R.id.newDeck, R.id.manageDeck, R.id.backToFormats, R.id.exitDeckBuilder))
            findViewById<View>(id).isEnabled = model.ready && !busy
        findViewById<TextView>(R.id.deckDataDate).text = getString(R.string.deck_builder_legality_date, model.catalog.value?.generatedOn ?: "…")
        if (deck == null) {
            deckList.rows = model.decks.value.orEmpty().sortedBy { it.name.lowercase() }
            deckList.notifyDataSetChanged()
            findViewById<View>(R.id.decksEmpty).visibility = if (model.ready && deckList.rows.isEmpty()) View.VISIBLE else View.GONE
            return
        }
        filterInks = filterInks.intersect(availableFilterInks(deck))
        filterSets = filterSets.intersect(model.catalog.value?.legalSets(deck.format, model.today).orEmpty())
        val catalog = model.byId
        findViewById<TextView>(R.id.deckTitle).text = getString(R.string.deck_builder_texto, deck.name, deck.format.label)
        val errors = DeckRules.errors(deck, catalog, model.today, commanders = model.commanders)
        val entries = DeckStats.entries(deck, catalog)
        val total = entries.sumOf { it.quantity }
        val inks = entries.flatMap { it.card.card.colors }.toSet()
        val size = if (deck.format == DeckFormat.CUSTOM) getString(R.string.deck_builder_status_free, total, inks.size)
            else getString(R.string.deck_builder_status_size, total, inks.size, if (deck.format == DeckFormat.COCONUT) 3 else 2)
        findViewById<TextView>(R.id.deckStatus).text = size + " · " +
            if (errors.isEmpty()) getString(R.string.deck_builder_status_ok) else resources.getQuantityString(R.plurals.deck_builder_status_warnings, errors.size, errors.size)
        findViewById<Button>(R.id.deckCommander).apply {
            visibility = if (deck.format == DeckFormat.COCONUT) View.VISIBLE else View.GONE
            text = getString(R.string.deck_builder_commander, model.commanders[deck.commanderId]?.name ?: getString(R.string.deck_builder_unknown))
            setOnClickListener { model.commanders[deck.commanderId]?.let { commanderDetails(it, false) } }
        }
        findViewById<CheckBox>(R.id.deckActive).apply {
            setOnCheckedChangeListener(null)
            isChecked = deck.active
            isEnabled = model.ready && !busy
            // Si no se puede guardar (sin conexión), la casilla vuelve a su estado real.
            setOnCheckedChangeListener { _, checked -> model.setActive(checked); if (model.busy.value != true) refresh() }
        }
        findViewById<com.google.android.material.tabs.TabLayout>(R.id.deckTabs).getTabAt(1)?.setText(getString(R.string.deck_builder_tab_deck_count, total))
        val adding = model.editorTab == 0
        findViewById<View>(R.id.deckAddPanel).visibility = if (adding) View.VISIBLE else View.GONE
        findViewById<View>(R.id.deckSummaryPanel).visibility = if (adding) View.GONE else View.VISIBLE
        if (!adding) { renderSummary(deck, entries, errors); return }
        val query = normalize(findViewById<EditText>(R.id.deckSearch).text.toString())
        findViewById<Button>(R.id.deckFilters).text = if (filterInks.isEmpty() && filterSets.isEmpty() && filterRarities.isEmpty()) getString(R.string.common_filtros) else getString(R.string.common_filters_count, filterInks.size + filterSets.size + filterRarities.size)
        adapter.rows = model.catalog.value?.cards.orEmpty().filter {
            val included = (deck.counts[it.card.id] ?: 0) > 0
            (included || (it.legal(deck.format, model.today) && (deck.selectedInks.isEmpty() || deck.selectedInks.containsAll(it.card.colors)))) &&
                query.split(" ").all { part -> part in it.card.search } && (filterInks.isEmpty() || it.card.colors.any { color -> color in filterInks }) &&
                (filterSets.isEmpty() || it.card.set in filterSets) && (filterRarities.isEmpty() || it.card.rarity in filterRarities)
        }
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.deckEmpty).apply {
            visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
            text = getString(R.string.deck_builder_no_hay_cartas_con_estos)
        }
    }

    /** Pestaña «Mi mazo»: avisos, estadísticas, lo que falta de tu colección y la lista por coste. */
    private fun renderSummary(deck: SavedDeck, entries: List<DeckEntry>, errors: List<String>) {
        val box = findViewById<LinearLayout>(R.id.deckSummaryContent)
        box.removeAllViews()
        fun heading(text: String) = box.addView(TextView(this).apply {
            this.text = text; textSize = 17f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.ink_heading)); setPadding(0, dp(14), 0, dp(4))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        fun line(text: CharSequence, muted: Boolean = false) = TextView(this).apply {
            this.text = text; textSize = 14f; setTextColor(getColor(if (muted) R.color.ink_muted else R.color.white))
        }.also { box.addView(it) }
        if (entries.isEmpty()) { line(getString(R.string.deck_builder_summary_empty)); return }

        heading(getString(R.string.deck_builder_section_rules))
        if (errors.isEmpty()) line(getString(R.string.deck_builder_rules_ok)) else errors.forEach { line("⚠ $it") }

        val stats = DeckStats.summary(entries)
        heading(getString(R.string.deck_builder_section_curve))
        val highest = stats.curve.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val chart = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.BOTTOM }
        for ((cost, count) in stats.curve) {
            chart.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.BOTTOM
                contentDescription = getString(R.string.deck_builder_curve_desc, if (cost == DeckStats.CURVE_MAX) "${cost}+" else "$cost", count)
                addView(TextView(this@DeckBuilder).apply { text = if (count > 0) "$count" else ""; textSize = 12f; setTextColor(getColor(R.color.white)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
                addView(View(this@DeckBuilder).apply { setBackgroundColor(getColor(R.color.ink_heading)) },
                    LinearLayout.LayoutParams(dp(22), (dp(90) * count / highest).coerceAtLeast(if (count > 0) dp(3) else 0)))
                addView(TextView(this@DeckBuilder).apply { text = if (cost == DeckStats.CURVE_MAX) "${cost}+" else "$cost"; textSize = 12f; setTextColor(getColor(R.color.ink_muted)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))

        heading(getString(R.string.deck_builder_section_details))
        line(getString(R.string.deck_builder_inkwell, stats.inkable, stats.uninkable))
        line(stats.byType.entries.sortedByDescending { it.value }.joinToString(" · ") { "${typeLabel(it.key)} ${it.value}" })
        line(stats.byInk.entries.sortedByDescending { it.value }.joinToString(" · ") { "${inkLabel(it.key)} ${it.value}" })

        heading(getString(R.string.deck_builder_section_collection))
        val needs = DeckStats.needs(entries, model.catalog.value?.cards.orEmpty(), owned)
        val missing = needs.filter { it.missing > 0 }
        if (missing.isEmpty()) line(getString(R.string.deck_builder_have_all))
        else {
            line(resources.getQuantityString(R.plurals.deck_builder_missing_total, DeckStats.missing(needs), DeckStats.missing(needs), missing.size))
            missing.forEach { line(getString(R.string.deck_builder_missing_line, it.missing, it.name, it.owned), muted = true) }
            box.addView(Button(this).apply {
                text = getString(R.string.deck_builder_add_missing_wishlist)
                setOnClickListener { model.addToWishlist(missing.flatMap { it.cardIds }) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
        line(getString(R.string.deck_builder_collection_note), muted = true)

        val missingByName = needs.associate { it.name to it.missing }
        for ((cost, group) in DeckStats.byCost(entries)) {
            heading(if (cost == null) getString(R.string.deck_builder_cost_unknown, group.sumOf { it.quantity })
                else getString(R.string.deck_builder_cost_group, cost, group.sumOf { it.quantity }))
            group.forEach { entry ->
                val lack = missingByName[entry.card.card.name] ?: 0
                line(getString(R.string.deck_builder_deck_line, entry.quantity, entry.card.card.name) +
                    if (lack > 0) getString(R.string.deck_builder_deck_line_missing, lack) else "").apply {
                    setPadding(0, dp(6), 0, dp(6))
                    setOnClickListener { quantities(entry.card) }
                    setOnLongClickListener { preview(entry.card); true }
                    background = android.util.TypedValue().let { value -> theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true); getDrawable(value.resourceId) }
                }
            }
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
            val view = convertView ?: LayoutInflater.from(this@DeckBuilder).inflate(R.layout.item_deck_card, parent, false)
            val deckCard = rows[position]
            val card = deckCard.card
            val quantity = model.selected.value?.counts?.get(card.id) ?: 0
            val busy = model.busy.value == true
            view.findViewById<TextView>(R.id.cardName).text = card.name
            view.findViewById<TextView>(R.id.cardOwned).text = getString(R.string.deck_builder_owned, ownedCount(card.id))
            view.findViewById<TextView>(R.id.cardCount).text = quantity.toString()
            view.findViewById<TextView>(R.id.cardBadge).apply { text = "×$quantity"; visibility = if (quantity > 0) View.VISIBLE else View.GONE }
            view.setBackgroundResource(if (quantity > 0) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            view.findViewById<Button>(R.id.cardMinus).apply {
                isEnabled = !busy && quantity > 0
                contentDescription = getString(R.string.deck_builder_remove_desc, card.name)
                setOnClickListener { model.change(card.id, -1) }
            }
            view.findViewById<Button>(R.id.cardPlus).apply {
                isEnabled = !busy
                contentDescription = getString(R.string.deck_builder_add_desc, card.name)
                setOnClickListener { model.change(card.id, 1) }
            }
            view.findViewById<ImageView>(R.id.cardImage).apply {
                contentDescription = getString(R.string.coincidencias_ampliar_carta) + ": " + card.name
                setOnClickListener { preview(deckCard) }
                load(card.image) { placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            }
            return view
        }
    }

    private inner class DeckListAdapter : BaseAdapter() {
        var rows = emptyList<SavedDeck>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(this@DeckBuilder).inflate(R.layout.item_deck_row, parent, false)
            val deck = rows[position]
            val entries = DeckStats.entries(deck, model.byId)
            val total = entries.sumOf { it.quantity }
            val errors = DeckRules.errors(deck, model.byId, model.today, commanders = model.commanders)
            val missing = DeckStats.missing(DeckStats.needs(entries, model.catalog.value?.cards.orEmpty(), owned))
            view.findViewById<TextView>(R.id.deckRowName).text = if (deck.active) getString(R.string.deck_builder_row_active, deck.name) else deck.name
            view.findViewById<TextView>(R.id.deckRowDetail).text = getString(R.string.deck_builder_row_detail, deck.format.label, total,
                deck.selectedInks.joinToString(" / ") { inkLabel(it) })
            view.findViewById<TextView>(R.id.deckRowStatus).text = listOf(
                if (errors.isEmpty()) getString(R.string.deck_builder_status_ok) else resources.getQuantityString(R.plurals.deck_builder_status_warnings, errors.size, errors.size),
                if (missing == 0) getString(R.string.deck_builder_row_have_all) else resources.getQuantityString(R.plurals.deck_builder_row_missing, missing, missing)
            ).joinToString(" · ")
            return view
        }
    }
}
