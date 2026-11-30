package com.manuelperez.inkshare

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import coil.load

class Sales : AppCompatActivity() {
    private val model: SalesViewModel by viewModels()
    private lateinit var adapter: WishesAdapter
    private var selection = SalesFilters()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_sales); applyInsets()
        selection = SalesFilters(CardFilters(
            savedInstanceState?.getStringArrayList("colors")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("sets")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("types")?.toSet().orEmpty(),
            savedInstanceState?.getStringArrayList("rarities")?.toSet().orEmpty()),
            savedInstanceState?.getIntegerArrayList("quantities")?.toSet().orEmpty())
        findViewById<TextView>(R.id.salesTitle).text = if (model.readOnly) getString(R.string.sales_cartas_a_la_venta_de, model.ownerName) else getString(R.string.sales_salestitle)
        adapter = WishesAdapter()
        findViewById<GridView>(R.id.salesCards).apply {
            adapter = this@Sales.adapter
            setOnItemClickListener { _, _, p, _ -> val card = this@Sales.adapter.rows[p]; if (model.readOnly) preview(card) else editSale(card) }
            setOnItemLongClickListener { _, _, p, _ -> preview(this@Sales.adapter.rows[p]); true }
        }
        findViewById<EditText>(R.id.salesSearch).doAfterTextChanged { refresh() }
        // También en las ventas de un amigo: por defecto se ve su colección y la casilla filtra lo que vende.
        findViewById<CheckBox>(R.id.salesOnly).apply {
            setOnCheckedChangeListener { _, _ -> refresh() }
        }
        findViewById<Button>(R.id.salesFilters).setOnClickListener { filters() }
        findViewById<Button>(R.id.salesBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.salesMatches).apply {
            visibility = if (model.readOnly) View.GONE else View.VISIBLE
            setOnClickListener {
                val intent = android.content.Intent(this@Sales, Coincidencias::class.java)
                // Solo se pasan las ventas si ya están sincronizadas; si no, la pantalla las lee.
                if (model.editable.value == true) intent.putExtra("mySales", model.wanted.value.orEmpty().toIntArray())
                startActivity(intent)
            }
        }
        model.cards.observe(this) { refresh() }; model.wanted.observe(this) { refresh() }; model.offers.observe(this) { refresh() }
        model.status.observe(this) { updateStatus() }
        model.countStatus.observe(this) { updateStatus() }
        model.counts.observe(this) { refresh() }
        model.editable.observe(this) { adapter.notifyDataSetChanged() }
    }
    override fun onStart() { super.onStart(); if (::adapter.isInitialized) model.start() }
    override fun onStop() { if (::adapter.isInitialized) model.stop(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("colors", ArrayList(selection.cards.colors))
        outState.putStringArrayList("sets", ArrayList(selection.cards.sets))
        outState.putStringArrayList("types", ArrayList(selection.cards.types))
        outState.putStringArrayList("rarities", ArrayList(selection.cards.rarities))
        outState.putIntegerArrayList("quantities", ArrayList(selection.quantities))
        super.onSaveInstanceState(outState)
    }
    private fun refresh() {
        val wanted = model.wanted.value.orEmpty()
        val query = normalize(findViewById<EditText>(R.id.salesSearch).text.toString())
        val only = findViewById<CheckBox>(R.id.salesOnly).isChecked
        // Solo las cartas de la colección de quien se mira (tuya o de tu amigo) y las que estén en venta.
        // El filtro de cantidad usa las copias de la colección: normal + foil.
        adapter.rows = model.cards.value.orEmpty().filter { card ->
            val owned = model.total(card.id) ?: 0L
            (card.id in wanted || (!only && owned > 0)) && query.split(" ").all { it in card.search } &&
                selection.matches(card, owned)
        }
        adapter.notifyDataSetChanged()
        // Contador corto en una línea para no quitar sitio a la casilla ni empujar las cartas.
        val copies = getString(R.string.sales_copies, wanted.sumOf { model.saleTotal(it) ?: 0L })
        findViewById<TextView>(R.id.salesCount).text = getString(R.string.sales_count_short, wanted.size, copies)
        findViewById<Button>(R.id.salesFilters).text = if (selection.count == 0) getString(R.string.common_filtros) else getString(R.string.common_filters_count, selection.count)
        findViewById<TextView>(R.id.salesEmpty).visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
    }
    private val quietTexts by lazy { listOf(R.string.sales_vm_cargando_cartas_a_la_venta, R.string.sales_vm_cargando_cantidades_de_la_coleccion,
        R.string.sales_vm_cantidades_de_la_coleccion_normal, R.string.sales_vm_cartas_a_la_venta_compartidas,
        R.string.sales_vm_cartas_a_la_venta_sincronizadas).map { getString(it) } }
    /** Solo se muestran avisos (sin conexión, cambios pendientes, errores), no los estados normales. */
    private fun updateStatus() {
        val notices = listOf(model.status.value, model.countStatus.value).filterNot { CollectionHeader.quiet(it, quietTexts) }
        findViewById<TextView>(R.id.salesStatus).apply {
            text = notices.joinToString("\n")
            visibility = if (notices.isEmpty()) View.GONE else View.VISIBLE
        }
    }
    private fun quantities(card: LorcanaCard): String = if (model.total(card.id) == null) getString(R.string.sales_cantidades_no_disponibles) else
        getString(R.string.sales_coleccion_normal_foil_total, model.count(card.id, false), model.count(card.id, true), model.total(card.id))
    private fun editSale(card: LorcanaCard) {
        if (model.editable.value != true) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        box.addView(TextView(this).apply { text = quantities(card) + getString(R.string.sales_indica_solo_las_copias_que) })
        fun input(label: String, value: Int): EditText {
            box.addView(TextView(this).apply { text = label })
            return EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(value.toString()); box.addView(this) }
        }
        val offer = model.offers.value?.get(card.id)
        val normal = input(getString(R.string.sales_normales_a_la_venta), offer?.first ?: 0)
        val foil = input(getString(R.string.sales_foil_a_la_venta), offer?.second ?: 0)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(box)
            .setPositiveButton(getString(R.string.common_guardar), null).setNegativeButton(getString(R.string.common_cancelar), null)
            .setNeutralButton(getString(R.string.sales_quitar_de_ventas)) { _, _ -> model.setSale(card, 0, 0) }.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = normal.text.toString().toIntOrNull(); val f = foil.text.toString().toIntOrNull()
                if (n == null || f == null || n !in 0..9999 || f !in 0..9999) {
                    Toast.makeText(this, getString(R.string.sales_introduce_cantidades_entre_0_y), Toast.LENGTH_LONG).show()
                } else { model.setSale(card, n, f); dialog.dismiss() }
            }
        }
        dialog.show()
    }
    private fun filters() {
        val cards = model.cards.value.orEmpty()
        val colors = selection.cards.colors.toMutableSet()
        val sets = selection.cards.sets.toMutableSet()
        val types = selection.cards.types.toMutableSet()
        val rarities = selection.cards.rarities.toMutableSet()
        val amounts = selection.quantities.map { it.toString() }.toMutableSet()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        box.addView(TextView(this).apply { text = getString(R.string.sales_puedes_marcar_varias_opciones_sin); setTextColor(android.graphics.Color.WHITE) })
        fun group(title: String, choices: List<Pair<String, String>>, selected: MutableSet<String>) {
            box.addView(TextView(this).apply { text = title; textSize = 18f; setTextColor(android.graphics.Color.WHITE); setPadding(0, 24, 0, 8) })
            choices.forEach { (key, label) -> box.addView(CheckBox(this).apply {
                text = label; setTextColor(android.graphics.Color.WHITE)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = key in selected
                setOnCheckedChangeListener { _, checked -> if (checked) selected.add(key) else selected.remove(key) }
            }) }
        }
        group(getString(R.string.sales_cantidad), listOf("1" to getString(R.string.sales_filter_one), "2" to getString(R.string.sales_filter_two), "3" to getString(R.string.sales_filter_three), "4" to getString(R.string.sales_filter_four)), amounts)
        group(getString(R.string.common_rareza), CardRarity.options(cards), rarities)
        group(getString(R.string.common_tinta), listOf("Amber" to getString(R.string.common_ambar), "Amethyst" to getString(R.string.common_amatista), "Emerald" to getString(R.string.common_esmeralda), "Ruby" to getString(R.string.common_rubi), "Sapphire" to getString(R.string.common_zafiro), "Steel" to getString(R.string.common_acero), "" to getString(R.string.common_sin_tinta)), colors)
        val typeLabels = mapOf("Character" to getString(R.string.common_personaje), "Action" to getString(R.string.common_accion), "Item" to getString(R.string.common_objeto), "Location" to getString(R.string.common_lugar), "" to getString(R.string.common_sin_tipo))
        group(getString(R.string.common_tipo), cards.map { it.type }.distinct().sorted().map { it to (typeLabels[it] ?: it) }, types)
        group(getString(R.string.common_coleccion), cards.distinctBy { it.set }.sortedWith(compareBy<LorcanaCard> { it.set.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.set }).map { it.set to getString(R.string.sales_texto, it.set, it.setName) }, sets)
        AlertDialog.Builder(this).setTitle(getString(R.string.sales_filtros_de_ventas))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(getString(R.string.common_aplicar)) { _, _ ->
                selection = SalesFilters(CardFilters(colors.toSet(), sets.toSet(), types.toSet(), rarities.toSet()), amounts.map { it.toInt() }.toSet()); refresh()
            }.setNeutralButton(getString(R.string.common_quitar_filtros)) { _, _ -> selection = SalesFilters(); refresh() }
            .setNegativeButton(getString(R.string.common_cancelar), null).show()
    }
    private fun preview(card: LorcanaCard) {
        val view = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        val countsObserver = androidx.lifecycle.Observer<Map<String, Int>?> {
            view.findViewById<TextView>(R.id.largeCardDetails).text = getString(R.string.sales_pellizca_para_ampliar, card.identifier, card.setName, quantities(card), model.saleLabel(card.id))
        }
        model.counts.observe(this, countsObserver)
        val loading = view.findViewById<TextView>(R.id.largeCardStatus)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(view).setPositiveButton(getString(R.string.common_cerrar), null).create()
        dialog.show()
        val root = findViewById<View>(R.id.main)
        dialog.window?.setLayout((root.width * .95).toInt(), (root.height * .9).toInt())
        val request = view.findViewById<ImageView>(R.id.largeCardImage).load(card.fullImage) {
            size(coil.size.Size.ORIGINAL)
            listener(onSuccess = { _, _ -> loading.visibility = View.GONE }, onError = { _, _ -> loading.text = getString(R.string.sales_no_se_pudo_cargar_la) })
        }
        dialog.setOnDismissListener { request.dispose(); model.counts.removeObserver(countsObserver) }
    }
    private inner class WishesAdapter : BaseAdapter() {
        var rows = emptyList<LorcanaCard>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_card_tile, parent, false)
            val card = rows[position]
            val onSale = card.id in model.wanted.value.orEmpty()
            val offer = model.offers.value?.get(card.id)
            view.setBackgroundResource(if (onSale) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            view.findViewById<TextView>(R.id.cardName).text = card.name
            view.findViewById<TextView>(R.id.cardCounts).text = CollectionTile.sale(onSale, offer?.first, offer?.second)
            val owned = model.total(card.id)
            view.findViewById<TextView>(R.id.cardExtras).apply {
                text = owned?.let { getString(if (model.readOnly) R.string.sales_tile_owned_friend else R.string.sales_tile_owned, it) }.orEmpty()
                visibility = if (owned == null) View.GONE else View.VISIBLE
            }
            view.contentDescription = listOf(card.name, card.identifier, view.findViewById<TextView>(R.id.cardCounts).text,
                view.findViewById<TextView>(R.id.cardExtras).text).filter { it.isNotEmpty() }.joinToString(", ")
            view.findViewById<ImageView>(R.id.cardImage).load(card.image) { crossfade(true); placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return view
        }
    }
}
