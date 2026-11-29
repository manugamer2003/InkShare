package com.manuelperez.inkshare

import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class TournamentViewModel : ViewModel() {
    var trackedQuery: Triple<String, String, Pair<Int?, Int?>>? = null
    val results = MutableLiveData<List<TournamentPlayer>>(emptyList())
    val status = MutableLiveData("Pega el enlace de Ravensburger Play y escribe el usuario del jugador.")
    val odds = MutableLiveData("")
    val busy = MutableLiveData(false)
    var officialUrl: String? = null
        private set
    fun search(url: String, username: String, roundOverride: Int? = null, cutOverride: Int? = null) {
        if (busy.value == true) return
        results.value = emptyList(); odds.value = ""; officialUrl = null
        val id = try { TournamentData.eventId(url).also { require(username.trim().length in 1..100) { "Escribe un usuario de 1 a 100 caracteres." } } }
            catch (e: IllegalArgumentException) { status.value = e.message; return }
        officialUrl = "https://tcg.ravensburgerplay.com/events/$id"
        busy.value = true; status.value = "Consultando participantes del torneo $id…"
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
                val assumptions = "Top $cut" + (if (cutOverride != null) " elegido" else if (format.cut == null) " sugerido por participantes; confirma el corte" else " publicado")
                val target = all.indexOfFirst { it.name.equals(username.trim(), true) }
                odds.value = when {
                    !format.activeSwiss -> "Sin estimación: el torneo no está en una fase suiza activa."
                    rounds == null -> "$assumptions · No hay rondas publicadas. Introduce las rondas suizas totales para calcular."
                    target < 0 -> "Para calcular, escribe el nombre exacto de uno de los jugadores encontrados."
                    all.count { it.name.equals(username.trim(), true) } != 1 -> "Hay usuarios con el mismo nombre; no se puede identificar al jugador con seguridad."
                    else -> try {
                        val estimate = withContext(Dispatchers.Default) { TournamentOdds.estimate(all, target, rounds, cut) }
                        "$assumptions · $rounds rondas totales" + (if (roundOverride != null) " (indicadas)" else " (publicadas)") +
                            "\nEstimación: ≈${String.format(java.util.Locale.getDefault(), "%.0f", estimate.percent)} % de entrar al Top $cut." +
                            "\nQuedan ${estimate.remaining} partidas por registrar para este jugador. Máximo alcanzable: ${estimate.maxPoints} puntos." +
                            "\nModelo orientativo: rivales de fuerza igual, 10 % de empates, emparejamientos aproximados por puntos y desempates aleatorios. No usa emparejamientos oficiales ni garantiza la clasificación."
                    } catch (_: IllegalArgumentException) { "No se puede estimar con estas rondas o datos. Comprueba el total de rondas, que el jugador siga activo y que todos los resultados de la ronda estén registrados." }
                }
                results.value = players
                status.value = if (players.isEmpty()) "No se encontró ese usuario en los participantes públicos del torneo $id."
                    else "Torneo $id · ${players.size} coincidencia(s). Datos consultados ahora; pulsa Buscar para actualizar."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.value = "No se pudo consultar el torneo. Comprueba Internet y el enlace, o abre la web oficial. Puede que el torneo sea privado o que el servicio haya cambiado." }
            finally { busy.value = false }
        }
    }
}
