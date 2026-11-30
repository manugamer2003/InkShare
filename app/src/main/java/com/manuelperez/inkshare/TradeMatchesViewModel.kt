package com.manuelperez.inkshare

import android.app.Application
import androidx.lifecycle.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await

/**
 * Cruza mi wishlist con las ventas de mis amigos y mis ventas con sus wishlists.
 * Solo pide a Firebase las cartas que pueden coincidir (consultas whereIn de 30 en 30),
 * así se cobran las coincidencias y no las ventas completas de cada amigo.
 * Se calcula al abrir la pantalla o al pulsar Actualizar, nunca en segundo plano.
 */
class TradeMatchesViewModel(app: Application, state: SavedStateHandle) : AndroidViewModel(app) {
    private val viewer = Session.uid()
    private val db = FirebaseFirestore.getInstance()
    private val user = db.collection("users").document(viewer)
    // Las ventas propias llegan desde la pantalla de Ventas para no volver a leerlas.
    private val passedSales: Set<Int>? = state.get<IntArray>("mySales")?.toSet()
    val cards = MutableLiveData<Map<Int, LorcanaCard>>(emptyMap())
    val wanted = MutableLiveData<List<WantedMatch>>(emptyList())
    val offered = MutableLiveData<List<OfferedMatch>>(emptyList())
    val status = MutableLiveData("Buscando coincidencias con tus amigos…")
    val busy = MutableLiveData(false)
    var tab = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            try {
                cards.value = withContext(Dispatchers.IO) {
                    CardCatalog.parse(CatalogUpdates.read(app, CatalogPackage.CARDS)).associateBy { it.id }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = "No se pudo cargar el catálogo." }
        }
        load()
    }

    private fun checkAccount() = check(FirebaseAuth.getInstance().currentUser?.uid == viewer) { "La sesión ha cambiado. Vuelve a entrar." }

    private fun cardId(doc: DocumentSnapshot): Int? =
        doc.getLong("cardId")?.takeIf { it in 1..Int.MAX_VALUE.toLong() && doc.id == it.toString() }?.toInt()

    private fun offer(doc: DocumentSnapshot): SaleOffer? {
        val normal = doc.getLong("normal"); val foil = doc.getLong("foil")
        return if (normal != null && foil != null && normal in 0..9999 && foil in 0..9999) SaleOffer(normal.toInt(), foil.toInt()) else null
    }

    fun load() {
        if (job?.isActive == true) return
        busy.value = true
        status.value = "Buscando coincidencias con tus amigos…"
        job = viewModelScope.launch {
            try {
                checkAccount()
                val myWishlist = user.collection("wishlist").get().await().documents.mapNotNull { cardId(it) }.toSet()
                val mySales = passedSales ?: user.collection("sales").get().await().documents.mapNotNull { cardId(it) }.toSet()
                val friends = user.collection("friends").get().await().documents
                    .mapNotNull { doc -> doc.getString("username")?.let { Friend(doc.id, it) } }
                val wishChunks = TradeMatches.chunks(myWishlist)
                val saleChunks = TradeMatches.chunks(mySales)
                val results = friends.map { friend ->
                    async {
                        try {
                            val base = db.collection("users").document(friend.uid)
                            val sales = mutableMapOf<Int, SaleOffer?>()
                            for (chunk in wishChunks) base.collection("sales").whereIn("cardId", chunk).get().await()
                                .documents.forEach { doc -> cardId(doc)?.let { sales[it] = offer(doc) } }
                            val wishes = mutableSetOf<Int>()
                            for (chunk in saleChunks) base.collection("wishlist").whereIn("cardId", chunk).get().await()
                                .documents.forEach { doc -> cardId(doc)?.let { wishes.add(it) } }
                            Triple<Friend, Map<Int, SaleOffer?>, Set<Int>>(friend, sales, wishes)
                        } catch (e: CancellationException) { throw e }
                        // Amistad no mutua o sin conexión: se omite ese amigo y se avisa.
                        catch (_: Exception) { null }
                    }
                }.awaitAll()
                val unavailable = results.count { it == null }
                val ok = results.filterNotNull()
                checkAccount()
                wanted.value = TradeMatches.wanted(myWishlist, ok.associate { it.first to it.second })
                offered.value = TradeMatches.offered(mySales, ok.associate { it.first to it.third })
                status.value = when {
                    friends.isEmpty() -> "Todavía no tienes amigos. Añádelos en Amigos para ver coincidencias."
                    myWishlist.isEmpty() && mySales.isEmpty() -> "Tu Wishlist y tus ventas están vacías. Marca cartas para encontrar coincidencias."
                    else -> "Revisados ${ok.size} de ${friends.size} amigos." +
                        if (unavailable > 0) " $unavailable no disponibles (sin conexión o amistad no mutua)." else ""
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                status.value = "No se pudieron buscar coincidencias. Comprueba la conexión. ${e.localizedMessage.orEmpty()}"
            } finally { busy.value = false }
        }
    }
}
