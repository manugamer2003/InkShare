package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

class CloudViewModel(app: Application) : AndroidViewModel(app) {
    val busy = MutableLiveData(false)
    val status = MutableLiveData(str(R.string.cloud_vm_los_cambios_se_guardan_en))
    val email = MutableLiveData(FirebaseAuth.getInstance().currentUser?.email)
    private val uid = Session.uid()
    private val repository = CollectionRepository(uid)
    val hasPrevious = app.getSharedPreferences("inkshare_collection_$uid", Context.MODE_PRIVATE).contains("counts") ||
        app.getSharedPreferences("inkshare_collection", Context.MODE_PRIVATE).contains("counts")
    private fun action(block: suspend () -> Unit) {
        if (busy.value == true) return
        busy.value = true
        viewModelScope.launch {
            try {
                check(FirebaseAuth.getInstance().currentUser?.uid == uid) { str(R.string.cloud_vm_la_sesion_ha_cambiado) }
                block()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status.value = str(R.string.cloud_vm_no_se_completo_si_una, e.localizedMessage) }
            finally { busy.value = false }
        }
    }
    fun logout() {
        if (busy.value == true) return
        PushNotifications.logout(getApplication())
        FirebaseAuth.getInstance().signOut()
        Session.clear()
        email.value = null
    }
    private fun backupRef() = FirebaseFirestore.getInstance().collection("users").document(uid).collection("backups").document("collection")
    fun backup() = action {
        val values = repository.serverCounts()
        backupRef().set(mapOf("schemaVersion" to 1, "counts" to values)).await()
        status.value = str(R.string.cloud_vm_copia_adicional_guardada_cartas, values.values.sum())
    }
    private suspend fun merge(values: Map<String, Int>) {
        val cards = withContext(Dispatchers.IO) {
            CardCatalog.parse(CatalogUpdates.read(getApplication<Application>(), CatalogPackage.CARDS))
        }
        repository.mergePrevious(values, cards) { done, total -> status.value = str(R.string.cloud_vm_importando_a_firebase_de, done, total) }
        status.value = str(R.string.cloud_vm_importacion_terminada_en_firebase_se)
    }
    fun restore() = action {
        val snapshot = backupRef().get(Source.SERVER).await()
        require(snapshot.exists() && snapshot.getLong("schemaVersion") == 1L) { str(R.string.cloud_vm_no_hay_una_copia_compatible) }
        val raw = snapshot.get("counts") as? Map<*, *> ?: error(str(R.string.cloud_vm_la_copia_no_contiene_cantidades))
        val values = raw.entries.associate { (key, value) ->
            require(key is String && value is Long && value in 0L..9999L) { str(R.string.cloud_vm_copia_no_valida) }
            key to value.toInt()
        }
        merge(values)
    }
    fun importLegacy() = action {
        val values = withContext(Dispatchers.IO) {
            val app = getApplication<Application>()
            // Prefer the previous per-account collection. Never merge another signed-in account's local data.
            val text = app.getSharedPreferences("inkshare_collection_$uid", Context.MODE_PRIVATE).getString("counts", null)
                ?: app.getSharedPreferences("inkshare_collection", Context.MODE_PRIVATE).getString("counts", null)
                ?: error(str(R.string.cloud_vm_no_hay_una_coleccion_anterior))
            val json = JSONObject(text)
            json.keys().asSequence().associateWith { json.getInt(it) }
        }
        merge(values)
    }
}
