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
        findViewById<TextView>(R.id.salesTitle).text = if (model.readOnly) "Cartas a la venta de @${model.ownerName}" else "Mis cartas a la venta"
        adapter = WishesAdapter()
        findViewById<ListView>(R.id.salesCards).apply {
            adapter = this@Sales.adapter
            setOnItemClickListener { _, _, p, _ -> val card = this@Sales.adapter.rows[p]; if (model.readOnly) preview(card) else editSale(card) }
            setOnItemLongClickListener { _, _, p, _ -> preview(this@Sales.adapter.rows[p]); true }
        }
        findViewById<EditText>(R.id.salesSearch).doAfterTextChanged { refresh() }
        findViewById<CheckBox>(R.id.salesOnly).apply {
            visibility = if (model.readOnly) View.GONE else View.VISIBLE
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
        val only = model.readOnly || findViewById<CheckBox>(R.id.salesOnly).isChecked
        adapter.rows = model.cards.value.orEmpty().filter { card ->
            (!only || card.id in wanted) && query.split(" ").all { it in card.search } &&
                selection.matches(card, model.saleTotal(card.id))
        }
        adapter.notifyDataSetChanged()
        val unspecified = wanted.count { model.saleTotal(it) == null }
        val copies = "${wanted.sumOf { model.saleTotal(it) ?: 0L }} copias en venta" +
            if (unspecified > 0) " · $unspecified anuncios sin cantidad" else ""
        findViewById<TextView>(R.id.salesCount).text = "${wanted.size} cartas distintas en venta · $copies · ${adapter.rows.size} resultados"
        findViewById<Button>(R.id.salesFilters).text = if (selection.count == 0) "Filtros" else "Filtros (${selection.count})"
        findViewById<TextView>(R.id.salesEmpty).visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
    }
    private fun updateStatus() {
        findViewById<TextView>(R.id.salesStatus).text = model.status.value.orEmpty() + "\n" + model.countStatus.value.orEmpty()
    }
    private fun quantities(card: LorcanaCard): String = if (model.total(card.id) == null) "Cantidades no disponibles" else
        "Colección — Normal: ${model.count(card.id, false)} · Foil: ${model.count(card.id, true)} · Total: ${model.total(card.id)}"
    private fun editSale(card: LorcanaCard) {
        if (model.editable.value != true) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        box.addView(TextView(this).apply { text = quantities(card) + "\nIndica solo las copias que vendes. Tu colección no se modifica." })
        fun input(label: String, value: Int): EditText {
            box.addView(TextView(this).apply { text = label })
            return EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(value.toString()); box.addView(this) }
        }
        val offer = model.offers.value?.get(card.id)
        val normal = input("Normales a la venta", offer?.first ?: 0)
        val foil = input("Foil a la venta", offer?.second ?: 0)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(box)
            .setPositiveButton("Guardar", null).setNegativeButton("Cancelar", null)
            .setNeutralButton("Quitar de ventas") { _, _ -> model.setSale(card, 0, 0) }.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = normal.text.toString().toIntOrNull(); val f = foil.text.toString().toIntOrNull()
                if (n == null || f == null || n !in 0..9999 || f !in 0..9999) {
                    Toast.makeText(this, "Introduce cantidades entre 0 y 9999.", Toast.LENGTH_LONG).show()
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
        box.addView(TextView(this).apply { text = "Puedes marcar varias opciones. Sin marcar = todas. Cantidad = normal + foil a la venta. Los anuncios antiguos sin cantidad no coinciden con este filtro."; setTextColor(android.graphics.Color.WHITE) })
        fun group(title: String, choices: List<Pair<String, String>>, selected: MutableSet<String>) {
            box.addView(TextView(this).apply { text = title; textSize = 18f; setTextColor(android.graphics.Color.WHITE); setPadding(0, 24, 0, 8) })
            choices.forEach { (key, label) -> box.addView(CheckBox(this).apply {
                text = label; setTextColor(android.graphics.Color.WHITE)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = key in selected
                setOnCheckedChangeListener { _, checked -> if (checked) selected.add(key) else selected.remove(key) }
            }) }
        }
        group("Cantidad", listOf("1" to "1 copia", "2" to "2 copias", "3" to "3 copias", "4" to "4+ copias"), amounts)
        group("Rareza", CardRarity.options(cards), rarities)
        group("Tinta", listOf("Amber" to "Ámbar", "Amethyst" to "Amatista", "Emerald" to "Esmeralda", "Ruby" to "Rubí", "Sapphire" to "Zafiro", "Steel" to "Acero", "" to "Sin tinta"), colors)
        val typeLabels = mapOf("Character" to "Personaje", "Action" to "Acción", "Item" to "Objeto", "Location" to "Lugar", "" to "Sin tipo")
        group("Tipo", cards.map { it.type }.distinct().sorted().map { it to (typeLabels[it] ?: it) }, types)
        group("Colección", cards.distinctBy { it.set }.sortedWith(compareBy<LorcanaCard> { it.set.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.set }).map { it.set to "${it.set} · ${it.setName}" }, sets)
        AlertDialog.Builder(this).setTitle("Filtros de ventas")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Aplicar") { _, _ ->
                selection = SalesFilters(CardFilters(colors.toSet(), sets.toSet(), types.toSet(), rarities.toSet()), amounts.map { it.toInt() }.toSet()); refresh()
            }.setNeutralButton("Quitar filtros") { _, _ -> selection = SalesFilters(); refresh() }
            .setNegativeButton("Cancelar", null).show()
    }
    private fun preview(card: LorcanaCard) {
        val view = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        val countsObserver = androidx.lifecycle.Observer<Map<String, Int>?> {
            view.findViewById<TextView>(R.id.largeCardDetails).text = "${card.identifier} · ${card.setName}\n${quantities(card)}\n${model.saleLabel(card.id)}\nPellizca para ampliar"
        }
        model.counts.observe(this, countsObserver)
        val loading = view.findViewById<TextView>(R.id.largeCardStatus)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(view).setPositiveButton("Cerrar", null).create()
        dialog.show()
        val root = findViewById<View>(R.id.main)
        dialog.window?.setLayout((root.width * .95).toInt(), (root.height * .9).toInt())
        val request = view.findViewById<ImageView>(R.id.largeCardImage).load(card.fullImage) {
            size(coil.size.Size.ORIGINAL)
            listener(onSuccess = { _, _ -> loading.visibility = View.GONE }, onError = { _, _ -> loading.text = "No se pudo cargar la imagen." })
        }
        dialog.setOnDismissListener { request.dispose(); model.counts.removeObserver(countsObserver) }
    }
    private inner class WishesAdapter : BaseAdapter() {
        var rows = emptyList<LorcanaCard>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.row_card, parent, false)
            val card = rows[position]
            val marked = card.id in model.wanted.value.orEmpty()
            val playset = (model.total(card.id) ?: 0L) >= 4
            view.setBackgroundResource(if (playset) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            view.findViewById<TextView>(R.id.cardName).text = card.name
            view.findViewById<TextView>(R.id.cardIdentifier).text = "${card.identifier} · ${card.setName}"
            view.findViewById<TextView>(R.id.cardCounts).text = model.saleLabel(card.id) + "\n" + quantities(card)
            view.findViewById<TextView>(R.id.cardRowHint).text = if (model.readOnly) "Toca para ampliar" else "Toca para editar cantidades · Mantén para ampliar"
            if (playset) view.findViewById<TextView>(R.id.cardRowHint).text = "Playset completo · " + view.findViewById<TextView>(R.id.cardRowHint).text
            view.findViewById<ImageView>(R.id.cardImage).load(card.image) { placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return view
        }
    }
}
