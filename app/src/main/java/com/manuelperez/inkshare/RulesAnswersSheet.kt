package com.manuelperez.inkshare

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class RulesAnswersSheet : BottomSheetDialogFragment() {
    private var bindObservers: (() -> Unit)? = null
    private val importRules = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ViewModelProvider(requireActivity())[RulesAnswersModel::class.java]
            .importKnowledge(requireContext().applicationContext, uri)
    }
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindObservers?.invoke()
        bindObservers = null
    }
    override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val model = ViewModelProvider(requireActivity())[RulesAnswersModel::class.java]
        val context = requireContext()
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 24)
            setBackgroundResource(R.drawable.home_background)
        }
        fun label(value: String) = TextView(context).apply {
            text = value; setTextColor(Color.WHITE); textSize = 16f; setPadding(0, 8, 0, 8)
            body.addView(this)
        }
        fun button(value: String, action: () -> Unit) = Button(context).apply {
            text = value
            body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8; bottomMargin = 8 })
            setOnClickListener { action() }
        }
        label(getString(R.string.rules_sheet_consultar_reglas_respuestas_guardadas)).textSize = 22f
        button(getString(R.string.rules_sheet_volver_a_los_puntos)) { dismiss() }
        val search = EditText(context).apply {
            hint = getString(R.string.rules_sheet_pregunta_carta_o_palabra_clave); setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
            filters = arrayOf(android.text.InputFilter.LengthFilter(500))
            setText(model.text); body.addView(this)
        }
        val formats = listOf("ALL") + RulesAnswer.formats
        val labels = listOf(getString(R.string.rules_sheet_todos_los_formatos)) + RulesAnswer.labels
        val spinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(formats.indexOf(model.format).coerceAtLeast(0)); body.addView(this)
        }
        val find = button(getString(R.string.rules_sheet_buscar_en_el_historial)) {
            model.text = search.text.toString()
            model.format = formats[spinner.selectedItemPosition]
            model.search()
        }
        val ai = button(getString(R.string.rules_sheet_consultar_ia_beta)) {
            val question = search.text.toString().trim()
            val chosen = formats[spinner.selectedItemPosition]
            if (!model.canAsk(question, chosen)) {
                model.status.value = getString(R.string.rules_sheet_selecciona_un_formato_concreto_y)
            } else androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(getString(R.string.rules_sheet_consultar_reglas_con_ia))
                .setMessage(getString(R.string.rules_sheet_la_pregunta_se_enviara_a))
                .setNegativeButton(getString(R.string.common_cancelar), null)
                .setPositiveButton(getString(R.string.rules_sheet_consultar)) { _, _ -> model.askAi(question, chosen) }.show()
        }
        val status = label("")
        val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; body.addView(this) }
        fun show(items: List<RulesAnswer>) {
            results.removeAllViews()
            for (entry in items) {
                val row = Button(context).apply {
                    text = (if (entry.reviewStatus == "pending") getString(R.string.rules_sheet_ia_pendiente_de_revision) else if (!entry.active) getString(R.string.rules_sheet_no_publicada) else "") + entry.question + "\n" + RulesAnswer.labels[RulesAnswer.formats.indexOf(entry.format).coerceAtLeast(0)]
                    isAllCaps = false
                }
                results.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8; bottomMargin = 8 })
                row.setOnClickListener { model.selected = entry; showDetail(results, entry) }
                if (model.selected?.id == entry.id) showDetail(results, entry)
            }
        }
        val more = button(getString(R.string.rules_sheet_cargar_mas_respuestas)) { model.search(next = true) }
        if (CatalogUpdates.isAdmin()) button(getString(R.string.rules_sheet_administrador_borradores_y_respuestas_re)) {
            model.search(reviewQueue = true)
        }
        if (CatalogUpdates.isAdmin()) button(getString(R.string.rules_sheet_administrador_publicar_respuesta)) {
            startActivity(Intent(context, RulesAnswerAdmin::class.java))
        }
        if (CatalogUpdates.isAdmin()) button(getString(R.string.rules_sheet_administrador_actualizar_base_de_reglas)) {
            if (model.busy.value != true) importRules.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        fun enabled() {
            ai.isEnabled = model.busy.value != true
            find.isEnabled = model.busy.value != true
            more.isEnabled = model.busy.value != true
            more.visibility = if (model.more.value == true) View.VISIBLE else View.GONE
        }
        bindObservers = {
            model.entries.observe(viewLifecycleOwner) { show(it) }
            model.status.observe(viewLifecycleOwner) { status.text = it }
            model.busy.observe(viewLifecycleOwner) { enabled() }
            model.more.observe(viewLifecycleOwner) { enabled() }
            model.initial()
        }
        return ScrollView(context).apply { addView(body) }
    }

    private fun showDetail(parent: LinearLayout, entry: RulesAnswer) {
        parent.findViewWithTag<View>("answer")?.let { parent.removeView(it) }
        val detail = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL; tag = "answer"; setPadding(8, 12, 8, 12) }
        detail.addView(TextView(requireContext()).apply {
            text = entry.question + "\n\n" + entry.answer + "\n\n" +
                (if (entry.reviewStatus == "pending") getString(R.string.rules_sheet_ia_pendiente_de_revision_puede) else getString(R.string.rules_sheet_revisada_por_administracion)) + "\n" +
                entry.sourceTitle + "\n" + getString(R.string.rules_sheet_source, entry.sourceVersion) + getString(R.string.rules_sheet_revision) + entry.revision
            setTextColor(Color.WHITE); textSize = 17f; setTextIsSelectable(true)
        })
        detail.addView(Button(requireContext()).apply {
            text = getString(R.string.rules_sheet_abrir_fuente)
            setOnClickListener {
                if (RulesAnswer.validSource(entry.sourceUrl)) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.sourceUrl))) }
                    catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context, getString(R.string.rules_sheet_no_hay_navegador_disponible), Toast.LENGTH_LONG).show()
                    }
                }
            }
        })
        entry.sources.filter { it.second != entry.sourceUrl }.distinctBy { it.second }.forEach { (title, url) ->
            detail.addView(Button(requireContext()).apply {
                text = getString(R.string.rules_sheet_source, title)
                setOnClickListener {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, getString(R.string.rules_sheet_no_hay_navegador_disponible), Toast.LENGTH_LONG).show() }
                }
            })
        }
        if (CatalogUpdates.isAdmin()) detail.addView(Button(requireContext()).apply {
            text = getString(R.string.rules_sheet_editar_o_retirar_respuesta)
            setOnClickListener { startActivity(Intent(context, RulesAnswerAdmin::class.java).putExtra("answerId", entry.id)) }
        })
        parent.addView(detail, 0)
    }
}
