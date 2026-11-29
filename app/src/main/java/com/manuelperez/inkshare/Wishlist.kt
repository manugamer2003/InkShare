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

class Wishlist : AppCompatActivity() {
    private val model: WishlistViewModel by viewModels()
    private lateinit var adapter: WishesAdapter
    private var set = ""
    private var ink = ""
    private var type = ""
    private var rarity: String? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_wishlist); applyInsets()
        set = savedInstanceState?.getString("set").orEmpty()
        ink = savedInstanceState?.getString("ink").orEmpty()
        type = savedInstanceState?.getString("type").orEmpty()
        rarity = savedInstanceState?.getString("rarity")
        findViewById<TextView>(R.id.wishlistTitle).text = if (model.readOnly) "Wishlist de @${model.ownerName}" else "Mi Wishlist"
        adapter = WishesAdapter()
        findViewById<ListView>(R.id.wishlistCards).apply {
            adapter = this@Wishlist.adapter
            setOnItemClickListener { _, _, p, _ -> val card = this@Wishlist.adapter.rows[p]; if (model.readOnly) preview(card) else model.toggle(card) }
            setOnItemLongClickListener { _, _, p, _ -> preview(this@Wishlist.adapter.rows[p]); true }
        }
        findViewById<EditText>(R.id.wishlistSearch).doAfterTextChanged { refresh() }
        findViewById<CheckBox>(R.id.wishlistOnly).apply {
            visibility = if (model.readOnly) View.GONE else View.VISIBLE
            setOnCheckedChangeListener { _, _ -> refresh() }
        }
        findViewById<Button>(R.id.wishlistFilters).setOnClickListener { filters() }
        findViewById<Button>(R.id.wishlistBack).setOnClickListener { finish() }
        model.cards.observe(this) { refresh() }; model.wanted.observe(this) { refresh() }
        model.status.observe(this) { findViewById<TextView>(R.id.wishlistStatus).text = it }
        model.editable.observe(this) { adapter.notifyDataSetChanged() }
    }
    override fun onStart() { super.onStart(); if (::adapter.isInitialized) model.start() }
    override fun onStop() { if (::adapter.isInitialized) model.stop(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("set", set); outState.putString("ink", ink); outState.putString("type", type); outState.putString("rarity", rarity)
        super.onSaveInstanceState(outState)
    }
    private fun refresh() {
        val wanted = model.wanted.value.orEmpty()
        val query = normalize(findViewById<EditText>(R.id.wishlistSearch).text.toString())
        val only = model.readOnly || findViewById<CheckBox>(R.id.wishlistOnly).isChecked
        adapter.rows = model.cards.value.orEmpty().filter { card ->
            (!only || card.id in wanted) && query.split(" ").all { it in card.search } &&
                (set.isEmpty() || card.set == set) && (ink.isEmpty() || ink in card.colors) && (type.isEmpty() || card.type == type) && (rarity == null || card.rarity == rarity)
        }
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.wishlistCount).text = "${wanted.size} cartas deseadas · ${adapter.rows.size} resultados"
        findViewById<TextView>(R.id.wishlistEmpty).visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
    }
    private fun filters() {
        AlertDialog.Builder(this).setTitle("Filtrar Wishlist").setItems(arrayOf("Colección", "Tinta", "Tipo", "Rareza", "Quitar filtros")) { _, option ->
            val cards = model.cards.value.orEmpty()
            if (option == 3) {
                val options = listOf<Pair<String?, String>>(null to "Todas las rarezas") + CardRarity.options(cards)
                AlertDialog.Builder(this).setTitle("Rareza").setSingleChoiceItems(options.map { it.second }.toTypedArray(), options.indexOfFirst { it.first == rarity }) { dialog, index ->
                    rarity = options[index].first; dialog.dismiss(); refresh()
                }.setNegativeButton("Cancelar", null).show()
                return@setItems
            }
            val choices = when (option) {
                0 -> listOf("" to "Todas las colecciones") + cards.distinctBy { it.set }.map { it.set to it.setName }
                1 -> listOf("" to "Todas las tintas", "Amber" to "Ámbar", "Amethyst" to "Amatista", "Emerald" to "Esmeralda", "Ruby" to "Rubí", "Sapphire" to "Zafiro", "Steel" to "Acero")
                2 -> listOf("" to "Todos los tipos") + cards.map { it.type }.filter { it.isNotBlank() }.distinct().map { it to it }
                else -> { set = ""; ink = ""; type = ""; rarity = null; refresh(); return@setItems }
            }
            AlertDialog.Builder(this).setTitle("Elige filtro").setItems(choices.map { it.second }.toTypedArray()) { _, index ->
                when (option) { 0 -> set = choices[index].first; 1 -> ink = choices[index].first; 2 -> type = choices[index].first }; refresh()
            }.setNegativeButton("Cancelar", null).show()
        }.setNegativeButton("Cerrar", null).show()
    }
    private fun preview(card: LorcanaCard) {
        val view = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        view.findViewById<TextView>(R.id.largeCardDetails).text = "${card.identifier} · ${card.setName}\nPellizca para ampliar"
        val loading = view.findViewById<TextView>(R.id.largeCardStatus)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(view).setPositiveButton("Cerrar", null).create()
        dialog.show()
        val root = findViewById<View>(R.id.main)
        dialog.window?.setLayout((root.width * .95).toInt(), (root.height * .9).toInt())
        val request = view.findViewById<ImageView>(R.id.largeCardImage).load(card.fullImage) {
            size(coil.size.Size.ORIGINAL)
            listener(onSuccess = { _, _ -> loading.visibility = View.GONE }, onError = { _, _ -> loading.text = "No se pudo cargar la imagen." })
        }
        dialog.setOnDismissListener { request.dispose() }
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
            view.findViewById<TextView>(R.id.cardName).text = card.name
            view.findViewById<TextView>(R.id.cardIdentifier).text = "${card.identifier} · ${card.setName}"
            view.findViewById<TextView>(R.id.cardCounts).text = if (marked) "★ En Wishlist" else "☆ Sin marcar"
            view.findViewById<TextView>(R.id.cardRowHint).text = if (model.readOnly) "Toca para ampliar" else "Toca para marcar/quitar · Mantén para ampliar"
            view.findViewById<ImageView>(R.id.cardImage).load(card.image) { placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return view
        }
    }
}
