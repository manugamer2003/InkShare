package com.manuelperez.inkshare

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DeckBuilderViewModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    companion object { private val diskMutex = Mutex() }
    private val uid = Session.uid()
    private val storage = DeckStorage(app, uid)
    private val cloud = DeckCloudRepository(uid)
    private var cloudListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var cloudReady = false
    private var hasServerSnapshot = false
    private var pendingCloud: Triple<List<SavedDeck>, Boolean, Map<String, Long>>? = null
    private var connecting = false
    private val knownVersions = mutableMapOf<String, Long>()
    val decks = MutableLiveData<List<SavedDeck>>(emptyList())
    val selected = MutableLiveData<SavedDeck?>(null)
    val catalog = MutableLiveData<DeckCatalog>()
    var commanders = emptyMap<Int, CoconutCommander>()
        private set
    val busy = MutableLiveData(true)
    val message = MutableLiveData("Cargando mazos…")
    var ready = false
        private set
    val today get() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
    val byId get() = catalog.value?.cards.orEmpty().associateBy { it.card.id }
    init {
        viewModelScope.launch {
            try {
                val snapshot = CatalogUpdates.snapshot(app)
                commanders = withContext(Dispatchers.IO) {
                    CoconutCommander.parse(snapshot.getString(CatalogPackage.COCONUT))
                }
                val loaded = withContext(Dispatchers.IO) {
                    DeckCatalog.parse(snapshot.getString(CatalogPackage.CARDS)) to storage.read()
                }
                checkAccount()
                catalog.value = loaded.first
                decks.value = loaded.second
                selected.value = loaded.second.find { it.id == state.get<String>("deckId") }
                ready = true
                connectCloud()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = "No se pudieron leer los mazos. Se conserva el archivo: ${e.localizedMessage}" }
            finally { busy.value = false; pendingCloud?.let { (values, cached, versions) -> pendingCloud = null; applyCloud(values, cached, versions) } }
        }
    }
    private fun connectCloud() {
        if (connecting || cloudListener != null) return
        connecting = true
        viewModelScope.launch {
            try {
                message.value = "Conectando mazos con el ordenador…"
                withContext(Dispatchers.IO) { storage.backupBeforeCloud() }
                cloud.importLocal(decks.value.orEmpty())
                checkAccount()
                cloudListener = cloud.listen({ values, cached, versions ->
                    if (busy.value == true) pendingCloud = Triple(values, cached, versions)
                    else applyCloud(values, cached, versions)
                }, { error ->
                    cloudReady = false
                    cloudListener?.remove(); cloudListener = null
                    message.value = "No se pudieron sincronizar los mazos: "+error.localizedMessage+". Se conserva la copia local; reintenta al hacer un cambio."
                })
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = "Mazos locales conservados. No se pudo conectar: "+e.localizedMessage+". Reintenta al hacer un cambio." }
            finally { connecting = false }
        }
    }
    private fun applyCloud(incoming: List<SavedDeck>, cached: Boolean, versions: Map<String, Long>) {
        cloudReady = !cached
        if (cached && !hasServerSnapshot) {
            message.value = "Mazos de este móvil. Conecta a internet para sincronizar y editar."
            return
        }
        if (!cached) hasServerSnapshot = true
        val merged = decks.value.orEmpty().associateBy { it.id }.toMutableMap()
        val live = incoming.associateBy { it.id }
        for ((id, revision) in versions) {
            if (revision >= (knownVersions[id] ?: merged[id]?.cloudRevision ?: 0L)) {
                knownVersions[id] = revision
                live[id]?.let { merged[id] = it } ?: merged.remove(id)
            }
        }
        val values = merged.values.sortedBy { it.id }
        val active = selected.value?.id ?: state.get<String>("deckId")
        decks.value = values
        selected.value = values.find { it.id == active }
        state["deckId"] = selected.value?.id
        message.value = if (cached) "Copia local. Necesitas conexión para guardar cambios." else "Mazos sincronizados con tu cuenta."
        // Capture each received snapshot before switching threads; disk writes are serialized.
        viewModelScope.launch {
            try { diskMutex.withLock { withContext(Dispatchers.IO) { storage.write(values) } } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = "Sincronizado, pero no se pudo actualizar la copia local: "+e.localizedMessage }
        }
    }
    override fun onCleared() { cloudListener?.remove(); super.onCleared() }
    private fun checkAccount() = check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "La sesión ha cambiado" }
    fun select(deck: SavedDeck?) { if (busy.value == true) return; selected.value = deck; state["deckId"] = deck?.id }
    private fun save(transform: (List<SavedDeck>) -> Pair<List<SavedDeck>, String?>) {
        if (!ready || busy.value == true) return
        if (!cloudReady) { message.value = "Conecta a internet para editar mazos sincronizados."; connectCloud(); return }
        busy.value = true
        viewModelScope.launch {
            try {
                checkAccount()
                val latest = decks.value.orEmpty()
                val result = transform(latest)
                val active = result.second
                val values = cloud.save(latest, result.first)
                values.forEach { knownVersions[it.id] = it.cloudRevision }
                latest.filter { old -> values.none { it.id == old.id } }.forEach { knownVersions[it.id] = it.cloudRevision + 1 }
                diskMutex.withLock { withContext(Dispatchers.IO) { storage.write(values) } }
                checkAccount()
                decks.value = values
                selected.value = values.find { it.id == active }
                state["deckId"] = active
                message.value = "Guardado y sincronizado con el ordenador."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message.value = "No se guardó el cambio: ${e.localizedMessage}" }
            finally { busy.value = false; pendingCloud?.let { (values, cached, versions) -> pendingCloud = null; applyCloud(values, cached, versions) } }
        }
    }
    fun create(format: DeckFormat, name: String, commanderId: Int? = null, selectedInks: Set<String> = emptySet()) = save { existing ->
        require(format != DeckFormat.COCONUT || commanders.containsKey(commanderId)) { "Elige un comandante" }
        require(name.trim().length in 1..80) { "Escribe un nombre de 1 a 80 caracteres" }
        require(selectedInks.isNotEmpty() && selectedInks.size <= if (format == DeckFormat.CUSTOM) 6 else if (format == DeckFormat.COCONUT) 3 else 2)
        require(DeckRules.inks.containsAll(selectedInks))
        require(format != DeckFormat.COCONUT || selectedInks.containsAll(commanders[commanderId]!!.colors))
        val deck = SavedDeck(UUID.randomUUID().toString(), name.trim(), format, commanderId = commanderId, selectedInks = selectedInks)
        (existing + deck) to deck.id
    }
    fun change(cardId: Int, delta: Int) = save { existing ->
        val deck = checkNotNull(existing.find { it.id == selected.value?.id }) { "El mazo ya no existe" }
        val updated = DeckRules.change(deck, cardId, delta, byId, today, commanders)
        existing.map { if (it.id == deck.id) updated else it } to deck.id
    }
    fun importText(deckId: String, text: String) = save { existing ->
        val deck = checkNotNull(existing.find { it.id == deckId }) { "El mazo ya no existe" }
        val result = DeckTextImport.parse(text, deck, byId, today, commanders)
        require(result.errors.isEmpty()) { result.errors.joinToString("\n") }
        existing.map { if (it.id == deck.id) it.copy(counts = result.counts) else it } to deck.id
    }
    fun rename(name: String) = save { existing ->
        require(name.trim().length in 1..80) { "Nombre de 1 a 80 caracteres" }
        val deck = checkNotNull(existing.find { it.id == selected.value?.id }) { "El mazo ya no existe" }
        existing.map { if (it.id == deck.id) it.copy(name = name.trim()) else it } to deck.id
    }
    fun delete() = save { existing -> existing.filterNot { it.id == selected.value?.id } to null }
}
