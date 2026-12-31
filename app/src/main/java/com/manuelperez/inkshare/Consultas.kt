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
                status.value = if (value.truncated) str(R.string.sql_rows_truncated, MAX_ROWS) else resources().getQuantityString(R.plurals.sql_rows, value.rows.size, value.rows.size)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { result.value = null; status.value = str(R.string.sql_error_query, e.localizedMessage.orEmpty()) }
            finally { busy.value = false }
        }
    }
    private fun resources() = AppLanguage.localized(getApplication()).resources
}

/** Consultas de ejemplo; usan las tablas de SqlSnapshot. La columna usuarios.yo = 1 marca tu cuenta. */
object Examples {
    private const val ME = "(SELECT uid FROM usuarios WHERE yo = 1)"
    val all: List<Pair<Int, String>> get() = listOf(
        R.string.sql_example_surplus to """SELECT c.nombre, c.set_codigo, k.normales, k.foil, k.normales + k.foil AS total
FROM coleccion k JOIN cartas c ON c.id = k.carta_id
WHERE k.uid = $ME AND k.normales + k.foil > 4
ORDER BY total DESC, c.nombre""",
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
        findViewById<Button>(R.id.sqlBack).setOnClickListener { finish() }
        model.status.observe(this) { findViewById<TextView>(R.id.sqlStatus).text = it }
        model.busy.observe(this) { busy ->
            findViewById<ProgressBar>(R.id.sqlProgress).visibility = if (busy) View.VISIBLE else View.GONE
            listOf(R.id.sqlRefresh, R.id.sqlRun, R.id.sqlExamples).forEach { findViewById<View>(it).isEnabled = !busy }
        }
        model.result.observe(this) { render(it) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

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
