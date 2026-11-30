package com.manuelperez.inkshare

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.ListenerRegistration
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class CollectionViewModel(app: Application, state: SavedStateHandle) : AndroidViewModel(app) {
    private val ownerUid = state.get<String>("collectionOwnerUid")?.takeIf { it.isNotBlank() } ?: Session.uid()
    val readOnly = ownerUid != Session.uid()
    val ownerName = state.get<String>("collectionOwnerName").orEmpty()
    private var viewing = false
    val cards = MutableLiveData<List<LorcanaCard>>(emptyList())
    val counts = MutableLiveData<Map<String, Int>>(emptyMap())
    val message = MutableLiveData(str(R.string.collection_vm_cargando_catalogo))
    val syncStatus = MutableLiveData(str(R.string.collection_vm_conectando_con_tu_coleccion_en))
    val busy = MutableLiveData(false)
    val candidates = MutableLiveData<List<LorcanaCard>?>(null)
    private val repository = CollectionRepository(ownerUid)
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var listener: ListenerRegistration? = null
    init {
        viewModelScope.launch {
            busy.value = true
            try {
                cards.value = withContext(Dispatchers.IO) {
                    CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS))
                }
                message.value = str(R.string.collection_vm_cartas_nombres_en_ingles, cards.value!!.size)
                if (!readOnly || viewing) startListening()
                if (!readOnly) viewModelScope.launch {
                    CollectionSync.account(ownerUid).updates.collect { syncStatus.value = it.text }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = str(R.string.collection_vm_error_al_cargar, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    private fun startListening() {
        if (listener != null) return
        listener = repository.listen({ values, cached ->
            if (readOnly && !viewing) return@listen
            // Never display cached private data without a fresh server authorization.
            counts.value = if (readOnly && cached) emptyMap() else values
            if (readOnly) syncStatus.value = when {
                readOnly && cached -> str(R.string.collection_vm_conecta_a_internet_para_comprobar)
                readOnly -> str(R.string.collection_vm_coleccion_de_solo_lectura, ownerName)
                cached -> str(R.string.collection_vm_guardado_en_el_movil_pendiente)
                else -> str(R.string.collection_vm_coleccion_sincronizada_con_firebase)
            }
        }, { error ->
            if (readOnly) counts.value = emptyMap()
            syncStatus.value = if (readOnly) str(R.string.collection_vm_no_se_puede_ver_esta)
                else str(R.string.collection_vm_error_al_sincronizar_comprueba_la, error.localizedMessage)
        })
    }
    fun openSharedView() {
        if (!readOnly) return
        viewing = true
        if (!cards.value.isNullOrEmpty()) startListening()
    }
    fun closeSharedView() {
        if (!readOnly) return
        viewing = false
        listener?.remove(); listener = null
        counts.value = emptyMap()
    }
    fun count(card: LorcanaCard, foil: Boolean) = counts.value.orEmpty()[CollectionStore.key(card.id, foil)] ?: 0
    fun change(card: LorcanaCard, foil: Boolean, delta: Int) {
        if (readOnly || busy.value == true) return
        busy.value = true
        viewModelScope.launch {
            try {
                repository.change(card, foil, delta)
                message.value = str(R.string.collection_vm_cambio_guardado_en_el_movil)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = str(R.string.collection_vm_no_se_pudo_guardar_el, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    fun scan(uri: Uri) {
        if (readOnly || busy.value == true || cards.value.isNullOrEmpty()) return
        busy.value = true
        message.value = str(R.string.collection_vm_leyendo_la_fotografia)
        viewModelScope.launch {
            try {
                val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(getApplication(), uri) }
                val text = recognizer.process(image).await().text
                val catalogue = cards.value.orEmpty()
                candidates.value = withContext(Dispatchers.Default) { CardCatalog.match(catalogue, text) }
                message.value = if (candidates.value.isNullOrEmpty()) str(R.string.collection_vm_sin_coincidencias_prueba_otra_foto) else str(R.string.collection_vm_verifica_la_edicion_y_el)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = str(R.string.collection_vm_no_se_pudo_leer_la, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    override fun onCleared() { listener?.remove(); recognizer.close(); super.onCleared() }
}
