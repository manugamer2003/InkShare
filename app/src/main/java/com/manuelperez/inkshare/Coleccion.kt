package com.manuelperez.inkshare

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import coil.load

class Coleccion : AppCompatActivity() {
    private val model: CollectionViewModel by viewModels()
    private val loans: LoansViewModel by viewModels()
    private val activeDecks: ActiveDecks by viewModels()
    private lateinit var adapter: CardsAdapter
    private var filters = CardFilters()
    private var filtersExpanded = false
    private var candidateDialog: AlertDialog? = null
    private val gallery = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(model::scan) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge()
        setContentView(R.layout.activity_coleccion)
        applyInsets()
        findViewById<Button>(R.id.openProgress).apply {
            visibility = if (model.readOnly) View.GONE else View.VISIBLE
            setOnClickListener { startActivity(android.content.Intent(this@Coleccion, Progreso::class.java)) }
        }
        findViewById<Button>(R.id.openDeckBuilder).apply {
            visibility = if (model.readOnly) View.GONE else View.VISIBLE
            setOnClickListener { startActivity(android.content.Intent(this@Coleccion, DeckBuilder::class.java)) }
        }
        if (model.readOnly) {
            findViewById<TextView>(R.id.collectionTitle).text = getString(R.string.coleccion_coleccion_de, model.ownerName)
            findViewById<View>(R.id.scanCamera).visibility = View.GONE
            findViewById<View>(R.id.scanGallery).visibility = View.GONE
            findViewById<CheckBox>(R.id.onlyOwned).apply { isChecked = true; visibility = View.GONE }
            findViewById<TextView>(R.id.empty).text = getString(R.string.coleccion_no_hay_cartas_para_mostrar)
        }
        filters = CardFilters(
            savedInstanceState?.getStringArrayList("filterColors")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("filterSets")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("filterTypes")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("filterRarities")?.toSet().orEmpty()
        )
        filtersExpanded = savedInstanceState?.getBoolean("filtersExpanded") ?: false
        adapter = CardsAdapter()
        findViewById<Button>(R.id.toggleFilters).setOnClickListener {
            filtersExpanded = !filtersExpanded
            updateFilterHeader()
        }
        findViewById<Button>(R.id.clearFilters).setOnClickListener {
            filters = CardFilters()
            buildFilterOptions()
            refresh()
        }
        updateFilterHeader()
        findViewById<GridView>(R.id.cardList).apply {
            adapter = this@Coleccion.adapter
            setOnItemClickListener { _, _, position, _ -> edit(this@Coleccion.adapter.rows[position]) }
            setOnItemLongClickListener { _, _, position, _ ->
                showLargeCard(this@Coleccion.adapter.rows[position])
                true
            }
        }
        findViewById<EditText>(R.id.search).doAfterTextChanged { refresh() }
        findViewById<CheckBox>(R.id.onlyOwned).setOnCheckedChangeListener { _, _ -> refresh() }
        findViewById<Button>(R.id.scanGallery).setOnClickListener { gallery.launch("image/*") }
        findViewById<Button>(R.id.scanCamera).setOnClickListener {
            startActivity(android.content.Intent(this, LiveScanner::class.java))
        }
        model.cards.observe(this) { buildFilterOptions(); refresh() }
        model.counts.observe(this) { refresh() }
        if (!model.readOnly) {
            loans.lentCounts.observe(this) { refresh() }
            activeDecks.start()
            activeDecks.usage.observe(this) { refresh() }
            activeDecks.status.observe(this) { refresh() }
        }
        model.message.observe(this) { notice(R.id.status, it) }
        model.syncStatus.observe(this) { notice(R.id.syncStatus, it) }
        model.busy.observe(this) { busy ->
            findViewById<ProgressBar>(R.id.progress).visibility = if (busy) View.VISIBLE else View.GONE
            val enabled = !busy && !model.cards.value.isNullOrEmpty()
            findViewById<Button>(R.id.scanCamera).isEnabled = enabled
            findViewById<Button>(R.id.scanGallery).isEnabled = enabled
        }
        model.candidates.observe(this) { matches ->
            if (matches != null && candidateDialog == null) {
                candidateDialog = AlertDialog.Builder(this).setTitle(getString(R.string.coleccion_confirma_nombre_y_edicion))
                    .setItems(matches.map { "${it.name}\n${it.identifier}" }.toTypedArray()) { _, which -> edit(matches[which]) }
                    .setNegativeButton(getString(R.string.common_cerrar), null).create().also { dialog ->
                        if (matches.isEmpty()) dialog.setMessage(getString(R.string.coleccion_no_se_encontraron_coincidencias_prueba))
                        dialog.setOnDismissListener { candidateDialog = null; if (!isChangingConfigurations) model.candidates.value = null }
                        dialog.show()
                    }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        if (::adapter.isInitialized && Session.ready()) model.openSharedView()
    }
    override fun onStop() {
        if (::adapter.isInitialized) model.closeSharedView()
        super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("filterColors", ArrayList(filters.colors))
        outState.putStringArrayList("filterSets", ArrayList(filters.sets))
        outState.putStringArrayList("filterTypes", ArrayList(filters.types))
        outState.putStringArrayList("filterRarities", ArrayList(filters.rarities))
        outState.putBoolean("filtersExpanded", filtersExpanded)
        super.onSaveInstanceState(outState)
    }
    private val quietTexts by lazy { CollectionHeader.quietTexts.map { getString(it) } }
    private fun notice(id: Int, text: String?) {
        findViewById<TextView>(id).apply {
            this.text = text
            visibility = if (CollectionHeader.quiet(text, quietTexts)) View.GONE else View.VISIBLE
        }
    }
    private fun updateFilterHeader() {
        findViewById<View>(R.id.filterPanel).visibility = if (filtersExpanded) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.toggleFilters).text =
            getString(if (filtersExpanded) R.string.coleccion_hide_filters else R.string.coleccion_show_filters) + if (filters.count > 0) " (${filters.count})" else ""
        findViewById<Button>(R.id.clearFilters).isEnabled = filters.count > 0
    }
    private fun buildFilterOptions() {
        val container = findViewById<LinearLayout>(R.id.filterOptions)
        container.removeAllViews()
        val cards = model.cards.value.orEmpty()
        fun group(title: String, options: List<Pair<String, String>>, selected: Set<String>, change: (Set<String>) -> Unit) {
            container.addView(TextView(this).apply {
                text = title
                textSize = 18f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
            val selection = selected.toMutableSet()
            options.forEach { (key, label) ->
                container.addView(CheckBox(this).apply {
                    text = label
                    minHeight = (48 * resources.displayMetrics.density).toInt()
                    isChecked = key in selected
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selection.add(key) else selection.remove(key)
                        change(selection.toSet())
                        refresh()
                    }
                })
            }
        }
        val colorLabels = mapOf("Amber" to getString(R.string.common_ambar), "Amethyst" to getString(R.string.common_amatista), "Emerald" to getString(R.string.common_esmeralda),
            "Ruby" to getString(R.string.common_rubi), "Sapphire" to getString(R.string.common_zafiro), "Steel" to getString(R.string.common_acero), "" to getString(R.string.coleccion_sin_color))
        val colors = cards.flatMap { it.colors.ifEmpty { setOf("") } }.distinct()
        group(getString(R.string.coleccion_colores), colors.sortedBy { colorLabels[it] ?: it }.map { it to (colorLabels[it] ?: it) }, filters.colors) {
            filters = filters.copy(colors = it)
        }
        val sets = cards.distinctBy { it.set }.sortedWith(compareBy<LorcanaCard> { it.set.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.set })
        group(getString(R.string.coleccion_colecciones), sets.map { it.set to getString(R.string.coleccion_texto, it.set, it.setName) }, filters.sets) {
            filters = filters.copy(sets = it)
        }
        val typeLabels = mapOf("Character" to getString(R.string.common_personaje), "Action" to getString(R.string.common_accion), "Item" to getString(R.string.common_objeto), "Location" to getString(R.string.common_lugar), "" to getString(R.string.common_sin_tipo))
        group(getString(R.string.coleccion_tipos_de_carta), cards.map { it.type }.distinct().sorted().map { it to (typeLabels[it] ?: it) }, filters.types) {
            filters = filters.copy(types = it)
        }
        group(getString(R.string.coleccion_rarezas), CardRarity.options(cards), filters.rarities) {
            filters = filters.copy(rarities = it)
        }
        updateFilterHeader()
    }
    private fun refresh() {
        if (!::adapter.isInitialized) return
        val query = normalize(findViewById<EditText>(R.id.search).text.toString())
        val onlyOwned = model.readOnly || findViewById<CheckBox>(R.id.onlyOwned).isChecked
        adapter.rows = model.cards.value.orEmpty().filter { card ->
            filters.matches(card) && query.split(" ").all { it in card.search } && (!onlyOwned || model.count(card, false) + model.count(card, true) > 0 || (!model.readOnly && listOf(false, true).any { (loans.lentCounts.value?.get(CollectionStore.key(card.id, it)) ?: 0) > 0 }))
        }
        adapter.notifyDataSetChanged()
        updateFilterHeader()
        findViewById<View>(R.id.empty).visibility = if (adapter.rows.isEmpty() && model.busy.value != true) View.VISIBLE else View.GONE
    }
    private fun edit(card: LorcanaCard) {
        if (model.readOnly) {
            showLargeCard(card)
            return
        }
        if (model.busy.value == true) return
        cardQuantityDialog(card, model, loans = loans)
    }
    private fun showLargeCard(card: LorcanaCard) {
        val content = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        val picture = content.findViewById<ImageView>(R.id.largeCardImage)
        val loading = content.findViewById<TextView>(R.id.largeCardStatus)
        val details = content.findViewById<TextView>(R.id.largeCardDetails)
        fun updateDetails() {
            details.text = getString(R.string.coleccion_pellizca_para_ampliar_doble_toque, card.identifier, card.setName, model.count(card, false), model.count(card, true)) +
                if (model.readOnly) "" else "\n" + deckUsageText(card.id, true)
        }
        val usageObserver = androidx.lifecycle.Observer<Map<Int, List<CardDeckUsage>>> { updateDetails() }
        val statusObserver = androidx.lifecycle.Observer<String> { updateDetails() }
        updateDetails()
        if (!model.readOnly) {
            activeDecks.usage.observe(this, usageObserver)
            activeDecks.status.observe(this, statusObserver)
        }
        picture.contentDescription = "${card.name}, ${card.identifier}"
        // Bound the scroll area to the current window, including split-screen devices.
        val root = findViewById<View>(R.id.main)
        val availableHeight = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        content.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (availableHeight * 0.70f).toInt())
        val builder = AlertDialog.Builder(this).setTitle(card.name).setView(content)
            .setPositiveButton(getString(R.string.common_cerrar), null)
        if (model.readOnly) builder.setNeutralButton(getString(R.string.coleccion_pedir_prestamo)) { _, _ ->
                startActivity(android.content.Intent(this, Prestamos::class.java)
                    .putExtra("collectionOwnerUid", intent.getStringExtra("collectionOwnerUid"))
                    .putExtra("collectionOwnerName", model.ownerName)
                    .putExtra("requestedCardId", card.id).putExtra("requestedCardName", card.name)
                    .putExtra("requestedCardIdentifier", card.identifier).putExtra("requestedFoil", model.count(card, false) == 0))
            }
        val dialog = builder.create()
        dialog.show()
        val availableWidth = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        dialog.window?.setLayout((availableWidth * 0.95f).toInt(), (availableHeight * 0.90f).toInt())
        val request = picture.load(card.fullImage) {
            size(coil.size.Size.ORIGINAL)
            crossfade(true)
            listener(
                onSuccess = { _, _ -> loading.visibility = View.GONE },
                onError = { _, _ -> loading.text = getString(R.string.coleccion_no_se_pudo_cargar_la) }
            )
        }
        dialog.setOnDismissListener {
            request.dispose()
            activeDecks.usage.removeObserver(usageObserver)
            activeDecks.status.removeObserver(statusObserver)
        }
    }
    private fun deckUsageText(cardId: Int, detailed: Boolean = false): String {
        val entries = activeDecks.usage.value?.get(cardId).orEmpty()
        val total = entries.sumOf { it.quantity.toLong() }
        val summary = getString(R.string.coleccion_en_mazos_activos, total) + if (detailed && entries.isNotEmpty())
            "\n" + entries.joinToString("\n") { "${it.name}: ${it.quantity} copias" } + getString(R.string.coleccion_sin_distinguir_normal_y_foil) else ""
        return summary + activeDecks.status.value.orEmpty().takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
    }
    private inner class CardsAdapter : BaseAdapter() {
        var rows: List<LorcanaCard> = emptyList()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id.toLong()
        override fun hasStableIds() = true
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView ?: LayoutInflater.from(this@Coleccion).inflate(R.layout.item_card_tile, parent, false)
            val card = rows[position]
            val normal = model.count(card, false); val foil = model.count(card, true)
            row.setBackgroundResource(if (normal.toLong() + foil.toLong() >= 4L) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            row.findViewById<TextView>(R.id.cardName).text = card.name
            row.findViewById<TextView>(R.id.cardCounts).text = CollectionTile.quantities(normal, foil, card.hasNormal, card.hasFoil)
            val extras = if (model.readOnly) "" else CollectionTile.extras(
                listOf(false, true).sumOf { loans.lentCounts.value?.get(CollectionStore.key(card.id, it)) ?: 0 },
                activeDecks.usage.value?.get(card.id).orEmpty().sumOf { it.quantity.toLong() })
            row.findViewById<TextView>(R.id.cardExtras).apply { text = extras; visibility = if (extras.isEmpty()) View.GONE else View.VISIBLE }
            row.contentDescription = listOf(card.name, card.identifier, row.findViewById<TextView>(R.id.cardCounts).text, extras)
                .filter { it.isNotEmpty() }.joinToString(", ")
            row.findViewById<ImageView>(R.id.cardImage).load(card.image) {
                crossfade(true)
                placeholder(R.drawable.home_collection)
                error(R.drawable.home_collection)
            }
            return row
        }
    }
}
