package com.manuelperez.inkshare

import android.app.Application
import androidx.lifecycle.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import kotlinx.coroutines.*

class SalesViewModel(app: Application, state: SavedStateHandle) : AndroidViewModel(app) {
    private val viewer = Session.uid()
    val owner = state.get<String>("salesOwnerUid")?.takeIf { it.isNotBlank() } ?: viewer
    val ownerName = state.get<String>("salesOwnerName").orEmpty()
    val readOnly = owner != viewer
    val cards = MutableLiveData<List<LorcanaCard>>(emptyList())
    val wanted = MutableLiveData<Set<Int>>(emptySet())
    val offers = MutableLiveData<Map<Int, Pair<Int, Int>?>>(emptyMap())
    fun saleTotal(id: Int): Long? = if (id !in wanted.value.orEmpty()) 0L else
        offers.value?.get(id)?.let { it.first.toLong() + it.second }
    fun saleLabel(id: Int): String = if (id !in wanted.value.orEmpty()) str(R.string.sales_vm_no_esta_en_venta) else
        offers.value?.get(id)?.let { str(R.string.sales_vm_en_venta_normales_foil_copias, it.first, it.second, it.first.toLong() + it.second) }
            ?: str(R.string.sales_vm_en_venta_cantidad_sin_especificar)
    val status = MutableLiveData(str(R.string.sales_vm_cargando_cartas_a_la_venta))
    val editable = MutableLiveData(false)
    val counts = MutableLiveData<Map<String, Int>?>(null)
    val countStatus = MutableLiveData(str(R.string.sales_vm_cargando_cantidades_de_la_coleccion))
    private var countListener: ListenerRegistration? = null
    fun count(id: Int, foil: Boolean): Int? = counts.value?.let { it[CollectionStore.key(id, foil)] ?: 0 }
    fun total(id: Int): Long? = counts.value?.let { (count(id, false) ?: 0).toLong() + (count(id, true) ?: 0).toLong() }
    private val ref = FirebaseFirestore.getInstance().collection("users").document(owner).collection("sales")
    private var listener: ListenerRegistration? = null
    init {
        viewModelScope.launch {
            try {
                cards.value = withContext(Dispatchers.IO) { CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS)) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = str(R.string.sales_vm_no_se_pudo_cargar_el) }
        }
    }
    fun start() {
        if (listener != null) return
        countListener = CollectionRepository(owner).listen({ values, cached ->
            if (FirebaseAuth.getInstance().currentUser?.uid != viewer || (readOnly && cached)) {
                counts.value = null
                countStatus.value = str(R.string.sales_vm_conecta_para_comprobar_las_cantidades)
            } else {
                counts.value = values
                countStatus.value = str(R.string.sales_vm_cantidades_de_la_coleccion_normal)
            }
        }, {
            counts.value = null
            countStatus.value = str(R.string.sales_vm_no_se_pudieron_cargar_las)
        })
        listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (FirebaseAuth.getInstance().currentUser?.uid != viewer) {
                counts.value = null; wanted.value = emptySet(); editable.value = false; status.value = str(R.string.sales_vm_la_sesion_ha_cambiado_vuelve); return@addSnapshotListener
            }
            if (error != null) {
                counts.value = null; wanted.value = emptySet(); editable.value = false
                status.value = if (readOnly) str(R.string.sales_vm_no_se_pueden_consultar_estas)
                    else str(R.string.sales_vm_no_se_pudo_acceder_a)
            } else if (snapshot != null) {
                if (readOnly && snapshot.metadata.isFromCache) {
                    counts.value = null; wanted.value = emptySet(); status.value = str(R.string.sales_vm_conecta_para_comprobar_la_amistad); return@addSnapshotListener
                }
                offers.value = snapshot.documents.mapNotNull { doc ->
                    val id = doc.getLong("cardId")?.toInt() ?: return@mapNotNull null
                    val normal = doc.getLong("normal")
                    val foil = doc.getLong("foil")
                    id to if (normal != null && foil != null && normal in 0..9999 && foil in 0..9999)
                        normal.toInt() to foil.toInt() else null
                }.toMap()
                wanted.value = snapshot.documents.mapNotNull { doc ->
                    doc.getLong("cardId")?.takeIf { it in 1..Int.MAX_VALUE.toLong() && doc.id == it.toString() }?.toInt()
                }.toSet()
                editable.value = !readOnly
                status.value = when {
                    snapshot.metadata.hasPendingWrites() -> str(R.string.sales_vm_cambios_guardados_en_el_movil)
                    snapshot.metadata.isFromCache -> str(R.string.sales_vm_mostrando_datos_del_movil_se)
                    readOnly -> str(R.string.sales_vm_cartas_a_la_venta_compartidas)
                    else -> str(R.string.sales_vm_cartas_a_la_venta_sincronizadas)
                }
            }
        }
    }
    fun stop() {
        listener?.remove(); listener = null
        countListener?.remove(); countListener = null
        editable.value = false
        if (readOnly) { wanted.value = emptySet(); counts.value = null }
    }
    fun setSale(card: LorcanaCard, normal: Int, foil: Int) {
        if (readOnly || editable.value != true || FirebaseAuth.getInstance().currentUser?.uid != viewer) return
        require(normal in 0..9999 && foil in 0..9999)
        val db = FirebaseFirestore.getInstance()
        val sale = ref.document(card.id.toString())
        db.runTransaction { tx ->
            if (normal == 0 && foil == 0) tx.delete(sale)
            else {
                val inventory = db.collection("users").document(owner).collection("collection")
                val n = tx.get(inventory.document("${card.id}_normal")).getLong("quantity") ?: 0
                val f = tx.get(inventory.document("${card.id}_foil")).getLong("quantity") ?: 0
                require(normal <= n && foil <= f) { str(R.string.sales_vm_no_puedes_vender_mas_copias) }
                tx.set(sale, mapOf("cardId" to card.id, "normal" to normal, "foil" to foil, "updatedAt" to FieldValue.serverTimestamp()))
            }
        }.addOnFailureListener { error ->
            if (FirebaseAuth.getInstance().currentUser?.uid == viewer) status.value = str(R.string.sales_vm_no_se_guardo_la_venta, error.localizedMessage)
        }
    }
    override fun onCleared() { stop() }
}
