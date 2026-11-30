package com.manuelperez.inkshare

import android.app.Application
import androidx.lifecycle.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import kotlinx.coroutines.*

class WishlistViewModel(app: Application, state: SavedStateHandle) : AndroidViewModel(app) {
    private val viewer = Session.uid()
    val owner = state.get<String>("wishlistOwnerUid")?.takeIf { it.isNotBlank() } ?: viewer
    val ownerName = state.get<String>("wishlistOwnerName").orEmpty()
    val readOnly = owner != viewer
    val cards = MutableLiveData<List<LorcanaCard>>(emptyList())
    val wanted = MutableLiveData<Set<Int>>(emptySet())
    val status = MutableLiveData(str(R.string.wishlist_vm_cargando_wishlist))
    val editable = MutableLiveData(false)
    private val ref = FirebaseFirestore.getInstance().collection("users").document(owner).collection("wishlist")
    private var listener: ListenerRegistration? = null
    init {
        viewModelScope.launch {
            try {
                cards.value = withContext(Dispatchers.IO) { CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS)) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = str(R.string.wishlist_vm_no_se_pudo_cargar_el) }
        }
    }
    fun start() {
        if (listener != null) return
        listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (FirebaseAuth.getInstance().currentUser?.uid != viewer) {
                wanted.value = emptySet(); editable.value = false; status.value = str(R.string.wishlist_vm_la_sesion_ha_cambiado_vuelve); return@addSnapshotListener
            }
            if (error != null) {
                wanted.value = emptySet(); editable.value = false
                status.value = if (readOnly) str(R.string.wishlist_vm_no_se_puede_consultar_esta)
                    else str(R.string.wishlist_vm_no_se_pudo_acceder_a)
            } else if (snapshot != null) {
                if (readOnly && snapshot.metadata.isFromCache) {
                    wanted.value = emptySet(); status.value = str(R.string.wishlist_vm_conecta_para_comprobar_la_amistad); return@addSnapshotListener
                }
                wanted.value = snapshot.documents.mapNotNull { doc ->
                    doc.getLong("cardId")?.takeIf { it in 1..Int.MAX_VALUE.toLong() && doc.id == it.toString() }?.toInt()
                }.toSet()
                editable.value = !readOnly
                status.value = when {
                    snapshot.metadata.hasPendingWrites() -> str(R.string.wishlist_vm_cambios_guardados_en_el_movil)
                    snapshot.metadata.isFromCache -> str(R.string.wishlist_vm_mostrando_datos_del_movil_se)
                    readOnly -> str(R.string.wishlist_vm_wishlist_compartida_solo_lectura)
                    else -> str(R.string.wishlist_vm_wishlist_sincronizada_con_firebase_toca)
                }
            }
        }
    }
    fun stop() {
        listener?.remove(); listener = null
        editable.value = false
        if (readOnly) wanted.value = emptySet()
    }
    fun toggle(card: LorcanaCard) {
        if (readOnly || editable.value != true || FirebaseAuth.getInstance().currentUser?.uid != viewer) return
        val doc = ref.document(card.id.toString())
        val task = if (card.id in wanted.value.orEmpty()) doc.delete() else doc.set(mapOf("cardId" to card.id, "updatedAt" to FieldValue.serverTimestamp()))
        task.addOnFailureListener {
            if (FirebaseAuth.getInstance().currentUser?.uid == viewer) status.value = str(R.string.wishlist_vm_no_se_pudo_guardar_el)
        }
    }
    override fun onCleared() { stop() }
}
