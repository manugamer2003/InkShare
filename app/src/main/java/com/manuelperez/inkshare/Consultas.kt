package com.manuelperez.inkshare

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.database.sqlite.SQLiteDatabase
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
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
import java.text.DateFormat
import java.util.Date

/** Resultado de una consulta: columnas, filas (como texto) y si se cortó al máximo de filas. */
data class SqlResult(val columns: List<String>, val rows: List<List<String?>>, val truncated: Boolean)

class ConsultasViewModel(app: Application) : AndroidViewModel(app) {
    companion object { const val MAX_ROWS = 500 }
    private val snapshot = SqlSnapshot(app, Session.uid())
    private val prefs = app.getSharedPreferences("consultas_${CollectionDisk.accountKey(Session.uid())}", android.content.Context.MODE_PRIVATE)
    val busy = MutableLiveData(false)
    val status = MutableLiveData("")
    val result = MutableLiveData<SqlResult?>(null)
    var lastQuery: String
        get() = prefs.getString("query", null) ?: Examples.all.first().second
        set(value) { prefs.edit().putString("query", value).apply() }

    init { status.value = describeSaved() }

    private fun describeSaved(): String {
        val updated = prefs.getLong("updatedAt", 0)
        return if (updated == 0L || !snapshot.file.exists()) str(R.string.sql_no_data)
            else str(R.string.sql_data_from, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updated)), prefs.getString("summary", "").orEmpty())
    }

    fun refresh(includeFriends: Boolean) {
        if (busy.value == true) return
        busy.value = true
        viewModelScope.launch {
            try {
                val info = snapshot.build(includeFriends) { status.postValue(it) }
                val summary = str(R.string.sql_summary, info.rows["coleccion"] ?: 0, info.rows["ventas"] ?: 0, info.rows["wishlist"] ?: 0, info.friends - info.unavailable, info.reads) +
                    if (info.unavailable > 0) str(R.string.sql_summary_unavailable, info.unavailable) else ""
                prefs.edit().putLong("updatedAt", info.updatedAt).putString("summary", summary).apply()
                status.value = describeSaved()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.sql_error_refresh, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
    }

    /** Última consulta ejecutada con éxito; las acciones la repiten completa, sin el límite de filas de la pantalla. */
    private var lastRun: String? = null

    /** Todas las filas de la última consulta (la pantalla solo enseña las primeras [MAX_ROWS]). */
    suspend fun fullResult(): SqlResult? {
        val sql = lastRun ?: return null
        return withContext(Dispatchers.IO) {
            SQLiteDatabase.openDatabase(snapshot.file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(sql, null).use { cursor ->
                    val columns = cursor.columnNames.toList()
                    val rows = mutableListOf<List<String?>>()
                    while (cursor.moveToNext()) rows += columns.indices.map { cursor.getString(it) }
                    SqlResult(columns, rows, false)
                }
            }
        }
    }

    fun run(input: String) {
        if (busy.value == true) return
        lastQuery = input
        val checked = SqlGuard.check(input)
        if (checked is SqlGuard.Result.Error) {
            status.value = str(when (checked.reason) {
                SqlGuard.Reason.EMPTY -> R.string.sql_error_empty
                SqlGuard.Reason.NOT_SELECT -> R.string.sql_error_not_select
                SqlGuard.Reason.MULTIPLE -> R.string.sql_error_multiple
            })
            return
        }
        if (!snapshot.file.exists()) { status.value = str(R.string.sql_no_data); return }
        busy.value = true
        viewModelScope.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    // Solo lectura: ninguna consulta puede cambiar la copia ni Firebase.
                    SQLiteDatabase.openDatabase(snapshot.file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                        db.rawQuery((checked as SqlGuard.Result.Ok).sql, null).use { cursor ->
                            val columns = cursor.columnNames.toList()
                            val rows = mutableListOf<List<String?>>()
                            while (rows.size < MAX_ROWS && cursor.moveToNext()) rows += columns.indices.map { cursor.getString(it) }
                            SqlResult(columns, rows, !cursor.isAfterLast && cursor.moveToNext())
                        }
                    }
                }
                result.value = value
                lastRun = (checked as SqlGuard.Result.Ok).sql
                status.value = if (value.truncated) str(R.string.sql_rows_truncated, MAX_ROWS) else resources().getQuantityString(R.plurals.sql_rows, value.rows.size, value.rows.size)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { result.value = null; status.value = str(R.string.sql_error_query, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
    }
    private fun resources() = AppLanguage.localized(getApplication()).resources

    // --- Acciones sobre ventas (lo único que esta ventana puede cambiar) ---
    // En tu cuenta o, como administrador, en la de un amigo mutuo (lo permiten las reglas de Firebase solo para ventas).
    data class Account(val uid: String, val username: String, val me: Boolean)
    private val uid = Session.uid()
    private val undoFile get() = java.io.File(getApplication<Application>().filesDir, "consultas-deshacer-${CollectionDisk.accountKey(uid)}.json")
    fun hasUndo() = undoFile.exists()
    private fun sales(target: String) = com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("users").document(target).collection("sales")
    private var knownCards: Set<Int>? = null

    /** Tu cuenta y los amigos de la copia SQL (los que se pueden elegir como destino de una acción). */
    suspend fun accounts(): List<Account> = withContext(Dispatchers.IO) {
        val me = Account(uid, Session.username.orEmpty(), true)
        if (!snapshot.file.exists()) return@withContext listOf(me)
        val friends = SQLiteDatabase.openDatabase(snapshot.file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT uid, usuario FROM usuarios WHERE yo = 0 ORDER BY usuario", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(Account(cursor.getString(0), cursor.getString(1), false)) }
            }
        }
        listOf(me) + friends
    }

    /** Prepara «Poner a la venta» con la colección actual de la cuenta elegida (no con la copia SQL, que puede estar atrasada). */
    suspend fun planSales(result: SqlResult, target: Account): SqlSales.Plan? {
        val ids = knownCards ?: withContext(Dispatchers.IO) { CardCatalog.parse(CatalogUpdates.read(getApplication(), CatalogPackage.CARDS)).map { it.id }.toSet() }.also { knownCards = it }
        val owned = if (target.me) { val store = CollectionSync.account(uid); store.load(); store.updates.value.counts }
            else com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("users").document(target.uid).collection("collection")
                .get(com.google.firebase.firestore.Source.SERVER).await().documents.mapNotNull { doc ->
                    val id = doc.getLong("cardId")?.toInt() ?: return@mapNotNull null
                    val quantity = doc.getLong("quantity")?.toInt() ?: return@mapNotNull null
                    CollectionStore.key(id, doc.getBoolean("foil") == true) to quantity
                }.toMap()
        return SqlSales.plan(result, owned, ids)
    }

    /** Guarda en qué cuenta y cómo estaban los anuncios de esas cartas para poder deshacer (exists = false: no estaba en venta). */
    private suspend fun saveUndo(target: Account, ids: Collection<Int>) {
        val current = sales(target.uid).get().await().documents.associateBy { it.id }
        val rows = org.json.JSONArray()
        ids.distinct().forEach { id ->
            val doc = current[id.toString()]
            rows.put(org.json.JSONObject().put("cardId", id).put("exists", doc != null)
                .put("normal", doc?.getLong("normal") ?: org.json.JSONObject.NULL).put("foil", doc?.getLong("foil") ?: org.json.JSONObject.NULL))
        }
        val json = org.json.JSONObject().put("uid", target.uid).put("username", target.username).put("rows", rows)
        withContext(Dispatchers.IO) { undoFile.writeText(json.toString()) }
    }

    private fun commit(writes: List<(com.google.firebase.firestore.WriteBatch) -> Unit>) {
        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        writes.chunked(400).forEach { part ->
            val batch = db.batch(); part.forEach { it(batch) }
            batch.commit().addOnFailureListener { status.value = str(R.string.sql_action_failed, it.localizedMessage.orEmpty()) }
        }
    }
    private fun saleFields(id: Int, normal: Long?, foil: Long?): Map<String, Any> = buildMap {
        put("cardId", id); put("updatedAt", com.google.firebase.firestore.FieldValue.serverTimestamp())
        if (normal != null && foil != null && normal + foil > 0) { put("normal", normal); put("foil", foil) }
    }

    private fun action(block: suspend () -> String) {
        if (busy.value == true) return
        busy.value = true
        viewModelScope.launch {
            try { status.value = block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.sql_action_failed, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
    }

    fun sell(plan: SqlSales.Plan, target: Account) = action {
        saveUndo(target, plan.sales.map { it.cardId })
        val ref = sales(target.uid)
        commit(plan.sales.map { sale -> { batch: com.google.firebase.firestore.WriteBatch -> batch.set(ref.document(sale.cardId.toString()), saleFields(sale.cardId, sale.normal.toLong(), sale.foil.toLong())) } })
        str(R.string.sql_action_sold, plan.sales.size, plan.normal, plan.foil, target.username)
    }

    fun unsell(ids: List<Int>, target: Account) = action {
        saveUndo(target, ids)
        val ref = sales(target.uid)
        commit(ids.map { id -> { batch: com.google.firebase.firestore.WriteBatch -> batch.delete(ref.document(id.toString())) } })
        str(R.string.sql_action_unsold, ids.size, target.username)
    }

    fun undo() = action {
        val text = withContext(Dispatchers.IO) { undoFile.readText() }
        // Formato anterior (solo tu cuenta): una lista; el actual guarda también la cuenta.
        val (target, rows) = if (text.trimStart().startsWith("[")) uid to org.json.JSONArray(text)
            else org.json.JSONObject(text).let { it.getString("uid") to it.getJSONArray("rows") }
        val ref = sales(target)
        commit((0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            val id = row.getInt("cardId")
            if (!row.getBoolean("exists")) { batch: com.google.firebase.firestore.WriteBatch -> batch.delete(ref.document(id.toString())) }
            else { batch: com.google.firebase.firestore.WriteBatch -> batch.set(ref.document(id.toString()),
                saleFields(id, if (row.isNull("normal")) null else row.getLong("normal"), if (row.isNull("foil")) null else row.getLong("foil"))) }
        })
        withContext(Dispatchers.IO) { undoFile.delete() }
        str(R.string.sql_action_undone, rows.length())
    }
}

/** Consultas de ejemplo; usan las tablas de SqlSnapshot. La columna usuarios.yo = 1 marca tu cuenta. */
object Examples {
    private const val ME = "(SELECT uid FROM usuarios WHERE yo = 1)"
    val all: List<Pair<Int, String>> get() = listOf(
        R.string.sql_example_surplus to """SELECT c.nombre, c.set_codigo, k.normales, k.foil, k.normales + k.foil AS total
FROM coleccion k JOIN cartas c ON c.id = k.carta_id
WHERE k.uid = $ME AND k.normales + k.foil > 4
ORDER BY total DESC, c.nombre""",
        R.string.sql_example_sell_surplus to """-- Columnas carta_id, normales y foil: copias a vender. Usa Acciones > Poner a la venta.
-- Conserva 4 copias por carta (primero las foil). Sin cartas prestadas ni de mazos activos.
WITH c AS (
  SELECT k.carta_id, k.normales AS tengo_normales, k.foil AS tengo_foil,
    COALESCE((SELECT SUM(p.cantidad) FROM prestadas p WHERE p.carta_id = k.carta_id), 0) AS prestadas,
    COALESCE((SELECT SUM(mc.cantidad) FROM mazo_cartas mc JOIN mazos m ON m.mazo_id = mc.mazo_id
              WHERE m.activo = 1 AND mc.carta_id = k.carta_id), 0) AS en_mazos
  FROM coleccion k WHERE k.uid = $ME)
SELECT c.carta_id, ca.nombre, ca.set_codigo,
  MAX(c.tengo_normales - (4 - MIN(c.tengo_foil, 4)), 0) AS normales,
  MAX(c.tengo_foil - 4, 0) AS foil
FROM c JOIN cartas ca ON ca.id = c.carta_id
WHERE c.prestadas = 0 AND c.en_mazos = 0 AND c.tengo_normales + c.tengo_foil > 4
ORDER BY ca.set_codigo, ca.numero""",
        R.string.sql_example_sell_over_four to """-- Vende lo que pase de 4 copias de cada carta (normales y foil juntas), primero las normales.
-- 4 → nada · 5 → 1 · 6 normales → 2 · 8 normales → 4 · 5 foil → 1 foil.
-- Columnas carta_id, normales y foil: usa Acciones > Poner a la venta.
SELECT k.carta_id, c.nombre, c.set_codigo,
  MAX(k.normales - (4 - MIN(k.foil, 4)), 0) AS normales,
  MAX(k.foil - 4, 0) AS foil
FROM coleccion k
JOIN cartas c ON c.id = k.carta_id
WHERE k.uid = $ME AND k.normales + k.foil > 4
ORDER BY c.set_codigo, c.numero""",
        R.string.sql_example_four_or_more to """SELECT k.carta_id, c.nombre, c.set_codigo, k.normales AS tengo_normales, k.foil AS tengo_foil, k.normales + k.foil AS total
FROM coleccion k JOIN cartas c ON c.id = k.carta_id
WHERE k.uid = $ME AND k.normales + k.foil >= 4
ORDER BY total DESC, c.nombre""",
        R.string.sql_example_friends_four to """SELECT u.usuario AS amigo, c.nombre, c.set_codigo, k.normales + k.foil AS total,
  CASE WHEN v.carta_id IS NULL THEN 'no' ELSE 'sí' END AS en_venta
FROM coleccion k
JOIN usuarios u ON u.uid = k.uid AND u.yo = 0
JOIN cartas c ON c.id = k.carta_id
LEFT JOIN ventas v ON v.uid = k.uid AND v.carta_id = k.carta_id
WHERE k.normales + k.foil >= 4
ORDER BY amigo, total DESC""",
        R.string.sql_example_my_sales to """SELECT c.nombre, c.set_codigo, v.normales, v.foil
FROM ventas v JOIN cartas c ON c.id = v.carta_id
WHERE v.uid = $ME
ORDER BY c.set_codigo, c.numero""",
        R.string.sql_example_wishlist_friends to """SELECT c.nombre, u.usuario AS amigo, k.normales, k.foil
FROM wishlist w
JOIN coleccion k ON k.carta_id = w.carta_id AND k.uid <> w.uid
JOIN usuarios u ON u.uid = k.uid
JOIN cartas c ON c.id = w.carta_id
WHERE w.uid = $ME
ORDER BY c.nombre, amigo""",
        R.string.sql_example_friends_want to """SELECT c.nombre, u.usuario AS lo_busca, k.normales + k.foil AS tengo
FROM wishlist w
JOIN coleccion k ON k.carta_id = w.carta_id AND k.uid = $ME
JOIN usuarios u ON u.uid = w.uid
JOIN cartas c ON c.id = w.carta_id
WHERE w.uid <> $ME
ORDER BY tengo DESC, c.nombre""",
        R.string.sql_example_per_user to """SELECT u.usuario, COUNT(*) AS cartas_distintas, SUM(k.normales) AS normales, SUM(k.foil) AS foil
FROM coleccion k JOIN usuarios u ON u.uid = k.uid
GROUP BY u.usuario
ORDER BY cartas_distintas DESC""",
        R.string.sql_example_sets to """SELECT c.set_codigo, c.set_nombre, COUNT(k.carta_id) AS tengo, COUNT(*) AS total
FROM cartas c LEFT JOIN coleccion k ON k.carta_id = c.id AND k.uid = $ME
GROUP BY c.set_codigo
ORDER BY CAST(c.set_codigo AS INTEGER), c.set_codigo""",
        R.string.sql_example_active_decks to """SELECT m.nombre AS mazo, c.nombre, mc.cantidad, COALESCE(k.normales + k.foil, 0) AS tengo
FROM mazo_cartas mc
JOIN mazos m ON m.mazo_id = mc.mazo_id
JOIN cartas c ON c.id = mc.carta_id
LEFT JOIN coleccion k ON k.carta_id = mc.carta_id AND k.uid = $ME
WHERE m.activo = 1
ORDER BY m.nombre, c.coste, c.nombre""",
    )
}

/** Herramienta SQL (solo administrador): consultas de lectura sobre una copia local de tus datos y los de tus amigos. */
class Consultas : AppCompatActivity() {
    private val model: ConsultasViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        if (!CatalogUpdates.isAdmin()) { finish(); return }
        enableEdgeToEdge(); setContentView(R.layout.activity_consultas); applyInsets()
        val editor = findViewById<EditText>(R.id.sqlQuery)
        if (savedInstanceState == null) editor.setText(model.lastQuery)
        findViewById<Button>(R.id.sqlRefresh).setOnClickListener {
            AlertDialog.Builder(this).setTitle(getString(R.string.sql_refresh))
                .setMessage(getString(R.string.sql_refresh_message))
                .setPositiveButton(getString(R.string.sql_refresh)) { _, _ -> model.refresh(findViewById<CheckBox>(R.id.sqlFriends).isChecked) }
                .setNegativeButton(getString(R.string.common_cancelar), null).show()
        }
        findViewById<Button>(R.id.sqlRun).setOnClickListener { model.run(editor.text.toString()) }
        findViewById<Button>(R.id.sqlExamples).setOnClickListener {
            val examples = Examples.all
            AlertDialog.Builder(this).setTitle(getString(R.string.sql_examples))
                .setItems(examples.map { getString(it.first) }.toTypedArray()) { _, index -> editor.setText(examples[index].second); model.run(examples[index].second) }
                .setNegativeButton(getString(R.string.common_cerrar), null).show()
        }
        findViewById<Button>(R.id.sqlTables).setOnClickListener {
            AlertDialog.Builder(this).setTitle(getString(R.string.sql_tables))
                .setMessage(getString(R.string.sql_tables_help))
                .setPositiveButton(getString(R.string.common_cerrar), null).show()
        }
        findViewById<Button>(R.id.sqlCopy).setOnClickListener {
            val result = model.result.value ?: return@setOnClickListener
            val text = (listOf(result.columns) + result.rows.map { row -> row.map { it ?: "" } }).joinToString("\n") { it.joinToString("\t") }
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("InkShare SQL", text))
            Toast.makeText(this, getString(R.string.sql_copied), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.sqlActions).setOnClickListener { actions() }
        findViewById<Button>(R.id.sqlBack).setOnClickListener { finish() }
        model.status.observe(this) { findViewById<TextView>(R.id.sqlStatus).text = it }
        model.busy.observe(this) { busy ->
            findViewById<ProgressBar>(R.id.sqlProgress).visibility = if (busy) View.VISIBLE else View.GONE
            listOf(R.id.sqlRefresh, R.id.sqlRun, R.id.sqlExamples, R.id.sqlActions).forEach { findViewById<View>(it).isEnabled = !busy }
        }
        model.result.observe(this) { render(it) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** Acciones sobre tus ventas a partir del resultado. Siempre con resumen y confirmación. */
    private fun actions() {
        val result = model.result.value
        val labels = listOf(getString(R.string.sql_action_sell), getString(R.string.sql_action_unsell)) +
            if (model.hasUndo()) listOf(getString(R.string.sql_action_undo)) else emptyList()
        AlertDialog.Builder(this).setTitle(getString(R.string.sql_actions))
            .setItems(labels.toTypedArray()) { _, index ->
                when (index) {
                    0 -> if (result == null || !SqlSales.hasColumns(result, "carta_id", "normales", "foil")) info(getString(R.string.sql_action_sell_columns))
                        else chooseAccount { target -> lifecycleScope.launch {
                            // Se usan todas las filas de la consulta, no solo las 500 que se ven.
                            val plan = try { model.fullResult()?.let { model.planSales(it, target) } } catch (e: CancellationException) { throw e } catch (e: Exception) { info(e.localizedMessage.orEmpty()); null }
                            if (plan != null) confirmSell(plan, target)
                        } }
                    1 -> if (result == null || SqlSales.ids(result) == null) info(getString(R.string.sql_action_unsell_columns))
                        else chooseAccount { target -> lifecycleScope.launch {
                            val ids = try { model.fullResult()?.let { SqlSales.ids(it) } } catch (e: CancellationException) { throw e } catch (e: Exception) { info(e.localizedMessage.orEmpty()); null }
                            if (ids == null) return@launch
                            if (ids.isEmpty()) info(getString(R.string.sql_action_nothing))
                            else confirm(getString(R.string.sql_action_unsell), getString(R.string.sql_action_unsell_message, ids.size, target.username) + friendWarning(target)) { model.unsell(ids, target) }
                        } }
                    else -> confirm(getString(R.string.sql_action_undo), getString(R.string.sql_action_undo_message)) { model.undo() }
                }
            }.setNegativeButton(getString(R.string.common_cancelar), null).show()
    }

    /** Elige en qué cuenta se aplica la acción: la tuya o la de un amigo de la copia SQL. */
    private fun chooseAccount(then: (ConsultasViewModel.Account) -> Unit) {
        lifecycleScope.launch {
            val accounts = try { model.accounts() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            if (accounts.size <= 1) { accounts.firstOrNull()?.let(then); return@launch }
            AlertDialog.Builder(this@Consultas).setTitle(getString(R.string.sql_action_choose_account))
                .setItems(accounts.map { if (it.me) getString(R.string.sql_action_account_me, it.username) else "@" + it.username }.toTypedArray()) { _, index -> then(accounts[index]) }
                .setNegativeButton(getString(R.string.common_cancelar), null).show()
        }
    }
    private fun friendWarning(target: ConsultasViewModel.Account) = if (target.me) "" else getString(R.string.sql_action_friend_warning, target.username)

    private fun confirmSell(plan: SqlSales.Plan, target: ConsultasViewModel.Account) {
        if (plan.sales.isEmpty()) { info(getString(R.string.sql_action_nothing) + skipped(plan)); return }
        val message = getString(R.string.sql_action_sell_message, plan.sales.size, plan.normal, plan.foil, target.username) + skipped(plan) + friendWarning(target)
        confirm(getString(R.string.sql_action_sell), message) { model.sell(plan, target) }
    }
    private fun skipped(plan: SqlSales.Plan): String = if (plan.skipped.isEmpty()) "" else
        getString(R.string.sql_action_skipped, plan.skipped.size, plan.skipped.take(10).joinToString { (row, problem) ->
            getString(if (problem == "NOT_OWNED") R.string.sql_action_row_not_owned else R.string.sql_action_row_invalid, row) })
    private fun info(text: String) = AlertDialog.Builder(this).setTitle(getString(R.string.sql_actions)).setMessage(text).setPositiveButton(getString(R.string.common_cerrar), null).show()
    private fun confirm(title: String, message: String, action: () -> Unit) = AlertDialog.Builder(this).setTitle(title).setMessage(message)
        .setPositiveButton(getString(R.string.common_aceptar)) { _, _ -> action() }.setNegativeButton(getString(R.string.common_cancelar), null).show()

    /** Tabla con desplazamiento horizontal y vertical; NULL se muestra como «∅». */
    private fun render(result: SqlResult?) {
        val table = findViewById<TableLayout>(R.id.sqlTable)
        table.removeAllViews()
        findViewById<View>(R.id.sqlCopy).isEnabled = result != null && result.rows.isNotEmpty()
        if (result == null) return
        fun cell(text: String, header: Boolean, odd: Boolean) = TextView(this).apply {
            this.text = text; textSize = 13f; typeface = if (header) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
            setTextColor(getColor(if (header) R.color.ink_heading else R.color.white))
            setPadding(dp(8), dp(4), dp(8), dp(4)); maxWidth = dp(260); setTextIsSelectable(!header)
            if (odd) setBackgroundColor(0x22FFFFFF)
        }
        table.addView(TableRow(this).apply { result.columns.forEach { addView(cell(it, header = true, odd = false)) } })
        result.rows.forEachIndexed { index, row ->
            table.addView(TableRow(this).apply { row.forEach { addView(cell(it ?: "∅", header = false, odd = index % 2 == 1)) } })
        }
    }
}
