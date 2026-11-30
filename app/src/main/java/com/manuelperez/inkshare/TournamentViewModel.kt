package com.manuelperez.inkshare

import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class TournamentViewModel(app: android.app.Application) : androidx.lifecycle.AndroidViewModel(app) {
    var trackedQuery: Triple<String, String, Pair<Int?, Int?>>? = null
    val results = MutableLiveData<List<TournamentPlayer>>(emptyList())
    val status = MutableLiveData(str(R.string.tournament_vm_pega_el_enlace_de_ravensburger))
    val odds = MutableLiveData("")
    val busy = MutableLiveData(false)
    var officialUrl: String? = null
        private set
    fun search(url: String, username: String, roundOverride: Int? = null, cutOverride: Int? = null) {
        if (busy.value == true) return
        results.value = emptyList(); odds.value = ""; officialUrl = null
        val id = try { TournamentData.eventId(url).also { require(username.trim().length in 1..100) { str(R.string.tournament_vm_escribe_un_usuario_de_1) } } }
            catch (e: IllegalArgumentException) { status.value = e.message; return }
        officialUrl = "https://tcg.ravensburgerplay.com/events/$id"
        busy.value = true; status.value = str(R.string.tournament_vm_consultando_participantes_del_torneo, id)
        viewModelScope.launch {
            try {
                val context = currentCoroutineContext()
                val loaded = withContext(Dispatchers.IO) {
                    fun fetch(path: String): String {
                        context.ensureActive()
                        val connection = URL("https://api.cloudflare.ravensburgerplay.com/hydraproxy/api/v2/events/$id/$path").openConnection() as HttpsURLConnection
                        try {
                            connection.connectTimeout = 15000; connection.readTimeout = 15000; connection.instanceFollowRedirects = false
                            connection.setRequestProperty("Accept", "application/json")
                            check(connection.responseCode == 200)
                            return connection.inputStream.bufferedReader().use { reader ->
                                val text = StringBuilder(); val buffer = CharArray(8192)
                                while (true) {
                                    context.ensureActive()
                                    val count = reader.read(buffer); if (count == -1) break
                                    check(text.length + count <= 4000000)
                                    text.append(buffer, 0, count)
                                }
                                text.toString()
                            }
                        } finally { connection.disconnect() }
                    }
                    TournamentFormat.parse(fetch("")) to TournamentData.allPlayers { page -> fetch("registrations/?page=$page&page_size=100") }
                }
                val all = loaded.second
                val players = all.filter { it.name.contains(username.trim(), true) }.sortedByDescending { it.name.equals(username.trim(), true) }
                val format = loaded.first
                val rounds = roundOverride ?: format.rounds
                val cut = cutOverride ?: format.cut ?: if (all.size <= 16) 4 else 8
                val assumptions = str(R.string.tournament_vm_top, cut) + (if (cutOverride != null) " elegido" else if (format.cut == null) str(R.string.tournament_vm_sugerido_por_participantes_confirma_el) else " publicado")
                val target = all.indexOfFirst { it.name.equals(username.trim(), true) }
                odds.value = when {
                    !format.activeSwiss -> str(R.string.tournament_vm_sin_estimacion_el_torneo_no)
                    rounds == null -> str(R.string.tournament_vm_no_hay_rondas_publicadas_introduce, assumptions)
                    target < 0 -> str(R.string.tournament_vm_para_calcular_escribe_el_nombre)
                    all.count { it.name.equals(username.trim(), true) } != 1 -> str(R.string.tournament_vm_hay_usuarios_con_el_mismo)
                    else -> try {
                        val estimate = withContext(Dispatchers.Default) { TournamentOdds.estimate(all, target, rounds, cut) }
                        str(R.string.tournament_vm_rondas_totales, assumptions, rounds) + str(if (roundOverride != null) R.string.tournament_vm_rounds_given else R.string.tournament_vm_rounds_published) +
                            str(R.string.tournament_vm_estimate, String.format(java.util.Locale.getDefault(), "%.0f", estimate.percent), cut) +
                            str(R.string.tournament_vm_quedan_partidas_por_registrar_para, estimate.remaining, estimate.maxPoints) +
                            str(R.string.tournament_vm_modelo_orientativo_rivales_de_fuerza)
                    } catch (_: IllegalArgumentException) { str(R.string.tournament_vm_no_se_puede_estimar_con) }
                }
                results.value = players
                status.value = if (players.isEmpty()) str(R.string.tournament_vm_no_se_encontro_ese_usuario, id)
                    else str(R.string.tournament_vm_torneo_coincidencia_s_datos_consultados, id, players.size)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = str(R.string.tournament_vm_no_se_pudo_consultar_el) }
            finally { busy.value = false }
        }
    }
}
