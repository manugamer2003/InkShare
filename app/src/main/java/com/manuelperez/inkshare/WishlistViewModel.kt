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
    val status = MutableLiveData("Cargando Wishlist…")
    val editable = MutableLiveData(false)
    private val ref = FirebaseFirestore.getInstance().collection("users").document(owner).collection("wishlist")
    private var listener: ListenerRegistration? = null
    init {
        viewModelScope.launch {
            try {
                cards.value = withContext(Dispatchers.IO) { CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS)) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = "No se pudo cargar el catálogo." }
        }
    }
    fun start() {
        if (listener != null) return
        listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (FirebaseAuth.getInstance().currentUser?.uid != viewer) {
                wanted.value = emptySet(); editable.value = false; status.value = "La sesión ha cambiado. Vuelve a entrar."; return@addSnapshotListener
            }
            if (error != null) {
                wanted.value = emptySet(); editable.value = false
                status.value = if (readOnly) "No se puede consultar esta Wishlist. Necesitas conexión y amistad mutua."
                    else "No se pudo acceder a Wishlist. Comprueba la conexión y que las reglas de Firebase estén actualizadas."
            } else if (snapshot != null) {
                if (readOnly && snapshot.metadata.isFromCache) {
                    wanted.value = emptySet(); status.value = "Conecta para comprobar la amistad y cargar la Wishlist."; return@addSnapshotListener
                }
                wanted.value = snapshot.documents.mapNotNull { doc ->
                    doc.getLong("cardId")?.takeIf { it in 1..Int.MAX_VALUE.toLong() && doc.id == it.toString() }?.toInt()
                }.toSet()
                editable.value = !readOnly
                status.value = when {
                    snapshot.metadata.hasPendingWrites() -> "Cambios guardados en el móvil, pendientes de sincronizar."
                    snapshot.metadata.isFromCache -> "Mostrando datos del móvil. Se sincronizarán al conectar."
                    readOnly -> "Wishlist compartida · Solo lectura"
                    else -> "Wishlist sincronizada con Firebase. Toca una carta para marcarla o desmarcarla."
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
            if (FirebaseAuth.getInstance().currentUser?.uid == viewer) status.value = "No se pudo guardar el cambio. Revisa las reglas de Firebase y la conexión."
        }
    }
    override fun onCleared() { stop() }
}
