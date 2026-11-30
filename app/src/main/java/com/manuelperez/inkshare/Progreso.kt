package com.manuelperez.inkshare

import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProgressViewModel(app: Application) : AndroidViewModel(app) {
    private val uid = Session.uid()
    val sets = MutableLiveData<List<SetProgress>>(emptyList())
    val status = MutableLiveData(str(R.string.progress_loading))
    private var cards = emptyList<LorcanaCard>()
    private var counts = emptyMap<String, Int>()
    init {
        viewModelScope.launch {
            try {
                cards = withContext(Dispatchers.IO) { CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS)) }
                val store = CollectionSync.account(uid)
                store.load()
                store.updates.collect { value -> if (value.ready) { counts = value.counts; update() } }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.progress_error, e.localizedMessage) }
        }
    }
    private fun update() {
        val result = SetProgressCalculator.compute(cards, counts)
        sets.value = result
        status.value = str(R.string.progress_total, result.sumOf { it.owned }, result.sumOf { it.total })
    }
    fun addToWishlist(cards: List<LorcanaCard>) {
        WishlistStore.add(uid, cards.map { it.id }) { status.value = str(R.string.deck_builder_vm_wishlist_failed, it.localizedMessage) }
        status.value = str(R.string.deck_builder_vm_wishlist_added, cards.size)
    }
}

/** Progreso de tu colección por set: cartas distintas, playsets, rarezas y lo que falta. */
class Progreso : AppCompatActivity() {
    private val model: ProgressViewModel by viewModels()
    private lateinit var adapter: SetsAdapter
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge(); setContentView(R.layout.activity_progreso); applyInsets()
        adapter = SetsAdapter()
        findViewById<ListView>(R.id.progressSets).apply {
            adapter = this@Progreso.adapter
            setOnItemClickListener { _, _, position, _ -> details(this@Progreso.adapter.rows[position]) }
        }
        findViewById<Button>(R.id.progressBack).setOnClickListener { finish() }
        model.sets.observe(this) { adapter.rows = it; adapter.notifyDataSetChanged() }
        model.status.observe(this) { findViewById<TextView>(R.id.progressStatus).text = it }
    }

    private fun details(set: SetProgress) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        fun line(text: CharSequence, size: Float = 14f) = box.addView(TextView(this).apply { this.text = text; textSize = size; setPadding(0, dp(2), 0, dp(2)) })
        line(getString(R.string.progress_cards, set.owned, set.total, set.percent), 16f)
        line(getString(R.string.progress_playsets, set.playsets, set.total))
        line(getString(R.string.progress_by_rarity), 16f)
        set.rarities.forEach { line(getString(R.string.progress_rarity_line, CardRarity.label(it.rarity), it.owned, it.total)) }
        if (set.missing.isNotEmpty()) {
            line(resources.getQuantityString(R.plurals.progress_missing_title, set.missing.size, set.missing.size), 16f)
            set.missing.forEach { line(getString(R.string.progress_missing_line, it.identifier, it.name, CardRarity.label(it.rarity))) }
        }
        val builder = AlertDialog.Builder(this).setTitle(getString(R.string.progress_set_title, set.set, set.setName))
            .setView(ScrollView(this).apply { addView(box) }).setNegativeButton(getString(R.string.common_cerrar), null)
        if (set.missing.isNotEmpty()) builder.setPositiveButton(getString(R.string.progress_add_missing)) { _, _ -> model.addToWishlist(set.missing) }
        builder.show()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class SetsAdapter : BaseAdapter() {
        var rows = emptyList<SetProgress>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_set_progress, parent, false)
            val set = rows[position]
            view.findViewById<TextView>(R.id.setName).text = getString(R.string.progress_set_title, set.set, set.setName)
            view.findViewById<ProgressBar>(R.id.setBar).apply { max = set.total.coerceAtLeast(1); progress = set.owned }
            view.findViewById<TextView>(R.id.setDetail).text = getString(R.string.progress_row, set.owned, set.total, set.percent, set.playsets)
            view.setBackgroundResource(if (set.total > 0 && set.owned == set.total) R.drawable.ink_panel_playset else R.drawable.ink_panel)
            return view
        }
    }
}
