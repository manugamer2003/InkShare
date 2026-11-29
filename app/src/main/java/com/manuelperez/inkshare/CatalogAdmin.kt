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
        text("Administrar catálogos", 26f)
        text("Selecciona solo el JSON que quieras actualizar, o ambos. El catálogo que no selecciones conservará su última versión publicada. Las colecciones personales no se modifican.")
        status = text("Selecciona el archivo que quieras actualizar.")
        fun button(label: String, action: () -> Unit) {
            val view = Button(this).apply { text = label; setOnClickListener { if (!busy) action() } }
            buttons += view
            content.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12; bottomMargin = 12 })
        }
        button("Seleccionar JSON de cartas") { cardPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        button("Seleccionar JSON Coconut") { coconutPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        button("Validar y publicar") {
            val selectedCards = cards
            val selectedCoconut = coconut
            if (selectedCards == null && selectedCoconut == null) status.text = "Selecciona al menos un archivo."
            else runOperation {
                status.text = "Comprobando con la última versión publicada…"
                withTimeout(120_000) { CatalogUpdates.preview(applicationContext, selectedCards, selectedCoconut) }
                val changes = when {
                    selectedCards != null && selectedCoconut != null -> "Cartas y Coconut"
                    selectedCards != null -> "Solo cartas. Coconut conserva su versión publicada"
                    else -> "Solo Coconut. Cartas conserva su versión publicada"
                }
                status.text = "Archivos válidos. $changes."
                AlertDialog.Builder(this@CatalogAdmin).setTitle("Publicar catálogo")
                    .setMessage("$changes. ¿Publicar para todos los usuarios?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Publicar") { _, _ -> runOperation {
                        status.text = "Publicando… Mantén esta pantalla abierta."
                        withTimeout(120_000) { CatalogUpdates.publish(applicationContext, selectedCards, selectedCoconut) }
                        cards = null; coconut = null
                        status.text = "Publicado. Selecciona otro archivo cuando quieras actualizarlo. Los usuarios descargarán esta versión al entrar con conexión."
                    } }.show()
            }
        }
        button("Quitar archivos seleccionados") {
            cards = null; coconut = null
            status.text = "Selección vacía. Los catálogos publicados no han cambiado."
        }
        button("Restaurar versión anterior") {
            AlertDialog.Builder(this).setTitle("Restaurar catálogo anterior")
                .setMessage("La versión anterior volverá a ser la publicada para todos los usuarios. No se borrarán sus colecciones.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Restaurar") { _, _ -> runOperation {
                    withTimeout(120_000) { CatalogUpdates.rollback(applicationContext) }
                    status.text = "Versión anterior restaurada."
                } }.show()
        }
        button("Volver") { finish() }
    }
    private fun readDocument(uri: android.net.Uri, isCards: Boolean) = runOperation {
        val value = withContext(Dispatchers.IO) {
            requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    require(out.size() + n <= CatalogPackage.MAX_BYTES) { "El archivo es demasiado grande" }
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8").removePrefix("\uFEFF")
            }
        }
        if (isCards) cards = value else coconut = value
        status.text = "Cartas: ${if (cards == null) "conservar versión publicada" else "seleccionado"}\nCoconut: ${if (coconut == null) "conservar versión publicada" else "seleccionado"}"
    }
    private fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true; buttons.forEach { it.isEnabled = false }
        lifecycleScope.launch {
            try { action() }
            catch (e: TimeoutCancellationException) { status.text = "Tiempo de espera agotado. Comprueba la conexión y la versión publicada antes de repetir." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.text = "No se pudo completar: ${e.localizedMessage}" }
            finally { busy = false; buttons.forEach { it.isEnabled = true } }
        }
    }
}
