package com.manuelperez.inkshare

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

class BatchScanViewModel(app: android.app.Application, private val state: SavedStateHandle) : androidx.lifecycle.AndroidViewModel(app) {
    val enabled = state.getLiveData("batchEnabled", false)
    val quantities = state.getLiveData<HashMap<String, Int>>("batchCounts", hashMapOf())
    val locked = state.getLiveData("batchLocked", false)
    val busy = MutableLiveData(false)
    val message = MutableLiveData("")
    val gate = BatchScanGate()
    private val owner = state.get<String>("batchOwner") ?: Session.uid().also { state["batchOwner"] = it }
    private var batchId: String
        get() = state.get<String>("batchId") ?: UUID.randomUUID().toString().also { state["batchId"] = it }
        set(value) { state["batchId"] = value }
    fun setQuantity(card: LorcanaCard, foil: Boolean, quantity: Int) {
        if (busy.value == true || locked.value == true) return
        require(quantity in 0..9999)
        require(if (foil) card.hasFoil else card.hasNormal)
        val key = CollectionEntry(card.id, foil, quantity).key
        val copy = HashMap(quantities.value.orEmpty())
        require(quantity == 0 || copy.containsKey(key) || copy.size < 100) { str(R.string.batch_scan_vm_maximo_de_100_cartas_acabados) }
        if (quantity == 0) copy.remove(key) else copy[key] = quantity
        quantities.value = copy
    }
    fun add(card: LorcanaCard, foil: Boolean) {
        try {
            val key = CollectionEntry(card.id, foil, 0).key
            setQuantity(card, foil, (quantities.value?.get(key) ?: 0) + 1)
            message.value = str(R.string.batch_scan_vm_anadida_al_lote_cambia_la, card.name)
        } catch (e: Exception) { message.value = e.localizedMessage }
    }
    fun save(cards: List<LorcanaCard>) {
        if (busy.value == true || quantities.value.isNullOrEmpty()) return
        busy.value = true
        locked.value = true
        val values = quantities.value.orEmpty().toMap()
        val id = batchId
        viewModelScope.launch {
            try {
                check(Session.uid() == owner) { str(R.string.batch_scan_vm_la_sesion_ha_cambiado) }
                CollectionRepository(owner).addScanBatch(id, values, cards)
                quantities.value = hashMapOf()
                batchId = UUID.randomUUID().toString()
                locked.value = false
                message.value = str(R.string.batch_scan_vm_lote_guardado_en_el_movil, values.values.sum())
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is IllegalArgumentException) {
                    locked.value = false
                    message.value = str(R.string.batch_scan_vm_no_se_guardo_el_lote, e.localizedMessage)
                } else message.value = str(R.string.batch_scan_vm_no_se_pudo_confirmar_el, e.localizedMessage)
            } finally { busy.value = false }
        }
    }
}
