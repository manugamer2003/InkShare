package com.manuelperez.inkshare

import android.content.Intent
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import coil.load
import com.google.android.material.tabs.TabLayout

/** Pestaña 0: cartas de mi wishlist que venden mis amigos. Pestaña 1: cartas que vendo y que quieren mis amigos. */
class Coincidencias : AppCompatActivity() {
    private val model: TradeMatchesViewModel by viewModels()
    private lateinit var adapter: MatchesAdapter
    private lateinit var tabs: TabLayout

    private data class Row(val card: LorcanaCard, val detail: String, val friends: List<Friend>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_coincidencias); applyInsets()
        adapter = MatchesAdapter()
        tabs = findViewById(R.id.matchesTabs)
        tabs.addTab(tabs.newTab().setText("Te interesa"))
        tabs.addTab(tabs.newTab().setText("Les interesa"))
        tabs.getTabAt(model.tab)?.select()
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { model.tab = tab.position; refresh() }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        findViewById<ListView>(R.id.matchesCards).apply {
            adapter = this@Coincidencias.adapter
            setOnItemClickListener { _, _, p, _ -> options(this@Coincidencias.adapter.rows[p]) }
            setOnItemLongClickListener { _, _, p, _ -> preview(this@Coincidencias.adapter.rows[p].card); true }
        }
        findViewById<Button>(R.id.matchesReload).setOnClickListener { model.load() }
        findViewById<Button>(R.id.matchesBack).setOnClickListener { finish() }
        model.cards.observe(this) { refresh() }
        model.wanted.observe(this) { refresh() }
        model.offered.observe(this) { refresh() }
        model.status.observe(this) { findViewById<TextView>(R.id.matchesStatus).text = it }
        model.busy.observe(this) { findViewById<Button>(R.id.matchesReload).isEnabled = it != true; refresh() }
    }

    private fun refresh() {
        val cards = model.cards.value.orEmpty()
        val wanted = model.wanted.value.orEmpty().mapNotNull { m ->
            cards[m.cardId]?.let { Row(it, TradeMatches.sellersLabel(m), m.sellers.map { s -> s.friend }) }
        }
        val offered = model.offered.value.orEmpty().mapNotNull { m ->
            cards[m.cardId]?.let { Row(it, TradeMatches.buyersLabel(m), m.buyers) }
        }
        tabs.getTabAt(0)?.setText("Te interesa (${wanted.size})")
        tabs.getTabAt(1)?.setText("Les interesa (${offered.size})")
        val first = model.tab == 0
        adapter.rows = if (first) wanted else offered
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.matchesHint).text = if (first)
            "Cartas de tu Wishlist que tus amigos tienen a la venta." else "Cartas que tienes a la venta y que están en la Wishlist de tus amigos."
        findViewById<TextView>(R.id.matchesEmpty).apply {
            text = if (model.busy.value == true) "Buscando…" else if (first)
                "Ningún amigo vende ahora mismo cartas de tu Wishlist." else "Ningún amigo tiene en su Wishlist las cartas que vendes."
            visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun options(row: Row) {
        val first = model.tab == 0
        val labels = listOf("Ampliar carta") + row.friends.map { if (first) "Ver ventas de @${it.username}" else "Ver Wishlist de @${it.username}" }
        AlertDialog.Builder(this).setTitle(row.card.name).setItems(labels.toTypedArray()) { _, option ->
            if (option == 0) { preview(row.card); return@setItems }
            val friend = row.friends[option - 1]
            startActivity(if (first) Intent(this, Sales::class.java).putExtra("salesOwnerUid", friend.uid).putExtra("salesOwnerName", friend.username)
                else Intent(this, Wishlist::class.java).putExtra("wishlistOwnerUid", friend.uid).putExtra("wishlistOwnerName", friend.username))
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

    private inner class MatchesAdapter : BaseAdapter() {
        var rows = emptyList<Row>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].card.id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.row_card, parent, false)
            val row = rows[position]
            view.findViewById<TextView>(R.id.cardName).text = row.card.name
            view.findViewById<TextView>(R.id.cardIdentifier).text = "${row.card.identifier} · ${row.card.setName}"
            view.findViewById<TextView>(R.id.cardCounts).text = row.detail
            view.findViewById<TextView>(R.id.cardRowHint).text = "Toca para ver opciones · Mantén para ampliar"
            view.findViewById<ImageView>(R.id.cardImage).load(row.card.image) { placeholder(R.drawable.home_collection); error(R.drawable.home_collection) }
            return view
        }
    }
}
