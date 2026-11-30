package com.manuelperez.inkshare

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import com.google.firebase.firestore.ListenerRegistration

data class CardDeckUsage(val deckId: String, val name: String, val quantity: Int)
object ActiveDeckUsage {
    fun index(decks: List<SavedDeck>): Map<Int, List<CardDeckUsage>> {
        val result = mutableMapOf<Int, MutableList<CardDeckUsage>>()
        for (deck in decks.filter { it.active }.sortedBy { it.name.lowercase() }) {
            for ((id, quantity) in deck.counts) if (quantity > 0)
                result.getOrPut(id) { mutableListOf() }.add(CardDeckUsage(deck.id, deck.name, quantity))
        }
        return result
    }
}
class ActiveDecks(app: Application) : AndroidViewModel(app) {
    val usage = MutableLiveData<Map<Int, List<CardDeckUsage>>>(emptyMap())
    val status = MutableLiveData(str(R.string.active_decks_consultando_mazos_activos))
    private var listener: ListenerRegistration? = null
    private var started = false
    fun start() {
        if (started) return
        started = true
        val uid = Session.uid()
        viewModelScope.launch {
            try {
                val local = withContext(Dispatchers.IO) { DeckStorage(getApplication(), uid).read() }
                usage.value = ActiveDeckUsage.index(local)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
            listener = DeckCloudRepository(uid).listen({ decks, cached, _ ->
                usage.value = ActiveDeckUsage.index(decks)
                status.value = if (cached) str(R.string.active_decks_mazos_activos_copia_local_pendiente) else ""
            }, { status.value = str(R.string.active_decks_no_se_pudieron_actualizar_los) })
        }
    }
    override fun onCleared() { listener?.remove() }
}
