package com.manuelperez.inkshare

import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

class CatalogAdmin : AppCompatActivity() {
    private var cards: String? = null
    private var coconut: String? = null
    private lateinit var status: TextView
    private val buttons = mutableListOf<Button>()
    private var busy = false
    private val cardPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readDocument(uri, true)
    }
    private val coconutPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readDocument(uri, false)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile() || !CatalogUpdates.isAdmin()) { finish(); return }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        val scroll = ScrollView(this).apply {
            id = R.id.main; setBackgroundResource(R.drawable.home_background); addView(content)
        }
        setContentView(scroll); applyInsets()
        fun text(value: String, size: Float = 16f) = TextView(this).apply {
            text = value; textSize = size; setTextColor(android.graphics.Color.WHITE)
            setPadding(0, 16, 0, 16); content.addView(this)
        }
        text(getString(R.string.catalog_admin_administrar_catalogos), 26f)
        text(getString(R.string.catalog_admin_selecciona_solo_el_json_que))
        status = text(getString(R.string.catalog_admin_selecciona_el_archivo_que_quieras))
        fun button(label: String, action: () -> Unit) {
            val view = Button(this).apply { text = label; setOnClickListener { if (!busy) action() } }
            buttons += view
            content.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12; bottomMargin = 12 })
        }
        button(getString(R.string.catalog_admin_seleccionar_json_de_cartas)) { cardPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        button(getString(R.string.catalog_admin_seleccionar_json_coconut)) { coconutPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        button(getString(R.string.catalog_admin_validar_y_publicar)) {
            val selectedCards = cards
            val selectedCoconut = coconut
            if (selectedCards == null && selectedCoconut == null) status.text = getString(R.string.catalog_admin_selecciona_al_menos_un_archivo)
            else runOperation {
                status.text = getString(R.string.catalog_admin_comprobando_con_la_ultima_version)
                withTimeout(120_000) { CatalogUpdates.preview(applicationContext, selectedCards, selectedCoconut) }
                val changes = when {
                    selectedCards != null && selectedCoconut != null -> getString(R.string.catalog_admin_cartas_y_coconut)
                    selectedCards != null -> getString(R.string.catalog_admin_solo_cartas_coconut_conserva_su)
                    else -> getString(R.string.catalog_admin_solo_coconut_cartas_conserva_su)
                }
                status.text = getString(R.string.catalog_admin_archivos_validos, changes)
                AlertDialog.Builder(this@CatalogAdmin).setTitle(getString(R.string.catalog_admin_publicar_catalogo))
                    .setMessage(getString(R.string.catalog_admin_publicar_para_todos_los_usuarios, changes))
                    .setNegativeButton(getString(R.string.common_cancelar), null)
                    .setPositiveButton(getString(R.string.catalog_admin_publicar)) { _, _ -> runOperation {
                        status.text = getString(R.string.catalog_admin_publicando_manten_esta_pantalla_abierta)
                        withTimeout(120_000) { CatalogUpdates.publish(applicationContext, selectedCards, selectedCoconut) }
                        cards = null; coconut = null
                        status.text = getString(R.string.catalog_admin_publicado_selecciona_otro_archivo_cuando)
                    } }.show()
            }
        }
        button(getString(R.string.catalog_admin_quitar_archivos_seleccionados)) {
            cards = null; coconut = null
            status.text = getString(R.string.catalog_admin_seleccion_vacia_los_catalogos_publicados)
        }
        button(getString(R.string.catalog_admin_restaurar_version_anterior)) {
            AlertDialog.Builder(this).setTitle(getString(R.string.catalog_admin_restaurar_catalogo_anterior))
                .setMessage(getString(R.string.catalog_admin_la_version_anterior_volvera_a))
                .setNegativeButton(getString(R.string.common_cancelar), null)
                .setPositiveButton(getString(R.string.catalog_admin_restaurar)) { _, _ -> runOperation {
                    withTimeout(120_000) { CatalogUpdates.rollback(applicationContext) }
                    status.text = getString(R.string.catalog_admin_version_anterior_restaurada)
                } }.show()
        }
        button(getString(R.string.common_volver)) { finish() }
    }
    private fun readDocument(uri: android.net.Uri, isCards: Boolean) = runOperation {
        val value = withContext(Dispatchers.IO) {
            requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    require(out.size() + n <= CatalogPackage.MAX_BYTES) { getString(R.string.catalog_admin_el_archivo_es_demasiado_grande) }
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8").removePrefix("\uFEFF")
            }
        }
        if (isCards) cards = value else coconut = value
        status.text = getString(R.string.catalog_admin_selection, getString(if (cards == null) R.string.catalog_admin_keep_published else R.string.catalog_admin_selected),
            getString(if (coconut == null) R.string.catalog_admin_keep_published else R.string.catalog_admin_selected))
    }
    private fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true; buttons.forEach { it.isEnabled = false }
        lifecycleScope.launch {
            try { action() }
            catch (e: TimeoutCancellationException) { status.text = getString(R.string.catalog_admin_tiempo_de_espera_agotado_comprueba) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.text = getString(R.string.catalog_admin_no_se_pudo_completar, e.localizedMessage) }
            finally { busy = false; buttons.forEach { it.isEnabled = true } }
        }
    }
}
