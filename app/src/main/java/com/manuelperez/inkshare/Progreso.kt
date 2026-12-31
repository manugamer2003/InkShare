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
import kotlinx.coroutines.tasks.await
import androidx.lifecycle.lifecycleScope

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
    // --- Vaciar un set para volver a escanearlo ---
    val busy = MutableLiveData(false)
    private var preparedSales = emptyMap<Int, Pair<Long?, Long?>>()
    private fun undoFile(set: String) = java.io.File(getApplication<Application>().filesDir,
        "vaciado-${CollectionDisk.accountKey(uid)}-${set.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json")
    fun hasUndo(set: String) = undoFile(set).exists()

    /** Copias prestadas a amigos (préstamos activos en los que prestas tú), por clave de colección. */
    private fun lentFrom(docs: List<com.google.firebase.firestore.DocumentSnapshot>): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        docs.filter { it.getString("lenderUid") == uid && it.getString("status") != "closed" }.forEach { doc ->
            val items = doc.get("items") as? List<*> ?: return@forEach
            val remaining = doc.get("remaining") as? List<*>
            items.forEachIndexed { index, raw ->
                val item = raw as? Map<*, *> ?: return@forEachIndexed
                val id = (item["cardId"] as? Number)?.toInt() ?: return@forEachIndexed
                val count = (remaining?.getOrNull(index) as? Number)?.toInt() ?: (item["quantity"] as? Number)?.toInt() ?: 0
                if (count > 0) result.merge(CollectionStore.key(id, item["foil"] == true), count, Int::plus)
            }
        }
        return result
    }

    /** Calcula qué se quitará. Necesita leer préstamos y ventas (con conexión o la copia guardada de Firebase). */
    suspend fun prepareReset(set: SetProgress): SetResetPlan {
        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        val loans = db.collection("loans").whereArrayContains("participants", uid).get().await().documents
        val sales = db.collection("users").document(uid).collection("sales").get().await().documents
        preparedSales = sales.mapNotNull { doc -> doc.getLong("cardId")?.toInt()?.let { it to (doc.getLong("normal") to doc.getLong("foil")) } }.toMap()
        return SetReset.plan(cards.filter { it.set == set.set }, counts, lentFrom(loans), preparedSales.keys)
    }

    private fun writeUndo(set: String, deltas: Map<String, Int>, sales: List<Int>) {
        val json = org.json.JSONObject().put("set", set)
            .put("deltas", org.json.JSONObject().apply { deltas.forEach { (key, value) -> put(key, value) } })
            .put("sales", org.json.JSONArray().apply { sales.forEach { id ->
                val (normal, foil) = preparedSales[id] ?: (null to null)
                put(org.json.JSONObject().put("cardId", id).put("normal", normal ?: org.json.JSONObject.NULL).put("foil", foil ?: org.json.JSONObject.NULL))
            } })
        undoFile(set).writeText(json.toString())
    }

    fun reset(set: SetProgress, plan: SetResetPlan) {
        if (busy.value == true) return
        busy.value = true
        viewModelScope.launch {
            val restore = mutableMapOf<String, Int>()
            try {
                val store = CollectionSync.account(uid)
                // El archivo de deshacer se actualiza tras cada lote: si algo falla a medias, solo guarda lo aplicado.
                writeUndo(set.set, restore, plan.salesToRemove)
                SetReset.chunks(plan.deltas).forEachIndexed { index, chunk ->
                    store.enqueue("vaciado_${java.util.UUID.randomUUID().toString().replace("-", "")}_$index", chunk)
                    chunk.forEach { (key, delta) -> restore[key] = -delta }
                    writeUndo(set.set, restore, plan.salesToRemove)
                }
                if (plan.salesToRemove.isNotEmpty()) {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    val sales = db.collection("users").document(uid).collection("sales")
                    plan.salesToRemove.chunked(400).forEach { part ->
                        val batch = db.batch(); part.forEach { batch.delete(sales.document(it.toString())) }
                        batch.commit().addOnFailureListener { status.value = str(R.string.progress_reset_sales_failed, it.localizedMessage) }
                    }
                }
                status.value = str(R.string.progress_reset_done, set.setName, plan.removed)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.progress_reset_failed, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
    }

    /** Vuelve a sumar lo que quitó el último vaciado de ese set y restaura sus anuncios de venta. */
    fun undo(set: SetProgress) {
        if (busy.value == true || !hasUndo(set.set)) return
        busy.value = true
        viewModelScope.launch {
            try {
                val json = org.json.JSONObject(withContext(Dispatchers.IO) { undoFile(set.set).readText() })
                val deltasJson = json.getJSONObject("deltas")
                val deltas = deltasJson.keys().asSequence().associateWith { deltasJson.getInt(it) }.filterValues { it > 0 }
                val store = CollectionSync.account(uid)
                SetReset.chunks(deltas).forEachIndexed { index, chunk ->
                    store.enqueue("deshacer_${java.util.UUID.randomUUID().toString().replace("-", "")}_$index", chunk)
                }
                val sales = json.getJSONArray("sales")
                if (sales.length() > 0) {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    val ref = db.collection("users").document(uid).collection("sales")
                    val batch = db.batch()
                    for (i in 0 until sales.length()) {
                        val row = sales.getJSONObject(i)
                        val id = row.getInt("cardId")
                        val normal = if (row.isNull("normal")) null else row.getLong("normal")
                        val foil = if (row.isNull("foil")) null else row.getLong("foil")
                        val fields = mutableMapOf<String, Any>("cardId" to id, "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp())
                        if (normal != null && foil != null && normal + foil > 0) { fields["normal"] = normal; fields["foil"] = foil }
                        batch.set(ref.document(id.toString()), fields)
                    }
                    batch.commit().addOnFailureListener { status.value = str(R.string.progress_reset_sales_failed, it.localizedMessage) }
                }
                undoFile(set.set).delete()
                status.value = str(R.string.progress_undo_done, set.setName, deltas.values.sum())
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.progress_reset_failed, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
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
        model.busy.observe(this) { findViewById<ListView>(R.id.progressSets).isEnabled = it != true }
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
        if (set.owned > 0 || model.hasUndo(set.set)) builder.setNeutralButton(getString(R.string.progress_reset_button)) { _, _ -> prepareReset(set) }
        builder.show()
    }

    /** Paso 1: calcular qué se quitará (lee préstamos y ventas) y pedir confirmación escrita. */
    private fun prepareReset(set: SetProgress) {
        if (model.busy.value == true) return
        model.busy.value = true
        model.status.value = getString(R.string.progress_reset_checking)
        lifecycleScope.launch {
            val plan = try { model.prepareReset(set) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { model.status.value = getString(R.string.progress_reset_needs_connection, e.localizedMessage.orEmpty()); null }
                finally { model.busy.value = false }
            if (plan != null && !isFinishing) confirmReset(set, plan)
        }
    }

    private fun confirmReset(set: SetProgress, plan: SetResetPlan) {
        val canUndo = model.hasUndo(set.set)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        box.addView(TextView(this).apply {
            textSize = 15f
            text = if (plan.isEmpty) getString(R.string.progress_reset_nothing)
                else getString(R.string.progress_reset_summary, plan.removed, plan.deltas.size, set.setName, plan.keptLent, plan.salesToRemove.size, set.setName)
        })
        val field = EditText(this).apply { hint = set.setName; maxLines = 1; inputType = android.text.InputType.TYPE_CLASS_TEXT }
        if (!plan.isEmpty) box.addView(field)
        val builder = AlertDialog.Builder(this).setTitle(getString(R.string.progress_reset_title, set.setName)).setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton(getString(R.string.common_cancelar), null)
        if (!plan.isEmpty) builder.setPositiveButton(getString(R.string.progress_reset_confirm), null)
        if (canUndo) builder.setNeutralButton(getString(R.string.progress_undo_button)) { _, _ -> confirmUndo(set) }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                if (field.text.toString().trim().equals(set.setName.trim(), ignoreCase = true)) { model.reset(set, plan); dialog.dismiss() }
                else field.error = getString(R.string.progress_reset_type_name, set.setName)
            }
        }
        dialog.show()
    }

    private fun confirmUndo(set: SetProgress) {
        AlertDialog.Builder(this).setTitle(getString(R.string.progress_undo_button))
            .setMessage(getString(R.string.progress_undo_message, set.setName))
            .setPositiveButton(getString(R.string.progress_undo_button)) { _, _ -> model.undo(set) }
            .setNegativeButton(getString(R.string.common_cancelar), null).show()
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
