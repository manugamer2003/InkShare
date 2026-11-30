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
        findViewById<TextView>(R.id.wishlistTitle).text = if (model.readOnly) getString(R.string.wishlist_wishlist_de, model.ownerName) else getString(R.string.wishlist_wishlisttitle)
        adapter = WishesAdapter()
        findViewById<GridView>(R.id.wishlistCards).apply {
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
        model.status.observe(this) { text ->
            // Solo se muestran avisos (sin conexión, cambios pendientes, errores), no los estados normales.
            findViewById<TextView>(R.id.wishlistStatus).apply {
                this.text = text
                visibility = if (CollectionHeader.quiet(text, quietTexts)) View.GONE else View.VISIBLE
            }
        }
        model.editable.observe(this) { adapter.notifyDataSetChanged() }
    }
    override fun onStart() { super.onStart(); if (::adapter.isInitialized) model.start() }
    override fun onStop() { if (::adapter.isInitialized) model.stop(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("set", set); outState.putString("ink", ink); outState.putString("type", type); outState.putString("rarity", rarity)
        super.onSaveInstanceState(outState)
    }
    private val quietTexts by lazy { listOf(R.string.wishlist_vm_cargando_wishlist, R.string.wishlist_vm_wishlist_compartida_solo_lectura,
        R.string.wishlist_vm_wishlist_sincronizada_con_firebase_toca).map { getString(it) } }
    private fun refresh() {
        val wanted = model.wanted.value.orEmpty()
        val query = normalize(findViewById<EditText>(R.id.wishlistSearch).text.toString())
        val only = model.readOnly || findViewById<CheckBox>(R.id.wishlistOnly).isChecked
        adapter.rows = model.cards.value.orEmpty().filter { card ->
            (!only || card.id in wanted) && query.split(" ").all { it in card.search } &&
                (set.isEmpty() || card.set == set) && (ink.isEmpty() || ink in card.colors) && (type.isEmpty() || card.type == type) && (rarity == null || card.rarity == rarity)
        }
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.wishlistCount).text = getString(R.string.wishlist_count_short, wanted.size)
        findViewById<TextView>(R.id.wishlistEmpty).visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.wishlistFilters).text = listOf(set, ink, type, rarity.orEmpty()).count { it.isNotEmpty() }.let { n ->
            if (n == 0) getString(R.string.common_filtros) else getString(R.string.common_filters_count, n) }
    }
    private fun filters() {
        AlertDialog.Builder(this).setTitle(getString(R.string.wishlist_filtrar_wishlist)).setItems(arrayOf(getString(R.string.common_coleccion), getString(R.string.common_tinta), getString(R.string.common_tipo), getString(R.string.common_rareza), getString(R.string.common_quitar_filtros))) { _, option ->
            val cards = model.cards.value.orEmpty()
            if (option == 3) {
                val options = listOf<Pair<String?, String>>(null to getString(R.string.common_todas_las_rarezas)) + CardRarity.options(cards)
                AlertDialog.Builder(this).setTitle(getString(R.string.common_rareza)).setSingleChoiceItems(options.map { it.second }.toTypedArray(), options.indexOfFirst { it.first == rarity }) { dialog, index ->
                    rarity = options[index].first; dialog.dismiss(); refresh()
                }.setNegativeButton(getString(R.string.common_cancelar), null).show()
                return@setItems
            }
            val choices = when (option) {
                0 -> listOf("" to getString(R.string.common_todas_las_colecciones)) + cards.distinctBy { it.set }.map { it.set to it.setName }
                1 -> listOf("" to getString(R.string.common_todas_las_tintas), "Amber" to getString(R.string.common_ambar), "Amethyst" to getString(R.string.common_amatista), "Emerald" to getString(R.string.common_esmeralda), "Ruby" to getString(R.string.common_rubi), "Sapphire" to getString(R.string.common_zafiro), "Steel" to getString(R.string.common_acero))
                2 -> listOf("" to getString(R.string.common_todos_los_tipos)) + cards.map { it.type }.filter { it.isNotBlank() }.distinct().map { it to it }
                else -> { set = ""; ink = ""; type = ""; rarity = null; refresh(); return@setItems }
            }
            AlertDialog.Builder(this).setTitle(getString(R.string.wishlist_elige_filtro)).setItems(choices.map { it.second }.toTypedArray()) { _, index ->
                when (option) { 0 -> set = choices[index].first; 1 -> ink = choices[index].first; 2 -> type = choices[index].first }; refresh()
            }.setNegativeButton(getString(R.string.common_cancelar), null).show()
        }.setNegativeButton(getString(R.string.common_cerrar), null).show()
    }
    private fun preview(card: LorcanaCard) {
        val view = layoutInflater.inflate(R.layout.dialog_card_preview, null)
        view.findViewById<TextView>(R.id.largeCardDetails).text = getString(R.string.wishlist_pellizca_para_ampliar, card.identifier, card.setName)
        val loading = view.findViewById<TextView>(R.id.largeCardStatus)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(view).setPositiveButton(getString(R.string.common_cerrar), null).create()
        dialog.show()
        val root = findViewById<View>(R.id.main)
        dialog.window?.setLayout((root.width * .95).toInt(), (root.height * .9).toInt())
        val request = view.findViewById<ImageView>(R.id.largeCardImage).load(card.fullImage) {
            size(coil.size.Size.ORIGINAL)
            listener(onSuccess = { _, _ -> loading.visibility = View.GONE }, onError = { _, _ -> loading.text = getString(R.string.wishlist_no_se_pudo_cargar_la) })
        }
        dialog.setOnDismissListener { request.dispose() }
    }
    private inner class WishesAdapter : BaseAdapter() {
        var rows = emptyList<LorcanaCard>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_card_tile, parent, false)
            val card = rows[position]
            val marked = card.id in model.wanted.value.orEmpty()
            view.setBackgroundResource(if (marked) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            view.findViewById<TextView>(R.id.cardName).text = card.name
            view.findViewById<TextView>(R.id.cardCounts).text = if (marked) getString(R.string.wishlist_en_wishlist) else getString(R.string.wishlist_sin_marcar)
            view.findViewById<TextView>(R.id.cardExtras).visibility = View.GONE
            view.contentDescription = "${card.name}, ${card.identifier}, " + view.findViewById<TextView>(R.id.cardCounts).text
            view.findViewById<ImageView>(R.id.cardImage).load(card.image) { crossfade(true); placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return view
        }
    }
}
