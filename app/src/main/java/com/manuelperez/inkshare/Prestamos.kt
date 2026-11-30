package com.manuelperez.inkshare

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.tabs.TabLayout
import java.text.DateFormat

class Prestamos : AppCompatActivity() {
    private val model: LoansViewModel by viewModels()
    private val friends: FriendsViewModel by viewModels()
    private val collection: CollectionViewModel by viewModels()
    private var visibleRequests: List<LoanRequest> = emptyList()
    private var visible: List<Loan> = emptyList()
    private lateinit var listAdapter: ArrayAdapter<String>
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireProfile()) return
        enableEdgeToEdge()
        setContentView(R.layout.activity_prestamos)
        applyInsets()
        if (savedInstanceState == null && intent.hasExtra("pushTab")) {
            model.tab = intent.getIntExtra("pushTab", 0).coerceIn(0, 3)
            intent.getStringExtra("pushBody")?.let { body ->
                AlertDialog.Builder(this).setTitle("InkShare").setMessage(body).setPositiveButton(getString(R.string.prestamos_ver), null).show()
            }
        }
        model.history = model.tab == 1
        if (intent.hasExtra("collectionOwnerUid")) {
            model.requesting = true
            if (model.friend.value == null) model.friend.value = Friend(intent.getStringExtra("collectionOwnerUid")!!, intent.getStringExtra("collectionOwnerName").orEmpty())
            if (savedInstanceState == null) {
                model.composing = true
                val cardId = intent.getIntExtra("requestedCardId", 0)
                if (cardId > 0) model.put(LoanItem(cardId, intent.getStringExtra("requestedCardName").orEmpty(),
                    intent.getStringExtra("requestedCardIdentifier").orEmpty(), intent.getBooleanExtra("requestedFoil", false), 1))
            }
        }
        listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        findViewById<ListView>(R.id.loanList).apply {
            adapter = listAdapter
            setOnItemClickListener { _, _, position, _ -> if (model.tab >= 2) visibleRequests.getOrNull(position)?.let { requestDetails(it) } else visible.getOrNull(position)?.let { details(it) } }
        }
        findViewById<TabLayout>(R.id.loanTabs).apply {
            tabMode = TabLayout.MODE_SCROLLABLE
            addTab(newTab().setText(getString(R.string.prestamos_activos))); addTab(newTab().setText(getString(R.string.prestamos_historicos)))
            addTab(newTab().setText(getString(R.string.prestamos_recibidas))); addTab(newTab().setText(getString(R.string.prestamos_enviadas)))
            getTabAt(model.tab)?.select()
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) { model.tab = tab.position; model.history = tab.position == 1; refresh() }
                override fun onTabUnselected(tab: TabLayout.Tab) {}
                override fun onTabReselected(tab: TabLayout.Tab) {}
            })
        }
        findViewById<Button>(R.id.newLoan).setOnClickListener { model.composing = true; if (model.requesting) model.friend.value = Friend(intent.getStringExtra("collectionOwnerUid")!!, intent.getStringExtra("collectionOwnerName").orEmpty()); refresh() }
        findViewById<Button>(R.id.pickFriend).setOnClickListener {
            val rows = friends.friends.value.orEmpty()
            if (rows.isEmpty()) toast(getString(R.string.prestamos_anade_un_amigo_en_mis))
            else AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_a_quien_prestas_las_cartas))
                .setItems(rows.map { "@${it.username}" }.toTypedArray()) { _, i -> model.friend.value = rows[i] }.show()
        }
        findViewById<Button>(R.id.addLoanCard).setOnClickListener { chooseCard() }
        findViewById<Button>(R.id.cancelLoan).setOnClickListener {
            AlertDialog.Builder(this).setMessage(getString(R.string.prestamos_descartar_este_borrador))
                .setPositiveButton(getString(R.string.prestamos_descartar)) { _, _ -> model.discard(); refresh() }.setNegativeButton(getString(R.string.prestamos_seguir_editando), null).show()
        }
        findViewById<Button>(R.id.saveLoan).setOnClickListener {
            val target = model.friend.value ?: return@setOnClickListener
            AlertDialog.Builder(this).setTitle(if (model.requesting) getString(R.string.prestamos_pedir_cartas_a, target.username) else getString(R.string.prestamos_crear_prestamo_a, target.username))
                .setMessage(model.draft.value.orEmpty().joinToString("\n\n") { it.label() })
                .setPositiveButton(if (model.requesting) getString(R.string.prestamos_enviar_solicitud) else getString(R.string.prestamos_newloan)) { _, _ -> if (model.requesting) model.sendRequest() else model.create() }.setNegativeButton(getString(R.string.prestamos_revisar), null).show()
        }
        model.requests.observe(this) { refresh() }
        model.loans.observe(this) { refresh() }
        model.lentCounts.observe(this) { refresh() }
        model.draft.observe(this) { refresh() }
        model.friend.observe(this) { refresh() }
        model.busy.observe(this) { refresh() }
        model.status.observe(this) { findViewById<TextView>(R.id.loanStatus).text = it; refresh() }
        collection.cards.observe(this) { refresh() }
        collection.counts.observe(this) { refresh() }
        friends.status.observe(this) { findViewById<TextView>(R.id.friendStatus).text = it }
    }
    private fun refresh() {
        val busy = model.busy.value == true
        if (!collection.readOnly) {
            val lent = model.lentCounts.value
            val counts = collection.counts.value.orEmpty()
            val inventory = if (lent == null) getString(R.string.prestamos_disponibilidad_pendiente_de_confirmar) else {
                val available = counts.entries.sumOf { (key, total) -> (total - (lent[key] ?: 0)).coerceAtLeast(0) }
                getString(R.string.prestamos_disponibles_prestadas_en_total, available, lent.values.sum(), counts.values.sum()) +
                    if (model.availabilityCached) getString(R.string.prestamos_datos_guardados) else ""
            }
            findViewById<TextView>(R.id.loanStatus).text = model.status.value.orEmpty() + getString(R.string.prestamos_tu_coleccion) + inventory
        }
        findViewById<Button>(R.id.newLoan).text = if (model.requesting) getString(R.string.prestamos_pedir_otro_prestamo) else getString(R.string.prestamos_newloan)
        findViewById<Button>(R.id.saveLoan).text = if (model.requesting) getString(R.string.prestamos_revisar_y_enviar_solicitud) else getString(R.string.prestamos_saveloan)
        findViewById<Button>(R.id.pickFriend).visibility = if (model.requesting) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.loanDraftHelp).text = if (model.requesting) getString(R.string.prestamos_request_help, intent.getStringExtra("collectionOwnerName")) else getString(R.string.prestamos_elige_hasta_10_cartas_acabados)

        findViewById<View>(R.id.loanDraft).visibility = if (model.composing) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.newLoan).visibility = if (model.composing) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.pickFriend).text = model.friend.value?.let { getString(R.string.prestamos_friend, it.username) } ?: getString(R.string.prestamos_pickfriend)
        listOf(R.id.pickFriend, R.id.cancelLoan, R.id.newLoan).forEach { findViewById<View>(it).isEnabled = !busy }
        findViewById<Button>(R.id.addLoanCard).isEnabled = !busy && !collection.cards.value.isNullOrEmpty()
        findViewById<Button>(R.id.saveLoan).isEnabled = !busy && model.friend.value != null && !model.draft.value.isNullOrEmpty()
        val items = findViewById<LinearLayout>(R.id.draftItems)
        items.removeAllViews()
        model.draft.value.orEmpty().forEach { item ->
            items.addView(Button(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    val gap = resources.getDimensionPixelSize(R.dimen.button_half_gap)
                    topMargin = gap
                    bottomMargin = gap
                }
                text = getString(R.string.prestamos_quitar, item.label()); isEnabled = !busy
                setOnClickListener { model.remove(item) }
            })
        }
        visible = model.loans.value.orEmpty().filter { it.closed == model.history }
        listAdapter.clear()
        listAdapter.addAll(visible.map {
            (if (it.lenderUid == model.uid) getString(R.string.prestamos_lent_to, it.borrowerName) else getString(R.string.prestamos_received_from, it.lenderName)) + "\n" +
                (if (it.closed) getString(R.string.prestamos_cards_returned, it.items.sumOf { item -> item.quantity }, date(it.closedAt))
                else getString(R.string.prestamos_cards_pending, it.remaining.sum(), date(it.createdAt)))
        })
        if (model.tab >= 2) {
            visibleRequests = model.requests.value.orEmpty().filter { if (model.tab == 2) it.lenderUid == model.uid else it.borrowerUid == model.uid }
            listAdapter.clear()
            listAdapter.addAll(visibleRequests.map {
                getString(if (model.tab == 2) R.string.prestamos_request_from else R.string.prestamos_request_to, if (model.tab == 2) it.borrowerName else it.lenderName, requestStatus(it.status), it.items.sumOf { row -> row.quantity })
            })
        }
        findViewById<TextView>(R.id.noLoans).apply {
            visibility = if (if (model.tab >= 2) visibleRequests.isEmpty() else visible.isEmpty()) View.VISIBLE else View.GONE
            text = if (model.tab >= 2) getString(R.string.prestamos_no_hay_solicitudes_en_esta) else if (model.history) getString(R.string.prestamos_todavia_no_hay_prestamos_cerrados) else getString(R.string.prestamos_no_hay_prestamos_activos)
        }
    }
    private fun loanCardLabel(card: LorcanaCard): String = getString(R.string.prestamos_texto, card.name, card.identifier) +
        if (model.requesting) "" else "\n" + listOf(false, true)
            .filter { if (it) card.hasFoil else card.hasNormal }.joinToString("\n") {
                "${if (it) "Foil" else "Normal"}: ${model.availability(card.id, it, collection.count(card, it))}"
            }
    private fun chooseCard() {
        val cards = collection.cards.value.orEmpty().filter { collection.count(it, false) + collection.count(it, true) > 0 }
        if (cards.isEmpty()) { toast(getString(R.string.prestamos_no_hay_cartas_disponibles_en)); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 8) }
        val search = EditText(this).apply { hint = getString(R.string.prestamos_buscar_carta_o_edicion); inputType = InputType.TYPE_CLASS_TEXT }
        val list = ListView(this)
        var rows = cards
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, rows.map { loanCardLabel(it) })
        list.adapter = adapter
        box.addView(search); box.addView(list, LinearLayout.LayoutParams(-1, (310 * resources.displayMetrics.density).toInt()))
        val dialog = AlertDialog.Builder(this).setTitle(if (model.requesting) getString(R.string.prestamos_cartas_de_tu_amigo) else getString(R.string.prestamos_cartas_de_tu_coleccion)).setView(box).setNegativeButton(getString(R.string.common_cancelar), null).create()
        search.doAfterTextChanged { text ->
            val terms = normalize(text.toString()).split(" ")
            rows = cards.filter { card -> terms.all { it in card.search } }
            adapter.clear(); adapter.addAll(rows.map { loanCardLabel(it) })
        }
        list.setOnItemClickListener { _, _, position, _ -> dialog.dismiss(); quantity(rows[position]) }
        dialog.show()
    }
    private fun quantity(card: LorcanaCard) {
        val finishes = listOf(false, true).filter { collection.count(card, it) > 0 }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 8, 32, 8) }
        val finish = Spinner(this).apply { adapter = ArrayAdapter(this@Prestamos, android.R.layout.simple_spinner_dropdown_item,
            finishes.map { getString(R.string.prestamos_finish_choice, if (it) getString(R.string.common_foil) else getString(R.string.common_normal), if (model.requesting) getString(R.string.prestamos_in_collection, collection.count(card, it)) else model.availability(card.id, it, collection.count(card, it))) }) }
        val amount = EditText(this).apply { hint = getString(R.string.prestamos_cantidad); inputType = InputType.TYPE_CLASS_NUMBER; setText("1") }
        box.addView(finish); box.addView(amount)
        val dialog = AlertDialog.Builder(this).setTitle(card.name).setView(box).setPositiveButton(getString(R.string.prestamos_anadir), null).setNegativeButton(getString(R.string.common_cancelar), null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val foil = finishes.getOrNull(finish.selectedItemPosition) ?: return@setOnClickListener
                val qty = amount.text.toString().toIntOrNull()
                if (qty == null || qty !in 1..collection.count(card, foil)) { amount.error = getString(R.string.prestamos_indica_una_cantidad_entre_1, collection.count(card, foil)); return@setOnClickListener }
                val key = CollectionStore.key(card.id, foil)
                if (model.draft.value.orEmpty().size >= 10 && model.draft.value.orEmpty().none { it.key == key }) { toast(getString(R.string.prestamos_maximo_10_cartas_acabados_distintos)); return@setOnClickListener }
                model.put(LoanItem(card.id, card.name, card.identifier, foil, qty)); dialog.dismiss()
            }
        }
        dialog.show()
    }
    override fun onStart() { super.onStart(); if (::listAdapter.isInitialized && Session.ready()) collection.openSharedView() }
    override fun onStop() { if (::listAdapter.isInitialized) collection.closeSharedView(); super.onStop() }
    private fun requestStatus(value: String) = when(value) {
        "pending" -> getString(R.string.prestamos_pendiente); "accepted" -> getString(R.string.prestamos_aceptada); "rejected" -> getString(R.string.prestamos_rechazada); else -> getString(R.string.prestamos_cancelada)
    }
    private fun requestDetails(request: LoanRequest) {
        val builder = AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_pide_a, request.borrowerName, request.lenderName))
            .setMessage("${requestStatus(request.status)}\n\n" + request.items.joinToString("\n\n") { it.label() })
            .setNegativeButton(getString(R.string.common_volver), null)
        if (request.status == "pending" && model.busy.value != true) {
            if (request.lenderUid == model.uid) {
                builder.setPositiveButton(getString(R.string.common_aceptar)) { _, _ ->
                    AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_aceptar_y_crear_el_prestamo))
                        .setMessage(getString(R.string.prestamos_se_registraran_estas_cartas_como, request.borrowerName))
                        .setPositiveButton(getString(R.string.common_aceptar)) { _, _ -> model.respond(request, "accepted") }
                        .setNegativeButton(getString(R.string.common_volver), null).show()
                }.setNeutralButton(getString(R.string.common_rechazar)) { _, _ -> model.respond(request, "rejected") }
            } else builder.setNeutralButton(getString(R.string.prestamos_cancelar_solicitud)) { _, _ -> model.respond(request, "cancelled") }
        }
        builder.show()
    }
    private fun details(loan: Loan) {
        val builder = AlertDialog.Builder(this).setTitle("@${loan.lenderName} → @${loan.borrowerName}")
            .setMessage(getString(R.string.prestamos_created, date(loan.createdAt)) + (if (loan.closed) getString(R.string.prestamos_returned, date(loan.closedAt)) else getString(R.string.prestamos_pendiente_de_devolucion)) +
                "\n\n" + loan.items.mapIndexed { i, item ->
                    getString(R.string.prestamos_loan_item, item.name, item.identifier, if (item.foil) getString(R.string.common_foil) else getString(R.string.common_normal), item.quantity, item.quantity - loan.remaining[i], loan.remaining[i]) +
                        if (loan.lenderUid == model.uid && !collection.readOnly)
                            getString(R.string.prestamos_tu_coleccion_2, model.availability(item.cardId, item.foil, collection.counts.value?.get(item.key) ?: 0)) else ""
                }.joinToString("\n\n")).setNegativeButton(getString(R.string.common_volver), null)
        if (!loan.closed && loan.lenderUid == model.uid && model.busy.value != true) builder.setPositiveButton(getString(R.string.prestamos_registrar_devolucion)) { _, _ ->
            AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_has_recibido_todas_las_cartas))
                .setMessage(getString(R.string.prestamos_el_prestamo_se_cerrara_y))
                .setPositiveButton(getString(R.string.prestamos_si_cerrar_prestamo)) { _, _ -> model.close(loan) }.setNegativeButton(getString(R.string.common_cancelar), null).show()
        }
        if (!loan.closed && loan.lenderUid == model.uid && model.busy.value != true) {
            builder.setNeutralButton(getString(R.string.prestamos_editar_pendientes)) { _, _ -> editRemaining(loan) }
        }
        builder.show()
    }
    private fun editRemaining(loan: Loan) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        box.addView(TextView(this).apply {
            text = getString(R.string.prestamos_indica_cuantas_copias_siguen_prestadas)
        })
        val inputs = loan.items.mapIndexed { i, item ->
            box.addView(TextView(this).apply {
                text = getString(R.string.prestamos_loan_item_total, item.name, item.identifier, if (item.foil) getString(R.string.common_foil) else getString(R.string.common_normal), item.quantity)
                setPadding(0, (16 * resources.displayMetrics.density).toInt(), 0, 0)
            })
            EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = getString(R.string.prestamos_copias_pendientes)
                setText(loan.remaining[i].toString())
                box.addView(this)
            }
        }
        val scroll = ScrollView(this).apply { addView(box) }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_editar_cartas_pendientes))
            .setView(scroll).setPositiveButton(getString(R.string.prestamos_revisar_cambios), null).setNegativeButton(getString(R.string.common_cancelar), null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                var valid = true
                val counts = inputs.mapIndexed { i, input ->
                    val number = input.text.toString().toIntOrNull()
                    if (number == null || number !in 0..loan.items[i].quantity) {
                        input.error = "Entre 0 y ${loan.items[i].quantity}"; valid = false
                    }
                    number ?: 0
                }
                if (!valid) return@setOnClickListener
                if (counts == loan.remaining) { dialog.dismiss(); return@setOnClickListener }
                AlertDialog.Builder(this).setTitle(getString(R.string.prestamos_confirmar_devolucion))
                    .setMessage(loan.items.mapIndexed { i, item -> getString(R.string.prestamos_pendientes_de, item.name, counts[i], item.quantity) }.joinToString("\n") +
                        if (counts.all { it == 0 }) getString(R.string.prestamos_se_cerrara_el_prestamo_y) else getString(R.string.prestamos_ambos_vereis_las_cantidades_actualizadas))
                    .setPositiveButton(getString(R.string.common_guardar)) { _, _ -> model.updateRemaining(loan, counts); dialog.dismiss() }
                    .setNegativeButton(getString(R.string.prestamos_seguir_editando), null).show()
            }
        }
        dialog.show()
    }
    private fun date(value: com.google.firebase.Timestamp?) = value?.toDate()?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(it) } ?: getString(R.string.prestamos_pendiente_de_sincronizar)
    private fun toast(message: String) { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
}
