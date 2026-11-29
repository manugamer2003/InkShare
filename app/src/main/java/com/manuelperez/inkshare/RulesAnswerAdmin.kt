package com.manuelperez.inkshare

import android.graphics.Color
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.UUID

class RulesAnswerAdmin : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile() || !CatalogUpdates.isAdmin()) { finish(); return }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        val scroll = ScrollView(this).apply { id = R.id.main; setBackgroundResource(R.drawable.home_background); addView(body) }
        setContentView(scroll); applyInsets()
        fun label(value: String) = TextView(this).apply {
            text = value; setTextColor(Color.WHITE); textSize = 16f; setPadding(0, 12, 0, 8); body.addView(this)
        }
        fun input(title: String, max: Int, multiline: Boolean = false): EditText {
            label(title)
            return EditText(this).apply {
                setTextColor(Color.WHITE); filters = arrayOf(android.text.InputFilter.LengthFilter(max))
                inputType = android.text.InputType.TYPE_CLASS_TEXT or if (multiline) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
                if (multiline) minLines = 3
                body.addView(this)
            }
        }
        label("Administrar respuestas de reglas").textSize = 24f
        label("Publica una pregunta resuelta y su fuente. Comprueba el texto y la versión antes de publicarlos para la comunidad.")
        val question = input("Pregunta", 500)
        val answer = input("Respuesta revisada", 6000, true)
        val keywords = input("Palabras clave y nombres de cartas", 600)
        label("Formato")
        val format = Spinner(this).apply {
            adapter = ArrayAdapter(this@RulesAnswerAdmin, android.R.layout.simple_spinner_dropdown_item, RulesAnswer.labels)
            body.addView(this)
        }
        val source = input("Documento y sección de la fuente", 200)
        val url = input("Enlace HTTPS a la fuente", 1000)
        val version = input("Versión o fecha del documento", 100)
        val active = CheckBox(this).apply { text = "Visible en el historial"; setTextColor(Color.WHITE); isChecked = true; body.addView(this) }
        val status = label("")
        val save = Button(this).apply { text = "Guardar respuesta"; body.addView(this) }
        body.addView(Button(this).apply { text = "Volver"; setOnClickListener { finish() } })
        val id = savedInstanceState?.getString("draftId") ?: intent.getStringExtra("answerId") ?: UUID.randomUUID().toString()
        intent.putExtra("draftId", id)
        var revision = 0L
        var busy = false
        val fields = listOf(question, answer, keywords, source, url, version)
        fun editEnabled(enabled: Boolean) {
            save.isEnabled = enabled; fields.forEach { it.isEnabled = enabled }; format.isEnabled = enabled; active.isEnabled = enabled
        }
        if (intent.hasExtra("answerId")) {
            editEnabled(false)
            lifecycleScope.launch {
                try {
                    val doc = FirebaseFirestore.getInstance().collection("rulesAnswers").document(id).get(Source.SERVER).await()
                    check(doc.exists()) { "La respuesta ya no existe." }
                    val item = RulesAnswersModel.decode(doc)
                    question.setText(item.question); answer.setText(item.answer); keywords.setText(item.keywords)
                    source.setText(item.sourceTitle); url.setText(item.sourceUrl); version.setText(item.sourceVersion)
                    format.setSelection(RulesAnswer.formats.indexOf(item.format).coerceAtLeast(0))
                    active.isChecked = item.active; revision = item.revision
                    editEnabled(true)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { status.text = "No se pudo abrir: ${e.localizedMessage}" }
            }
        }
        save.setOnClickListener {
            if (busy) return@setOnClickListener
            val item = RulesAnswer(id, question.text.toString().trim(), answer.text.toString().trim(),
                keywords.text.toString().trim(), RulesAnswer.formats[format.selectedItemPosition],
                source.text.toString().trim(), url.text.toString().trim(), version.text.toString().trim(), revision, active.isChecked)
            try { item.validate() }
            catch (e: Exception) { status.text = e.localizedMessage; return@setOnClickListener }
            busy = true; editEnabled(false)
            lifecycleScope.launch {
                try {
                    RulesAnswersModel.publish(item)
                    revision++
                    status.text = "Guardada. Vuelve al historial y pulsa Buscar para actualizarlo."
                    intent.putExtra("answerId", id)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { status.text = "No se pudo guardar: ${e.localizedMessage}" }
                finally { busy = false; editEnabled(true) }
            }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("draftId", intent.getStringExtra("draftId"))
        super.onSaveInstanceState(outState)
    }
}
